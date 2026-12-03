package io.github.kerneldroid.hyperflow.system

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
