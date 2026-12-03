package io.github.kerneldroid.hyperflow

import io.github.kerneldroid.hyperflow.system.CircleToSearchLauncher
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CircleToSearchParcelTest {

    @Test
    fun acceptsOnlyCleanZeroStatusParcel() {
        assertTrue(CircleToSearchLauncher.isCleanBinderParcel("Result: Parcel(00000000    '....')"))
        assertFalse(CircleToSearchLauncher.isCleanBinderParcel(null))
        assertFalse(CircleToSearchLauncher.isCleanBinderParcel(""))
        assertFalse(CircleToSearchLauncher.isCleanBinderParcel("Result: Parcel(fffffffe    'SecurityException')"))
        assertFalse(CircleToSearchLauncher.isCleanBinderParcel("Error: Permission Denial"))
        assertFalse(CircleToSearchLauncher.isCleanBinderParcel("Service contextual_search not found"))
        assertFalse(CircleToSearchLauncher.isCleanBinderParcel("OK"))
    }
}
