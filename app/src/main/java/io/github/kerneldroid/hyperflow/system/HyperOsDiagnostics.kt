package io.github.kerneldroid.hyperflow.system

import android.Manifest
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import io.github.kerneldroid.hyperflow.BuildConfig
import io.github.kerneldroid.hyperflow.data.HyperFlowConfig
import io.github.kerneldroid.hyperflow.service.HyperFlowAccessibilityService
import io.github.kerneldroid.hyperflow.shizuku.ShizukuNavController
import io.github.kerneldroid.hyperflow.shizuku.ShizukuStatus

data class LauncherAppInfo(
    val packageName: String,
    val label: String,
    val activityName: String
)

enum class AccessibilityServiceState {
    RUNNING,
    BOUND_NOT_RUNNING,
    ENABLED_IN_SETTINGS_BUT_DEAD,
    DISABLED
}

enum class CircleToSearchAvailability {
    READY_SYSTEM,
    READY_HELPER,
    NEEDS_DEFAULT_ASSISTANT,
    GOOGLE_NOT_INSTALLED
}

data class CircleToSearchStatus(
    val availability: CircleToSearchAvailability,
    val googleAppInstalled: Boolean,
    val hasContextualSearchFeature: Boolean,
    val googleIsDefaultAssistant: Boolean,
    val mictsInstalled: Boolean
)

data class HyperOsStateSnapshot(
    val defaultHomePackage: String?,
    val defaultHomeLabel: String?,
    val forceFsgNavBar: Int?,
    val navigationMode: Int?,
    val hideGestureLine: Int?,
    val accessibilityEnabled: Boolean,
    val accessibilityState: AccessibilityServiceState = if (accessibilityEnabled) {
        AccessibilityServiceState.RUNNING
    } else {
        AccessibilityServiceState.DISABLED
    },
    val writeSecureSettingsGranted: Boolean,
    val batteryOptimizationIgnored: Boolean,
    val shizukuStatus: ShizukuStatus,
    val privilegeBackendName: String,
    val circleToSearch: CircleToSearchStatus
)

object HyperOsDiagnostics {

    const val GOOGLE_APP_PACKAGE = "com.google.android.googlequicksearchbox"
    const val MICTS_PACKAGE = "com.parallelc.micts"
    private const val FEATURE_CONTEXTUAL_SEARCH = "com.google.android.feature.CONTEXTUAL_SEARCH"

    val STOCK_HYPEROS_LAUNCHERS: Set<String> = StockHomeFilter.STOCK_HYPEROS_LAUNCHERS

    private val EXCLUDED_PACKAGES: Set<String> = STOCK_HYPEROS_LAUNCHERS + setOf(
        "com.android.settings",
        "com.miui.securitycenter",
        "com.android.provision"
    )

    private val NIGHTZUKU_PACKAGES = listOf(
        "kerneldroid.nightzuku",
        "io.github.kerneldroid.nightzuku"
    )

    fun isPackageInstalled(context: Context, packageName: String): Boolean {
        return runCatching {
            context.packageManager.getPackageInfo(packageName, 0)
            true
        }.getOrDefault(false)
    }

    fun getPrivilegeBackendName(context: Context): String {
        val hasNightzuku = NIGHTZUKU_PACKAGES.any { isPackageInstalled(context, it) }
        return if (hasNightzuku) "Nightzuku" else "Shizuku"
    }

