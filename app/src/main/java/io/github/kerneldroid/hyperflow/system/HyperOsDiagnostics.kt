package io.github.kerneldroid.hyperflow.system

import android.Manifest
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import io.github.kerneldroid.hyperflow.service.HyperFlowAccessibilityService
import io.github.kerneldroid.hyperflow.shizuku.ShizukuNavController
import io.github.kerneldroid.hyperflow.shizuku.ShizukuStatus

data class LauncherAppInfo(
    val packageName: String,
    val label: String,
    val activityName: String
)

enum class CircleToSearchAvailability {
    READY_SYSTEM,
    READY_HELPER,
    NEEDS_DEFAULT_ASSISTANT,
    GOOGLE_NOT_INSTALLED,
    NOT_SUPPORTED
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
            hasFeature -> CircleToSearchAvailability.READY_SYSTEM
            googleInstalled -> CircleToSearchAvailability.READY_SYSTEM
            else -> CircleToSearchAvailability.NOT_SUPPORTED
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

    fun getDefaultHome(context: Context): Pair<String?, String?> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val resolved = pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
        val pkg = resolved?.activityInfo?.packageName
        if (pkg.isNullOrBlank() || pkg == "android") return null to null
        val label = resolved.loadLabel(pm).toString().takeIf { it.isNotBlank() } ?: pkg
        return pkg to label
    }

    fun isAccessibilityServiceEnabled(context: Context): Boolean {
        val expected = ComponentName(context, HyperFlowAccessibilityService::class.java)
        val am = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
        val enabledServices = am?.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
        if (enabledServices != null && enabledServices.any {
                it.resolveInfo?.serviceInfo?.let { si ->
                    si.packageName == expected.packageName && si.name == expected.className
                } == true
            }
        ) {
            return true
        }
        val flat = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        return flat.split(':').any { entry ->
            ComponentName.unflattenFromString(entry) == expected
        }
    }

    fun tryRestoreAccessibilityService(context: Context): Boolean {
        if (!hasWriteSecureSettings(context)) return false
        return runCatching {
            val cr = context.contentResolver
            val component = ComponentName(context, HyperFlowAccessibilityService::class.java).flattenToString()
            val existing = Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
            val entries = existing.split(':').filter { it.isNotBlank() }.toMutableList()
            if (entries.none { it.equals(component, ignoreCase = true) }) {
                entries.add(component)
            }
            Settings.Secure.putString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, entries.joinToString(":"))
            Settings.Secure.putInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
            true
        }.getOrDefault(false)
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
        return HyperOsStateSnapshot(
            defaultHomePackage = homePkg,
            defaultHomeLabel = homeLabel,
            forceFsgNavBar = forceFsg,
            navigationMode = navMode,
            hideGestureLine = hideLine,
            accessibilityEnabled = isAccessibilityServiceEnabled(context),
            writeSecureSettingsGranted = hasWriteSecureSettings(context),
            batteryOptimizationIgnored = isIgnoringBatteryOptimizations(context),
            shizukuStatus = ShizukuNavController.getStatus(),
            privilegeBackendName = getPrivilegeBackendName(context),
            circleToSearch = readCircleToSearchStatus(context)
        )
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
