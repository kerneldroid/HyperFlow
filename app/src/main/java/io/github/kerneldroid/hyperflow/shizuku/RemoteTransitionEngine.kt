package io.github.kerneldroid.hyperflow.shizuku

import android.annotation.SuppressLint
import android.app.ActivityOptions
import android.content.Intent
import android.graphics.Rect
import android.os.Binder
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Parcel
import android.os.Parcelable
import android.os.Process
import android.os.SystemClock
import android.util.Log
import android.view.Choreographer
import android.view.SurfaceControl
import java.lang.reflect.Method
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Hardware-accelerated WM Shell RemoteTransition engine running inside the Shizuku UID 2000
 * UserService process.
 *
 * Uses strict Task-only leash filtering and setRelativeLayer() so Wallpaper and HyperOS Recents
 * blur layers are never disturbed, and drives decoupled X/Y/Scale critically-damped spring curves
 * with exact SurfaceFlinger crop- and scale-compensated transforms.
 */
@SuppressLint("NewApi", "BlockedPrivateApi", "PrivateApi", "SoonBlockedPrivateApi", "DiscouragedPrivateApi")
internal object RemoteTransitionEngine {
    private const val TAG = "RemoteTransitionEngine"
    private const val DESCRIPTOR_I_REMOTE_TRANSITION = "android.window.IRemoteTransition"

    // TransitionInfo.Change modes (AOSP WindowManager.TRANSIT_*)
    private const val TRANSIT_OPEN = 1
    private const val TRANSIT_CLOSE = 2
    private const val TRANSIT_TO_FRONT = 3
    private const val TRANSIT_TO_BACK = 4

    // TransitionInfo.Change flags to NEVER mutate (preserves wallpaper & Recents blur Z-order)
    private const val FLAG_IS_WALLPAPER = 1 shl 1
    private const val FLAG_IS_DISPLAY = 1 shl 5
    private const val FLAG_IS_NON_APP_WINDOW = 1 shl 16

    const val STYLE_HYPER_SPRING = 0
    const val STYLE_IOS_FLUID = 1
    const val STYLE_SNAPPY_PIXEL = 2

    private enum class TransitionKind {
        HOME_CLOSE,
        APP_SWITCH
    }

    private data class AnimSpec(
        val kind: TransitionKind,
        val targetX: Float = -1f,
        val targetY: Float = -1f,
        val targetW: Float = 0f,
        val targetH: Float = 0f,
        val slideDirection: Int = -1,
        val durationMs: Int = 260,
        val cornerRadiusPx: Float = 84f,
        val styleId: Int = STYLE_HYPER_SPRING
    )

    private class ReflectionCache {
        val iRemoteTransitionClass: Class<*> = Class.forName("android.window.IRemoteTransition")
        val iRemoteTransitionStubClass: Class<*> = Class.forName("android.window.IRemoteTransition\$Stub")
        val iRemoteTransitionAsInterface: Method =
            iRemoteTransitionStubClass.getDeclaredMethod("asInterface", IBinder::class.java)
        val iFinishCallbackStubClass: Class<*> =
            Class.forName("android.window.IRemoteTransitionFinishedCallback\$Stub")
        val iFinishCallbackAsInterface: Method =
            iFinishCallbackStubClass.getDeclaredMethod("asInterface", IBinder::class.java)
        val onTransitionFinishedMethod: Method =
            Class.forName("android.window.IRemoteTransitionFinishedCallback").declaredMethods.first {
                it.name == "onTransitionFinished" && it.parameterTypes.size == 2
            }

        val remoteTransitionClass: Class<*> = Class.forName("android.window.RemoteTransition")
        val transitionInfoClass: Class<*> = Class.forName("android.window.TransitionInfo")
        val transitionInfoCreator: Parcelable.Creator<*> =
            transitionInfoClass.getDeclaredField("CREATOR").get(null) as Parcelable.Creator<*>
        val getChangesMethod: Method = transitionInfoClass.getDeclaredMethod("getChanges")

        val changeClass: Class<*> = Class.forName("android.window.TransitionInfo\$Change")
        val changeGetMode: Method = changeClass.getDeclaredMethod("getMode")
        val changeGetLeash: Method = changeClass.getDeclaredMethod("getLeash")
        val changeGetFlags: Method = changeClass.getDeclaredMethod("getFlags")
        val changeGetTaskInfo: Method? = runCatching { changeClass.getDeclaredMethod("getTaskInfo") }.getOrNull()
        val changeGetEndAbsBounds: Method = changeClass.getDeclaredMethod("getEndAbsBounds")
        val changeGetStartAbsBounds: Method = changeClass.getDeclaredMethod("getStartAbsBounds")

