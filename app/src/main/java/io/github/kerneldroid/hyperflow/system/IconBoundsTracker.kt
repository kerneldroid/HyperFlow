package io.github.kerneldroid.hyperflow.system

/**
 * Correlates recent icon clicks on a third-party launcher with the next foreground package
 * so app-close RemoteTransitions can shrink windows back into their icon coordinates.
 */
class IconBoundsTracker(
    private val selfPackage: String,
    private val correlationWindowMs: Long = 1400L,
    private val maxEntries: Int = 64
) {
    data class IconTarget(
        val centerX: Float,
        val centerY: Float,
        val width: Float,
        val height: Float
    )

    private data class PendingClick(
        val target: IconTarget,
        val timestampMs: Long
    )

    private val lock = Any()
    private val targets = LinkedHashMap<String, IconTarget>(maxEntries + 1, 0.75f, true)
    private var pendingClick: PendingClick? = null
    private var currentForegroundPackage: String? = null

    fun recordLauncherIconClick(
        centerX: Float,
        centerY: Float,
        width: Float,
        height: Float,
        nowMs: Long
    ) {
        if (width <= 0f || height <= 0f) return
        synchronized(lock) {
            pendingClick = PendingClick(
                target = IconTarget(centerX, centerY, width, height),
                timestampMs = nowMs
            )
        }
    }

    fun onForegroundPackageChanged(
        packageName: String,
        targetLauncherPackage: String,
        nowMs: Long
    ) {
        if (packageName.isBlank()) return
        synchronized(lock) {
            if (isIgnoredSystemPackage(packageName)) return
            if (packageName == targetLauncherPackage || StockHomeFilter.isStockHyperOsLauncher(packageName)) {
                currentForegroundPackage = packageName
                return
            }
            currentForegroundPackage = packageName
            val pending = pendingClick ?: return
            if (nowMs - pending.timestampMs in 0..correlationWindowMs) {
                targets[packageName] = pending.target
                if (targets.size > maxEntries) {
                    val eldestKey = targets.entries.firstOrNull()?.key
                    if (eldestKey != null) targets.remove(eldestKey)
                }
            }
            pendingClick = null
        }
    }

    fun getCurrentForegroundPackage(): String? {
        synchronized(lock) {
            return currentForegroundPackage
        }
    }

    fun isOnLauncher(targetLauncherPackage: String): Boolean {
        synchronized(lock) {
            val pkg = currentForegroundPackage ?: return false
            return (targetLauncherPackage.isNotBlank() && pkg == targetLauncherPackage) ||
                StockHomeFilter.isStockHyperOsLauncher(pkg)
        }
    }

    fun getCurrentForegroundTarget(): IconTarget? {
        synchronized(lock) {
            val pkg = currentForegroundPackage ?: return null
            return targets[pkg]
        }
    }

    fun getTargetForPackage(packageName: String): IconTarget? {
        synchronized(lock) {
            return targets[packageName]
        }
    }

    fun clear() {
        synchronized(lock) {
            targets.clear()
            pendingClick = null
            currentForegroundPackage = null
        }
    }

    private fun isIgnoredSystemPackage(pkg: String): Boolean {
        return pkg == selfPackage ||
            pkg == "com.android.systemui" ||
            pkg == "android" ||
            pkg == "com.miui.securitycenter" ||
            pkg.contains("inputmethod") ||
            pkg.contains("keyboard")
    }
}
