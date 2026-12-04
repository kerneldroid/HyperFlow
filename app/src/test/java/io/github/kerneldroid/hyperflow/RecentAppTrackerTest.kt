package io.github.kerneldroid.hyperflow

import io.github.kerneldroid.hyperflow.system.RecentAppTracker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RecentAppTrackerTest {

    @Test
    fun directionalSwitchStepsOlderAndNewerAcrossRecentApps() {
        val tracker = RecentAppTracker(selfPackage = "io.github.kerneldroid.hyperflow")
        tracker.recordForegroundPackage("com.example.chrome", "com.launcher.custom", 1000L)
        tracker.recordForegroundPackage("com.example.telegram", "com.launcher.custom", 2000L)
        tracker.recordForegroundPackage("com.example.settings", "com.launcher.custom", 3000L)

        // Stack order: [settings, telegram, chrome]
        assertEquals(
            "com.example.telegram",
            tracker.resolveSwitchTarget(RecentAppTracker.SwitchDirection.OLDER, 4000L)
        )
        // Simulated arrival of switched app should not reset session cursor.
        tracker.recordForegroundPackage("com.example.telegram", "com.launcher.custom", 4300L)

        assertEquals(
            "com.example.chrome",
            tracker.resolveSwitchTarget(RecentAppTracker.SwitchDirection.OLDER, 4800L)
        )
        tracker.recordForegroundPackage("com.example.chrome", "com.launcher.custom", 5000L)

        assertFalse(tracker.canSwitch(RecentAppTracker.SwitchDirection.OLDER, 5200L))
        assertTrue(tracker.canSwitch(RecentAppTracker.SwitchDirection.NEWER, 5200L))

        assertEquals(
            "com.example.telegram",
            tracker.resolveSwitchTarget(RecentAppTracker.SwitchDirection.NEWER, 5500L)
        )
    }

    @Test
    fun ignoresSystemLauncherAndKeyboardPackages() {
        val tracker = RecentAppTracker(selfPackage = "io.github.kerneldroid.hyperflow")
        tracker.recordForegroundPackage("com.example.app1", "com.launcher.custom", 1000L)
        tracker.recordForegroundPackage("com.android.systemui", "com.launcher.custom", 1200L)
        tracker.recordForegroundPackage("com.mi.android.globallauncher", "com.launcher.custom", 1400L)
        tracker.recordForegroundPackage("com.launcher.custom", "com.launcher.custom", 1600L)
        tracker.recordForegroundPackage("com.google.android.inputmethod.latin", "com.launcher.custom", 1800L)
        tracker.recordForegroundPackage("io.github.kerneldroid.hyperflow", "com.launcher.custom", 2000L)
        // Ensure apps with "ime" inside the name (e.g. prime/anime) are NOT filtered out.
        tracker.recordForegroundPackage("com.amazon.primevideo", "com.launcher.custom", 2200L)

        assertEquals(listOf("com.amazon.primevideo", "com.example.app1"), tracker.snapshot())
    }

    @Test
    fun returnsNullWhenFewerThanTwoAppsTracked() {
        val tracker = RecentAppTracker(selfPackage = "io.github.kerneldroid.hyperflow")
        tracker.recordForegroundPackage("com.example.only", "", 1000L)
        assertNull(tracker.resolveSwitchTarget(RecentAppTracker.SwitchDirection.OLDER, 1500L))
    }
}