        val makeRemoteTransitionMethod: Method = ActivityOptions::class.java.getDeclaredMethod(
            "makeRemoteTransition",
            remoteTransitionClass
        )

        val txSetCornerRadiusMethod: Method? = runCatching {
            SurfaceControl.Transaction::class.java.getDeclaredMethod(
                "setCornerRadius",
                SurfaceControl::class.java,
                Float::class.javaPrimitiveType
            ).apply { isAccessible = true }
        }.getOrNull()

        val txSetShadowRadiusMethod: Method? = runCatching {
            SurfaceControl.Transaction::class.java.getDeclaredMethod(
                "setShadowRadius",
                SurfaceControl::class.java,
                Float::class.javaPrimitiveType
            ).apply { isAccessible = true }
        }.getOrNull()

        val txSetRelativeLayerMethod: Method? = runCatching {
            SurfaceControl.Transaction::class.java.getDeclaredMethod(
                "setRelativeLayer",
                SurfaceControl::class.java,
                SurfaceControl::class.java,
                Int::class.javaPrimitiveType
            ).apply { isAccessible = true }
        }.getOrNull()

        fun setCornerRadiusSafe(tx: SurfaceControl.Transaction, leash: SurfaceControl, radius: Float) {
            val m = txSetCornerRadiusMethod ?: return
            runCatching { m.invoke(tx, leash, radius) }
        }

        fun setShadowRadiusSafe(tx: SurfaceControl.Transaction, leash: SurfaceControl, radius: Float) {
            val m = txSetShadowRadiusMethod ?: return
            runCatching { m.invoke(tx, leash, radius) }
        }

        fun setRelativeLayerSafe(
            tx: SurfaceControl.Transaction,
            leash: SurfaceControl,
            relativeTo: SurfaceControl,
            z: Int
        ) {
            val m = txSetRelativeLayerMethod ?: return
            runCatching { m.invoke(tx, leash, relativeTo, z) }
        }

        val txStartAnimation: Int = readStubCode(iRemoteTransitionStubClass, "TRANSACTION_startAnimation", 1)
        val txMergeAnimation: Int = readStubCode(iRemoteTransitionStubClass, "TRANSACTION_mergeAnimation", 2)
        val txTakeOverAnimation: Int = readStubCode(iRemoteTransitionStubClass, "TRANSACTION_takeOverAnimation", -1)
        val txOnTransitionConsumed: Int = readStubCode(iRemoteTransitionStubClass, "TRANSACTION_onTransitionConsumed", -1)

        val atmService: Any
        val startActivityAsUserMethod: Method

        init {
            val atmClass = Class.forName("android.app.ActivityTaskManager")
            atmService = atmClass.getDeclaredMethod("getService").invoke(null)
                ?: throw IllegalStateException("IActivityTaskManager service unavailable")
            startActivityAsUserMethod = atmService.javaClass.methods.firstOrNull { m ->
                m.name == "startActivityAsUser" && m.parameterTypes.size == 12
            } ?: atmService.javaClass.methods.first { m ->
                m.name == "startActivityAsUser" && m.parameterTypes.size >= 11
            }
        }

        private fun readStubCode(stubClass: Class<*>, fieldName: String, fallback: Int): Int {
            return runCatching {
                val f = stubClass.getDeclaredField(fieldName)
                f.isAccessible = true
                f.getInt(null)
            }.getOrDefault(fallback)
        }

        fun createRemoteTransition(rawBinder: IBinder, debugName: String): Any {
            val iRemote = iRemoteTransitionAsInterface.invoke(null, rawBinder)
            for (ctor in remoteTransitionClass.declaredConstructors) {
                val params = ctor.parameterTypes
                if (params.size == 2 &&
                    params[0].isAssignableFrom(iRemoteTransitionClass) &&
                    params[1] == String::class.java
                ) {
                    ctor.isAccessible = true
                    return ctor.newInstance(iRemote, debugName)
                }
            }
            for (ctor in remoteTransitionClass.declaredConstructors) {
                val params = ctor.parameterTypes
                if (params.size == 3 &&
                    params[0].isAssignableFrom(iRemoteTransitionClass) &&
                    params[2] == String::class.java
                ) {
                    ctor.isAccessible = true
                    return ctor.newInstance(iRemote, null, debugName)
                }
            }
            for (ctor in remoteTransitionClass.declaredConstructors) {
                val params = ctor.parameterTypes
                if (params.size == 1 && params[0].isAssignableFrom(iRemoteTransitionClass)) {
                    ctor.isAccessible = true
                    return ctor.newInstance(iRemote)
                }
            }
            throw NoSuchMethodException("No compatible RemoteTransition constructor found")
        }
    }

