package io.github.kerneldroid.hyperflow.system

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build

enum class HomeLauncherState {
    STOCK_OEM,
    THIRD_PARTY,
    UNSET_OR_FALLBACK
}

object StockHomeFilter {

    val STOCK_HYPEROS_LAUNCHERS: Set<String> = setOf(
        "com.miui.home",
        "com.mi.android.globallauncher",
        "com.xiaomi.mihomelauncher"
    )

    private val EXCLUDED_CLASS_KEYWORDS = listOf(
        "recents",
        "overview",
        "dialog",
        "settings",
        "picker",
        "folder",
        "search",
        "minusone",
        "uninstall",
        "edit",
        "shortcut",
        "widget",
        "wallpaper"
    )

    private val RECENTS_TEXT_KEYWORDS = listOf(
        "recents",
        "recent apps",
        "overview",
        "недавние",
        "недавние приложения",
        "最近任务",
        "最近使用"
    )

    fun isStockHyperOsLauncher(packageName: String?): Boolean {
        return packageName != null && packageName in STOCK_HYPEROS_LAUNCHERS
    }

    /**
     * Universal OEM stock-launcher detector (Xiaomi/POCO, Samsung OneUI, Pixel, OnePlus/OPPO,
     * Vivo, Realme, Nothing, Motorola, etc.) with ResolverActivity & FallbackHome false-positive
     * guards.
     */
    fun detectDefaultHomeState(context: Context): HomeLauncherState {
        return runCatching {
            val pm = context.packageManager
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            val resolveInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.resolveActivity(
                    intent,
                    PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong())
                )
            } else {
                @Suppress("DEPRECATION")
                pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
            } ?: return@runCatching HomeLauncherState.UNSET_OR_FALLBACK

            val activityInfo = resolveInfo.activityInfo
                ?: return@runCatching HomeLauncherState.UNSET_OR_FALLBACK
            classifyResolvedHome(
                packageName = activityInfo.packageName,
                activityName = activityInfo.name,
                appFlags = activityInfo.applicationInfo?.flags ?: 0
            )
        }.getOrDefault(HomeLauncherState.UNSET_OR_FALLBACK)
    }

    fun isSystemLauncher(context: Context, packageName: String?): Boolean {
        if (packageName.isNullOrBlank()) return false
        if (isStockHyperOsLauncher(packageName)) return true
        if (packageName == "android" || packageName == "com.android.settings") return false
        return runCatching {
            val pm = context.packageManager
            val appInfo = pm.getApplicationInfo(packageName, 0)
            if (!isSystemAppFlags(appInfo.flags)) return@runCatching false
            val homeIntent = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_HOME)
                setPackage(packageName)
            }
            pm.queryIntentActivities(homeIntent, PackageManager.MATCH_DEFAULT_ONLY).isNotEmpty()
        }.getOrDefault(false)
    }

    /**
     * Pure classification helper for unit tests.
     */
    internal fun classifyResolvedHome(
        packageName: String?,
        activityName: String?,
        appFlags: Int
    ): HomeLauncherState {
        if (packageName.isNullOrBlank()) return HomeLauncherState.UNSET_OR_FALLBACK
        val act = activityName.orEmpty()
        if (packageName == "android" || act.endsWith("ResolverActivity") || act.endsWith("FallbackHome")) {
            return HomeLauncherState.UNSET_OR_FALLBACK
        }
        return if (isSystemAppFlags(appFlags) || isStockHyperOsLauncher(packageName)) {
            HomeLauncherState.STOCK_OEM
        } else {
            HomeLauncherState.THIRD_PARTY
        }
    }

    internal fun isSystemAppFlags(flags: Int): Boolean {
        return (flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0
    }

    fun shouldRedirectToTarget(
        packageName: String?,
        className: String?,
        eventLabels: Collection<String>,
        smartRecentsGuard: Boolean
    ): Boolean {
        if (!isStockHyperOsLauncher(packageName)) return false
        val cls = className.orEmpty().lowercase()

        if (smartRecentsGuard) {
            if (EXCLUDED_CLASS_KEYWORDS.any { cls.contains(it) }) return false
            val combinedLabels = eventLabels.joinToString(" ").lowercase()
            if (RECENTS_TEXT_KEYWORDS.any { combinedLabels.contains(it) }) return false
        }

        if (cls.isBlank()) return true
        return cls.endsWith(".launcher") ||
            cls.contains("miui.home.launcher.launcher") ||
            cls.contains("globallauncher.launcher") ||
            cls == "android.widget.framelayout"
    }
}
