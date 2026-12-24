package com.powermote.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Handler
import android.os.Looper
import android.widget.Toast

/**
 * Shows a notification while a delayed action is pending on the PC, with a
 * Cancel button that talks to the server directly (no need to open the app).
 */
object TimerNotifier {
    const val CHANNEL_ID = "powermote_timers"
    const val NOTIFICATION_ID = 4101
    const val ACTION_CANCEL_TIMER = "com.powermote.app.action.CANCEL_TIMER"

    fun show(context: Context, pending: PendingAction) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Scheduled actions",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "A pending sleep, hibernate, shutdown or restart with a Cancel button"
        }
        manager.createNotificationChannel(channel)

        val label = actionDisplayName(pending.action)
        val openApp = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val cancel = PendingIntent.getBroadcast(
            context,
            1,
            Intent(context, CancelTimerReceiver::class.java).setAction(ACTION_CANCEL_TIMER),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val cancelAction = Notification.Action.Builder(
            Icon.createWithResource(context, R.drawable.ic_tile_sleep),
            "Cancel",
            cancel,
        ).build()

        val notification = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_tile_sleep)
            .setContentTitle("$label scheduled")
            .setContentText("At ${formatClock(pending.runAtMs)} — tap Cancel to stop it")
            .setContentIntent(openApp)
            .setWhen(pending.runAtMs)
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .setOngoing(true)
            .setAutoCancel(false)
            .setCategory(Notification.CATEGORY_REMINDER)
            .addAction(cancelAction)
            .build()
        try {
            manager.notify(NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
            // Notification permission was revoked between the check and here.
        }
    }

    fun cancel(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        manager.cancel(NOTIFICATION_ID)
    }
}

/** Handles the notification's Cancel button without opening the app. */
class CancelTimerReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != TimerNotifier.ACTION_CANCEL_TIMER) return
        val pendingResult = goAsync()
        val appContext = context.applicationContext
        Thread {
            val target = SettingsStore(appContext).load()
            var dismissed = false
            val message = if (!target.isValid) {
                dismissed = true
                "Open PowerMote and connect your PC first."
            } else {
                when (val result = PcClient.cancelPending(target)) {
                    is PcResult.Ok -> {
                        dismissed = true
                        "Scheduled action cancelled."
                    }
                    // Could not reach the PC: keep the notification so the timer is still visible and retryable.
                    is PcResult.Error -> result.message
                }
            }
            if (dismissed) TimerNotifier.cancel(appContext)
            pendingResult.finish()
            Handler(Looper.getMainLooper()).post {
                Toast.makeText(appContext, message, Toast.LENGTH_LONG).show()
            }
        }.start()
    }
}