    private val animThread: HandlerThread by lazy {
        HandlerThread("HyperFlowTransitionAnim", Process.THREAD_PRIORITY_DISPLAY).apply { start() }
    }

    private val animHandler: Handler by lazy { Handler(animThread.looper) }

    @Volatile
    private var cachedReflection: ReflectionCache? = null

    @Volatile
    private var reflectionFailed: Boolean = false

    @Volatile
    private var lastFailureReason: String = ""

    @Volatile
    private var activeFinishRunnable: Runnable? = null

    private val transitionInFlight = AtomicBoolean(false)
    private val transitionSequence = java.util.concurrent.atomic.AtomicLong(0L)

    @Volatile
    private var transitionStartUptimeMs: Long = 0L

    fun getLastFailureReason(): String = lastFailureReason

    private fun getCache(): ReflectionCache? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            lastFailureReason = "Android 14+ required (API ${Build.VERSION.SDK_INT})"
            return null
        }
        cachedReflection?.let { return it }
        if (reflectionFailed) return null
        return synchronized(this) {
            cachedReflection?.let { return@synchronized it }
            if (reflectionFailed) return@synchronized null
            try {
                val c = ReflectionCache()
                cachedReflection = c
                lastFailureReason = ""
                c
            } catch (t: Throwable) {
                Log.e(TAG, "Failed to initialize RemoteTransition reflection cache", t)
                lastFailureReason = "${t.javaClass.simpleName}: ${t.message.orEmpty()}".take(180)
                reflectionFailed = true
                null
            }
        }
    }

    fun isSupported(): Boolean = getCache() != null

    fun launchHomeWithTransition(
        targetLauncherPackage: String?,
        targetX: Float,
        targetY: Float,
        targetW: Float,
        targetH: Float,
        durationMs: Int,
        cornerRadiusPx: Float,
        styleId: Int
    ): Boolean {
        val cache = getCache() ?: return false
        val now = SystemClock.uptimeMillis()
        // Reject re-entrant Home triggers while a transition is actively playing so rapid
        // repeated swipes cannot stack transitions or leave surfaces half-rounded.
        if (transitionInFlight.get() && (now - transitionStartUptimeMs) < 900L) {
            return true
        }
        val intent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            if (!targetLauncherPackage.isNullOrBlank()) {
                setPackage(targetLauncherPackage)
            }
        }
        val spec = AnimSpec(
            kind = TransitionKind.HOME_CLOSE,
            targetX = targetX,
            targetY = targetY,
            targetW = targetW,
            targetH = targetH,
            durationMs = durationMs.coerceIn(140, 450),
            cornerRadiusPx = cornerRadiusPx.coerceIn(0f, 160f),
            styleId = styleId
        )
        return startIntentWithRemoteTransition(cache, intent, spec, "HyperFlowHomeClose")
    }

    fun launchPackageWithTransition(
        packageName: String?,
        slideDirection: Int,
        durationMs: Int,
        cornerRadiusPx: Float,
        styleId: Int
    ): Boolean {
        if (packageName.isNullOrBlank()) return false
        val cache = getCache() ?: return false
        val now = SystemClock.uptimeMillis()
        if (transitionInFlight.get() && (now - transitionStartUptimeMs) < 900L) {
            return true
        }
        val intent = resolveLaunchIntent(packageName) ?: return false
        val spec = AnimSpec(
            kind = TransitionKind.APP_SWITCH,
            slideDirection = if (slideDirection >= 0) 1 else -1,
            durationMs = durationMs.coerceIn(140, 450),
            cornerRadiusPx = cornerRadiusPx.coerceIn(0f, 160f),
            styleId = styleId
        )
        return startIntentWithRemoteTransition(cache, intent, spec, "HyperFlowAppSwitch")
    }

    private fun resolveLaunchIntent(packageName: String): Intent? {
        return try {
            val atClass = Class.forName("android.app.ActivityThread")
            val currentAt = atClass.getDeclaredMethod("currentActivityThread").invoke(null)
            val app = atClass.getDeclaredMethod("getSystemContext").invoke(currentAt) as? android.content.Context
            val pm = app?.packageManager
            val resolved = pm?.getLaunchIntentForPackage(packageName)
            if (resolved != null) {
                resolved.addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                        Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY
                )
                return resolved
            }
            Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
                setPackage(packageName)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
            }
        } catch (_: Throwable) {
            Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
                setPackage(packageName)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
            }
        }
    }

    private fun startIntentWithRemoteTransition(
        cache: ReflectionCache,
        intent: Intent,
        spec: AnimSpec,
        debugName: String
    ): Boolean {
        return try {
            val mySeq = transitionSequence.incrementAndGet()
            transitionInFlight.set(true)
            transitionStartUptimeMs = SystemClock.uptimeMillis()
            val remoteBinder = RemoteTransitionBinder(cache, spec)
            val remoteTransition = cache.createRemoteTransition(remoteBinder, debugName)
            val options = cache.makeRemoteTransitionMethod.invoke(null, remoteTransition) as ActivityOptions
            val bundle: Bundle = options.toBundle()

            val paramCount = cache.startActivityAsUserMethod.parameterTypes.size
            val result = if (paramCount == 12) {
                cache.startActivityAsUserMethod.invoke(
                    cache.atmService,
                    null,
                    "com.android.shell",
                    null,
                    intent,
                    null,
                    null,
                    null,
                    0,
                    0,
                    null,
                    bundle,
                    0
                ) as? Int ?: -1
            } else {
                cache.startActivityAsUserMethod.invoke(
                    cache.atmService,
                    null,
                    "com.android.shell",
                    intent,
                    null,
                    null,
                    null,
                    0,
                    0,
                    null,
                    bundle,
                    0
                ) as? Int ?: -1
            }
            if (result < 0) {
                if (transitionSequence.get() == mySeq) {
                    transitionInFlight.set(false)
                }
                lastFailureReason = "startActivityAsUser returned $result"
                false
            } else {
                // Sequence-scoped safety auto-release: only clears transitionInFlight if no
                // newer transition has started since mySeq.
                animHandler.postDelayed({
                    if (transitionSequence.get() == mySeq) {
                        transitionInFlight.set(false)
                    }
                }, spec.durationMs.toLong() + 550L)
                true
            }
        } catch (t: Throwable) {
            transitionInFlight.set(false)
            lastFailureReason = "${t.javaClass.simpleName}: ${t.message.orEmpty()}".take(180)
            Log.e(TAG, "startIntentWithRemoteTransition failed ($debugName)", t)
            false
        }
    }

    private class RemoteTransitionBinder(
        private val cache: ReflectionCache,
        private val spec: AnimSpec
    ) : Binder() {

        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            if (code == INTERFACE_TRANSACTION) {
                reply?.writeString(DESCRIPTOR_I_REMOTE_TRANSITION)
                return true
            }
            return when (code) {
                cache.txStartAnimation -> {
                    data.enforceInterface(DESCRIPTOR_I_REMOTE_TRANSITION)
                    @Suppress("UNUSED_VARIABLE")
                    val transitionToken = data.readStrongBinder()
                    val info = data.readTypedObject(cache.transitionInfoCreator)
                    val startTx = data.readTypedObject(SurfaceControl.Transaction.CREATOR)
                    val finishCbBinder = data.readStrongBinder()
                    handleStartAnimation(info, startTx, finishCbBinder)
                    true
                }
                cache.txMergeAnimation -> {
                    data.enforceInterface(DESCRIPTOR_I_REMOTE_TRANSITION)
                    @Suppress("UNUSED_VARIABLE")
                    val transitionToken = data.readStrongBinder()
                    @Suppress("UNUSED_VARIABLE")
                    val info = data.readTypedObject(cache.transitionInfoCreator)
                    val mergeTx = data.readTypedObject(SurfaceControl.Transaction.CREATOR)
                    @Suppress("UNUSED_VARIABLE")
                    val mergeTarget = data.readStrongBinder()
                    val finishCbBinder = data.readStrongBinder()
                    activeFinishRunnable?.let { animHandler.post(it) }
                    runCatching {
                        mergeTx?.apply()
                        mergeTx?.close()
                    }
                    invokeFinishCallback(cache, finishCbBinder, null)
                    true
                }
                cache.txTakeOverAnimation -> {
                    data.enforceInterface(DESCRIPTOR_I_REMOTE_TRANSITION)
                    @Suppress("UNUSED_VARIABLE")
                    val transitionToken = data.readStrongBinder()
                    val info = data.readTypedObject(cache.transitionInfoCreator)
                    val startTx = data.readTypedObject(SurfaceControl.Transaction.CREATOR)
                    val finishCbBinder = data.readStrongBinder()
                    handleStartAnimation(info, startTx, finishCbBinder)
                    true
                }
                cache.txOnTransitionConsumed -> {
                    data.enforceInterface(DESCRIPTOR_I_REMOTE_TRANSITION)
                    transitionInFlight.set(false)
                    activeFinishRunnable?.let { animHandler.post(it) }
                    true
                }
                else -> super.onTransact(code, data, reply, flags)
            }
        }

        private fun handleStartAnimation(
            info: Any?,
            startTx: SurfaceControl.Transaction?,
            finishCbBinder: IBinder?
        ) {
            val finished = AtomicBoolean(false)
            if (info == null || finishCbBinder == null) {
                transitionInFlight.set(false)
                runCatching {
                    startTx?.apply()
                    startTx?.close()
                }
                if (finishCbBinder != null) {
                    invokeFinishCallback(cache, finishCbBinder, null)
                }
                return
            }

            // Strictly pick ONLY real app/launcher Task leashes for animation.
            // Collect FLAG_IS_WALLPAPER leashes ONLY to make them visible in startTransaction
            // (zero setLayer / setPosition / setScale mutation, preserving Recents blur Z-order).
            var closingTaskLeash: SurfaceControl? = null
            var openingTaskLeash: SurfaceControl? = null
            val wallpaperLeashes = ArrayList<SurfaceControl>(2)
            var closingBounds = Rect(0, 0, 1080, 2400)
            var openingBounds = Rect(0, 0, 1080, 2400)

            try {
                @Suppress("UNCHECKED_CAST")
                val changes = cache.getChangesMethod.invoke(info) as? List<Any> ?: emptyList()
                for (ch in changes) {
                    val changeFlags = cache.changeGetFlags.invoke(ch) as? Int ?: 0
                    val mode = cache.changeGetMode.invoke(ch) as? Int ?: 0
                    val leash = cache.changeGetLeash.invoke(ch) as? SurfaceControl ?: continue

                    if ((changeFlags and FLAG_IS_WALLPAPER) != 0) {
                        if (mode == TRANSIT_OPEN || mode == TRANSIT_TO_FRONT) {
                            wallpaperLeashes.add(leash)
                        }
                        continue
                    }
                    if ((changeFlags and (FLAG_IS_DISPLAY or FLAG_IS_NON_APP_WINDOW)) != 0) {
                        continue
                    }
                    val taskInfo = cache.changeGetTaskInfo?.invoke(ch) ?: continue
                    @Suppress("UNUSED_VARIABLE")
                    val unusedTask = taskInfo

                    val endRect = cache.changeGetEndAbsBounds.invoke(ch) as? Rect
                    val startRect = cache.changeGetStartAbsBounds.invoke(ch) as? Rect
                    val bounds = when {
                        endRect != null && !endRect.isEmpty -> endRect
                        startRect != null && !startRect.isEmpty -> startRect
                        else -> null
                    }
                    if ((mode == TRANSIT_CLOSE || mode == TRANSIT_TO_BACK) && closingTaskLeash == null) {
                        closingTaskLeash = leash
                        if (bounds != null) closingBounds = Rect(bounds)
                    } else if ((mode == TRANSIT_OPEN || mode == TRANSIT_TO_FRONT) && openingTaskLeash == null) {
                        openingTaskLeash = leash
                        if (bounds != null) openingBounds = Rect(bounds)
                    }
                }
            } catch (t: Throwable) {
                Log.e(TAG, "Failed to parse TransitionInfo changes", t)
            }

            // If there is no closing task (e.g. already on Home), commit startTx and finish immediately
            // so we NEVER round/animate the Home screen itself!
            if (closingTaskLeash == null || openingTaskLeash == null) {
                transitionInFlight.set(false)
                runCatching {
                    startTx?.apply()
                    startTx?.close()
                }
                invokeFinishCallback(cache, finishCbBinder, null)
                return
            }

            val screenW = max(1, max(closingBounds.width(), openingBounds.width())).toFloat()
            val screenH = max(1, max(closingBounds.height(), openingBounds.height())).toFloat()
            val minSide = min(screenW, screenH)

            val initTx = startTx ?: SurfaceControl.Transaction()
            try {
                // Show incoming wallpaper leashes immediately so the background never flashes black,
                // WITHOUT calling setLayer / setPosition / setScale so Recents blur stays intact.
                for (wp in wallpaperLeashes) {
                    initTx.setVisibility(wp, true)
                    initTx.setAlpha(wp, 1f)
                }

                if (spec.kind == TransitionKind.HOME_CLOSE) {
                    // Anchor closing app directly above Home using relative Z-order ONLY
                    // (preserves Home & Wallpaper native Z-order for Recents blur).
                    cache.setRelativeLayerSafe(initTx, closingTaskLeash, openingTaskLeash, 1)

                    val homeStartScale = 0.96f
                    initTx.setScale(openingTaskLeash, homeStartScale, homeStartScale)
                    initTx.setPosition(
                        openingTaskLeash,
                        (screenW - screenW * homeStartScale) * 0.5f,
                        (screenH - screenH * homeStartScale) * 0.5f
                    )
                    initTx.setAlpha(openingTaskLeash, 1f)
                    initTx.setVisibility(openingTaskLeash, true)

                    initTx.setScale(closingTaskLeash, 1f, 1f)
                    initTx.setPosition(closingTaskLeash, 0f, 0f)
                    initTx.setCrop(closingTaskLeash, Rect(0, 0, screenW.roundToInt(), screenH.roundToInt()))
                    cache.setCornerRadiusSafe(initTx, closingTaskLeash, spec.cornerRadiusPx)
                    cache.setShadowRadiusSafe(initTx, closingTaskLeash, 36f)
                    initTx.setAlpha(closingTaskLeash, 1f)
                    initTx.setVisibility(closingTaskLeash, true)
                } else {
                    cache.setRelativeLayerSafe(initTx, openingTaskLeash, closingTaskLeash, 1)
                    initTx.setScale(closingTaskLeash, 1f, 1f)
                    initTx.setPosition(closingTaskLeash, 0f, 0f)
                    initTx.setAlpha(closingTaskLeash, 1f)
                    initTx.setVisibility(closingTaskLeash, true)

                    initTx.setScale(openingTaskLeash, 1f, 1f)
                    initTx.setPosition(openingTaskLeash, -spec.slideDirection * screenW, 0f)
                    initTx.setAlpha(openingTaskLeash, 1f)
                    initTx.setVisibility(openingTaskLeash, true)
                }
                initTx.apply()
            } catch (t: Throwable) {
                transitionInFlight.set(false)
                Log.e(TAG, "Failed to apply startTransaction", t)
                invokeFinishCallback(cache, finishCbBinder, null)
                return
            } finally {
                runCatching { initTx.close() }
            }

            val frameTx = SurfaceControl.Transaction()

            val completeOnce = Runnable {
                if (!finished.compareAndSet(false, true)) return@Runnable
                activeFinishRunnable = null
                transitionInFlight.set(false)
                runCatching { frameTx.close() }
                val cleanup = SurfaceControl.Transaction()
                try {
                    // Reset ONLY visual transforms on the two task leashes; let WM Shell's
                    // finishTransaction handle final reparenting and hiding cleanly.
                    cleanup.setCrop(closingTaskLeash, null)
                    cache.setCornerRadiusSafe(cleanup, closingTaskLeash, 0f)
                    cache.setShadowRadiusSafe(cleanup, closingTaskLeash, 0f)
                    cleanup.setAlpha(closingTaskLeash, 0f)

                    cleanup.setScale(openingTaskLeash, 1f, 1f)
                    cleanup.setPosition(openingTaskLeash, 0f, 0f)
                    cleanup.setCrop(openingTaskLeash, null)
                    cache.setCornerRadiusSafe(cleanup, openingTaskLeash, 0f)
                    cache.setShadowRadiusSafe(cleanup, openingTaskLeash, 0f)
                    cleanup.setAlpha(openingTaskLeash, 1f)
                } catch (_: Throwable) {
                    // Best-effort cleanup before releasing transition back to WM Shell.
                }
                invokeFinishCallback(cache, finishCbBinder, cleanup)
                runCatching { cleanup.close() }
            }
            activeFinishRunnable = completeOnce

            animHandler.postDelayed(completeOnce, spec.durationMs.toLong() + 300L)

            animHandler.post {
                val choreographer = runCatching { Choreographer.getInstance() }.getOrNull()
                val startTimeMs = SystemClock.uptimeMillis()
                val durationMs = spec.durationMs.toFloat()
                val cropRect = Rect()

                // Target icon rectangle on screen (or graceful center-bottom icon slot if unindexed).
                val hasExplicitIcon = spec.targetW > 16f &&
                    spec.targetX in 0f..screenW &&
                    spec.targetY in 0f..screenH
                val iconW = if (hasExplicitIcon) spec.targetW.coerceIn(48f, screenW * 0.35f) else screenW * 0.16f
                val iconH = if (hasExplicitIcon) spec.targetH.coerceIn(48f, screenH * 0.25f) else iconW
                val dstCx = if (spec.targetX in 0f..screenW) spec.targetX else screenW * 0.5f
                val dstCy = if (spec.targetY in 0f..screenH) spec.targetY else screenH * 0.80f

                val startCx = screenW * 0.5f
                val startCy = screenH * 0.5f
                val displayRadius = max(spec.cornerRadiusPx, 72f)
                // Target icon visual corner radius (squircle/rounded-icon look at landing)
                val iconVisualRadius = iconW * 0.32f

                fun stepFrame() {
                    if (finished.get()) return
                    val elapsed = (SystemClock.uptimeMillis() - startTimeMs).coerceAtLeast(0L)
                    val rawT = (elapsed / durationMs).coerceIn(0f, 1f)

                    try {
                        if (spec.kind == TransitionKind.HOME_CLOSE) {
                            // Decoupled X, Y, and Scale spring channels (k_x > k_y produces natural
                            // Launcher3 / iOS curved trajectory into the icon column).
                            val pX = evaluateSpringChannel(rawT, spec.styleId, channel = 0)
                            val pY = evaluateSpringChannel(rawT, spec.styleId, channel = 1)
                            val pScale = evaluateSpringChannel(rawT, spec.styleId, channel = 2)

                            // Interpolate target on-screen rect R_cur
                            val curW = lerp(screenW, iconW, pScale)
                            val curH = lerp(screenH, iconH, pScale)
                            val curCx = lerp(startCx, dstCx, pX)
                            val curCy = lerp(startCy, dstCy, pY)
                            val curLeft = curCx - curW * 0.5f
                            val curTop = curCy - curH * 0.5f

                            // 1. Uniform scale (no aspect squashing)
                            val s = (curW / screenW).coerceAtLeast(0.08f)

                            // 2. Center-anchored local crop morphing 20:9 -> 1:1 icon aspect
                            val cropH = (curH / s).coerceIn(minSide * 0.92f, screenH)
                            val cropTop = ((screenH - cropH) * 0.5f).coerceAtLeast(0f)
                            val cropTopInt = cropTop.roundToInt()
                            val cropBottomInt = (cropTop + cropH).roundToInt().coerceAtMost(screenH.roundToInt())
                            cropRect.set(0, cropTopInt, screenW.roundToInt(), cropBottomInt)

                            // 3. Exact SurfaceFlinger crop-compensated position:
                            // ScreenRect.top = t_y + s * T_c  =>  t_y = curTop - s * cropTop
                            val tx = curLeft
                            val ty = curTop - s * cropTop

                            // 4. Front-loaded, scale-compensated corner radius in local coordinates:
                            // r_local = min(r_screen / s, min(W_c, H_c) / 2)
                            val pRadius = 1f - (1f - pScale) * (1f - pScale)
                            val rScreen = lerp(displayRadius, iconVisualRadius, pRadius)
                            val rLocal = min(rScreen / s, min(screenW, cropH) * 0.49f)
                            val shadow = lerp(36f, 8f, pScale)

                            // 5. Late-stage smoothstep alpha: stay solid while shrinking, then
                            // seamlessly crossfade into the real launcher icon underneath.
                            val alpha = 1f - smoothstep(0.66f, 0.94f, pScale)

                            frameTx.setCrop(closingTaskLeash, cropRect)
                            frameTx.setScale(closingTaskLeash, s, s)
                            frameTx.setPosition(closingTaskLeash, tx, ty)
                            cache.setCornerRadiusSafe(frameTx, closingTaskLeash, rLocal)
                            cache.setShadowRadiusSafe(frameTx, closingTaskLeash, shadow)
                            frameTx.setAlpha(closingTaskLeash, alpha)

                            // Subtle Home depth scale 0.96 -> 1.0 at full alpha=1f (zero dark flash)
                            val qHome = 1f - (1f - rawT) * (1f - rawT) * (1f - rawT)
                            val homeScale = lerp(0.96f, 1f, qHome)
                            val homeTx = (screenW - screenW * homeScale) * 0.5f
                            val homeTy = (screenH - screenH * homeScale) * 0.5f
                            frameTx.setScale(openingTaskLeash, homeScale, homeScale)
                            frameTx.setPosition(openingTaskLeash, homeTx, homeTy)
                            frameTx.setAlpha(openingTaskLeash, 1f)

                            frameTx.apply()

                            val settled = rawT >= 1f ||
                                (abs(curW - iconW) < 1.5f && alpha <= 0.02f)
                            if (settled) {
                                animHandler.removeCallbacks(completeOnce)
                                completeOnce.run()
                                return
                            }
                        } else {
                            // APP_SWITCH: crisp horizontal slide with subtle depth scale & rounding.
                            val eased = evaluateCurve(rawT, spec.styleId)
                            val dir = spec.slideDirection.toFloat()
                            val bell = 4f * rawT * (1f - rawT)
                            val scale = 1f - 0.045f * bell
                            val rLocal = (spec.cornerRadiusPx * bell) / max(scale, 0.5f)
                            val gapPx = screenW * 0.04f * bell

                            val outX = dir * (screenW + gapPx) * eased + (screenW * (1f - scale) * 0.5f)
                            val inX = -dir * (screenW + gapPx) * (1f - eased) + (screenW * (1f - scale) * 0.5f)
                            val y = screenH * (1f - scale) * 0.5f

                            frameTx.setScale(closingTaskLeash, scale, scale)
                            frameTx.setPosition(closingTaskLeash, outX, y)
                            cache.setCornerRadiusSafe(frameTx, closingTaskLeash, rLocal)
                            frameTx.setAlpha(closingTaskLeash, 1f)

                            frameTx.setScale(openingTaskLeash, scale, scale)
                            frameTx.setPosition(openingTaskLeash, inX, y)
                            cache.setCornerRadiusSafe(frameTx, openingTaskLeash, rLocal)
                            frameTx.setAlpha(openingTaskLeash, 1f)

                            frameTx.apply()

                            if (rawT >= 1f) {
                                animHandler.removeCallbacks(completeOnce)
                                completeOnce.run()
                                return
                            }
                        }
                    } catch (t: Throwable) {
                        Log.e(TAG, "Frame update failed, finishing early", t)
                        animHandler.removeCallbacks(completeOnce)
                        completeOnce.run()
                        return
                    }

                    if (choreographer != null) {
                        choreographer.postFrameCallback { stepFrame() }
                    } else {
                        animHandler.postDelayed({ stepFrame() }, 6L)
                    }
                }

                if (choreographer != null) {
                    choreographer.postFrameCallback { stepFrame() }
                } else {
                    stepFrame()
                }
            }
        }
    }

    private fun invokeFinishCallback(
        cache: ReflectionCache,
        cbBinder: IBinder?,
        cleanupTx: SurfaceControl.Transaction?
    ) {
        if (cbBinder == null) return
        runCatching {
            val cb = cache.iFinishCallbackAsInterface.invoke(null, cbBinder)
            cache.onTransitionFinishedMethod.invoke(cb, null, cleanupTx)
        }.onFailure { t ->
            Log.e(TAG, "onTransitionFinished failed", t)
        }
    }

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    /**
     * Decoupled critically-damped spring channels (0 = X, 1 = Y, 2 = Scale) for curved arc motion.
     */
    private fun evaluateSpringChannel(t: Float, styleId: Int, channel: Int): Float {
        val x = t.coerceIn(0f, 1f)
        if (x <= 0f) return 0f
        if (x >= 1f) return 1f
        val baseOmega = when (styleId) {
            STYLE_IOS_FLUID -> 6.4
            STYLE_SNAPPY_PIXEL -> 8.6
            else -> 7.4 // HYPER_SPRING
        }
        // X pulls ~16% faster than Y; scale leads slightly so icon shape forms cleanly mid-flight.
        val omega = when (channel) {
            0 -> baseOmega * 1.16
            1 -> baseOmega * 0.98
            else -> baseOmega * 1.08
        }
        val raw = 1.0 - (1.0 + omega * x) * exp(-omega * x)
        val norm = 1.0 - (1.0 + omega) * exp(-omega)
        return (raw / norm).toFloat().coerceIn(0f, 1f)
    }

    internal fun evaluateCurve(t: Float, styleId: Int): Float {
        return evaluateSpringChannel(t, styleId, channel = 2)
    }
}
