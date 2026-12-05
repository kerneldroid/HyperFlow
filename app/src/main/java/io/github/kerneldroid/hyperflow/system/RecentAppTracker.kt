package io.github.kerneldroid.hyperflow.system

/**
 * Tracks recently active user applications in-memory so horizontal bottom-pill swipes can step
 * bidirectionally across open apps (older / newer). Supports minimum foreground dwell filtering
 * (preventing transient 2FA/autofill popups from polluting the stack), exclusion of all installed
 * HOME launchers, and optional sync with system visible recent tasks via Shizuku.
 */
class RecentAppTracker(
    private val selfPackage: String,
    private val maxEntries: Int = 8,
    private val sessionWindowMs: Long = 6000L,
    private val switchArrivalGraceMs: Long = 1400L,
    private val minDwellMs: Long = 800L
) {
    enum class SwitchDirection {
        OLDER,
        NEWER
    }

    private val recentPackages = ArrayDeque<String>()
    private var cursorIndex = 0
    private var lastSwitchMs = 0L
    private var pendingTargetPackage: String? = null
    private var pendingTargetExpiresMs = 0L

    private var activeCandidatePackage: String? = null
    private var activeCandidateSinceMs: Long = 0L

    @Synchronized
    fun recordForegroundPackage(
        packageName: String?,
        targetLauncherPackage: String,
        nowMs: Long,
        excludedLaunchers: Set<String> = emptySet()
    ) {
        val pkg = packageName?.trim().orEmpty()
        if (pkg.isEmpty() || shouldIgnorePackage(pkg, targetLauncherPackage, excludedLaunchers)) return

        // Ignore the expected arrival event triggered by our own directional switch so the
        // user can keep swiping left/right across the current recents session.
        if (pkg == pendingTargetPackage && nowMs <= pendingTargetExpiresMs) {
            pendingTargetPackage = null
            pendingTargetExpiresMs = 0L
            activeCandidatePackage = pkg
            activeCandidateSinceMs = nowMs
            return
        }

        // If a previous foreground package was only visible briefly (< minDwellMs), evict it
        // as a transient popup (e.g., 2FA / autofill / share sheet) when another app takes focus.
        val prev = activeCandidatePackage
        val prevStart = activeCandidateSinceMs
        if (prev != null && prev != pkg && recentPackages.size >= 2) {
            val prevDwell = nowMs - prevStart
            if (prevDwell in 0 until minDwellMs) {
                recentPackages.remove(prev)
            }
        }

        activeCandidatePackage = pkg
        activeCandidateSinceMs = nowMs

        if (recentPackages.firstOrNull() == pkg) {
            if (nowMs - lastSwitchMs > sessionWindowMs) {
                cursorIndex = 0
            }
            return
        }

        promoteLocked(pkg)
        cursorIndex = 0
        pendingTargetPackage = null
        pendingTargetExpiresMs = 0L
    }

    /**
     * Synchronizes the in-memory stack with real visible tasks from IActivityTaskManager.getRecentTasks
     * (filtering out dismissed/excluded tasks and all HOME launchers).
     */
    @Synchronized
    fun syncFromVisibleTasks(
        visiblePackages: List<String>,
        targetLauncherPackage: String,
        excludedLaunchers: Set<String> = emptySet()
    ) {
        val filtered = visiblePackages.filter { pkg ->
            pkg.isNotBlank() && !shouldIgnorePackage(pkg, targetLauncherPackage, excludedLaunchers)
        }.take(maxEntries)
        if (filtered.isEmpty()) return

        recentPackages.clear()
        for (pkg in filtered) {
            recentPackages.addLast(pkg)
        }
        cursorIndex = cursorIndex.coerceIn(0, (recentPackages.size - 1).coerceAtLeast(0))
    }

    private fun promoteLocked(pkg: String) {
        recentPackages.remove(pkg)
        recentPackages.addFirst(pkg)
        while (recentPackages.size > maxEntries) {
            recentPackages.removeLast()
        }
    }

    @Synchronized
    fun resolveSwitchTarget(direction: SwitchDirection, nowMs: Long): String? {
        if (recentPackages.size < 2) return null

        if (lastSwitchMs == 0L || nowMs - lastSwitchMs > sessionWindowMs) {
            cursorIndex = 0
        }

        val nextIndex = when (direction) {
            SwitchDirection.OLDER -> cursorIndex + 1
            SwitchDirection.NEWER -> cursorIndex - 1
        }
        if (nextIndex !in 0 until recentPackages.size) {
            return null
        }

        cursorIndex = nextIndex
        lastSwitchMs = nowMs
        val target = recentPackages[nextIndex]
        pendingTargetPackage = target
        pendingTargetExpiresMs = nowMs + switchArrivalGraceMs
        return target
    }

    @Synchronized
    fun canSwitch(direction: SwitchDirection, nowMs: Long): Boolean {
        if (recentPackages.size < 2) return false
        val effectiveCursor = if (lastSwitchMs == 0L || nowMs - lastSwitchMs > sessionWindowMs) {
            0
        } else {
            cursorIndex
        }
        return when (direction) {
            SwitchDirection.OLDER -> effectiveCursor + 1 < recentPackages.size
            SwitchDirection.NEWER -> effectiveCursor > 0
        }
    }

    @Synchronized
    fun snapshot(): List<String> = recentPackages.toList()

    @Synchronized
    fun clear() {
        recentPackages.clear()
        cursorIndex = 0
        lastSwitchMs = 0L
        pendingTargetPackage = null
        pendingTargetExpiresMs = 0L
        activeCandidatePackage = null
        activeCandidateSinceMs = 0L
    }

    private fun shouldIgnorePackage(
        pkg: String,
        targetLauncherPackage: String,
        excludedLaunchers: Set<String>
    ): Boolean {
        if (pkg == selfPackage) return true
        if (targetLauncherPackage.isNotBlank() && pkg == targetLauncherPackage) return true
        if (pkg in excludedLaunchers) return true
        if (StockHomeFilter.isStockHyperOsLauncher(pkg)) return true
        if (pkg in IGNORED_SYSTEM_PACKAGES) return true

        val lower = pkg.lowercase()
        return IGNORED_SUBSTRINGS.any { lower.contains(it) }
    }

    companion object {
        private val IGNORED_SYSTEM_PACKAGES = setOf(
            "android",
            "com.android.systemui",
            "com.miui.systemui.plugin",
            "com.android.permissioncontroller",
            "com.google.android.permissioncontroller",
            "com.android.packageinstaller",
            "com.miui.packageinstaller",
            "com.miui.securitycenter",
            "com.xiaomi.xmsf",
            "com.miui.screenrecorder",
            "com.miui.screenshot"
        )

        private val IGNORED_SUBSTRINGS = listOf(
            "inputmethod",
            "keyboard",
            "gboard",
            "swiftkey",
            ".ime"
        )
    }
}
