package dev.overlaykit

import android.app.Activity
import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.drawable.Icon
import android.os.Build
import android.os.IBinder
import dev.overlaykit.core.EngineAdapter
import dev.overlaykit.platform.Platform

/**
 * Foreground service that hosts one [OverlaySdk] session.
 *
 * Subclass it, build your UI in [onBuildOverlay], declare it in your manifest with
 * `android:foregroundServiceType="specialUse"` (see the sample), and start it from an Activity
 * with [OverlayHostService.start]. The service is START_NOT_STICKY: after process death the user
 * restarts it from the launcher, so no prohibited background start is ever attempted.
 */
abstract class OverlayHostService : Service() {
    protected lateinit var sdk: OverlaySdk
        private set

    /** Return your authorized adapter, a clearly labelled simulated adapter, or null. */
    protected abstract fun createAdapter(): EngineAdapter?

    /** Declare windows, tabs and controls. */
    protected abstract fun onBuildOverlay(sdk: OverlaySdk)

    /** Activity opened from the notification body (setup / recovery). */
    protected open val launcherActivity: Class<out Activity>? = null

    override fun onCreate() {
        super.onCreate()
        running = true
        createChannel()
        Platform.startForegroundCompat(this, NOTIFICATION_ID, buildNotification(null))
        sdk = OverlaySdk.create(this, createAdapter())
        sdk.stopHandler = { stopSelf() }
        sdk.observeErrors { msg -> notify(msg) }
        onBuildOverlay(sdk)
        sdk.start()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_HIDE -> sdk.hide()
            ACTION_STOP -> { stopSelf(); return START_NOT_STICKY }
            else -> sdk.show() // ACTION_START / ACTION_SHOW
        }
        return START_NOT_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (::sdk.isInitialized) sdk.onConfigurationChanged()
    }

    override fun onDestroy() {
        running = false
        if (::sdk.isInitialized) sdk.destroy()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = getSystemService(NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val ch = NotificationChannel(CHANNEL_ID, getString(R.string.ok_channel_name), NotificationManager.IMPORTANCE_LOW)
        ch.setShowBadge(false)
        nm.createNotificationChannel(ch)
    }

    private fun notify(message: String) {
        (getSystemService(NOTIFICATION_SERVICE) as? NotificationManager)?.notify(NOTIFICATION_ID, buildNotification(message))
    }

    private fun buildNotification(message: String?): Notification {
        fun action(act: String, label: Int, code: Int): Notification.Action {
            val pi = PendingIntent.getService(this, code, Intent(this, javaClass).setAction(act),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            @Suppress("DEPRECATION")
            return if (Build.VERSION.SDK_INT >= 23) {
                Notification.Action.Builder(Icon.createWithResource(this, R.drawable.ok_ic_notification), getString(label), pi).build()
            } else {
                Notification.Action.Builder(R.drawable.ok_ic_notification, getString(label), pi).build()
            }
        }
        @Suppress("DEPRECATION")
        val b = (if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL_ID) else Notification.Builder(this)
            .setPriority(Notification.PRIORITY_LOW))
            .setSmallIcon(R.drawable.ok_ic_notification)
            .setContentTitle(applicationInfo.loadLabel(packageManager))
            .setContentText(message ?: getString(R.string.ok_notif_text))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .addAction(action(ACTION_SHOW, R.string.ok_show_short, 1))
            .addAction(action(ACTION_HIDE, R.string.ok_hide_short, 2))
            .addAction(action(ACTION_STOP, R.string.ok_stop_short, 3))
        launcherActivity?.let { cls ->
            b.setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, cls),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        }
        if (Build.VERSION.SDK_INT >= 31) b.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        return b.build()
    }

    companion object {
        const val ACTION_START = "dev.overlaykit.action.START"
        const val ACTION_SHOW = "dev.overlaykit.action.SHOW"
        const val ACTION_HIDE = "dev.overlaykit.action.HIDE"
        const val ACTION_STOP = "dev.overlaykit.action.STOP"
        private const val CHANNEL_ID = "overlaykit_service"
        private const val NOTIFICATION_ID = 4107

        /** True while a host service instance exists in this process. */
        @Volatile
        var running: Boolean = false
            private set

        /**
         * Starts (or re-shows) the overlay. Call from a visible Activity. Returns an error message,
         * or null on success. Never retried automatically when the platform refuses.
         */
        fun start(context: Context, service: Class<out OverlayHostService>): String? {
            if (!Platform.canDrawOverlays(context)) return context.getString(R.string.ok_permission_missing)
            val intent = Intent(context, service).setAction(ACTION_START)
            return try {
                if (running || Build.VERSION.SDK_INT < 26) context.startService(intent) else context.startForegroundService(intent)
                null
            } catch (e: IllegalStateException) {
                if (Build.VERSION.SDK_INT >= 31 && e is ForegroundServiceStartNotAllowedException) {
                    context.getString(R.string.ok_start_not_allowed)
                } else e.message ?: "Could not start overlay"
            } catch (e: SecurityException) {
                e.message ?: "Could not start overlay"
            }
        }

        /** Sends HIDE/STOP/SHOW to a running service; no-op when not running. */
        fun send(context: Context, service: Class<out OverlayHostService>, action: String) {
            if (!running) return
            runCatching { context.startService(Intent(context, service).setAction(action)) }
        }
    }
}
