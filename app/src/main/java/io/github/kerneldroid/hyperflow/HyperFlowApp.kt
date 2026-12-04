package io.github.kerneldroid.hyperflow

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import io.github.kerneldroid.hyperflow.data.HyperFlowPreferences
import io.github.kerneldroid.hyperflow.system.HyperFlowSafetyGuard
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.lsposed.hiddenapibypass.HiddenApiBypass

class HyperFlowApp : Application() {
    lateinit var preferences: HyperFlowPreferences
        private set

    val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching { HiddenApiBypass.addHiddenApiExemptions("") }
        }
    }

    override fun onCreate() {
        super.onCreate()
        HyperFlowSafetyGuard.installUncaughtHandler(this)
        preferences = HyperFlowPreferences(this)
        createNotificationChannels()
    }

    private fun createNotificationChannels() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val statusChannel = NotificationChannel(
            CHANNEL_STATUS,
            getString(R.string.notification_channel_status),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = getString(R.string.notification_channel_status_desc)
        }
        val keepAliveChannel = NotificationChannel(
            CHANNEL_KEEPALIVE,
            getString(R.string.notification_channel_keepalive),
            NotificationManager.IMPORTANCE_MIN
        ).apply {
            setShowBadge(false)
            setSound(null, null)
            enableVibration(false)
        }
        manager.createNotificationChannel(statusChannel)
        manager.createNotificationChannel(keepAliveChannel)
    }

    companion object {
        const val CHANNEL_STATUS = "hyperflow_status"
        const val CHANNEL_KEEPALIVE = "hyperflow_keepalive"
    }
}
