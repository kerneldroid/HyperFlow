package io.github.kerneldroid.hyperflow.system

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.pm.LauncherApps
import android.graphics.Rect
import android.os.SystemClock
import android.os.UserManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.Normalizer
import java.util.Locale
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.min

/**
 * Normalizes launcher icon labels and strips notification badges, prediction prefixes, and
 * work-profile tags so packageName -> Home screen icon matching works across locales.
 */
object LabelNormalizer {
    private val INVISIBLE_CHARS = Regex("[\\u200B-\\u200F\\u202A-\\u202E\\u2060-\\u2069\\u00AD]")
    private val MULTI_SPACE = Regex("\\s+")
    private val DELIMITERS = charArrayOf(',', '·', '•', '(', '[', '–', '—')

    fun normalize(raw: String): String {
        val nfkc = Normalizer.normalize(raw, Normalizer.Form.NFKC)
        return nfkc
            .replace(INVISIBLE_CHARS, "")
            .trim()
            .lowercase(Locale.ROOT)
            .replace(MULTI_SPACE, " ")
    }

    fun matchIconTarget(
        candidates: List<String>,
        byExactLabel: Map<String, IndexedIcon>,
        allTargets: List<IndexedIcon>
    ): IndexedIcon? {
        if (candidates.isEmpty()) return null

        // Stage 1: O(1) exact match
        for (cand in candidates) {
            byExactLabel[cand]?.let { return it }
        }

        // Stage 2 & 3: Delimiter segment match (e.g. "messaging, 2 notifications" or "predicted app: chrome")
        for (target in allTargets) {
            if (target.isFolder) continue
            val norm = target.normalizedLabel

            val delimIdx = norm.indexOfAny(DELIMITERS)
            if (delimIdx > 0) {
                val head = norm.substring(0, delimIdx).trim()
                if (head in candidates) return target
            }

            val colonIdx = norm.indexOf(':')
            if (colonIdx in 1 until norm.length - 1) {
                val tail = norm.substring(colonIdx + 1).trim()
                val tailClean = tail.indexOfAny(DELIMITERS).let {
                    if (it > 0) tail.substring(0, it).trim() else tail
                }
                if (tailClean in candidates) return target
            }
        }

        // Stage 4: Longest word-boundary prefix match
        val sortedCandidates = candidates.sortedByDescending { it.length }
        for (cand in sortedCandidates) {
            if (cand.length < 2) continue
            for (target in allTargets) {
                if (target.isFolder) continue
                val norm = target.normalizedLabel
                if (norm.startsWith(cand)) {
                    val nextChar = norm.getOrNull(cand.length)
                    if (nextChar == null || !nextChar.isLetterOrDigit()) {
                        return target
                    }
                }
            }
        }
        return null
    }
}

data class IndexedIcon(
    val normalizedLabel: String,
    val rawLabel: String,
    val cellBounds: Rect,
    val iconBounds: Rect,
    val isDock: Boolean,
    val isFolder: Boolean
)

data class LauncherIconSnapshot(
    val launcherPackage: String,
    val timestampMs: Long,
    val byExactLabel: Map<String, IndexedIcon>,
    val allTargets: List<IndexedIcon>
)

/**
 * Zero-jank Home-screen icon indexer for third-party launchers (Lawnchair, Nova, Niagara, Smart).
 * Pre-scans visible launcher icon nodes on a background worker when the launcher is idle and
 * publishes an immutable snapshot for O(1) lookup on app close.
 */
