package io.github.kerneldroid.hyperflow

import io.github.kerneldroid.hyperflow.data.AppThemeMode
import io.github.kerneldroid.hyperflow.data.BypassMode
import io.github.kerneldroid.hyperflow.data.CircleToSearchBinding
import io.github.kerneldroid.hyperflow.data.HyperFlowConfig
import io.github.kerneldroid.hyperflow.data.NavHideStrategy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HyperFlowConfigEnumTest {

    @Test
    fun roundTripsAllConfigEnumsAndFallbacks() {
        BypassMode.entries.forEach { assertEquals(it, BypassMode.fromId(it.id)) }
        NavHideStrategy.entries.forEach { assertEquals(it, NavHideStrategy.fromId(it.id)) }
        CircleToSearchBinding.entries.forEach { assertEquals(it, CircleToSearchBinding.fromId(it.id)) }
        AppThemeMode.entries.forEach { assertEquals(it, AppThemeMode.fromId(it.id)) }

        assertEquals(BypassMode.EDGE_GESTURES, BypassMode.fromId("unknown"))
        assertEquals(NavHideStrategy.AOSP_GESTURAL_INSET, NavHideStrategy.fromId(null))
        assertEquals(CircleToSearchBinding.BOTTOM_HOLD, CircleToSearchBinding.fromId(""))
        assertEquals(AppThemeMode.MONET_SYSTEM, AppThemeMode.fromId("invalid"))
    }

    @Test
    fun verifiesSafeConfigDefaults() {
        val cfg = HyperFlowConfig()
        assertTrue(cfg.enabled)
        assertFalse(cfg.showTouchZonesDebug)
        assertEquals(BypassMode.EDGE_GESTURES, cfg.bypassMode)
        assertEquals(NavHideStrategy.AOSP_GESTURAL_INSET, cfg.navHideStrategy)
    }
}
