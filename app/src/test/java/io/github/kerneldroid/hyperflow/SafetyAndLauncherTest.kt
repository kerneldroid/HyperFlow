package io.github.kerneldroid.hyperflow

import android.content.pm.ApplicationInfo
import io.github.kerneldroid.hyperflow.data.HyperFlowConfig
import io.github.kerneldroid.hyperflow.data.NavHideStrategy
import io.github.kerneldroid.hyperflow.service.HyperFlowAccessibilityService
import io.github.kerneldroid.hyperflow.system.CrashCircuitBreaker
import io.github.kerneldroid.hyperflow.system.HomeLauncherState
import io.github.kerneldroid.hyperflow.system.NavBarGuard
import io.github.kerneldroid.hyperflow.system.RecentAppTracker
import io.github.kerneldroid.hyperflow.system.StockHomeFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SafetyAndLauncherTest {

    @Test
    fun circuitBreakerTripsOnThreeCrashesWithinWindow() {
        val breaker = CrashCircuitBreaker(maxCrashesInWindow = 3, windowMs = 120_000L)
        val d1 = breaker.recordCrash(emptyList(), nowElapsedMs = 10_000L)
        assertFalse(d1.shouldTripSafeMode)

        val d2 = breaker.recordCrash(d1.updatedTimestamps, nowElapsedMs = 45_000L)
        assertFalse(d2.shouldTripSafeMode)

        val d3 = breaker.recordCrash(d2.updatedTimestamps, nowElapsedMs = 90_000L)
        assertTrue(d3.shouldTripSafeMode)
        assertEquals(3, d3.updatedTimestamps.size)
    }

    @Test
    fun circuitBreakerIgnoresExpiredAndPostRebootTimestamps() {
        val breaker = CrashCircuitBreaker(maxCrashesInWindow = 3, windowMs = 120_000L)
        // One expired crash (older than 120s) + one stale timestamp from before reboot (> now)
        val stale = listOf(1_000L, 999_999L)
        val d = breaker.recordCrash(stale, nowElapsedMs = 200_000L)
        assertFalse(d.shouldTripSafeMode)
        assertEquals(listOf(200_000L), d.updatedTimestamps)
    }

    @Test
    fun universalStockLauncherClassificationWorksAcrossOems() {
        // Xiaomi / POCO / Samsung / Pixel system launchers
        assertEquals(
            HomeLauncherState.STOCK_OEM,
            StockHomeFilter.classifyResolvedHome(
                "com.sec.android.app.launcher",
                "com.sec.android.app.launcher.activities.LauncherActivity",
                ApplicationInfo.FLAG_SYSTEM
            )
        )
        assertEquals(
            HomeLauncherState.STOCK_OEM,
            StockHomeFilter.classifyResolvedHome(
                "com.google.android.apps.nexuslauncher",
                "com.google.android.apps.nexuslauncher.NexusLauncherActivity",
                ApplicationInfo.FLAG_UPDATED_SYSTEM_APP
            )
        )
        // Third-party launchers
        assertEquals(
            HomeLauncherState.THIRD_PARTY,
            StockHomeFilter.classifyResolvedHome(
                "app.lawnchair.nightly",
                "app.lawnchair.LawnchairLauncher",
                0
            )
        )
        // False-positive guards: ResolverActivity & FallbackHome carry FLAG_SYSTEM
        assertEquals(
            HomeLauncherState.UNSET_OR_FALLBACK,
            StockHomeFilter.classifyResolvedHome(
                "android",
                "com.android.internal.app.ResolverActivity",
                ApplicationInfo.FLAG_SYSTEM
            )
        )
        assertEquals(
            HomeLauncherState.UNSET_OR_FALLBACK,
            StockHomeFilter.classifyResolvedHome(
                "com.android.settings",
                "com.android.settings.FallbackHome",
                ApplicationInfo.FLAG_SYSTEM
            )
        )
    }

    @Test
    fun effectiveHideSystemGestureLinePreventsDuplicatePillInZeroInsetMode() {
        val zeroInsetWithPill = HyperFlowConfig(
            navHideStrategy = NavHideStrategy.HYPEROS_FSG_ZERO_INSET,
            edgeBottomNav = true,
            showBottomPill = true,
            hideGestureLine = false
        )
        assertTrue(zeroInsetWithPill.effectiveHideSystemGestureLine)

        val zeroInsetWithoutPill = zeroInsetWithPill.copy(showBottomPill = false)
        assertFalse(zeroInsetWithoutPill.effectiveHideSystemGestureLine)

        val aospInsetWithPill = zeroInsetWithPill.copy(navHideStrategy = NavHideStrategy.AOSP_GESTURAL_INSET)
        assertFalse(aospInsetWithPill.effectiveHideSystemGestureLine)
    }

    @Test
    fun navBarGuardExpectedForceFsgMatchesFallbackWithoutShizuku() {
        assertEquals(0, NavBarGuard.expectedForceFsgValue(NavHideStrategy.AOSP_GESTURAL_INSET, hasShizuku = true))
        assertEquals(1, NavBarGuard.expectedForceFsgValue(NavHideStrategy.AOSP_GESTURAL_INSET, hasShizuku = false))
        assertEquals(1, NavBarGuard.expectedForceFsgValue(NavHideStrategy.HYPEROS_FSG_ZERO_INSET, hasShizuku = true))
        assertEquals(1, NavBarGuard.expectedForceFsgValue(NavHideStrategy.HYPEROS_FSG_ZERO_INSET, hasShizuku = false))
    }

    @Test
    fun packageNameSanitizerBlocksShellInjection() {
        assertTrue(HyperFlowAccessibilityService.isSafePackageName("org.telegram.messenger"))
        assertTrue(HyperFlowAccessibilityService.isSafePackageName("com.example.app_1"))
        assertFalse(HyperFlowAccessibilityService.isSafePackageName("com.bad;rm -rf /"))
        assertFalse(HyperFlowAccessibilityService.isSafePackageName("com.bad\$(id)"))
        assertFalse(HyperFlowAccessibilityService.isSafePackageName(""))
    }

    @Test
    fun recentAppTrackerEvictsShortTransientPopupsAndAllLaunchers() {
        val tracker = RecentAppTracker(selfPackage = "io.github.kerneldroid.hyperflow", minDwellMs = 800L)
        val launchers = setOf("app.lawnchair.nightly", "com.teslacoilsw.launcher")
        tracker.recordForegroundPackage("com.app.one", "app.lawnchair.nightly", 1000L, launchers)
        tracker.recordForegroundPackage("com.teslacoilsw.launcher", "app.lawnchair.nightly", 2500L, launchers)
        tracker.recordForegroundPackage("com.app.two", "app.lawnchair.nightly", 3000L, launchers)
        // Brief 200ms 2FA popup that shouldn't stay in history once user returns
        tracker.recordForegroundPackage("com.transient.otp", "app.lawnchair.nightly", 5000L, launchers)
        tracker.recordForegroundPackage("com.app.two", "app.lawnchair.nightly", 5200L, launchers)

        assertEquals(listOf("com.app.two", "com.app.one"), tracker.snapshot())
    }
}