class LauncherIconIndexer(
    private val service: AccessibilityService,
    private val scope: CoroutineScope
) {
    private val snapshot = AtomicReference<LauncherIconSnapshot?>(null)

    @Volatile
    private var labelsByPackage: Map<String, List<String>> = emptyMap()

    @Volatile
    private var lastScanTimeMs = 0L

    @Volatile
    private var pendingScanJob: Job? = null

    fun rebuildPackageLabels(context: Context) {
        scope.launch(Dispatchers.IO) {
            val map = HashMap<String, LinkedHashSet<String>>(128)
            val pm = context.packageManager
            val launcherApps = context.getSystemService(LauncherApps::class.java)
            val userManager = context.getSystemService(UserManager::class.java)
            if (launcherApps != null && userManager != null) {
                runCatching {
                    for (profile in userManager.userProfiles) {
                        val activities = launcherApps.getActivityList(null, profile)
                        for (info in activities) {
                            val pkg = info.componentName.packageName
                            val set = map.getOrPut(pkg) { LinkedHashSet(2) }
                            val actLabel = LabelNormalizer.normalize(info.label.toString())
                            if (actLabel.isNotEmpty()) set.add(actLabel)
                            val appLabel = LabelNormalizer.normalize(info.applicationInfo.loadLabel(pm).toString())
                            if (appLabel.isNotEmpty()) set.add(appLabel)
                        }
                    }
                }
            }
            labelsByPackage = map.mapValues { it.value.toList() }
        }
    }

    fun onLauncherVisibleOrChanged(launcherPkg: String, eventType: Int, contentChangeTypes: Int) {
        if (launcherPkg.isBlank()) return
        if (eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) {
            val structuralMask = AccessibilityEvent.CONTENT_CHANGE_TYPE_SUBTREE or
                AccessibilityEvent.CONTENT_CHANGE_TYPE_PANE_APPEARED or
                AccessibilityEvent.CONTENT_CHANGE_TYPE_PANE_DISAPPEARED
            if ((contentChangeTypes and structuralMask) == 0) return
        }
        scheduleDebouncedScan(launcherPkg)
    }

    fun onLeftLauncher() {
        pendingScanJob?.cancel()
        pendingScanJob = null
    }

    fun resolveIconForPackage(packageName: String?): IconBoundsTracker.IconTarget? {
        if (packageName.isNullOrBlank()) return null
        val snap = snapshot.get() ?: return null
        val candidates = labelsByPackage[packageName] ?: return null
        val matched = LabelNormalizer.matchIconTarget(candidates, snap.byExactLabel, snap.allTargets)
            ?: return null
        val r = matched.iconBounds
        return IconBoundsTracker.IconTarget(
            centerX = r.exactCenterX(),
            centerY = r.exactCenterY(),
            width = r.width().toFloat(),
            height = r.height().toFloat()
        )
    }

    fun clear() {
        pendingScanJob?.cancel()
        pendingScanJob = null
        snapshot.set(null)
    }

    private fun scheduleDebouncedScan(launcherPkg: String) {
        pendingScanJob?.cancel()
        pendingScanJob = scope.launch(Dispatchers.Default) {
            val elapsed = SystemClock.uptimeMillis() - lastScanTimeMs
            val waitMs = maxOf(DEBOUNCE_MS, MIN_SCAN_GAP_MS - elapsed)
            delay(waitMs)
            val root = findLauncherRoot(launcherPkg) ?: return@launch
            val built = scanTree(root, launcherPkg)
            if (built.allTargets.isNotEmpty()) {
                snapshot.set(built)
            }
            lastScanTimeMs = SystemClock.uptimeMillis()
        }
    }

    private fun findLauncherRoot(launcherPkg: String): AccessibilityNodeInfo? {
        val active = runCatching { service.rootInActiveWindow }.getOrNull()
        if (active?.packageName?.toString() == launcherPkg) return active

        return runCatching {
            service.windows.firstOrNull { w ->
                w.type == AccessibilityWindowInfo.TYPE_APPLICATION &&
                    w.root?.packageName?.toString() == launcherPkg
            }?.root
        }.getOrNull()
    }

    private fun scanTree(root: AccessibilityNodeInfo, launcherPkg: String): LauncherIconSnapshot {
        val metrics = service.resources.displayMetrics
        val screenW = metrics.widthPixels
        val screenH = metrics.heightPixels
        val density = metrics.density
        val isNiagara = launcherPkg.contains("niagara", ignoreCase = true)

        val exactMap = HashMap<String, IndexedIcon>(48)
        val targets = ArrayList<IndexedIcon>(48)
        val stack = ArrayDeque<AccessibilityNodeInfo>(64)
        val scratchRect = Rect()

        stack.addLast(root)
        while (stack.isNotEmpty()) {
            val node = stack.removeLast()
            if (!node.isVisibleToUser) continue

            val cls = node.className?.toString().orEmpty()
            val resId = node.viewIdResourceName.orEmpty()

            if (node.packageName?.toString() != launcherPkg) continue
            if (PRUNE_CLASS_TOKENS.any { cls.contains(it, ignoreCase = true) }) continue
            if (resId.isNotEmpty() && PRUNE_ID_TOKENS.any { resId.contains(it, ignoreCase = true) }) continue

            node.getBoundsInScreen(scratchRect)
            if (scratchRect.isEmpty) continue

            // Ignore adjacent off-screen PagedView pages
            if (scratchRect.right <= 0 || scratchRect.left >= screenW ||
                scratchRect.bottom <= 0 || scratchRect.top >= screenH
            ) continue

            val isFolderIcon = cls.contains("FolderIcon", ignoreCase = true) ||
                resId.contains("folder_icon", ignoreCase = true)
            val isCandidate = node.isClickable && (
                node.childCount == 0 ||
                    isFolderIcon ||
                    (isNiagara && node.childCount <= 3)
                )

            if (isCandidate && passesGeometryFilter(scratchRect, density, isNiagara)) {
                val rawText = node.text?.toString()?.trim().takeUnless { it.isNullOrEmpty() }
                    ?: extractChildText(node)
                    ?: node.contentDescription?.toString()?.trim()

                if (!rawText.isNullOrEmpty() && !isSystemControlLabel(rawText)) {
                    val cellRect = Rect(scratchRect)
                    val isDock = cellRect.centerY() > (screenH * 0.80f)
                    val hasVisibleText = !node.text.isNullOrBlank()
                    val visualRect = estimateIconRect(cellRect, hasVisibleText, isDock, isNiagara, density)
                    val normalized = LabelNormalizer.normalize(rawText)

                    val indexed = IndexedIcon(
                        normalizedLabel = normalized,
                        rawLabel = rawText,
                        cellBounds = cellRect,
                        iconBounds = visualRect,
                        isDock = isDock,
                        isFolder = isFolderIcon
                    )
                    targets.add(indexed)
                    if (!isFolderIcon) {
                        exactMap.putIfAbsent(normalized, indexed)
                    }
                    continue
                }
            }

            for (i in node.childCount - 1 downTo 0) {
                node.getChild(i)?.let { stack.addLast(it) }
            }
        }

        return LauncherIconSnapshot(
            launcherPackage = launcherPkg,
            timestampMs = SystemClock.uptimeMillis(),
            byExactLabel = exactMap,
            allTargets = targets
        )
    }

    private fun passesGeometryFilter(r: Rect, density: Float, isNiagara: Boolean): Boolean {
        val wDp = r.width() / density
        val hDp = r.height() / density
        return if (isNiagara) {
            wDp >= 120f && hDp in 36f..96f
        } else {
            wDp in 36f..145f && hDp in 36f..175f
        }
    }

    private fun extractChildText(node: AccessibilityNodeInfo): String? {
        for (i in 0 until node.childCount) {
            val t = node.getChild(i)?.text?.toString()?.trim()
            if (!t.isNullOrEmpty()) return t
        }
        return null
    }

    private fun isSystemControlLabel(label: String): Boolean {
        val lower = label.lowercase(Locale.ROOT)
        return lower == "all apps" || lower == "apps list" || lower == "search" || lower == "voice search"
    }

    companion object {
        private const val DEBOUNCE_MS = 180L
        private const val MIN_SCAN_GAP_MS = 320L

        private val PRUNE_CLASS_TOKENS = arrayOf(
            "AppWidgetHostView", "EditText", "WebView", "Smartspace"
        )
        private val PRUNE_ID_TOKENS = arrayOf(
            "search_container", "qsb", "smartspace", "search_box", "scrubber", "alphabet"
        )

        /**
         * Converts a full BubbleTextView cell Rect into the approximate square visual icon Rect.
         */
        fun estimateIconRect(
            cell: Rect,
            hasVisibleText: Boolean,
            isDock: Boolean,
            isNiagara: Boolean,
            density: Float
        ): Rect {
            if (isNiagara && cell.width() > cell.height() * 2) {
                val size = (cell.height() * 0.76f).toInt()
                val inset = (16f * density).toInt()
                val top = cell.centerY() - size / 2
                return Rect(cell.left + inset, top, cell.left + inset + size, top + size)
            }

            if (isDock || !hasVisibleText) {
                val side = (min(cell.width(), cell.height()) * 0.78f).toInt()
                val cx = cell.centerX()
                val cy = cell.centerY()
                return Rect(cx - side / 2, cy - side / 2, cx + side / 2, cy + side / 2)
            }

            // Standard Launcher3/Lawnchair BubbleTextView: icon sits in upper ~68% above text label.
            val side = min(cell.width() * 0.72f, cell.height() * 0.60f).toInt()
            val cx = cell.centerX()
            val topPad = ((cell.height() * 0.66f - side) / 2f).toInt().coerceAtLeast((4f * density).toInt())
            val top = cell.top + topPad
            return Rect(cx - side / 2, top, cx + side / 2, top + side)
        }
    }
}
