package com.powermote.app

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.automirrored.rounded.VolumeDown
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Snooze
import androidx.compose.material.icons.rounded.TvOff
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// ---------------------------------------------------------------------------
// Action presentation
// ---------------------------------------------------------------------------

internal val PcAction.icon: ImageVector
    get() = when (this) {
        PcAction.SLEEP -> Icons.Rounded.Bedtime
        PcAction.HIBERNATE -> Icons.Rounded.Snooze
        PcAction.SHUTDOWN -> Icons.Rounded.PowerSettingsNew
        PcAction.RESTART -> Icons.Rounded.RestartAlt
        PcAction.SIGNOUT -> Icons.AutoMirrored.Rounded.Logout
        PcAction.LOCK -> Icons.Rounded.Lock
        PcAction.MONITOR_OFF -> Icons.Rounded.TvOff
    }

internal val PcAction.label: String
    get() = when (this) {
        PcAction.SLEEP -> "Sleep"
        PcAction.HIBERNATE -> "Hibernate"
        PcAction.SHUTDOWN -> "Shut down"
        PcAction.RESTART -> "Restart"
        PcAction.SIGNOUT -> "Sign out"
        PcAction.LOCK -> "Lock"
        PcAction.MONITOR_OFF -> "Monitor off"
    }

internal val PcAction.confirmLabel: String
    get() = when (this) {
        PcAction.MONITOR_OFF -> "Turn off"
        PcAction.SIGNOUT -> "Sign out"
        else -> label
    }

internal val PcAction.tagline: String
    get() = when (this) {
        PcAction.SLEEP -> "Pause everything"
        PcAction.HIBERNATE -> "Save and power off"
        PcAction.SHUTDOWN -> "Turn the PC off"
        PcAction.RESTART -> "Reboot the PC"
        PcAction.SIGNOUT -> "Close apps, sign out"
        PcAction.LOCK -> "Lock the screen"
        PcAction.MONITOR_OFF -> "Screen off"
    }

internal val PcAction.successText: String
    get() = when (this) {
        PcAction.SLEEP -> "Sent. Your PC is going to sleep."
        PcAction.HIBERNATE -> "Sent. Your PC is hibernating."
        PcAction.SHUTDOWN -> "Sent. Your PC is shutting down."
        PcAction.RESTART -> "Sent. Your PC is restarting."
        PcAction.SIGNOUT -> "Sent. Your PC is signing out."
        PcAction.LOCK -> "Sent. Your PC is locked."
        PcAction.MONITOR_OFF -> "Sent. The monitor is turning off."
    }

internal val PcAction.style: ActionStyle
    get() = when (this) {
        PcAction.SLEEP -> ActionStyle(SleepContainer, SleepContainerEnd, SleepIcon)
        PcAction.HIBERNATE -> ActionStyle(SleepContainer, SleepContainerEnd, SleepIcon)
        PcAction.SHUTDOWN -> ActionStyle(ShutdownContainer, ShutdownContainerEnd, ShutdownIcon)
        PcAction.RESTART -> ActionStyle(RestartContainer, RestartContainerEnd, RestartIcon)
        PcAction.SIGNOUT -> ActionStyle(Color(0xFF182651), Color(0xFF273D7D), Color(0xFFC5D9FD))
        PcAction.LOCK -> ActionStyle(LockContainer, LockContainerEnd, LockIcon)
        PcAction.MONITOR_OFF -> ActionStyle(SurfaceRaised, Color(0xFF262C37), Color(0xFFB6BCC6))
    }

internal val PcAction.dialogTitle: String
    get() = when (this) {
        PcAction.SLEEP -> "Put your PC to sleep?"
        PcAction.HIBERNATE -> "Hibernate your PC?"
        PcAction.SHUTDOWN -> "Shut down your PC?"
        PcAction.RESTART -> "Restart your PC?"
        PcAction.SIGNOUT -> "Sign out of your PC?"
        PcAction.LOCK -> "Lock your PC?"
        PcAction.MONITOR_OFF -> "Turn the monitor off?"
    }

internal val PcAction.dialogBody: String
    get() = when (this) {
        PcAction.SLEEP -> "Your PC will go to sleep. Press a key or its power button to wake it."
        PcAction.HIBERNATE -> "Your PC saves its state to disk and turns off. Apps reopen when you power it back on."
        PcAction.SHUTDOWN -> "Open apps will close and your PC will turn off."
        PcAction.RESTART -> "Open apps will close and your PC will restart."
        PcAction.SIGNOUT -> "Open apps will close and you'll return to the sign-in screen."
        PcAction.LOCK -> "The screen will lock. Apps keep running in the background."
        PcAction.MONITOR_OFF -> "The screen goes dark; your PC keeps running. Move the mouse or press a key to turn it back on."
    }

