package com.powermote.app

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.widget.RemoteViews
import android.widget.Toast

/** 2×1 home-screen widget: status line + Sleep / Shut down. */
class PowerWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val appContext = context.applicationContext
        val status = SettingsStore(appContext).widgetStatus
        for (appWidgetId in appWidgetIds) {
            appWidgetManager.updateAppWidget(appWidgetId, buildViews(appContext, status))
        }
        val pendingResult = goAsync()
        Thread {
            try {
                WidgetStatus.refreshFromNetwork(appContext)
            } finally {
                pendingResult.finish()
            }
        }.start()
    }

    companion object {
        fun buildViews(context: Context, status: String = "PowerMote"): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_power)
            views.setTextViewText(R.id.widget_status, status)
            views.setOnClickPendingIntent(R.id.widget_sleep, actionIntent(context, WidgetActionReceiver.ACTION_WIDGET_SLEEP, 1))
            views.setOnClickPendingIntent(
                R.id.widget_shutdown,
                actionIntent(context, WidgetActionReceiver.ACTION_WIDGET_SHUTDOWN, 2),
            )
            return views
        }

        internal fun actionIntent(context: Context, action: String, requestCode: Int): PendingIntent {
            val intent = Intent(context, WidgetActionReceiver::class.java).setAction(action)
            return PendingIntent.getBroadcast(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }
    }
}

/** 2×2 home-screen widget: status line + Sleep, Shut down, Restart, Lock. */
class PowerWidgetFourProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val appContext = context.applicationContext
        val status = SettingsStore(appContext).widgetStatus
        for (appWidgetId in appWidgetIds) {
            appWidgetManager.updateAppWidget(appWidgetId, buildViews(appContext, status))
        }
        val pendingResult = goAsync()
        Thread {
            try {
                WidgetStatus.refreshFromNetwork(appContext)
            } finally {
                pendingResult.finish()
            }
        }.start()
    }

    companion object {
        fun buildViews(context: Context, status: String = "PowerMote"): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_power_four)
            views.setTextViewText(R.id.widget_four_status, status)
            views.setOnClickPendingIntent(
                R.id.widget_four_sleep,
                PowerWidgetProvider.actionIntent(context, WidgetActionReceiver.ACTION_WIDGET_SLEEP, 11),
            )
            views.setOnClickPendingIntent(
                R.id.widget_four_shutdown,
                PowerWidgetProvider.actionIntent(context, WidgetActionReceiver.ACTION_WIDGET_SHUTDOWN, 12),
            )
            views.setOnClickPendingIntent(
                R.id.widget_four_restart,
                PowerWidgetProvider.actionIntent(context, WidgetActionReceiver.ACTION_WIDGET_RESTART, 13),
            )
            views.setOnClickPendingIntent(
                R.id.widget_four_lock,
                PowerWidgetProvider.actionIntent(context, WidgetActionReceiver.ACTION_WIDGET_LOCK, 14),
            )
            return views
        }
    }
}

/** Status line shared by both widgets ("Online · 87% charging · up 2d 4h"). */
object WidgetStatus {
    fun format(info: PcInfo?, online: Boolean?): String {
        if (online != true || info == null) {
            return when (online) {
                true -> "Online"
                false -> "Offline"
                null -> "PowerMote"
            }
        }
        val extras = buildList {
            info.batteryPercent?.let { add("$it%${if (info.batteryPlugged == true) " charging" else ""}") }
            info.uptimeSeconds?.let { add("up ${formatUptimeShort(it)}") }
        }
        return if (extras.isEmpty()) "Online" else "Online · ${extras.joinToString(" · ")}"
    }

    /** Called by the app after a successful ping. */
    fun push(context: Context, info: PcInfo?) = saveAndUpdate(context, format(info, true))

    /** Called by the app when the PC cannot be reached. */
    fun pushOffline(context: Context) = saveAndUpdate(context, "Offline")

    fun updateAll(context: Context, text: String) {
        val app = context.applicationContext
        val manager = AppWidgetManager.getInstance(app) ?: return
        for (id in manager.getAppWidgetIds(ComponentName(app, PowerWidgetProvider::class.java))) {
            manager.updateAppWidget(id, PowerWidgetProvider.buildViews(app, text))
        }
        for (id in manager.getAppWidgetIds(ComponentName(app, PowerWidgetFourProvider::class.java))) {
            manager.updateAppWidget(id, PowerWidgetFourProvider.buildViews(app, text))
        }
    }

    /** Used by the widgets' periodic onUpdate: ping the saved PC and redraw. */
    fun refreshFromNetwork(context: Context) {
        val app = context.applicationContext
        val target = SettingsStore(app).load()
        if (!target.isValid) {
            saveAndUpdate(app, "PowerMote")
            return
        }
        when (val result = PcClient.ping(target)) {
            is PcResult.Ok -> push(app, result.info)
            is PcResult.Error -> {
                if (isNetworkFailure(result.message)) pushOffline(app) else updateAll(app, SettingsStore(app).widgetStatus)
            }
        }
    }

    private fun saveAndUpdate(context: Context, text: String) {
        val app = context.applicationContext
        SettingsStore(app).widgetStatus = text
        updateAll(app, text)
    }
}

internal fun formatUptimeShort(seconds: Long): String {
    val days = seconds / 86400
    val hours = (seconds % 86400) / 3600
    val minutes = (seconds % 3600) / 60
    return when {
        days > 0 -> "${days}d ${hours}h"
        hours > 0 -> "${hours}h ${minutes}m"
        else -> "${minutes}m"
    }
}

/**
 * Sends the command when a widget button is tapped. Not exported, so only the
 * widgets' own PendingIntents (sent with this app's identity) can trigger it.
 */
class WidgetActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = when (intent.action) {
            ACTION_WIDGET_SLEEP -> PcAction.SLEEP
            ACTION_WIDGET_SHUTDOWN -> PcAction.SHUTDOWN
            ACTION_WIDGET_RESTART -> PcAction.RESTART
            ACTION_WIDGET_LOCK -> PcAction.LOCK
            else -> return
        }
        val pendingResult = goAsync()
        val appContext = context.applicationContext
        Thread {
            val message = try {
                val target = SettingsStore(appContext).load()
                if (!target.isValid) {
                    "Open PowerMote and connect your PC first."
                } else {
                    when (val result = PcClient.send(target, action)) {
                        is PcResult.Ok -> action.successText
                        is PcResult.Error -> result.message
                    }
                }
            } catch (e: Exception) {
                "Something went wrong: ${e.message ?: e.javaClass.simpleName}"
            }
            pendingResult.finish()
            Handler(Looper.getMainLooper()).post {
                Toast.makeText(appContext, message, Toast.LENGTH_LONG).show()
            }
        }.start()
    }

    companion object {
        const val ACTION_WIDGET_SLEEP = "com.powermote.app.action.WIDGET_SLEEP"
        const val ACTION_WIDGET_SHUTDOWN = "com.powermote.app.action.WIDGET_SHUTDOWN"
        const val ACTION_WIDGET_RESTART = "com.powermote.app.action.WIDGET_RESTART"
        const val ACTION_WIDGET_LOCK = "com.powermote.app.action.WIDGET_LOCK"
    }
}