    fun readCircleToSearchStatus(context: Context): CircleToSearchStatus {
        val pm = context.packageManager
        val cr = context.contentResolver
        val googleInstalled = isPackageInstalled(context, GOOGLE_APP_PACKAGE)
        val mictsInstalled = isPackageInstalled(context, MICTS_PACKAGE)
        val hasFeature = runCatching { pm.hasSystemFeature(FEATURE_CONTEXTUAL_SEARCH) }.getOrDefault(false)

        val assistant = runCatching { Settings.Secure.getString(cr, "assistant") }.getOrNull().orEmpty()
        val voiceService = runCatching {
            Settings.Secure.getString(cr, "voice_interaction_service")
        }.getOrNull().orEmpty()
        val googleIsDefault = assistant.contains(GOOGLE_APP_PACKAGE) ||
            voiceService.contains(GOOGLE_APP_PACKAGE)

        val availability = when {
            !googleInstalled && !mictsInstalled -> CircleToSearchAvailability.GOOGLE_NOT_INSTALLED
            mictsInstalled && googleIsDefault -> CircleToSearchAvailability.READY_HELPER
            !googleIsDefault -> CircleToSearchAvailability.NEEDS_DEFAULT_ASSISTANT
            else -> CircleToSearchAvailability.READY_SYSTEM
        }

        return CircleToSearchStatus(
            availability = availability,
            googleAppInstalled = googleInstalled,
            hasContextualSearchFeature = hasFeature,
            googleIsDefaultAssistant = googleIsDefault,
            mictsInstalled = mictsInstalled
        )
    }

