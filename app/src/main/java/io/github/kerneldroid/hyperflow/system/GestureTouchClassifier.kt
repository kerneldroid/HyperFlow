package io.github.kerneldroid.hyperflow.system

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sign

enum class SideGestureIntent {
    PENDING,
    ACTIVE,
    REJECTED
}

enum class BottomGestureIntent {
    PENDING,
    VERTICAL_NAV,
    HORIZONTAL_SWITCH,
    CORNER_CTS,
    REJECTED
}

/**
 * Pure gesture geometry and intent classifier for edge and bottom navigation overlays.
 *
 * Enforces touch-slop gating, directional cones, pull-back cancellation, and rounded-display
 * corner dead zones so accidental edge/corner touches are rejected before triggering actions.
 */
object GestureTouchClassifier {

    const val MAX_BOTTOM_LIFT_DP = 13.5f
    const val MAX_BOTTOM_SHIFT_DP = 52f
    const val SIDE_FLICK_MAX_DURATION_MS = 260L

    fun computeBottomCornerExclusionPx(screenWidthPx: Int, density: Float): Int {
        val minDpPx = (44f * density).toInt()
        val ratioPx = (screenWidthPx * 0.13f).toInt()
        return max(minDpPx, ratioPx).coerceAtMost((screenWidthPx * 0.24f).toInt())
    }

    /** Width of each physical bottom strip, leaving at least the middle 40% untouched. */
    fun computeReservedCenterStripWidthPx(screenWidthPx: Int, cornerInsetPx: Int): Int {
        if (screenWidthPx <= 0) return 0
        val outerBoundary = (screenWidthPx.toLong() * 3 / 10).toInt()
        return (outerBoundary - cornerInsetPx.coerceAtLeast(0)).coerceAtLeast(0)
    }

    fun computeSideTopClearancePx(screenHeightPx: Int, density: Float): Int {
        val minDpPx = (88f * density).toInt()
        val ratioPx = (screenHeightPx * 0.12f).toInt()
        return max(minDpPx, ratioPx).coerceAtMost((screenHeightPx * 0.25f).toInt())
    }

    fun isInBottomCornerZone(x: Float, screenWidthPx: Int, exclusionPx: Int): Boolean {
        if (screenWidthPx <= 0 || exclusionPx <= 0) return false
        return x < exclusionPx || x > (screenWidthPx - exclusionPx)
    }

    fun isInSideEdgeTipZone(localY: Float, stripHeightPx: Int, tipZonePx: Float): Boolean {
        if (stripHeightPx <= 0 || tipZonePx <= 0f) return false
        return localY < tipZonePx || localY > (stripHeightPx - tipZonePx)
    }

    /**
     * Classifies an active side-edge drag before locking into an inward back gesture.
     * Rejects vertical scrolling near the edge and tightens the cone near strip tips.
     */
    fun classifySideIntent(
        dxInward: Float,
        dyAbs: Float,
        touchSlopPx: Float,
        inTipZone: Boolean
    ): SideGestureIntent {
        val requiredRatio = if (inTipZone) 1.6f else 1.18f
        if (dxInward <= -touchSlopPx * 0.75f) {
            return SideGestureIntent.REJECTED
        }
        if (dyAbs >= touchSlopPx * 1.2f && dyAbs > dxInward.coerceAtLeast(0f) * 1.05f) {
            return SideGestureIntent.REJECTED
        }
        if (dxInward >= touchSlopPx && dxInward >= dyAbs * requiredRatio) {
            return SideGestureIntent.ACTIVE
        }
        return SideGestureIntent.PENDING
    }

    /**
     * Evaluates whether a released side-edge swipe should commit a Back action.
     * Cancels when the user pulls back toward the screen edge or fails the angle/distance gate.
     */
    fun shouldCommitSideBack(
        armed: Boolean,
        dxInward: Float,
        dyAbs: Float,
        thresholdPx: Float,
        inwardVelocityPxPerSec: Float,
        flickVelocityPxPerSec: Float,
        pullBackCancelVelocityPxPerSec: Float,
        durationMs: Long
    ): Boolean {
        if (dxInward < thresholdPx * 0.58f) return false
        if (inwardVelocityPxPerSec < -pullBackCancelVelocityPxPerSec) return false

        val angleValid = dxInward >= dyAbs * 1.12f
        if (!angleValid) return false

        val distanceCommit = armed && dxInward >= thresholdPx * 0.78f
        val flickCommit = inwardVelocityPxPerSec >= flickVelocityPxPerSec &&
            dxInward >= thresholdPx * 0.60f &&
            durationMs in 1L..SIDE_FLICK_MAX_DURATION_MS

        return distanceCommit || flickCommit
    }

    /**
     * Classifies a bottom-bar touch once movement exceeds touch slop.
     */
    fun classifyBottomIntent(
        startX: Float,
        dx: Float,
        dyUp: Float,
        touchSlopPx: Float,
        screenWidthPx: Int,
        cornerExclusionPx: Int,
        allowCornerCts: Boolean,
        allowHorizontalSwitch: Boolean
    ): BottomGestureIntent {
        val dxAbs = abs(dx)
        val inCorner = isInBottomCornerZone(startX, screenWidthPx, cornerExclusionPx)

        if (dyUp < -touchSlopPx) {
            return BottomGestureIntent.REJECTED
        }

        if (inCorner) {
            if (!allowCornerCts) return BottomGestureIntent.REJECTED
            val inwardDx = if (startX < screenWidthPx * 0.5f) dx else -dx
            if (inwardDx < -touchSlopPx * 0.6f) return BottomGestureIntent.REJECTED
            if (inwardDx >= touchSlopPx && dyUp >= touchSlopPx) {
                val ratio = dyUp / inwardDx.coerceAtLeast(1f)
                if (ratio in 0.45f..2.2f) {
                    return BottomGestureIntent.CORNER_CTS
                }
            }
            if (dxAbs >= touchSlopPx * 1.4f || dyUp >= touchSlopPx * 1.4f) {
                return BottomGestureIntent.REJECTED
            }
            return BottomGestureIntent.PENDING
        }

        if (allowHorizontalSwitch && dxAbs >= touchSlopPx && dxAbs >= dyUp.coerceAtLeast(0f) * 1.25f) {
            return BottomGestureIntent.HORIZONTAL_SWITCH
        }

        if (dyUp >= touchSlopPx && dyUp >= dxAbs * 1.08f) {
            return BottomGestureIntent.VERTICAL_NAV
        }

        return BottomGestureIntent.PENDING
    }

    /**
     * Computes a restrained, rubber-banded upward lift for the bottom pill so it visibly rises
     * with the finger without climbing excessively high.
     */
    fun computeAsymptoticLiftPx(dyUp: Float, thresholdPx: Float, maxLiftPx: Float): Float {
        if (dyUp <= 0f || thresholdPx <= 0f || maxLiftPx <= 0f) return 0f
        val scale = thresholdPx * 1.45f
        val factor = 1f - exp((-dyUp / scale).toDouble()).toFloat()
        return (maxLiftPx * factor).coerceIn(0f, maxLiftPx)
    }

    /**
     * Computes a smooth signed horizontal slide offset for the bottom pill during quick-switch.
     */
    fun computeAsymptoticHorizontalShiftPx(dx: Float, maxShiftPx: Float): Float {
        if (dx == 0f || maxShiftPx <= 0f) return 0f
        val absDx = abs(dx)
        val scale = maxShiftPx * 1.35f
        val factor = 1f - exp((-absDx / scale).toDouble()).toFloat()
        return sign(dx) * (maxShiftPx * factor).coerceIn(0f, maxShiftPx)
    }
}
