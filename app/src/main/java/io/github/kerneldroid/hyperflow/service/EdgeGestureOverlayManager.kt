package io.github.kerneldroid.hyperflow.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.animation.OvershootInterpolator
import android.view.animation.PathInterpolator
import android.widget.Toast
import io.github.kerneldroid.hyperflow.R
import io.github.kerneldroid.hyperflow.data.CircleToSearchBinding
import io.github.kerneldroid.hyperflow.data.HyperFlowConfig
import io.github.kerneldroid.hyperflow.data.NavHideStrategy
import io.github.kerneldroid.hyperflow.system.BottomGestureIntent
import io.github.kerneldroid.hyperflow.system.CircleToSearchLauncher
import io.github.kerneldroid.hyperflow.system.DefaultAssistantLauncher
import io.github.kerneldroid.hyperflow.system.GestureTouchClassifier
import io.github.kerneldroid.hyperflow.system.RecentAppTracker
import io.github.kerneldroid.hyperflow.system.SideGestureIntent
import kotlinx.coroutines.CoroutineScope
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Manages full-screen accessibility gesture overlays, corner dead-zone exclusions, directional
 * bottom-pill app switching, and HyperOS 3.0-aligned visual indicators.
 */
class EdgeGestureOverlayManager(
    private val service: AccessibilityService,
    private val serviceScope: CoroutineScope,
    private val onDirectionalAppSwitch: (RecentAppTracker.SwitchDirection) -> Boolean = { false },
    private val onHomeGesture: (Float, Float) -> Boolean = { _, _ -> false },
    private val onRecentsGesture: () -> Unit = {
        service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_RECENTS)
    }
) {
    private val windowManager = service.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private var leftView: EdgeSwipeView? = null
    private var rightView: EdgeSwipeView? = null
    private val bottomViews = mutableListOf<BottomSwipeView>()
    private var expectedBottomViews = 0
    private var visualOverlay: GestureVisualOverlayView? = null

    private var currentConfig: HyperFlowConfig = HyperFlowConfig()
    private var lastLandscapeBottomSwipeUptimeMs = 0L
    private var passthroughInFlight = false
    private var passthroughRestoreRunnable: Runnable? = null
    private var unpinRestoreRunnable: Runnable? = null

    fun updateRuntimeConfig(config: HyperFlowConfig) {
        currentConfig = config
    }

    fun hasAttachedOverlays(): Boolean {
        val views = listOfNotNull(leftView, rightView, visualOverlay) + bottomViews
        return bottomViews.size == expectedBottomViews && views.isNotEmpty() &&
            views.all { it.isAttachedToWindow }
    }

    @SuppressLint("RtlHardcoded") // Bottom strips use physical screen coordinates.
    fun update(config: HyperFlowConfig, active: Boolean) {
        currentConfig = config
        detachAll()
        if (!active) return

        val density = service.resources.displayMetrics.density
        val edgeWidthPx = (config.edgeWidthDp * density).toInt().coerceAtLeast(24)
        val bottomHeightPx = (config.bottomHeightDp * density).toInt().coerceAtLeast(24)
        val screenWidth = getWindowBoundsWidth()
        val screenHeight = getWindowBoundsHeight()

        val systemBarHidden = config.navHideStrategy == NavHideStrategy.HYPEROS_FSG_ZERO_INSET
        val systemLineHidden = runCatching {
            android.provider.Settings.Global.getInt(
                service.contentResolver,
                "hide_gesture_line",
                0
            ) == 1
        }.getOrDefault(false)
        // Only draw HyperFlow's custom bottom pill when the system nav bar is in 0dp FSG mode
        // AND the system gesture line is actually hidden — guaranteeing zero duplicate pills.
        val drawBottomPill = config.edgeBottomNav &&
            !config.reserveBottomCenter &&
            config.showBottomPill &&
            systemBarHidden &&
            systemLineHidden
        val needVisualOverlay = (config.edgeVisualPill && (config.edgeLeftBack || config.edgeRightBack)) ||
            drawBottomPill

        if (needVisualOverlay) {
            val overlay = GestureVisualOverlayView(
                context = service,
                showRestingPill = drawBottomPill,
                showBottomDragFeedback = drawBottomPill
            )
            val lp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT
            ).apply {
                applyCutoutMode(this)
            }
            runCatching {
                windowManager.addView(overlay, lp)
                visualOverlay = overlay
                if (drawBottomPill) {
                    overlay.playAppearAnimation()
                }
            }
        }

        // Enforce top and bottom corner clearances so rounded corners and toolbar controls
        // never trigger false edge-back gestures.
        val minCornerFloorPx = (44f * density).toInt()
        val sideBottomOffsetPx = max((config.sideBottomOffsetDp * density).toInt(), minCornerFloorPx)
        val topClearancePx = GestureTouchClassifier.computeSideTopClearancePx(screenHeight, density)
        val sideStripHeight = ((screenHeight * 0.72f).toInt()).coerceAtMost(
            (screenHeight - sideBottomOffsetPx - topClearancePx).coerceAtLeast((120 * density).toInt())
        )

        if (config.edgeLeftBack) {
            val view = EdgeSwipeView(service, isLeft = true, debugHighlight = config.showTouchZonesDebug)
            val lp = createTouchStripParams(
                width = edgeWidthPx,
                height = sideStripHeight,
                gravity = Gravity.START or Gravity.BOTTOM,
                yOffset = sideBottomOffsetPx
            )
            runCatching {
                windowManager.addView(view, lp)
                leftView = view
                if (config.navHideStrategy == NavHideStrategy.AOSP_GESTURAL_INSET) {
                    applySystemGestureExclusion(view, edgeWidthPx, sideStripHeight)
                }
            }
        }

        if (config.edgeRightBack) {
            val view = EdgeSwipeView(service, isLeft = false, debugHighlight = config.showTouchZonesDebug)
            val lp = createTouchStripParams(
                width = edgeWidthPx,
                height = sideStripHeight,
                gravity = Gravity.END or Gravity.BOTTOM,
                yOffset = sideBottomOffsetPx
            )
            runCatching {
                windowManager.addView(view, lp)
                rightView = view
                if (config.navHideStrategy == NavHideStrategy.AOSP_GESTURAL_INSET) {
                    applySystemGestureExclusion(view, edgeWidthPx, sideStripHeight)
                }
            }
        }

        if (config.edgeBottomNav) {
            val allowCornerCts = config.circleToSearchEnabled &&
                config.circleToSearchBinding == CircleToSearchBinding.CORNER_SWIPE
            val allowCornerSwipe = config.edgeCornerAssistant || allowCornerCts
            val cornerExclusionPx = GestureTouchClassifier.computeBottomCornerExclusionPx(screenWidth, density)
            // Narrow the bottom touch window when no corner diagonal gesture is enabled so
            // bottom-left and bottom-right corner taps pass natively to apps and keyboards.
            val bottomWindowWidth = if (allowCornerSwipe) {
                WindowManager.LayoutParams.MATCH_PARENT
            } else {
                (screenWidth - cornerExclusionPx * 2).coerceAtLeast((140 * density).toInt())
            }
            fun attachBottomStrip(width: Int, gravity: Int, xOffset: Int = 0) {
                val view = BottomSwipeView(service, config.showTouchZonesDebug)
                val lp = createTouchStripParams(width, bottomHeightPx, Gravity.BOTTOM or gravity, 0)
                lp.x = xOffset
                expectedBottomViews++
                runCatching {
                    windowManager.addView(view, lp)
                    bottomViews.add(view)
                }
            }

            if (config.reserveBottomCenter) {
                // A physical gap preserves native touch streams; rejecting ACTION_DOWN in a
                // full-width overlay cannot hand a long press or double tap back to SystemUI.
                val inset = if (allowCornerSwipe) 0 else cornerExclusionPx
                val width = GestureTouchClassifier.computeReservedCenterStripWidthPx(screenWidth, inset)
                if (width > 0) {
                    attachBottomStrip(width, Gravity.LEFT, inset)
                    attachBottomStrip(width, Gravity.RIGHT, inset)
                }
            } else {
                attachBottomStrip(bottomWindowWidth, Gravity.CENTER_HORIZONTAL)
            }
        }
    }

    fun detachAll() {
        mainHandler.removeCallbacksAndMessages(null)
        passthroughRestoreRunnable = null
        passthroughInFlight = false
        unpinRestoreRunnable = null
        leftView?.cancelPending()
        rightView?.cancelPending()
        visualOverlay?.cancelAllAnimations()
        bottomViews.forEach { it.cancelPending() }
        (listOfNotNull(leftView, rightView, visualOverlay) + bottomViews).forEach { view ->
            if (view.isAttachedToWindow || view.windowToken != null) {
                runCatching { windowManager.removeViewImmediate(view) }
            }
        }
        leftView = null
        rightView = null
        bottomViews.clear()
        expectedBottomViews = 0
        visualOverlay = null
    }

    private fun getWindowBoundsWidth(): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            windowManager.currentWindowMetrics.bounds.width()
        } else {
            service.resources.displayMetrics.widthPixels
        }
    }

    private fun getWindowBoundsHeight(): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            windowManager.currentWindowMetrics.bounds.height()
        } else {
            service.resources.displayMetrics.heightPixels
        }
    }

    private fun applySystemGestureExclusion(view: View, widthPx: Int, heightPx: Int) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            // Exclude up to Android's 200dp limit per edge so system AOSP back does not
            // collide with HyperFlow's side strips in AOSP_GESTURAL_INSET mode.
            val maxExclusionPx = (200f * service.resources.displayMetrics.density).toInt()
            val top = ((heightPx - maxExclusionPx) / 2).coerceAtLeast(0)
            val bottom = (top + maxExclusionPx).coerceAtMost(heightPx)
            view.systemGestureExclusionRects = listOf(Rect(0, top, widthPx, bottom))
        }
    }

    private fun setStripTouchable(view: View, touchable: Boolean) {
        if (!view.isAttachedToWindow) return
        val lp = view.layoutParams as? WindowManager.LayoutParams ?: return
        val nextFlags = if (touchable) {
            lp.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        } else {
            lp.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        }
        if (lp.flags != nextFlags) {
            lp.flags = nextFlags
            runCatching { windowManager.updateViewLayout(view, lp) }
        }
    }

    private fun syncTouchStripFlags() {
        listOfNotNull(leftView, rightView).forEach { setStripTouchable(it, !passthroughInFlight) }
        bottomViews.forEach {
            setStripTouchable(it, !passthroughInFlight && unpinRestoreRunnable == null)
        }
    }

    /**
     * Clean-room Touch Passthrough: when an edge tap does not trigger a gesture, briefly make
     * strips non-touchable, dispatch a single synthetic tap via AccessibilityService.dispatchGesture,
     * and restore touchability immediately (guarded by a hard 600ms watchdog).
     */
    private fun replayUnusedTap(rawX: Float, rawY: Float) {
        if (!currentConfig.edgeTouchPassthrough || passthroughInFlight) return
        if (rawX < 0f || rawY < 0f) return
        passthroughInFlight = true
        syncTouchStripFlags()

        lateinit var restore: Runnable
        restore = Runnable {
            if (passthroughRestoreRunnable !== restore) return@Runnable
            passthroughRestoreRunnable = null
            passthroughInFlight = false
            syncTouchStripFlags()
        }
        passthroughRestoreRunnable = restore
        mainHandler.postDelayed(restore, 600L)

        mainHandler.postDelayed({
            val path = Path().apply { moveTo(rawX, rawY) }
            val stroke = GestureDescription.StrokeDescription(path, 0L, 28L)
            val gesture = GestureDescription.Builder().addStroke(stroke).build()
            val dispatched = runCatching {
                service.dispatchGesture(
                    gesture,
                    object : AccessibilityService.GestureResultCallback() {
                        override fun onCompleted(gestureDescription: GestureDescription?) {
                            mainHandler.removeCallbacks(restore)
                            restore.run()
                        }

                        override fun onCancelled(gestureDescription: GestureDescription?) {
                            mainHandler.removeCallbacks(restore)
                            restore.run()
                        }
                    },
                    mainHandler
                )
            }.getOrDefault(false)
            if (!dispatched) {
                mainHandler.removeCallbacks(restore)
                restore.run()
            }
        }, 18L)
    }

    fun temporarilyDisableBottomTouchForUnpin(durationMs: Long = 4000L) {
        if (bottomViews.isEmpty()) return
        unpinRestoreRunnable?.let { mainHandler.removeCallbacks(it) }
        val restore = Runnable {
            unpinRestoreRunnable = null
            syncTouchStripFlags()
        }
        unpinRestoreRunnable = restore
        syncTouchStripFlags()
        mainHandler.postDelayed(restore, durationMs)
    }

    private fun applyCutoutMode(lp: WindowManager.LayoutParams) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            lp.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            lp.fitInsetsTypes = 0
        } else {
            lp.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
    }

    private fun createTouchStripParams(
        width: Int,
        height: Int,
        gravity: Int,
        yOffset: Int
    ): WindowManager.LayoutParams {
        return WindowManager.LayoutParams(
            width,
            height,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            this.gravity = gravity
            this.y = yOffset
            applyCutoutMode(this)
        }
    }

    private fun performHaptic(view: View) {
        if (!currentConfig.edgeHaptics) return
        view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
    }

    private fun performLongHaptic(view: View) {
        if (!currentConfig.edgeHaptics) return
        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
    }

    private fun triggerQuickSwitchFallback() {
        service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_RECENTS)
        mainHandler.postDelayed({
            service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_RECENTS)
        }, 165L)
    }

    private fun triggerCircleToSearch() {
        CircleToSearchLauncher.trigger(service, serviceScope)
    }

    private fun triggerDefaultAssistant() {
        DefaultAssistantLauncher.trigger(service, serviceScope)
    }

    @SuppressLint("ViewConstructor")
    private inner class EdgeSwipeView(
        context: Context,
        private val isLeft: Boolean,
        debugHighlight: Boolean
    ) : View(context) {
        private val touchSlopPx = max(
            ViewConfiguration.get(context).scaledTouchSlop.toFloat(),
            8f * resources.displayMetrics.density
        )
        private var startX = 0f
        private var startY = 0f
        private var startLocalY = 0f
        private var downTimeMs = 0L
        private var lastRawY = 0f
        private var lastProgress = 0f
        private var intent: SideGestureIntent = SideGestureIntent.PENDING
        private var armed = false
        private var sideHoldAction: SideHoldAction = SideHoldAction.NONE
        private var velocityTracker: VelocityTracker? = null

        private val sideHoldRunnable = Runnable {
            if (intent != SideGestureIntent.ACTIVE || !armed || sideHoldAction != SideHoldAction.NONE) {
                return@Runnable
            }
            val cfg = currentConfig
            val targetAction = when {
                cfg.circleToSearchEnabled && cfg.circleToSearchBinding == CircleToSearchBinding.SIDE_HOLD ->
                    SideHoldAction.CIRCLE_TO_SEARCH
                cfg.edgeSideHoldRecents -> SideHoldAction.RECENTS
                else -> SideHoldAction.NONE
            }
            if (targetAction != SideHoldAction.NONE) {
                sideHoldAction = targetAction
                performLongHaptic(this)
                visualOverlay?.updateSideGesture(
                    left = isLeft,
                    rawY = lastRawY,
                    gestureProgress = lastProgress.coerceAtLeast(1.06f),
                    isArmed = true,
                    holdAction = targetAction
                )
            }
        }

        init {
            if (debugHighlight) {
                setBackgroundColor(Color.argb(88, 52, 130, 255))
            }
        }

        fun cancelPending() {
            mainHandler.removeCallbacks(sideHoldRunnable)
            recycleTracker()
        }

        private fun recycleTracker() {
            velocityTracker?.recycle()
            velocityTracker = null
        }

        private fun rejectGesture() {
            mainHandler.removeCallbacks(sideHoldRunnable)
            intent = SideGestureIntent.REJECTED
            armed = false
            sideHoldAction = SideHoldAction.NONE
            visualOverlay?.animateSideOut()
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            val density = resources.displayMetrics.density
            val thresholdPx = currentConfig.swipeThresholdDp * density
            val flickVelocityPx = 720f * density
            val pullBackVelocityPx = 260f * density

            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    mainHandler.removeCallbacks(sideHoldRunnable)
                    startX = event.rawX
                    startY = event.rawY
                    startLocalY = event.y
                    downTimeMs = event.eventTime
                    lastRawY = startY
                    lastProgress = 0f
                    intent = SideGestureIntent.PENDING
                    armed = false
                    sideHoldAction = SideHoldAction.NONE
                    recycleTracker()
                    velocityTracker = VelocityTracker.obtain().apply { addMovement(event) }
                    return true
                }
                MotionEvent.ACTION_POINTER_DOWN -> {
                    rejectGesture()
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (event.pointerCount > 1) {
                        rejectGesture()
                        return true
                    }
                    if (intent == SideGestureIntent.REJECTED) return true

                    velocityTracker?.addMovement(event)
                    lastRawY = event.rawY
                    val dx = if (isLeft) event.rawX - startX else startX - event.rawX
                    val dy = abs(event.rawY - startY)

                    if (intent == SideGestureIntent.PENDING) {
                        val inTipZone = GestureTouchClassifier.isInSideEdgeTipZone(
                            localY = startLocalY,
                            stripHeightPx = height,
                            tipZonePx = 14f * density
                        )
                        intent = GestureTouchClassifier.classifySideIntent(
                            dxInward = dx,
                            dyAbs = dy,
                            touchSlopPx = touchSlopPx,
                            inTipZone = inTipZone
                        )
                        if (intent != SideGestureIntent.ACTIVE) return true
                    }

                    if (dx > touchSlopPx * 0.6f && dx > dy * 0.72f) {
                        val effectiveDx = (dx - touchSlopPx * 0.5f).coerceAtLeast(0f)
                        val rawProgress = (effectiveDx / thresholdPx).coerceIn(0f, 1.55f)
                        val easedProgress = if (rawProgress <= 1f) {
                            rawProgress
                        } else {
                            1f + (rawProgress - 1f) * 0.30f
                        }
                        lastProgress = easedProgress
                        val nowArmed = dx >= thresholdPx
                        if (currentConfig.edgeVisualPill) {
                            visualOverlay?.updateSideGesture(
                                left = isLeft,
                                rawY = event.rawY,
                                gestureProgress = easedProgress,
                                isArmed = nowArmed,
                                holdAction = sideHoldAction
                            )
                        }

                        if (!armed && nowArmed) {
                            armed = true
                            performHaptic(this)
                            val hasSideHold = currentConfig.edgeSideHoldRecents ||
                                (currentConfig.circleToSearchEnabled &&
                                    currentConfig.circleToSearchBinding == CircleToSearchBinding.SIDE_HOLD)
                            if (hasSideHold) {
                                mainHandler.removeCallbacks(sideHoldRunnable)
                                mainHandler.postDelayed(sideHoldRunnable, 250L)
                            }
                        } else if (armed && dx < thresholdPx * 0.58f) {
                            armed = false
                            sideHoldAction = SideHoldAction.NONE
                            mainHandler.removeCallbacks(sideHoldRunnable)
                        }
                    } else if (dx < touchSlopPx * 0.4f) {
                        armed = false
                        sideHoldAction = SideHoldAction.NONE
                        mainHandler.removeCallbacks(sideHoldRunnable)
                        visualOverlay?.animateSideOut()
                    }
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    mainHandler.removeCallbacks(sideHoldRunnable)
                    velocityTracker?.addMovement(event)
                    velocityTracker?.computeCurrentVelocity(1000)
                    val vx = velocityTracker?.xVelocity ?: 0f
                    val inwardVelocity = if (isLeft) vx else -vx
                    recycleTracker()

                    val dx = if (isLeft) event.rawX - startX else startX - event.rawX
                    val dy = abs(event.rawY - startY)
                    val durationMs = (event.eventTime - downTimeMs).coerceAtLeast(1L)
                    visualOverlay?.animateSideOut()

                    if (intent == SideGestureIntent.ACTIVE) {
                        when (sideHoldAction) {
                            SideHoldAction.CIRCLE_TO_SEARCH -> triggerCircleToSearch()
                            SideHoldAction.RECENTS -> onRecentsGesture()
                            SideHoldAction.NONE -> {
                                val shouldBack = GestureTouchClassifier.shouldCommitSideBack(
                                    armed = armed,
                                    dxInward = dx,
                                    dyAbs = dy,
                                    thresholdPx = thresholdPx,
                                    inwardVelocityPxPerSec = inwardVelocity,
                                    flickVelocityPxPerSec = flickVelocityPx,
                                    pullBackCancelVelocityPxPerSec = pullBackVelocityPx,
                                    durationMs = durationMs
                                )
                                if (shouldBack) {
                                    if (!armed) performHaptic(this)
                                    service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
                                }
                            }
                        }
                    } else if (intent == SideGestureIntent.PENDING) {
                        val totalMove = max(abs(dx), dy)
                        if (totalMove < touchSlopPx * 1.3f && durationMs < 280L) {
                            replayUnusedTap(startX, startY)
                        }
                    }

                    intent = SideGestureIntent.PENDING
                    armed = false
                    sideHoldAction = SideHoldAction.NONE
                    return true
                }
                MotionEvent.ACTION_CANCEL -> {
                    mainHandler.removeCallbacks(sideHoldRunnable)
                    recycleTracker()
                    intent = SideGestureIntent.PENDING
                    armed = false
                    sideHoldAction = SideHoldAction.NONE
                    visualOverlay?.animateSideOut()
                    return true
                }
            }
            return super.onTouchEvent(event)
        }
    }

    @SuppressLint("ViewConstructor")
    private inner class BottomSwipeView(
        context: Context,
        debugHighlight: Boolean
    ) : View(context) {
        private val touchSlopPx = max(
            ViewConfiguration.get(context).scaledTouchSlop.toFloat(),
            8f * resources.displayMetrics.density
        )
        private var startX = 0f
        private var startY = 0f
        private var holdAnchorX = 0f
        private var holdAnchorY = 0f
        private var intent: BottomGestureIntent = BottomGestureIntent.PENDING
        private var horizontalArmed = false
        private var recentsHoldScheduled = false
        private var recentsTriggered = false
        private var ctsTriggered = false
        private var velocityTracker: VelocityTracker? = null

        init {
            if (debugHighlight) {
                setBackgroundColor(Color.argb(88, 52, 130, 255))
            }
        }

        private val ctsHoldRunnable = Runnable {
            val cfg = currentConfig
            if (intent == BottomGestureIntent.PENDING &&
                !recentsTriggered &&
                cfg.circleToSearchEnabled &&
                cfg.circleToSearchBinding == CircleToSearchBinding.BOTTOM_HOLD
            ) {
                ctsTriggered = true
                performLongHaptic(this)
                visualOverlay?.pulseBottomAccent()
                triggerCircleToSearch()
            }
        }

        private val recentsHoldRunnable = Runnable {
            recentsHoldScheduled = false
            if (intent == BottomGestureIntent.VERTICAL_NAV && !ctsTriggered && !recentsTriggered) {
                recentsTriggered = true
                visualOverlay?.setBottomRecentsArmed(true)
                performLongHaptic(this)
                onRecentsGesture()
            }
        }

        fun cancelPending() {
            mainHandler.removeCallbacks(ctsHoldRunnable)
            mainHandler.removeCallbacks(recentsHoldRunnable)
            recentsHoldScheduled = false
            recycleTracker()
        }

        private fun recycleTracker() {
            velocityTracker?.recycle()
            velocityTracker = null
        }

        private fun rejectGesture() {
            mainHandler.removeCallbacks(ctsHoldRunnable)
            mainHandler.removeCallbacks(recentsHoldRunnable)
            recentsHoldScheduled = false
            horizontalArmed = false
            intent = BottomGestureIntent.REJECTED
            visualOverlay?.endBottomDrag()
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            val density = resources.displayMetrics.density
            val thresholdPx = currentConfig.swipeThresholdDp * density
            val highPullRecentsPx = thresholdPx * 1.9f
            val holdJitterTolerancePx = 14f * density
            val fastHomeVelocityPx = 780f * density
            val fastSwitchVelocityPx = 680f * density
            val screenWidth = getWindowBoundsWidth()
            val cornerExclusionPx = GestureTouchClassifier.computeBottomCornerExclusionPx(screenWidth, density)
            val allowCornerCts = currentConfig.circleToSearchEnabled &&
                currentConfig.circleToSearchBinding == CircleToSearchBinding.CORNER_SWIPE
            val allowCornerSwipe = currentConfig.edgeCornerAssistant || allowCornerCts

            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    mainHandler.removeCallbacks(ctsHoldRunnable)
                    mainHandler.removeCallbacks(recentsHoldRunnable)
                    startX = event.rawX
                    startY = event.rawY
                    holdAnchorX = startX
                    holdAnchorY = startY
                    intent = BottomGestureIntent.PENDING
                    horizontalArmed = false
                    recentsHoldScheduled = false
                    recentsTriggered = false
                    ctsTriggered = false
                    recycleTracker()
                    velocityTracker = VelocityTracker.obtain().apply { addMovement(event) }

                    val inCenterBand = startX in (screenWidth * 0.30f)..(screenWidth * 0.70f)
                    if (inCenterBand &&
                        !currentConfig.reserveBottomCenter &&
                        currentConfig.circleToSearchEnabled &&
                        currentConfig.circleToSearchBinding == CircleToSearchBinding.BOTTOM_HOLD
                    ) {
                        mainHandler.postDelayed(ctsHoldRunnable, 420L)
                    }
                    return true
                }
                MotionEvent.ACTION_POINTER_DOWN -> {
                    rejectGesture()
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (event.pointerCount > 1) {
                        rejectGesture()
                        return true
                    }
                    if (intent == BottomGestureIntent.REJECTED || ctsTriggered) return true

                    velocityTracker?.addMovement(event)
                    val dyUp = startY - event.rawY
                    val dx = event.rawX - startX
                    val dxAbs = abs(dx)

                    if (dyUp > touchSlopPx || dyUp < -touchSlopPx * 0.5f || dxAbs > touchSlopPx) {
                        mainHandler.removeCallbacks(ctsHoldRunnable)
                    }

                    if (intent == BottomGestureIntent.PENDING) {
                        val classified = GestureTouchClassifier.classifyBottomIntent(
                            startX = startX,
                            dx = dx,
                            dyUp = dyUp,
                            touchSlopPx = touchSlopPx,
                            screenWidthPx = screenWidth,
                            cornerExclusionPx = cornerExclusionPx,
                            allowCornerCts = allowCornerSwipe,
                            allowHorizontalSwitch = currentConfig.edgeQuickSwitch
                        )
                        intent = classified
                        if (classified == BottomGestureIntent.VERTICAL_NAV ||
                            classified == BottomGestureIntent.HORIZONTAL_SWITCH
                        ) {
                            visualOverlay?.beginBottomDrag()
                        } else {
                            return true
                        }
                    }

                    // Allow correcting an accidental initial horizontal drift into vertical Home
                    // before the horizontal switch has armed.
                    if (intent == BottomGestureIntent.HORIZONTAL_SWITCH &&
                        !horizontalArmed &&
                        dyUp >= thresholdPx * 0.9f &&
                        dyUp > dxAbs * 1.35f
                    ) {
                        intent = BottomGestureIntent.VERTICAL_NAV
                    }

                    when (intent) {
                        BottomGestureIntent.HORIZONTAL_SWITCH -> {
                            val maxShiftPx = GestureTouchClassifier.MAX_BOTTOM_SHIFT_DP * density
                            val shiftPx = GestureTouchClassifier.computeAsymptoticHorizontalShiftPx(dx, maxShiftPx)
                            val gentleLiftPx = GestureTouchClassifier.computeAsymptoticLiftPx(
                                dyUp = dyUp.coerceAtLeast(0f),
                                thresholdPx = thresholdPx,
                                maxLiftPx = 2.5f * density
                            )
                            val horizProgress = (dxAbs / (thresholdPx * 0.85f)).coerceIn(0f, 1.3f)
                            val nowArmed = dxAbs >= thresholdPx * 0.82f
                            if (nowArmed && !horizontalArmed) {
                                horizontalArmed = true
                                performHaptic(this)
                                visualOverlay?.pulseBottomAccent()
                            } else if (horizontalArmed && dxAbs < thresholdPx * 0.45f) {
                                horizontalArmed = false
                            }
                            visualOverlay?.updateBottomDrag(
                                liftPx = gentleLiftPx,
                                shiftX = shiftPx,
                                upwardProgress = 0f,
                                horizontalProgress = horizProgress,
                                recentsZone = false,
                                switchArmed = horizontalArmed
                            )
                        }
                        BottomGestureIntent.VERTICAL_NAV -> {
                            val maxLiftPx = GestureTouchClassifier.MAX_BOTTOM_LIFT_DP * density
                            val liftPx = GestureTouchClassifier.computeAsymptoticLiftPx(dyUp, thresholdPx, maxLiftPx)
                            val subtleShiftPx = (dx * 0.08f).coerceIn(-10f * density, 10f * density)
                            val inRecentsZone = dyUp >= thresholdPx && dyUp > dxAbs * 0.85f
                            visualOverlay?.updateBottomDrag(
                                liftPx = liftPx,
                                shiftX = subtleShiftPx,
                                upwardProgress = (dyUp / thresholdPx).coerceIn(0f, 1.35f),
                                horizontalProgress = 0f,
                                recentsZone = inRecentsZone || recentsTriggered,
                                switchArmed = false
                            )

                            if (inRecentsZone && !recentsTriggered && !ctsTriggered) {
                                val movedFromAnchor = abs(event.rawX - holdAnchorX) + abs(event.rawY - holdAnchorY)
                                if (!recentsHoldScheduled) {
                                    holdAnchorX = event.rawX
                                    holdAnchorY = event.rawY
                                    recentsHoldScheduled = true
                                    val holdMs = if (dyUp >= highPullRecentsPx) 80L else 130L
                                    mainHandler.postDelayed(recentsHoldRunnable, holdMs)
                                } else if (movedFromAnchor > holdJitterTolerancePx) {
                                    holdAnchorX = event.rawX
                                    holdAnchorY = event.rawY
                                    mainHandler.removeCallbacks(recentsHoldRunnable)
                                    val holdMs = if (dyUp >= highPullRecentsPx) 80L else 130L
                                    mainHandler.postDelayed(recentsHoldRunnable, holdMs)
                                }
                            } else if (dyUp < thresholdPx * 0.58f && recentsHoldScheduled) {
                                mainHandler.removeCallbacks(recentsHoldRunnable)
                                recentsHoldScheduled = false
                            }
                        }
                        else -> Unit
                    }
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    mainHandler.removeCallbacks(ctsHoldRunnable)
                    mainHandler.removeCallbacks(recentsHoldRunnable)
                    recentsHoldScheduled = false

                    velocityTracker?.addMovement(event)
                    velocityTracker?.computeCurrentVelocity(1000)
                    val vx = velocityTracker?.xVelocity ?: 0f
                    val vy = velocityTracker?.yVelocity ?: 0f
                    recycleTracker()
                    visualOverlay?.endBottomDrag()

                    val finalIntent = intent
                    val wasHorizontalArmed = horizontalArmed
                    intent = BottomGestureIntent.PENDING
                    horizontalArmed = false

                    if (recentsTriggered || ctsTriggered) return true

                    val dyUp = startY - event.rawY
                    val dx = event.rawX - startX
                    val dxAbs = abs(dx)

                    when (finalIntent) {
                        BottomGestureIntent.CORNER_CTS -> {
                            val inwardDx = if (startX < screenWidth * 0.5f) dx else -dx
                            if (inwardDx >= thresholdPx * 0.65f && dyUp >= thresholdPx * 0.65f) {
                                performLongHaptic(this)
                                if (currentConfig.edgeCornerAssistant) {
                                    triggerDefaultAssistant()
                                } else {
                                    triggerCircleToSearch()
                                }
                            }
                        }
                        BottomGestureIntent.HORIZONTAL_SWITCH -> {
                            val committed = (wasHorizontalArmed && dxAbs >= thresholdPx * 0.62f) ||
                                (abs(vx) >= fastSwitchVelocityPx && dxAbs >= thresholdPx * 0.45f)
                            if (committed && currentConfig.edgeQuickSwitch) {
                                val isLandscape = resources.configuration.orientation ==
                                    Configuration.ORIENTATION_LANDSCAPE
                                if (isLandscape && currentConfig.edgeLandscapeGuard) {
                                    val now = SystemClock.uptimeMillis()
                                    if (now - lastLandscapeBottomSwipeUptimeMs > 2000L) {
                                        lastLandscapeBottomSwipeUptimeMs = now
                                        performHaptic(this)
                                        visualOverlay?.pulseBottomAccent()
                                        return true
                                    }
                                }
                                val direction = if (dx > 0f) {
                                    RecentAppTracker.SwitchDirection.OLDER
                                } else {
                                    RecentAppTracker.SwitchDirection.NEWER
                                }
                                if (!wasHorizontalArmed) performHaptic(this)
                                val switched = onDirectionalAppSwitch(direction)
                                if (!switched && direction == RecentAppTracker.SwitchDirection.OLDER) {
                                    triggerQuickSwitchFallback()
                                }
                            }
                        }
                        BottomGestureIntent.VERTICAL_NAV -> {
                            // Pull-down cancel: releasing near the bottom edge cancels cleanly.
                            if (dyUp < thresholdPx * 0.48f && -vy < fastHomeVelocityPx * 0.85f) {
                                return true
                            }
                            val upwardGesture = (dyUp >= thresholdPx * 0.82f) ||
                                (-vy >= fastHomeVelocityPx && dyUp >= thresholdPx * 0.52f)
                            if (upwardGesture && dyUp > dxAbs * 0.7f) {
                                val isLandscape = resources.configuration.orientation ==
                                    Configuration.ORIENTATION_LANDSCAPE
                                if (isLandscape && currentConfig.edgeLandscapeGuard) {
                                    val now = SystemClock.uptimeMillis()
                                    if (now - lastLandscapeBottomSwipeUptimeMs > 2000L) {
                                        lastLandscapeBottomSwipeUptimeMs = now
                                        performHaptic(this)
                                        visualOverlay?.pulseBottomAccent()
                                        return true
                                    }
                                }

                                if (dyUp >= thresholdPx * 1.95f && abs(vy) < fastHomeVelocityPx * 0.45f) {
                                    performLongHaptic(this)
                                    onRecentsGesture()
                                } else {
                                    performHaptic(this)
                                    val handled = onHomeGesture(event.rawX, event.rawY)
                                    if (!handled) {
                                        service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
                                    }
                                }
                            }
                        }
                        BottomGestureIntent.PENDING -> {
                            // Unused short tap on the bottom strip -> replay transparently to underlying app.
                            val totalMove = max(abs(dx), abs(dyUp))
                            if (totalMove < touchSlopPx * 1.3f && (event.eventTime - event.downTime) < 280L) {
                                replayUnusedTap(startX, startY)
                            }
                        }
                        else -> Unit
                    }
                    return true
                }
                MotionEvent.ACTION_CANCEL -> {
                    mainHandler.removeCallbacks(ctsHoldRunnable)
                    mainHandler.removeCallbacks(recentsHoldRunnable)
                    recentsHoldScheduled = false
                    horizontalArmed = false
                    intent = BottomGestureIntent.PENDING
                    recycleTracker()
                    visualOverlay?.endBottomDrag()
                    return true
                }
            }
            return super.onTouchEvent(event)
        }
    }

    private enum class SideHoldAction {
        NONE,
        RECENTS,
        CIRCLE_TO_SEARCH
    }

    /**
     * Full-screen non-touchable visual layer styled after HyperOS 3.0 system navigation gestures:
     * 1. Sleek organic side edge wave with smooth spring-interpolated chevron and redesigned
     *    hold-morph into a rounded square (Recents) or circle (Circle to Search).
     * 2. Native-proportioned HyperOS bottom pill (146dp x 3.7dp, 6dp bottom margin) with
     *    restrained rubber-band lift (max 13.5dp), smooth horizontal app-switch slide, and
     *    minimalist hardware-accelerated optical bloom only while actively armed.
     */
    private class GestureVisualOverlayView(
        context: Context,
        private val showRestingPill: Boolean,
        private val showBottomDragFeedback: Boolean
    ) : View(context) {

        private val hyperOsDecel = PathInterpolator(0.20f, 0.96f, 0.28f, 1f)
        private val smoothSpring = OvershootInterpolator(1.35f)

        private var sideActive = false
        private var sideIsLeft = true
        private var sideCenterY = 0f
        private var sideProgress = 0f
        private var sideArmed = false
        private var armedPulse = 1f
        private var currentHoldAction: SideHoldAction = SideHoldAction.NONE
        private var previousHoldAction: SideHoldAction = SideHoldAction.NONE
        private var iconMorphProgress = 1f
        private var holdExpandProgress = 0f

        private var sideRetractAnimator: ValueAnimator? = null
        private var iconMorphAnimator: ValueAnimator? = null
        private var armedPulseAnimator: ValueAnimator? = null
        private var holdExpandAnimator: ValueAnimator? = null

        private var appearProgress = if (showRestingPill) 0f else 1f
        private var bottomDragging = false
        private var bottomLiftPx = 0f
        private var bottomShiftX = 0f
        private var bottomUpProgress = 0f
        private var bottomHorizProgress = 0f
        private var bottomRecentsZone = false
        private var bottomSwitchArmed = false
        private var bottomGlowStrength = 0f

        private var appearAnimator: ValueAnimator? = null
        private var bottomSettleAnimator: ValueAnimator? = null
        private var bottomGlowAnimator: ValueAnimator? = null

        private val sideBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }
        private val sideRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
        }
        private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }
        private val pillStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
        }

        private val bgPath = Path()
        private val arrowPath = Path()
        private val recentsRect = RectF()
        private val pillRect = RectF()

        private fun isNightMode(): Boolean {
            return (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
        }

        fun playAppearAnimation() {
            appearAnimator?.cancel()
            appearProgress = 0f
            invalidate()
            appearAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
                startDelay = 50L
                duration = 320L
                interpolator = hyperOsDecel
                addUpdateListener { anim ->
                    appearProgress = anim.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }

        fun updateSideGesture(
            left: Boolean,
            rawY: Float,
            gestureProgress: Float,
            isArmed: Boolean,
            holdAction: SideHoldAction
        ) {
            sideRetractAnimator?.cancel()
            val wasArmed = sideArmed
            val oldAction = currentHoldAction

            sideActive = true
            sideIsLeft = left
            sideCenterY = if (sideProgress <= 0.04f) rawY else sideCenterY + (rawY - sideCenterY) * 0.34f
            val targetProgress = gestureProgress.coerceIn(0f, 1.24f)
            sideProgress = if (sideProgress <= 0.02f) {
                targetProgress
            } else {
                sideProgress + (targetProgress - sideProgress) * 0.52f
            }
            sideArmed = isArmed

            if (isArmed && !wasArmed) {
                triggerArmedPulse()
            }

            if (holdAction != oldAction) {
                previousHoldAction = oldAction
                currentHoldAction = holdAction
                animateIconMorph()
                animateHoldExpand(holdAction != SideHoldAction.NONE)
            }
            invalidate()
        }

        private fun triggerArmedPulse() {
            armedPulseAnimator?.cancel()
            armedPulseAnimator = ValueAnimator.ofFloat(0.95f, 1.09f, 1f).apply {
                duration = 210L
                interpolator = hyperOsDecel
                addUpdateListener { anim ->
                    armedPulse = anim.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }

        private fun animateIconMorph() {
            iconMorphAnimator?.cancel()
            iconMorphProgress = 0f
            iconMorphAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 260L
                interpolator = smoothSpring
                addUpdateListener { anim ->
                    iconMorphProgress = anim.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }

        private fun animateHoldExpand(expanded: Boolean) {
            holdExpandAnimator?.cancel()
            val target = if (expanded) 1f else 0f
            holdExpandAnimator = ValueAnimator.ofFloat(holdExpandProgress, target).apply {
                duration = 240L
                interpolator = hyperOsDecel
                addUpdateListener { anim ->
                    holdExpandProgress = anim.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }

        fun animateSideOut() {
            if (!sideActive) return
            sideRetractAnimator?.cancel()
            val startProgress = sideProgress
            if (startProgress <= 0.03f) {
                resetSideState()
                invalidate()
                return
            }
            sideRetractAnimator = ValueAnimator.ofFloat(startProgress, 0f).apply {
                duration = 210L
                interpolator = hyperOsDecel
                addUpdateListener { anim ->
                    sideProgress = anim.animatedValue as Float
                    if (sideProgress <= 0.015f) {
                        resetSideState()
                    }
                    invalidate()
                }
                start()
            }
        }

        private fun resetSideState() {
            sideActive = false
            sideProgress = 0f
            sideArmed = false
            armedPulse = 1f
            currentHoldAction = SideHoldAction.NONE
            previousHoldAction = SideHoldAction.NONE
            iconMorphProgress = 1f
            holdExpandProgress = 0f
        }

        fun beginBottomDrag() {
            if (!showBottomDragFeedback) return
            bottomSettleAnimator?.cancel()
            bottomDragging = true
            bottomRecentsZone = false
            bottomSwitchArmed = false
            invalidate()
        }

        fun updateBottomDrag(
            liftPx: Float,
            shiftX: Float,
            upwardProgress: Float,
            horizontalProgress: Float,
            recentsZone: Boolean,
            switchArmed: Boolean
        ) {
            if (!showBottomDragFeedback) return
            bottomLiftPx = liftPx
            bottomShiftX = shiftX
            bottomUpProgress = upwardProgress
            bottomHorizProgress = horizontalProgress
            if (recentsZone && !bottomRecentsZone) {
                pulseBottomAccent()
            }
            bottomRecentsZone = recentsZone
            bottomSwitchArmed = switchArmed
            invalidate()
        }

        fun setBottomRecentsArmed(armed: Boolean) {
            if (!showBottomDragFeedback) return
            bottomRecentsZone = armed
            if (armed) pulseBottomAccent()
            invalidate()
        }

        fun pulseBottomAccent() {
            if (!showBottomDragFeedback) return
            bottomGlowAnimator?.cancel()
            bottomGlowAnimator = ValueAnimator.ofFloat(bottomGlowStrength, 1f, 0.45f).apply {
                duration = 280L
                interpolator = hyperOsDecel
                addUpdateListener { anim ->
                    bottomGlowStrength = anim.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }

        fun endBottomDrag() {
            if (!showBottomDragFeedback) return
            bottomDragging = false
            bottomRecentsZone = false
            bottomSwitchArmed = false
            if (bottomLiftPx == 0f &&
                bottomShiftX == 0f &&
                bottomUpProgress == 0f &&
                bottomHorizProgress == 0f &&
                bottomGlowStrength == 0f
            ) {
                invalidate()
                return
            }
            bottomSettleAnimator?.cancel()
            val startLift = bottomLiftPx
            val startShift = bottomShiftX
            val startUp = bottomUpProgress
            val startHoriz = bottomHorizProgress
            val startGlow = bottomGlowStrength
            bottomSettleAnimator = ValueAnimator.ofFloat(1f, 0f).apply {
                duration = 250L
                interpolator = hyperOsDecel
                addUpdateListener { anim ->
                    val f = anim.animatedValue as Float
                    bottomLiftPx = startLift * f
                    bottomShiftX = startShift * f
                    bottomUpProgress = startUp * f
                    bottomHorizProgress = startHoriz * f
                    bottomGlowStrength = startGlow * f
                    invalidate()
                }
                start()
            }
        }

        fun cancelAllAnimations() {
            sideRetractAnimator?.cancel()
            sideRetractAnimator = null
            iconMorphAnimator?.cancel()
            iconMorphAnimator = null
            armedPulseAnimator?.cancel()
            armedPulseAnimator = null
            holdExpandAnimator?.cancel()
            holdExpandAnimator = null
            appearAnimator?.cancel()
            appearAnimator = null
            bottomSettleAnimator?.cancel()
            bottomSettleAnimator = null
            bottomGlowAnimator?.cancel()
            bottomGlowAnimator = null
            resetSideState()
            bottomDragging = false
            bottomLiftPx = 0f
            bottomShiftX = 0f
            bottomUpProgress = 0f
            bottomHorizProgress = 0f
            bottomRecentsZone = false
            bottomSwitchArmed = false
            bottomGlowStrength = 0f
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            drawSideIndicator(canvas)
            drawBottomPill(canvas)
        }

        private fun drawSideIndicator(canvas: Canvas) {
            if (!sideActive || sideProgress <= 0.025f) return
            val d = resources.displayMetrics.density
            val night = isNightMode()
            val clamped = min(sideProgress, 1.18f)
            val norm = min(clamped, 1f)
            // Cubic ease-out curve matching HyperOS GestureBackArrowView feel.
            val inv = 1f - norm
            val eased = 1f - inv * inv * inv

            val extraWidth = holdExpandProgress * (6.0f * d)
            val bulgeWidth = (25.5f * d) * eased + (clamped - 1f).coerceAtLeast(0f) * (8.5f * d) + extraWidth
            val halfHeight = (76f * d) * (0.86f + 0.14f * eased) + holdExpandProgress * (5f * d)
            val edgeX = if (sideIsLeft) 0f else width.toFloat()
            val dir = if (sideIsLeft) 1f else -1f

            sideBgPaint.color = if (night) Color.rgb(20, 22, 27) else Color.rgb(28, 31, 38)
            sideBgPaint.alpha = (222 * eased).toInt().coerceIn(0, 226)
            sideRimPaint.color = Color.WHITE
            sideRimPaint.strokeWidth = 0.75f * d
            sideRimPaint.alpha = (54 * eased).toInt().coerceIn(0, 58)

            bgPath.reset()
            bgPath.moveTo(edgeX, sideCenterY - halfHeight)
            bgPath.cubicTo(
                edgeX, sideCenterY - halfHeight * 0.50f,
                edgeX + dir * bulgeWidth, sideCenterY - halfHeight * 0.27f,
                edgeX + dir * bulgeWidth, sideCenterY
            )
            bgPath.cubicTo(
                edgeX + dir * bulgeWidth, sideCenterY + halfHeight * 0.27f,
                edgeX, sideCenterY + halfHeight * 0.50f,
                edgeX, sideCenterY + halfHeight
            )
            bgPath.close()
            canvas.drawPath(bgPath, sideBgPaint)
            canvas.drawPath(bgPath, sideRimPaint)

            if (eased > 0.24f) {
                val baseAlpha = ((eased - 0.24f) / 0.76f).coerceIn(0f, 1f)
                val iconCenterX = edgeX + dir * (bulgeWidth * 0.46f)
                val morph = iconMorphProgress.coerceIn(0f, 1.25f)

                if (morph < 0.82f && previousHoldAction != currentHoldAction) {
                    val outFraction = (1f - morph / 0.82f).coerceIn(0f, 1f)
                    val outAlpha = (baseAlpha * outFraction * 220f).toInt().coerceIn(0, 255)
                    val outScale = 0.64f + 0.36f * outFraction
                    val outRot = (1f - outFraction) * (if (sideIsLeft) -16f else 16f)
                    drawSideActionIcon(
                        canvas = canvas,
                        action = previousHoldAction,
                        cx = iconCenterX,
                        cy = sideCenterY,
                        scale = outScale,
                        rotationDeg = outRot,
                        alpha = outAlpha,
                        density = d,
                        eased = eased
                    )
                }

                val inFraction = morph.coerceIn(0f, 1f)
                val inAlpha = (baseAlpha * inFraction * (if (sideArmed) 255f else 196f)).toInt().coerceIn(0, 255)
                val inScale = (0.68f + 0.32f * morph) * armedPulse
                val inRot = if (previousHoldAction != currentHoldAction) {
                    (1f - inFraction) * (if (sideIsLeft) 16f else -16f)
                } else {
                    0f
                }
                drawSideActionIcon(
                    canvas = canvas,
                    action = currentHoldAction,
                    cx = iconCenterX,
                    cy = sideCenterY,
                    scale = inScale,
                    rotationDeg = inRot,
                    alpha = inAlpha,
                    density = d,
                    eased = eased
                )
            }
        }

        private fun drawSideActionIcon(
            canvas: Canvas,
            action: SideHoldAction,
            cx: Float,
            cy: Float,
            scale: Float,
            rotationDeg: Float,
            alpha: Int,
            density: Float,
            eased: Float
        ) {
            if (alpha <= 2) return
            iconPaint.alpha = alpha
            iconPaint.strokeWidth = (if (sideArmed) 2.25f else 1.95f) * density

            canvas.save()
            canvas.scale(scale, scale, cx, cy)
            if (rotationDeg != 0f) {
                canvas.rotate(rotationDeg, cx, cy)
            }
            when (action) {
                SideHoldAction.CIRCLE_TO_SEARCH -> {
                    canvas.drawCircle(cx, cy, 5.7f * density, iconPaint)
                }
                SideHoldAction.RECENTS -> {
                    val halfBox = 5.5f * density
                    recentsRect.set(cx - halfBox, cy - halfBox, cx + halfBox, cy + halfBox)
                    canvas.drawRoundRect(recentsRect, 2.7f * density, 2.7f * density, iconPaint)
                }
                SideHoldAction.NONE -> {
                    val arrowSize = (if (sideArmed) 6.2f else 5.4f) * density
                    val openFactor = 0.40f + 0.10f * eased
                    arrowPath.reset()
                    if (sideIsLeft) {
                        arrowPath.moveTo(cx + arrowSize * openFactor, cy - arrowSize)
                        arrowPath.lineTo(cx - arrowSize * openFactor, cy)
                        arrowPath.lineTo(cx + arrowSize * openFactor, cy + arrowSize)
                    } else {
                        arrowPath.moveTo(cx - arrowSize * openFactor, cy - arrowSize)
                        arrowPath.lineTo(cx + arrowSize * openFactor, cy)
                        arrowPath.lineTo(cx - arrowSize * openFactor, cy + arrowSize)
                    }
                    canvas.drawPath(arrowPath, iconPaint)
                }
            }
            canvas.restore()
        }

        private fun drawBottomPill(canvas: Canvas) {
            if (!showRestingPill && !showBottomDragFeedback) return
            val isInteracting = bottomDragging ||
                bottomLiftPx > 0.4f ||
                abs(bottomShiftX) > 0.4f ||
                bottomGlowStrength > 0.02f
            if (!showRestingPill && !isInteracting) return

            val d = resources.displayMetrics.density
            val night = isNightMode()
            val isLandscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
            val appear = if (showRestingPill) appearProgress.coerceIn(0f, 1f) else 1f

            // Matches HyperOS 3.0 NavigationHandle dimensions (146dp portrait / 220dp landscape, 3.7dp height).
            val targetBaseWidth = if (isLandscape) 220f * d else 146f * d
            val baseWidth = targetBaseWidth.coerceIn(width * 0.30f, width * 0.42f)

            val upStretch = min(bottomUpProgress, 1.2f) * (9f * d)
            val horizStretch = min(bottomHorizProgress, 1.2f) * (10f * d)
            val widthScale = 0.84f + 0.16f * appear
            val pillWidth = (baseWidth + upStretch + horizStretch) * widthScale
            val pillHeight = (3.7f + bottomGlowStrength * 0.55f) * d

            val appearOffsetY = (1f - appear) * (8f * d)
            val baseBottomMargin = 6f * d
            val left = (width - pillWidth) * 0.5f + bottomShiftX
            val top = height - baseBottomMargin - pillHeight - bottomLiftPx + appearOffsetY

            val visibility = if (showRestingPill) {
                appear
            } else {
                min(1f, (bottomLiftPx / (5f * d)).coerceAtLeast(abs(bottomShiftX) / (10f * d)))
            }

            // Minimalist optical bloom using GPU-accelerated Gaussian shadowLayer only when actively armed.
            val activeGlow = max(
                bottomGlowStrength,
                if (bottomRecentsZone || bottomSwitchArmed) 0.55f else 0f
            ).coerceIn(0f, 1f) * visibility

            if (activeGlow > 0.02f) {
                val glowRadius = (5.5f * d) * activeGlow
                val glowAlpha = ((if (night) 78f else 64f) * activeGlow).toInt().coerceIn(0, 82)
                val glowColor = if (night) {
                    Color.argb(glowAlpha, 255, 255, 255)
                } else {
                    Color.argb(glowAlpha, 230, 238, 255)
                }
                pillPaint.setShadowLayer(glowRadius, 0f, 0f, glowColor)
            } else {
                pillPaint.clearShadowLayer()
            }

            val baseAlpha = if (isInteracting) {
                if (night) 232 else 214
            } else {
                if (night) 182 else 174
            }
            pillPaint.color = if (night) Color.WHITE else Color.rgb(25, 25, 25)
            pillPaint.alpha = (baseAlpha * visibility).toInt().coerceIn(0, 238)

            pillRect.set(left, top, left + pillWidth, top + pillHeight)
            val cornerRadius = pillHeight * 0.5f
            canvas.drawRoundRect(pillRect, cornerRadius, cornerRadius, pillPaint)

            // Hairline contrast rim keeps the translucent HyperOS pill legible on both light and dark apps.
            pillStrokePaint.strokeWidth = 0.5f * d
            pillStrokePaint.color = if (night) Color.BLACK else Color.WHITE
            pillStrokePaint.alpha = ((if (night) 38f else 52f) * visibility).toInt().coerceIn(0, 60)
            canvas.drawRoundRect(pillRect, cornerRadius, cornerRadius, pillStrokePaint)
        }
    }
}
