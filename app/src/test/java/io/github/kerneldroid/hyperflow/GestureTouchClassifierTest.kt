package io.github.kerneldroid.hyperflow

import io.github.kerneldroid.hyperflow.system.BottomGestureIntent
import io.github.kerneldroid.hyperflow.system.GestureTouchClassifier
import io.github.kerneldroid.hyperflow.system.SideGestureIntent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GestureTouchClassifierTest {

    @Test
    fun sideIntentRejectsVerticalEdgeScroll() {
        val intent = GestureTouchClassifier.classifySideIntent(
            dxInward = 10f,
            dyAbs = 32f,
            touchSlopPx = 24f,
            inTipZone = false
        )
        assertEquals(SideGestureIntent.REJECTED, intent)
    }

    @Test
    fun sideIntentActivatesOnCleanHorizontalInwardDrag() {
        val intent = GestureTouchClassifier.classifySideIntent(
            dxInward = 34f,
            dyAbs = 12f,
            touchSlopPx = 24f,
            inTipZone = false
        )
        assertEquals(SideGestureIntent.ACTIVE, intent)
    }

    @Test
    fun sideIntentEnforcesStricterConeInStripTips() {
        val pendingInTip = GestureTouchClassifier.classifySideIntent(
            dxInward = 30f,
            dyAbs = 22f,
            touchSlopPx = 24f,
            inTipZone = true
        )
        assertEquals(SideGestureIntent.PENDING, pendingInTip)

        val activeInTip = GestureTouchClassifier.classifySideIntent(
            dxInward = 40f,
            dyAbs = 20f,
            touchSlopPx = 24f,
            inTipZone = true
        )
        assertEquals(SideGestureIntent.ACTIVE, activeInTip)
    }

    @Test
    fun sideBackCommitCancelsOnPullBack() {
        val committed = GestureTouchClassifier.shouldCommitSideBack(
            armed = true,
            dxInward = 120f,
            dyAbs = 15f,
            thresholdPx = 110f,
            inwardVelocityPxPerSec = -900f,
            flickVelocityPxPerSec = 2000f,
            pullBackCancelVelocityPxPerSec = 700f,
            durationMs = 180L
        )
        assertFalse(committed)
    }

    @Test
    fun sideBackCommitAcceptsArmedDragAndFastFlick() {
        assertTrue(
            GestureTouchClassifier.shouldCommitSideBack(
                armed = true,
                dxInward = 100f,
                dyAbs = 20f,
                thresholdPx = 110f,
                inwardVelocityPxPerSec = 80f,
                flickVelocityPxPerSec = 2000f,
                pullBackCancelVelocityPxPerSec = 700f,
                durationMs = 310L
            )
        )
        assertTrue(
            GestureTouchClassifier.shouldCommitSideBack(
                armed = false,
                dxInward = 74f,
                dyAbs = 18f,
                thresholdPx = 110f,
                inwardVelocityPxPerSec = 2400f,
                flickVelocityPxPerSec = 2000f,
                pullBackCancelVelocityPxPerSec = 700f,
                durationMs = 140L
            )
        )
    }

    @Test
    fun reservedCenterKeepsNativeGapWithAndWithoutCornerGestures() {
        assertEquals(324, GestureTouchClassifier.computeReservedCenterStripWidthPx(1080, 0))
        assertEquals(184, GestureTouchClassifier.computeReservedCenterStripWidthPx(1080, 140))
        assertEquals(324, GestureTouchClassifier.computeReservedCenterStripWidthPx(1081, 0))
        assertEquals(720, GestureTouchClassifier.computeReservedCenterStripWidthPx(2400, 0))
        assertEquals(0, GestureTouchClassifier.computeReservedCenterStripWidthPx(100, 40))
        assertEquals(0, GestureTouchClassifier.computeReservedCenterStripWidthPx(0, 0))
        assertEquals(30, GestureTouchClassifier.computeReservedCenterStripWidthPx(100, -1))
    }

    @Test
    fun bottomIntentRejectsCornerTouchesWhenCornerCtsDisabled() {
        val exclusion = GestureTouchClassifier.computeBottomCornerExclusionPx(1080, 3f)
        val intent = GestureTouchClassifier.classifyBottomIntent(
            startX = 32f,
            dx = 40f,
            dyUp = 45f,
            touchSlopPx = 24f,
            screenWidthPx = 1080,
            cornerExclusionPx = exclusion,
            allowCornerCts = false,
            allowHorizontalSwitch = true
        )
        assertEquals(BottomGestureIntent.REJECTED, intent)
    }

    @Test
    fun bottomIntentDistinguishesHorizontalSwitchAndVerticalNav() {
        val exclusion = GestureTouchClassifier.computeBottomCornerExclusionPx(1080, 3f)
        val horizontal = GestureTouchClassifier.classifyBottomIntent(
            startX = 540f,
            dx = 42f,
            dyUp = 8f,
            touchSlopPx = 24f,
            screenWidthPx = 1080,
            cornerExclusionPx = exclusion,
            allowCornerCts = false,
            allowHorizontalSwitch = true
        )
        assertEquals(BottomGestureIntent.HORIZONTAL_SWITCH, horizontal)

        val vertical = GestureTouchClassifier.classifyBottomIntent(
            startX = 540f,
            dx = 10f,
            dyUp = 46f,
            touchSlopPx = 24f,
            screenWidthPx = 1080,
            cornerExclusionPx = exclusion,
            allowCornerCts = false,
            allowHorizontalSwitch = true
        )
        assertEquals(BottomGestureIntent.VERTICAL_NAV, vertical)
    }

    @Test
    fun asymptoticLiftStaysBelowMaxCap() {
        val density = 3f
        val maxLiftPx = GestureTouchClassifier.MAX_BOTTOM_LIFT_DP * density
        val highDragLift = GestureTouchClassifier.computeAsymptoticLiftPx(
            dyUp = 900f,
            thresholdPx = 114f,
            maxLiftPx = maxLiftPx
        )
        assertTrue(highDragLift > maxLiftPx * 0.9f)
        assertTrue(highDragLift <= maxLiftPx)
    }

    @Test
    fun asymptoticHorizontalShiftPreservesSignAndCap() {
        val maxShiftPx = GestureTouchClassifier.MAX_BOTTOM_SHIFT_DP * 3f
        val rightShift = GestureTouchClassifier.computeAsymptoticHorizontalShiftPx(600f, maxShiftPx)
        val leftShift = GestureTouchClassifier.computeAsymptoticHorizontalShiftPx(-600f, maxShiftPx)
        assertTrue(rightShift > 0f && rightShift <= maxShiftPx)
        assertTrue(leftShift < 0f && leftShift >= -maxShiftPx)
    }
}
