package io.github.kerneldroid.hyperflow

import io.github.kerneldroid.hyperflow.system.StockHomeFilter
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StockHomeFilterTest {

    @Test
    fun redirectsStockHyperOsHomeActivity() {
        assertTrue(
            StockHomeFilter.shouldRedirectToTarget(
                packageName = "com.miui.home",
                className = "com.miui.home.launcher.Launcher",
                eventLabels = listOf("System launcher"),
                smartRecentsGuard = true
            )
        )
        assertTrue(
            StockHomeFilter.shouldRedirectToTarget(
                packageName = "com.mi.android.globallauncher",
                className = "com.mi.android.globallauncher.Launcher",
                eventLabels = emptyList(),
                smartRecentsGuard = true
            )
        )
    }

    @Test
    fun blocksRedirectWhenLocalizedRecentsIsOpen() {
        assertFalse(
            StockHomeFilter.shouldRedirectToTarget(
                packageName = "com.miui.home",
                className = "com.miui.home.launcher.Launcher",
                eventLabels = listOf("Recent apps"),
                smartRecentsGuard = true
            )
        )
        assertFalse(
            StockHomeFilter.shouldRedirectToTarget(
                packageName = "com.miui.home",
                className = "com.miui.home.launcher.Launcher",
                eventLabels = listOf("Недавние приложения"),
                smartRecentsGuard = true
            )
        )
        assertFalse(
            StockHomeFilter.shouldRedirectToTarget(
                packageName = "com.miui.home",
                className = "com.miui.home.launcher.Launcher",
                eventLabels = listOf("最近任务"),
                smartRecentsGuard = true
            )
        )
    }

    @Test
    fun blocksRedirectForSystemDialogsAndFolders() {
        assertFalse(
            StockHomeFilter.shouldRedirectToTarget(
                packageName = "com.miui.home",
                className = "com.miui.home.launcher.uninstall.DeleteDialog",
                eventLabels = emptyList(),
                smartRecentsGuard = true
            )
        )
        assertFalse(
            StockHomeFilter.shouldRedirectToTarget(
                packageName = "com.miui.home",
                className = "com.miui.home.launcher.WidgetPickerActivity",
                eventLabels = emptyList(),
                smartRecentsGuard = true
            )
        )
    }

    @Test
    fun ignoresThirdPartyAppsAndLaunchers() {
        assertFalse(
            StockHomeFilter.shouldRedirectToTarget(
                packageName = "bitpit.launcher",
                className = "bitpit.launcher.Launcher",
                eventLabels = emptyList(),
                smartRecentsGuard = true
            )
        )
    }
}