internal val MediaKey.icon: ImageVector
    get() = when (this) {
        MediaKey.PLAY_PAUSE -> Icons.Rounded.PlayArrow
        MediaKey.NEXT -> Icons.Rounded.SkipNext
        MediaKey.PREVIOUS -> Icons.Rounded.SkipPrevious
        MediaKey.VOLUME_UP -> Icons.AutoMirrored.Rounded.VolumeUp
        MediaKey.VOLUME_DOWN -> Icons.AutoMirrored.Rounded.VolumeDown
        MediaKey.MUTE -> Icons.AutoMirrored.Rounded.VolumeOff
    }

internal val MediaKey.label: String
    get() = when (this) {
        MediaKey.PLAY_PAUSE -> "Play or pause"
        MediaKey.NEXT -> "Next track"
        MediaKey.PREVIOUS -> "Previous track"
        MediaKey.VOLUME_UP -> "Volume up"
        MediaKey.VOLUME_DOWN -> "Volume down"
        MediaKey.MUTE -> "Mute"
    }

internal val MediaKey.sentText: String
    get() = when (this) {
        MediaKey.PLAY_PAUSE -> "Play/Pause sent."
        MediaKey.NEXT -> "Next track sent."
        MediaKey.PREVIOUS -> "Previous track sent."
        MediaKey.VOLUME_UP -> "Volume up sent."
        MediaKey.VOLUME_DOWN -> "Volume down sent."
        MediaKey.MUTE -> "Mute sent."
    }

// ---------------------------------------------------------------------------
// Labels and formatting
// ---------------------------------------------------------------------------

private val WIRE_LABELS = mapOf(
    "sleep" to "Sleep",
    "hibernate" to "Hibernate",
    "shutdown" to "Shut down",
    "restart" to "Restart",
    "signout" to "Sign out",
    "lock" to "Lock",
    "monitoroff" to "Monitor off",
    "media_play_pause" to "Play/Pause",
    "media_next" to "Next track",
    "media_previous" to "Previous track",
    "volume_up" to "Volume up",
    "volume_down" to "Volume down",
    "volume_mute" to "Mute",
    "open_link" to "Open link",
    "upload" to "File upload",
)

/** Human name for a server action wire value. */
internal fun actionDisplayName(wire: String): String =
    WIRE_LABELS[wire.lowercase()] ?: wire.replaceFirstChar { it.uppercase() }

/** Maps a deep-link token / shortcut extra to a confirmation-dialog action. */
internal fun pcActionForWire(wire: String): PcAction? =
    PcAction.entries.firstOrNull { it.wire == wire.lowercase() }

internal fun formatClock(epochMs: Long): String =
    SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(epochMs))

internal fun formatNextRun(epochMs: Long): String =
    SimpleDateFormat("EEE HH:mm", Locale.getDefault()).format(Date(epochMs))

internal fun formatDuration(seconds: Long): String {
    val days = seconds / 86400
    val hours = (seconds % 86400) / 3600
    val minutes = (seconds % 3600) / 60
    return when {
        days > 0 -> "$days d $hours h"
        hours > 0 -> "$hours h $minutes min"
        else -> "$minutes min"
    }
}

internal fun formatRemaining(ms: Long): String {
    if (ms <= 0) return "moments"
    if (ms < 60_000L) return "less than a minute"
    val totalMinutes = ((ms + 59_999L) / 60_000L).toInt()
    val days = totalMinutes / 1440
    val hours = (totalMinutes % 1440) / 60
    val minutes = totalMinutes % 60
    return when {
        days > 0 -> "${days}d ${hours}h"
        hours > 0 -> if (minutes > 0) "${hours}h ${minutes}m" else "${hours}h"
        else -> "$minutes min"
    }
}

internal fun sceneStepsText(steps: List<String>): String = steps.joinToString(" → ") { actionDisplayName(it) }

/** Second line on the PC status card: address plus battery/uptime while online. */
internal fun statusMetaLine(target: PcTarget, info: PcInfo?, online: Boolean?): String {
    if (!target.isValid) return "Connect in settings"
    if (online != true || info == null) return target.displayAddress
    val extras = buildList {
        info.batteryPercent?.let { add("$it%${if (info.batteryPlugged == true) " charging" else ""}") }
        info.uptimeSeconds?.let { add("up ${formatUptimeShort(it)}") }
    }
    return (listOf(target.displayAddress) + extras).joinToString(" · ")
}

internal fun isNetworkFailure(message: String): Boolean =
    message.startsWith("Could not reach") ||
        message.startsWith("Your PC did not answer") ||
        message.startsWith("No route") ||
        message.startsWith("Network error") ||
        message.startsWith("Can't find")
