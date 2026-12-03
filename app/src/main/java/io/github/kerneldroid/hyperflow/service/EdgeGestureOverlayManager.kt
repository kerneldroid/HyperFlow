package io.github.kerneldroid.hyperflow.service

import android.accessibilityservice.AccessibilityService
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.WindowManager
import android.view.animation.OvershootInterpolator
import android.view.animation.PathInterpolator
import android.widget.Toast
import io.github.kerneldroid.hyperflow.R
import io.github.kerneldroid.hyperflow.data.CircleToSearchBinding
import io.github.kerneldroid.hyperflow.data.HyperFlowConfig
import io.github.kerneldroid.hyperflow.data.NavHideStrategy
import io.github.kerneldroid.hyperflow.system.CircleToSearchLauncher
import kotlinx.coroutines.CoroutineScope
import kotlin.math.abs
import kotlin.math.min

class EdgeGestureOverlayManager(
    private val service: AccessibilityService,
    private val serviceScope: CoroutineScope
) {
    private val windowManager = service.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private var leftView: EdgeSwipeView? = null
    private var rightView: EdgeSwipeView? = null
    private var bottomView: BottomSwipeView? = null
    private var visualOverlay: GestureVisualOverlayView? = null

    private var currentConfig: HyperFlowConfig = HyperFlowConfig()
    private var lastLandscapeBottomSwipeMs = 0L

    fun updateRuntimeConfig(config: HyperFlowConfig) {
        currentConfig = config
    }

    fun hasAttachedOverlays(): Boolean {
        val views = listOfNotNull(leftView, rightView, bottomView, visualOverlay)
        return views.isNotEmpty() && views.all { it.isAttachedToWindow }
    }

    fun update(config: HyperFlowConfig, active: Boolean) {
        currentConfig = config
        detachAll()
        if (!active) return

        val density = service.resources.displayMetrics.density
        val edgeWidthPx = (config.edgeWidthDp * density).toInt().coerceAtLeast(24)
        val bottomHeightPx = (config.bottomHeightDp * density).toInt().coerceAtLeast(24)
        val screenHeight = getWindowBoundsHeight()

        val systemBarHidden = config.navHideStrategy == NavHideStrategy.HYPEROS_FSG_ZERO_INSET
        // Only draw HyperFlow's custom bottom pill when the system navigation bar is hidden
        // so AOSP Gestural Inset (24dp) mode never displays two stacked bottom handles.
        val drawBottomPill = config.edgeBottomNav && config.showBottomPill && systemBarHidden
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

        val sideBottomOffsetPx = (config.sideBottomOffsetDp * density).toInt()
        val topClearancePx = (36 * density).toInt()
        val sideStripHeight = ((screenHeight * 0.74f).toInt()).coerceAtMost(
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
            }
        }

        if (config.edgeBottomNav) {
            val view = BottomSwipeView(
                context = service,
                debugHighlight = config.showTouchZonesDebug
            )
            val lp = createTouchStripParams(
                width = WindowManager.LayoutParams.MATCH_PARENT,
                height = bottomHeightPx,
                gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL,
                yOffset = 0
            )
            runCatching {
                windowManager.addView(view, lp)
                bottomView = view
            }
        }
    }

    fun detachAll() {
        mainHandler.removeCallbacksAndMessages(null)
        leftView?.cancelPending()
        rightView?.cancelPending()
        visualOverlay?.cancelAllAnimations()
        bottomView?.cancelPending()
        listOf(leftView, rightView, bottomView, visualOverlay).forEach { view ->
            if (view != null) {
                runCatching { windowManager.removeViewImmediate(view) }
            }
        }
        leftView = null
        rightView = null
        bottomView = null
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

    private fun applyCutoutMode(lp: WindowManager.LayoutParams) {
        lp.layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        } else {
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

    private fun triggerQuickSwitch() {
        service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_RECENTS)
        mainHandler.postDelayed({
            service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_RECENTS)
        }, 165L)
    }

    private fun triggerCircleToSearch() {
        CircleToSearchLauncher.trigger(service, serviceScope)
    }

    @SuppressLint("ViewConstructor")
    private inner class EdgeSwipeView(
        context: Context,
        private val isLeft: Boolean,
        debugHighlight: Boolean
    ) : View(context) {
        private var startX = 0f
        private var startY = 0f
        private var lastRawY = 0f
        private var lastProgress = 0f
        private var armed = false
        private var sideHoldAction: SideHoldAction = SideHoldAction.NONE
        private var velocityTracker: VelocityTracker? = null

        private val sideHoldRunnable = Runnable {
            if (!armed || sideHoldAction != SideHoldAction.NONE) return@Runnable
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
                    gestureProgress = lastProgress.coerceAtLeast(1.08f),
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

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            val density = resources.displayMetrics.density
            val thresholdPx = currentConfig.swipeThresholdDp * density
            val flickVelocityPx = 620f * density

            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    mainHandler.removeCallbacks(sideHoldRunnable)
                    startX = event.rawX
                    startY = event.rawY
                    lastRawY = startY
                    lastProgress = 0f
                    armed = false
                    sideHoldAction = SideHoldAction.NONE
                    recycleTracker()
                    velocityTracker = VelocityTracker.obtain().apply { addMovement(event) }
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    velocityTracker?.addMovement(event)
                    lastRawY = event.rawY
                    val dx = if (isLeft) event.rawX - startX else startX - event.rawX
                    val dy = abs(event.rawY - startY)

                    if (dx > 5f * density && dx > dy * 0.55f) {
                        val rawProgress = (dx / thresholdPx).coerceIn(0f, 1.6f)
                        val easedProgress = if (rawProgress <= 1f) {
                            rawProgress
                        } else {
                            1f + (rawProgress - 1f) * 0.35f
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
                                mainHandler.postDelayed(sideHoldRunnable, 240L)
                            }
                        } else if (armed && dx < thresholdPx * 0.62f) {
                            armed = false
                            sideHoldAction = SideHoldAction.NONE
                            mainHandler.removeCallbacks(sideHoldRunnable)
                        }
                    } else {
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
                    visualOverlay?.animateSideOut()

                    when (sideHoldAction) {
                        SideHoldAction.CIRCLE_TO_SEARCH -> triggerCircleToSearch()
                        SideHoldAction.RECENTS -> service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_RECENTS)
                        SideHoldAction.NONE -> {
                            val angleValid = dx > dy * 0.55f
                            val distanceTriggered = armed && dx >= thresholdPx * 0.72f
                            val flickTriggered = inwardVelocity >= flickVelocityPx && dx >= thresholdPx * 0.52f

                            if (angleValid && (distanceTriggered || flickTriggered)) {
                                if (!armed) performHaptic(this)
                                service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
                            }
                        }
                    }
                    armed = false
                    sideHoldAction = SideHoldAction.NONE
                    return true
                }
                MotionEvent.ACTION_CANCEL -> {
                    mainHandler.removeCallbacks(sideHoldRunnable)
                    recycleTracker()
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
        private var startX = 0f
        private var startY = 0f
        private var holdAnchorX = 0f
        private var holdAnchorY = 0f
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
            if (!recentsTriggered &&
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
            if (!ctsTriggered && !recentsTriggered) {
                recentsTriggered = true
                visualOverlay?.setBottomRecentsArmed(true)
                performLongHaptic(this)
                service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_RECENTS)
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

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            val density = resources.displayMetrics.density
            val thresholdPx = currentConfig.swipeThresholdDp * density
            val highPullRecentsPx = thresholdPx * 1.95f
            val holdJitterTolerancePx = 14f * density
            val fastHomeVelocityPx = 780f * density
            val fastSwitchVelocityPx = 620f * density
            val screenWidth = getWindowBoundsWidth()

            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    mainHandler.removeCallbacks(ctsHoldRunnable)
                    mainHandler.removeCallbacks(recentsHoldRunnable)
                    startX = event.rawX
                    startY = event.rawY
                    holdAnchorX = startX
                    holdAnchorY = startY
                    recentsHoldScheduled = false
                    recentsTriggered = false
                    ctsTriggered = false
                    recycleTracker()
                    velocityTracker = VelocityTracker.obtain().apply { addMovement(event) }

                    visualOverlay?.beginBottomDrag()

                    val inCenterBand = startX in (screenWidth * 0.22f)..(screenWidth * 0.78f)
                    if (inCenterBand &&
                        currentConfig.circleToSearchEnabled &&
                        currentConfig.circleToSearchBinding == CircleToSearchBinding.BOTTOM_HOLD
                    ) {
                        mainHandler.postDelayed(ctsHoldRunnable, 400L)
                    }
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    velocityTracker?.addMovement(event)
                    val dyUp = startY - event.rawY
                    val dx = event.rawX - startX
                    val dxAbs = abs(dx)

                    // Rubber-band lift up to ~30dp rendered on the full-screen overlay without clipping.
                    val normUp = (dyUp / (thresholdPx * 2.2f)).coerceIn(0f, 1.5f)
                    val rubberUp = if (normUp <= 1f) {
                        normUp
                    } else {
                        1f + (normUp - 1f) * 0.35f
                    }
                    val liftPx = rubberUp * 26f * density
                    val shiftPx = (dx * 0.16f).coerceIn(-26f * density, 26f * density)
                    val inRecentsZone = dyUp >= thresholdPx && dyUp > dxAbs * 0.6f
                    visualOverlay?.updateBottomDrag(
                        liftPx = liftPx,
                        shiftX = shiftPx,
                        upwardProgress = (dyUp / thresholdPx).coerceIn(0f, 1.4f),
                        recentsZone = inRecentsZone || recentsTriggered
                    )

                    if (dyUp > 10f * density || dxAbs > 12f * density) {
                        mainHandler.removeCallbacks(ctsHoldRunnable)
                    }

                    // Schedule Recents immediately on entering the zone; reschedule only on large finger motion.
                    if (inRecentsZone && !recentsTriggered && !ctsTriggered) {
                        val movedFromAnchor = abs(event.rawX - holdAnchorX) + abs(event.rawY - holdAnchorY)
                        if (!recentsHoldScheduled) {
                            holdAnchorX = event.rawX
                            holdAnchorY = event.rawY
                            recentsHoldScheduled = true
                            val holdMs = if (dyUp >= highPullRecentsPx) 75L else 125L
                            mainHandler.postDelayed(recentsHoldRunnable, holdMs)
                        } else if (movedFromAnchor > holdJitterTolerancePx) {
                            holdAnchorX = event.rawX
                            holdAnchorY = event.rawY
                            mainHandler.removeCallbacks(recentsHoldRunnable)
                            val holdMs = if (dyUp >= highPullRecentsPx) 75L else 125L
                            mainHandler.postDelayed(recentsHoldRunnable, holdMs)
                        }
                    } else if (dyUp < thresholdPx * 0.65f && recentsHoldScheduled) {
                        mainHandler.removeCallbacks(recentsHoldRunnable)
                        recentsHoldScheduled = false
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

                    if (recentsTriggered || ctsTriggered) return true

                    val dyUp = startY - event.rawY
                    val dx = event.rawX - startX
                    val dxAbs = abs(dx)

                    // Bottom corner diagonal swipe for Circle to Search.
                    if (currentConfig.circleToSearchEnabled &&
                        currentConfig.circleToSearchBinding == CircleToSearchBinding.CORNER_SWIPE
                    ) {
                        val fromLeftCorner = startX <= screenWidth * 0.18f && dx > thresholdPx * 0.65f
                        val fromRightCorner = startX >= screenWidth * 0.82f && -dx > thresholdPx * 0.65f
                        if ((fromLeftCorner || fromRightCorner) && dyUp >= thresholdPx * 0.65f) {
                            performLongHaptic(this)
                            triggerCircleToSearch()
                            return true
                        }
                    }

                    // Bottom horizontal app switch.
                    val horizontalGesture = currentConfig.edgeQuickSwitch &&
                        dyUp < thresholdPx * 0.75f &&
                        (dxAbs >= thresholdPx * 0.8f || (abs(vx) >= fastSwitchVelocityPx && dxAbs >= thresholdPx * 0.45f))
                    if (horizontalGesture) {
                        performHaptic(this)
                        triggerQuickSwitch()
                        return true
                    }

                    // Bottom swipe up for Home, or deliberate slow high pull for Recents.
                    val upwardGesture = (dyUp >= thresholdPx * 0.82f) ||
                        (-vy >= fastHomeVelocityPx && dyUp >= thresholdPx * 0.52f)
                    if (upwardGesture && dyUp > dxAbs * 0.6f) {
                        val isLandscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
                        if (isLandscape && currentConfig.edgeLandscapeGuard) {
                            val now = System.currentTimeMillis()
                            if (now - lastLandscapeBottomSwipeMs > 2000L) {
                                lastLandscapeBottomSwipeMs = now
                                performHaptic(this)
                                Toast.makeText(
                                    context,
                                    R.string.landscape_swipe_again_hint,
                                    Toast.LENGTH_SHORT
                                ).show()
                                return true
                            }
                        }

                        if (dyUp >= thresholdPx * 1.65f && -vy < fastHomeVelocityPx * 0.85f) {
                            performLongHaptic(this)
                            service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_RECENTS)
                        } else {
                            performHaptic(this)
                            service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
                        }
                    }
                    return true
                }
                MotionEvent.ACTION_CANCEL -> {
                    mainHandler.removeCallbacks(ctsHoldRunnable)
                    mainHandler.removeCallbacks(recentsHoldRunnable)
                    recentsHoldScheduled = false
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
     * Full-screen non-touchable visual layer rendering:
     * 1. Side edge indicator with subtle rim, armed spring pulse, and animated icon morphing.
     * 2. Smoothly appearing bottom pill and unclipped rubber-band lift feedback (when system bar is hidden).
     */
    private class GestureVisualOverlayView(
        context: Context,
        private val showRestingPill: Boolean,
        private val showBottomDragFeedback: Boolean
    ) : View(context) {

        private val hyperOsDecel = PathInterpolator(0.22f, 1f, 0.36f, 1f)
        private val springOvershoot = OvershootInterpolator(1.65f)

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
        private var bottomRecentsZone = false
        private var bottomAccentPulse = 0f

        private var appearAnimator: ValueAnimator? = null
        private var bottomSettleAnimator: ValueAnimator? = null
        private var bottomPulseAnimator: ValueAnimator? = null

        private val sideBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(200, 22, 23, 28)
            style = Paint.Style.FILL
        }
        private val sideRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(46, 255, 255, 255)
            style = Paint.Style.STROKE
        }
        private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(165, 228, 232, 240)
            style = Paint.Style.FILL
        }
        private val pillGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(0, 255, 255, 255)
            style = Paint.Style.FILL
        }

        private val bgPath = Path()
        private val arrowPath = Path()
        private val recentsRect = RectF()
        private val pillRect = RectF()

        fun playAppearAnimation() {
            appearAnimator?.cancel()
            appearProgress = 0f
            invalidate()
            appearAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
                startDelay = 60L
                duration = 340L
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
            sideCenterY = if (sideProgress <= 0.05f) rawY else sideCenterY + (rawY - sideCenterY) * 0.42f
            sideProgress = gestureProgress.coerceIn(0f, 1.3f)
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
            armedPulseAnimator = ValueAnimator.ofFloat(0.92f, 1.16f, 1f).apply {
                duration = 200L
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
                duration = 240L
                interpolator = springOvershoot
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
                duration = 220L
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
            if (startProgress <= 0.04f) {
                resetSideState()
                invalidate()
                return
            }
            sideRetractAnimator = ValueAnimator.ofFloat(startProgress, 0f).apply {
                duration = 190L
                interpolator = hyperOsDecel
                addUpdateListener { anim ->
                    sideProgress = anim.animatedValue as Float
                    if (sideProgress <= 0.02f) {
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
            invalidate()
        }

        fun updateBottomDrag(liftPx: Float, shiftX: Float, upwardProgress: Float, recentsZone: Boolean) {
            if (!showBottomDragFeedback) return
            bottomLiftPx = liftPx
            bottomShiftX = shiftX
            bottomUpProgress = upwardProgress
            if (recentsZone && !bottomRecentsZone) {
                pulseBottomAccent()
            }
            bottomRecentsZone = recentsZone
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
            bottomPulseAnimator?.cancel()
            bottomPulseAnimator = ValueAnimator.ofFloat(0f, 1f, 0.35f).apply {
                duration = 260L
                interpolator = hyperOsDecel
                addUpdateListener { anim ->
                    bottomAccentPulse = anim.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }

        fun endBottomDrag() {
            if (!showBottomDragFeedback) return
            bottomDragging = false
            bottomRecentsZone = false
            if (bottomLiftPx == 0f && bottomShiftX == 0f && bottomUpProgress == 0f && bottomAccentPulse == 0f) {
                invalidate()
                return
            }
            bottomSettleAnimator?.cancel()
            val startLift = bottomLiftPx
            val startShift = bottomShiftX
            val startUp = bottomUpProgress
            val startPulse = bottomAccentPulse
            bottomSettleAnimator = ValueAnimator.ofFloat(1f, 0f).apply {
                duration = 220L
                interpolator = hyperOsDecel
                addUpdateListener { anim ->
                    val f = anim.animatedValue as Float
                    bottomLiftPx = startLift * f
                    bottomShiftX = startShift * f
                    bottomUpProgress = startUp * f
                    bottomAccentPulse = startPulse * f
                    invalidate()
                }
                start()
            }
        }

        fun cancelAllAnimations() {
            sideRetractAnimator?.cancel()
            iconMorphAnimator?.cancel()
            armedPulseAnimator?.cancel()
            holdExpandAnimator?.cancel()
            appearAnimator?.cancel()
            bottomSettleAnimator?.cancel()
            bottomPulseAnimator?.cancel()
            resetSideState()
            bottomDragging = false
            bottomLiftPx = 0f
            bottomShiftX = 0f
            bottomUpProgress = 0f
            bottomAccentPulse = 0f
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            drawSideIndicator(canvas)
            drawBottomPill(canvas)
        }

        private fun drawSideIndicator(canvas: Canvas) {
            if (!sideActive || sideProgress <= 0.03f) return
            val d = resources.displayMetrics.density
            val clamped = min(sideProgress, 1.18f)
            val eased = 1f - (1f - min(clamped, 1f)) * (1f - min(clamped, 1f))
            val extraWidth = holdExpandProgress * (7f * d)
            val bulgeWidth = (27f * d) * eased + (clamped - 1f).coerceAtLeast(0f) * (10f * d) + extraWidth
            val halfHeight = (70f * d) * (0.84f + 0.16f * eased) + holdExpandProgress * (4f * d)
            val edgeX = if (sideIsLeft) 0f else width.toFloat()
            val dir = if (sideIsLeft) 1f else -1f

            sideBgPaint.alpha = (202 * eased).toInt().coerceIn(0, 210)
            sideRimPaint.strokeWidth = 1f * d
            sideRimPaint.alpha = (48 * eased).toInt().coerceIn(0, 56)

            bgPath.reset()
            bgPath.moveTo(edgeX, sideCenterY - halfHeight)
            bgPath.cubicTo(
                edgeX, sideCenterY - halfHeight * 0.48f,
                edgeX + dir * bulgeWidth, sideCenterY - halfHeight * 0.28f,
                edgeX + dir * bulgeWidth, sideCenterY
            )
            bgPath.cubicTo(
                edgeX + dir * bulgeWidth, sideCenterY + halfHeight * 0.28f,
                edgeX, sideCenterY + halfHeight * 0.48f,
                edgeX, sideCenterY + halfHeight
            )
            bgPath.close()
            canvas.drawPath(bgPath, sideBgPaint)
            canvas.drawPath(bgPath, sideRimPaint)

            if (eased > 0.28f) {
                val baseAlpha = ((eased - 0.28f) / 0.72f).coerceIn(0f, 1f)
                val iconCenterX = edgeX + dir * (bulgeWidth * 0.48f)
                val morph = iconMorphProgress.coerceIn(0f, 1.25f)

                if (morph < 0.85f && previousHoldAction != currentHoldAction) {
                    val outFraction = (1f - morph / 0.85f).coerceIn(0f, 1f)
                    val outAlpha = (baseAlpha * outFraction * 220f).toInt().coerceIn(0, 255)
                    val outScale = 0.62f + 0.38f * outFraction
                    drawSideActionIcon(
                        canvas = canvas,
                        action = previousHoldAction,
                        cx = iconCenterX,
                        cy = sideCenterY,
                        scale = outScale,
                        alpha = outAlpha,
                        density = d,
                        eased = eased
                    )
                }

                val inFraction = morph.coerceIn(0f, 1f)
                val inAlpha = (baseAlpha * inFraction * (if (sideArmed) 255f else 190f)).toInt().coerceIn(0, 255)
                val inScale = (0.65f + 0.35f * morph) * armedPulse
                drawSideActionIcon(
                    canvas = canvas,
                    action = currentHoldAction,
                    cx = iconCenterX,
                    cy = sideCenterY,
                    scale = inScale,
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
            alpha: Int,
            density: Float,
            eased: Float
        ) {
            if (alpha <= 2) return
            iconPaint.alpha = alpha
            iconPaint.strokeWidth = (if (sideArmed) 2.45f else 2.05f) * density

            canvas.save()
            canvas.scale(scale, scale, cx, cy)
            when (action) {
                SideHoldAction.CIRCLE_TO_SEARCH -> {
                    canvas.drawCircle(cx, cy, 6.0f * density, iconPaint)
                }
                SideHoldAction.RECENTS -> {
                    val halfBox = 5.8f * density
                    recentsRect.set(cx - halfBox, cy - halfBox, cx + halfBox, cy + halfBox)
                    canvas.drawRoundRect(recentsRect, 2.5f * density, 2.5f * density, iconPaint)
                }
                SideHoldAction.NONE -> {
                    val arrowSize = (if (sideArmed) 6.6f else 5.6f) * density
                    val openFactor = 0.38f + 0.12f * eased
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
            val isInteracting = bottomDragging || bottomLiftPx > 0.5f || abs(bottomShiftX) > 0.5f || bottomAccentPulse > 0.02f
            if (!showRestingPill && !isInteracting) return

            val d = resources.displayMetrics.density
            val appear = if (showRestingPill) appearProgress.coerceIn(0f, 1f) else 1f
            val baseWidth = (width * 0.34f).coerceIn(96f * d, 152f * d)

            val dragExpand = 1f + min(bottomUpProgress, 1.2f) * 0.14f + bottomAccentPulse * 0.12f
            val widthFactor = (0.78f + 0.22f * appear) * dragExpand
            val pillWidth = baseWidth * widthFactor
            val pillHeight = (4.2f + bottomAccentPulse * 1.4f) * d

            val appearOffsetY = (1f - appear) * (10f * d)
            val baseBottomMargin = 6f * d
            val left = (width - pillWidth) * 0.5f + bottomShiftX
            val top = height - baseBottomMargin - pillHeight - bottomLiftPx + appearOffsetY

            val interactionVisibility = if (showRestingPill) {
                appear
            } else {
                min(1f, (bottomLiftPx / (6f * d)).coerceAtLeast(abs(bottomShiftX) / (10f * d)))
            }

            if (bottomAccentPulse > 0.02f || bottomRecentsZone) {
                val glowStrength = (if (bottomRecentsZone) 0.55f else 0f).coerceAtLeast(bottomAccentPulse)
                pillGlowPaint.alpha = (glowStrength * 72f * interactionVisibility).toInt().coerceIn(0, 90)
                val pad = 3.5f * d
                pillRect.set(left - pad, top - pad, left + pillWidth + pad, top + pillHeight + pad)
                canvas.drawRoundRect(pillRect, (pillHeight + pad * 2f) * 0.5f, (pillHeight + pad * 2f) * 0.5f, pillGlowPaint)
            }

            val baseAlpha = if (isInteracting) 225 else 155
            pillPaint.alpha = (baseAlpha * interactionVisibility).toInt().coerceIn(0, 240)
            pillRect.set(left, top, left + pillWidth, top + pillHeight)
            canvas.drawRoundRect(pillRect, pillHeight * 0.5f, pillHeight * 0.5f, pillPaint)
        }
    }
}
