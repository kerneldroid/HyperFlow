package io.github.kerneldroid.hyperflow

import android.graphics.Rect
import io.github.kerneldroid.hyperflow.data.WindowAnimStyle
import io.github.kerneldroid.hyperflow.shizuku.RemoteTransitionEngine
import io.github.kerneldroid.hyperflow.system.AnimationScaleController
import io.github.kerneldroid.hyperflow.system.IconBoundsTracker
import io.github.kerneldroid.hyperflow.system.IndexedIcon
import io.github.kerneldroid.hyperflow.system.LabelNormalizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IconBoundsTrackerTest {

    @Test
    fun correlatesLauncherIconClickWithNextForegroundApp() {
        val tracker = IconBoundsTracker(selfPackage = "io.github.kerneldroid.hyperflow")
        tracker.recordLauncherIconClick(centerX = 240f, centerY = 620f, width = 144f, height = 144f, nowMs = 1000L)
        tracker.onForegroundPackageChanged("org.telegram.messenger", "app.lawnchair.nightly", nowMs = 1180L)

        val target = tracker.getCurrentForegroundTarget()
        assertNotNull(target)
        assertEquals(240f, target!!.centerX, 0.01f)
        assertEquals(620f, target.centerY, 0.01f)
        assertEquals(144f, target.width, 0.01f)
    }

    @Test
    fun ignoresExpiredClickOutsideCorrelationWindow() {
        val tracker = IconBoundsTracker(selfPackage = "io.github.kerneldroid.hyperflow", correlationWindowMs = 1000L)
        tracker.recordLauncherIconClick(centerX = 300f, centerY = 500f, width = 120f, height = 120f, nowMs = 1000L)
        tracker.onForegroundPackageChanged("com.whatsapp", "app.lawnchair.nightly", nowMs = 2500L)

        assertNull(tracker.getTargetForPackage("com.whatsapp"))
    }

    @Test
    fun animationCurvesAreMonotonicAndBounded() {
        for (style in WindowAnimStyle.entries) {
            assertEquals(0f, RemoteTransitionEngine.evaluateCurve(0f, style.engineId), 0.001f)
            assertEquals(1f, RemoteTransitionEngine.evaluateCurve(1f, style.engineId), 0.001f)
            val mid = RemoteTransitionEngine.evaluateCurve(0.5f, style.engineId)
            assertTrue("Midpoint should decelerate past 0.5 for $style", mid > 0.5f && mid < 1f)
        }
    }

    @Test
    fun nearestPresetIndexMatchesExpectedScale() {
        assertEquals(0, AnimationScaleController.nearestPresetIndex(0f))
        assertEquals(1, AnimationScaleController.nearestPresetIndex(0.5f))
        assertEquals(3, AnimationScaleController.nearestPresetIndex(1.0f))
        assertEquals(5, AnimationScaleController.nearestPresetIndex(1.5f))
    }

    @Test
    fun labelNormalizerMatchesBadgesAndPredictions() {
        val dummy = Rect()
        val msg = IndexedIcon(
            normalizedLabel = LabelNormalizer.normalize("Messaging, 2 notifications"),
            rawLabel = "Messaging, 2 notifications",
            cellBounds = dummy,
            iconBounds = dummy,
            isDock = true,
            isFolder = false
        )
        val chrome = IndexedIcon(
            normalizedLabel = LabelNormalizer.normalize("Predicted app: Chrome"),
            rawLabel = "Predicted app: Chrome",
            cellBounds = dummy,
            iconBounds = dummy,
            isDock = true,
            isFolder = false
        )
        val all = listOf(msg, chrome)
        assertEquals(msg, LabelNormalizer.matchIconTarget(listOf("messaging"), emptyMap(), all))
        assertEquals(chrome, LabelNormalizer.matchIconTarget(listOf("chrome"), emptyMap(), all))
    }

    @Test
    fun tracksOnLauncherStateAccurately() {
        val tracker = IconBoundsTracker(selfPackage = "io.github.kerneldroid.hyperflow")
        tracker.onForegroundPackageChanged("app.lawnchair.nightly", "app.lawnchair.nightly", 100L)
        assertTrue(tracker.isOnLauncher("app.lawnchair.nightly"))
        tracker.onForegroundPackageChanged("com.whatsapp", "app.lawnchair.nightly", 200L)
        assertFalse(tracker.isOnLauncher("app.lawnchair.nightly"))
    }
}