    fun getInstalledThirdPartyLaunchers(context: Context): List<LauncherAppInfo> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val resolved = pm.queryIntentActivities(intent, PackageManager.MATCH_ALL)
        return resolved
            .mapNotNull { info ->
                val activityInfo = info.activityInfo ?: return@mapNotNull null
                val pkg = activityInfo.packageName ?: return@mapNotNull null
                if (pkg in EXCLUDED_PACKAGES || pkg == context.packageName) return@mapNotNull null
                val label = info.loadLabel(pm).toString().takeIf { it.isNotBlank() } ?: pkg
                LauncherAppInfo(
                    packageName = pkg,
                    label = label,
                    activityName = activityInfo.name
                )
            }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase() }
    }

    fun getAllInstalledHomePackages(context: Context): Set<String> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        return runCatching {
            pm.queryIntentActivities(intent, PackageManager.MATCH_ALL)
                .mapNotNull { it.activityInfo?.packageName }
                .filter { it.isNotBlank() && it != "android" }
                .toSet()
        }.getOrDefault(STOCK_HYPEROS_LAUNCHERS)
    }

    fun getDefaultHome(context: Context): Pair<String?, String?> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val resolved = pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
        val pkg = resolved?.activityInfo?.packageName
        if (pkg.isNullOrBlank() || pkg == "android") return null to null
        val label = resolved.loadLabel(pm).toString().takeIf { it.isNotBlank() } ?: pkg
        return pkg to label
    }

    /**
     * Three-level Accessibility service verification:
     * 1. Live in-process flag (HyperFlowAccessibilityService.isRunning)
     * 2. AccessibilityManager bound enabled services list
     * 3. Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES string
     */
    fun readAccessibilityState(context: Context): AccessibilityServiceState {
        val expected = ComponentName(context, HyperFlowAccessibilityService::class.java)
        val isLive = HyperFlowAccessibilityService.isRunning

        val am = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
        val boundInManager = am?.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
            ?.any {
                it.resolveInfo?.serviceInfo?.let { si ->
                    si.packageName == expected.packageName && si.name == expected.className
                } == true
            } == true

        val flat = runCatching {
            Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            )
        }.getOrNull().orEmpty()
        val presentInSettings = flat.split(':').any { entry ->
            ComponentName.unflattenFromString(entry) == expected
        }

        return when {
            isLive && (boundInManager || presentInSettings) -> AccessibilityServiceState.RUNNING
            boundInManager -> AccessibilityServiceState.BOUND_NOT_RUNNING
            presentInSettings -> AccessibilityServiceState.ENABLED_IN_SETTINGS_BUT_DEAD
            else -> AccessibilityServiceState.DISABLED
        }
    }

    fun isAccessibilityServiceEnabled(context: Context): Boolean {
        val state = readAccessibilityState(context)
        return state == AccessibilityServiceState.RUNNING ||
            state == AccessibilityServiceState.BOUND_NOT_RUNNING
    }

    fun tryRestoreAccessibilityService(context: Context): Boolean {
        return setAccessibilityServiceEnabledSync(context, enabled = true)
    }

    fun setAccessibilityServiceEnabledSync(context: Context, enabled: Boolean): Boolean {
        if (!hasWriteSecureSettings(context)) return false
        return runCatching {
            val cr = context.contentResolver
            val component = ComponentName(context, HyperFlowAccessibilityService::class.java).flattenToString()
            val existing = Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
            val entries = existing.split(':').filter { it.isNotBlank() }.toMutableList()
            if (enabled) {
                if (entries.none { it.equals(component, ignoreCase = true) }) {
                    entries.add(component)
                }
                Settings.Secure.putString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, entries.joinToString(":"))
                Settings.Secure.putInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
            } else {
                entries.removeAll { it.equals(component, ignoreCase = true) }
                Settings.Secure.putString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, entries.joinToString(":"))
            }
            true
        }.getOrDefault(false)
    }

    suspend fun setAccessibilityServiceEnabled(context: Context, enabled: Boolean): Boolean {
        if (setAccessibilityServiceEnabledSync(context, enabled)) return true
        if (ShizukuNavController.getStatus() != ShizukuStatus.AUTHORIZED) return false
        val component = ComponentName(context, HyperFlowAccessibilityService::class.java).flattenToString()
        val existing = runCatching {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
        }.getOrNull().orEmpty()
        val entries = existing.split(':').filter { it.isNotBlank() }.toMutableList()
        if (enabled) {
            if (entries.none { it.equals(component, ignoreCase = true) }) entries.add(component)
        } else {
            entries.removeAll { it.equals(component, ignoreCase = true) }
        }
        val joined = entries.joinToString(":")
        val cmd = if (enabled) {
            "settings put secure enabled_accessibility_services '$joined'; settings put secure accessibility_enabled 1"
        } else {
            "settings put secure enabled_accessibility_services '$joined'"
        }
        val res = ShizukuNavController.runShellExitCode(context, cmd)
        return res.isSuccess && res.getOrNull() == 0
    }

    fun hasWriteSecureSettings(context: Context): Boolean {
        return context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) ==
            PackageManager.PERMISSION_GRANTED
    }

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    fun readSnapshot(context: Context): HyperOsStateSnapshot {
        val cr = context.contentResolver
        val (homePkg, homeLabel) = getDefaultHome(context)
        val forceFsg = runCatching { Settings.Global.getInt(cr, "force_fsg_nav_bar") }.getOrNull()
        val navMode = runCatching { Settings.Secure.getInt(cr, "navigation_mode") }.getOrNull()
        val hideLine = runCatching { Settings.Global.getInt(cr, "hide_gesture_line") }.getOrNull()
        val a11yState = readAccessibilityState(context)
        return HyperOsStateSnapshot(
            defaultHomePackage = homePkg,
            defaultHomeLabel = homeLabel,
            forceFsgNavBar = forceFsg,
            navigationMode = navMode,
            hideGestureLine = hideLine,
            accessibilityEnabled = a11yState == AccessibilityServiceState.RUNNING ||
                a11yState == AccessibilityServiceState.BOUND_NOT_RUNNING,
            accessibilityState = a11yState,
            writeSecureSettingsGranted = hasWriteSecureSettings(context),
            batteryOptimizationIgnored = isIgnoringBatteryOptimizations(context),
            shizukuStatus = ShizukuNavController.getStatus(),
            privilegeBackendName = getPrivilegeBackendName(context),
            circleToSearch = readCircleToSearchStatus(context)
        )
    }

    fun buildDiagnosticReportMarkdown(
        context: Context,
        config: HyperFlowConfig,
        snapshot: HyperOsStateSnapshot,
        safety: SafetyStatusSnapshot,
        remoteTransitionsReady: Boolean
    ): String {
        val homeState = StockHomeFilter.detectDefaultHomeState(context)
        return buildString {
            appendLine("## HyperFlow Diagnostic Report")
            appendLine("- **App**: v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
            appendLine("- **Device / OS**: ${Build.MANUFACTURER} ${Build.MODEL} / Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine("- **Default Home**: ${snapshot.defaultHomePackage ?: "unknown"} ($homeState)")
            appendLine("- **Target Launcher**: ${config.targetLauncherPackage.ifBlank { "unset" }}")
            appendLine("- **Mode / Strategy**: ${config.bypassMode.id} / ${config.navHideStrategy.id}")
            appendLine("- **Accessibility State**: ${snapshot.accessibilityState.name} (isRunning=${HyperFlowAccessibilityService.isRunning})")
            appendLine("- **Privileges**: ${snapshot.privilegeBackendName}=${snapshot.shizukuStatus.name}, WRITE_SECURE_SETTINGS=${snapshot.writeSecureSettingsGranted}")
            appendLine("- **Nav Keys**: force_fsg_nav_bar=${snapshot.forceFsgNavBar}, navigation_mode=${snapshot.navigationMode}, hide_gesture_line=${snapshot.hideGestureLine}")
            appendLine("- **Circle to Search**: ${snapshot.circleToSearch.availability.name}")
            appendLine("- **RemoteTransition Engine**: enabled=${config.shellAnimationsEnabled}, ready=$remoteTransitionsReady")
            appendLine("- **SafetyGuard**: safeMode=${safety.safeModeTripped}, recentCrashes=${safety.recentCrashCount}")
            if (safety.remoteTransitionBlockedReason.isNotBlank()) {
                appendLine("- **RemoteTransition Error**: `${safety.remoteTransitionBlockedReason}`")
            }
            if (safety.lastErrorSummary.isNotBlank()) {
                appendLine("- **Last Recorded Fault**: `${safety.lastErrorSummary}`")
            }
        }
    }

    fun launchTargetLauncher(context: Context, packageName: String): Boolean {
        if (packageName.isBlank()) return false
        val pm = context.packageManager
        val homeIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            setPackage(packageName)
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED or
                    Intent.FLAG_ACTIVITY_NO_ANIMATION
            )
        }
        val canResolveHome = pm.resolveActivity(homeIntent, PackageManager.MATCH_DEFAULT_ONLY) != null
        val finalIntent = if (canResolveHome) {
            homeIntent
        } else {
            pm.getLaunchIntentForPackage(packageName)?.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
            } ?: return false
        }
        return runCatching {
            context.startActivity(finalIntent)
            true
        }.getOrDefault(false)
    }

    fun openAccessibilitySettings(context: Context) {
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
    }

    fun openAppDetailsSettings(context: Context) {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", context.packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
    }

    fun openDefaultHomeSettings(context: Context) {
        val intent = Intent(Settings.ACTION_HOME_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
    }

    fun openHyperOsNavigationSettings(context: Context) {
        val miuiNav = Intent("com.miui.home.action.navigation_bar_type_settings").apply {
            setPackage("com.miui.home")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val openedMiui = runCatching { context.startActivity(miuiNav); true }.getOrDefault(false)
        if (!openedMiui) {
            val aospNav = Intent("com.android.settings.NAVIGATION_MODE_SETTINGS").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val openedAosp = runCatching { context.startActivity(aospNav); true }.getOrDefault(false)
            if (!openedAosp) {
                val fallback = Intent(Settings.ACTION_SETTINGS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                runCatching { context.startActivity(fallback) }
            }
        }
    }

    fun openDefaultAssistantSettings(context: Context) {
        val voiceIntent = Intent(Settings.ACTION_VOICE_INPUT_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val opened = runCatching { context.startActivity(voiceIntent); true }.getOrDefault(false)
        if (!opened) {
            val manageDefaults = Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { context.startActivity(manageDefaults) }
        }
    }

    fun openBatteryOptimizationSettings(context: Context) {
        val requestIntent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
            data = Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val started = runCatching { context.startActivity(requestIntent); true }.getOrDefault(false)
        if (!started) {
            val fallback = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { context.startActivity(fallback) }
        }
    }

    fun openHyperOsAutostartSettings(context: Context) {
        val miuiIntent = Intent().apply {
            component = ComponentName(
                "com.miui.securitycenter",
                "com.miui.permcenter.autostart.AutoStartManagementActivity"
            )
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val opened = runCatching { context.startActivity(miuiIntent); true }.getOrDefault(false)
        if (!opened) {
            openAppDetailsSettings(context)
        }
    }

    fun getAdbGrantCommand(context: Context): String {
        return "adb shell pm grant ${context.packageName} android.permission.WRITE_SECURE_SETTINGS"
    }
}
