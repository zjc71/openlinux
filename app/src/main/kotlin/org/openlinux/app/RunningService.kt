package org.openlinux.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.IBinder
import java.util.Locale

/**
 * Keeps the app process (and with it every PRoot process) alive while the user is in
 * another app. It exists exactly as long as at least one container is running.
 */
class RunningService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "OpenLinux", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Shown while a Linux container is running"
                setShowBadge(false)
            })
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val live = Live.get(this)
        val count = live.runningCount()
        if (count <= 0) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        startForeground(NOTIFICATION_ID, build(count))
        return START_STICKY
    }

    private fun build(count: Int): Notification {
        val zh = Locale.getDefault().language == "zh"
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, Home::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getBroadcast(
            this, 1, Intent(this, StopAllReceiver::class.java).setAction(StopAllReceiver.ACTION),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_terminal)
            .setContentTitle("OpenLinux")
            .setContentText(if (zh) "$count 个 Linux 容器正在运行" else if (count == 1) "1 Linux container is running" else "$count Linux containers are running")
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, if (zh) "全部停止" else "Stop all", stop).build())
            .setOngoing(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .build()
    }

    companion object {
        const val CHANNEL = "openlinux.running"
        const val NOTIFICATION_ID = 4201

        /** Starts, refreshes or stops the service according to how many containers are running. */
        fun sync(ctx: Context) {
            val intent = Intent(ctx, RunningService::class.java)
            if (Live.get(ctx).runningCount() > 0) {
                runCatching { ctx.startForegroundService(intent) }
            } else {
                runCatching { ctx.stopService(intent) }
            }
        }
    }
}

/** The notification's "Stop all" action. A broadcast is allowed to run while the app is in the background. */
class StopAllReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION) return
        Live.get(context).stopAll()
    }

    companion object { const val ACTION = "org.openlinux.app.STOP_ALL" }
}
