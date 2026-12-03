package io.github.kerneldroid.hyperflow.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import io.github.kerneldroid.hyperflow.data.AppThemeMode
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

@Composable
fun HyperFlowTheme(
    themeMode: AppThemeMode,
    content: @Composable () -> Unit
) {
    val colorSchemeMode = when (themeMode) {
        AppThemeMode.MONET_SYSTEM -> ColorSchemeMode.MonetSystem
        AppThemeMode.MONET_LIGHT -> ColorSchemeMode.MonetLight
        AppThemeMode.MONET_DARK -> ColorSchemeMode.MonetDark
        AppThemeMode.SYSTEM -> ColorSchemeMode.System
        AppThemeMode.LIGHT -> ColorSchemeMode.Light
        AppThemeMode.DARK -> ColorSchemeMode.Dark
    }
    val controller = remember(colorSchemeMode) {
        ThemeController(colorSchemeMode = colorSchemeMode)
    }
    MiuixTheme(
        controller = controller,
        content = content
    )
}
