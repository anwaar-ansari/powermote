package com.powermote.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.util.Locale

@Composable
internal fun appTextFieldColors(): TextFieldColors = OutlinedTextFieldDefaults.colors(
    focusedTextColor = TextPrimary,
    unfocusedTextColor = TextPrimary,
    disabledTextColor = TextSecondary,
    cursorColor = Accent,
    focusedBorderColor = Accent,
    unfocusedBorderColor = Stroke,
    disabledBorderColor = Stroke.copy(alpha = 0.6f),
    errorBorderColor = Danger,
    focusedLabelColor = Accent,
    unfocusedLabelColor = TextSecondary,
    disabledLabelColor = TextSecondary,
    errorLabelColor = Danger,
    focusedPlaceholderColor = TextSecondary.copy(alpha = 0.55f),
    unfocusedPlaceholderColor = TextSecondary.copy(alpha = 0.55f),
    focusedSupportingTextColor = TextSecondary,
    unfocusedSupportingTextColor = TextSecondary,
    errorSupportingTextColor = Danger,
    focusedContainerColor = SurfaceCard,
    unfocusedContainerColor = SurfaceCard,
    disabledContainerColor = SurfaceCard,
    errorContainerColor = SurfaceCard,
)

@Composable
internal fun appPrimaryButtonColors(): ButtonColors = ButtonDefaults.buttonColors(
    containerColor = Accent,
    contentColor = AccentOn,
    disabledContainerColor = Accent.copy(alpha = 0.3f),
    disabledContentColor = AccentOn.copy(alpha = 0.55f),
)

// ---------------------------------------------------------------------------
// Confirmation dialogs
// ---------------------------------------------------------------------------

@Composable
internal fun ConfirmDialog(action: PcAction, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    val style = action.style
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceCard,
        titleContentColor = TextPrimary,
        textContentColor = TextSecondary,
        shape = RoundedCornerShape(28.dp),
        icon = {
            Box(
                modifier = Modifier
                    .size(50.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(style.container),
                contentAlignment = Alignment.Center,
            ) {
                Icon(action.icon, contentDescription = null, tint = style.icon, modifier = Modifier.size(26.dp))
            }
        },
        title = { Text(action.dialogTitle, style = MaterialTheme.typography.titleLarge) },
        text = { Text(action.dialogBody, style = MaterialTheme.typography.bodyMedium, color = TextSecondary) },
        confirmButton = {
            Button(
                onClick = onConfirm,
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(horizontal = 22.dp, vertical = 10.dp),
                colors = ButtonDefaults.buttonColors(containerColor = style.icon, contentColor = OnSemantic),
            ) {
                Text(action.confirmLabel)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                colors = ButtonDefaults.textButtonColors(contentColor = TextSecondary),
            ) {
                Text("Cancel")
            }
        },
    )
}

@Composable
internal fun CustomConfirmDialog(name: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceCard,
        titleContentColor = TextPrimary,
        textContentColor = TextSecondary,
        shape = RoundedCornerShape(28.dp),
        icon = {
            Box(
                modifier = Modifier
                    .size(50.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(SleepContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = SleepIcon, modifier = Modifier.size(28.dp))
            }
        },
        title = { Text("Run \"$name\" on your PC?", style = MaterialTheme.typography.titleLarge) },
        text = {
            Text(
                "This runs the custom button \"$name\" from your PC's PowerMote config file.",
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary,
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(horizontal = 22.dp, vertical = 10.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = AccentOn),
            ) {
                Text("Run")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                colors = ButtonDefaults.textButtonColors(contentColor = TextSecondary),
            ) {
                Text("Cancel")
            }
        },
    )
}

// ---------------------------------------------------------------------------
// Timer dialog: pick an action and a delay
// ---------------------------------------------------------------------------

@Composable
internal fun ActionTimerDialog(
    pending: PendingAction?,
    onDismiss: () -> Unit,
    onPick: (PcAction, Int) -> Unit,
) {
    var selected by remember { mutableStateOf(PcAction.SLEEP) }
    val choices = listOf(PcAction.SLEEP, PcAction.HIBERNATE, PcAction.SHUTDOWN, PcAction.RESTART)

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceCard,
        titleContentColor = TextPrimary,
        textContentColor = TextSecondary,
        shape = RoundedCornerShape(28.dp),
        icon = {
            Box(
                modifier = Modifier
                    .size(50.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(SleepContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Timer, contentDescription = null, tint = SleepIcon, modifier = Modifier.size(26.dp))
            }
        },
        title = { Text("Timer", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column {
                Text("Action", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                Spacer(Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (row in choices.chunked(2)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            for (action in row) {
                                TimerChoice(
                                    action = action,
                                    selected = selected == action,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("timer-choice-${action.wire}"),
                                    onClick = { selected = action },
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
                Text("Run after…", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                Spacer(Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for ((minutes, label) in listOf(15 to "15 minutes", 30 to "30 minutes", 60 to "1 hour", 120 to "2 hours")) {
                        TimerOption(label = label) { onPick(selected, minutes) }
                    }
                }
                if (pending != null) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "A ${actionDisplayName(pending.action)} is already scheduled for ${formatClock(pending.runAtMs)}. Picking a new time replaces it.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                colors = ButtonDefaults.textButtonColors(contentColor = TextSecondary),
            ) {
                Text("Close")
            }
        },
    )
}

@Composable
private fun TimerChoice(
    action: PcAction,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val style = action.style
    val shape = RoundedCornerShape(12.dp)
    Surface(
        modifier = modifier
            .height(40.dp)
            .clip(shape)
            .clickable(role = Role.RadioButton, onClick = onClick),
        shape = shape,
        color = if (selected) style.container else SurfaceRaised,
        border = BorderStroke(1.dp, if (selected) style.icon.copy(alpha = 0.6f) else Stroke),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(action.icon, contentDescription = null, tint = style.icon, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(6.dp))
            Text(
                text = action.label,
                style = MaterialTheme.typography.labelMedium,
                color = if (selected) TextPrimary else TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun TimerOption(label: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .height(46.dp)
            .clip(shape)
            .clickable(role = Role.Button, onClick = onClick),
        shape = shape,
        color = SurfaceRaised,
        border = BorderStroke(1.dp, Stroke),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Timer, contentDescription = null, tint = Accent, modifier = Modifier.size(17.dp))
            Spacer(Modifier.width(10.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.titleSmall,
                color = TextPrimary,
                modifier = Modifier.weight(1f),
            )
            Text("Pick", style = MaterialTheme.typography.labelMedium, color = Accent)
        }
    }
}

// ---------------------------------------------------------------------------
// Send to PC screen (shared text / link) — a full screen so the keyboard has room
// ---------------------------------------------------------------------------

@Composable
internal fun SendToPcScreen(
    initialText: String,
    modifier: Modifier = Modifier,
    onBack: () -> Unit,
    onOpenLink: (String) -> Unit,
    onCopyText: (String) -> Unit,
) {
    var text by remember(initialText) { mutableStateOf(initialText) }
    var error by remember { mutableStateOf<String?>(null) }
    val fieldColors = appTextFieldColors()
    val trimmed = text.trim()
    val looksLikeLink = trimmed.startsWith("http://") || trimmed.startsWith("https://")

    Column(
        modifier = modifier
            .fillMaxWidth()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp),
    ) {
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.height(54.dp)) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = TextPrimary)
            }
            Spacer(Modifier.width(4.dp))
            Column {
                Text("PC REMOTE", style = MaterialTheme.typography.labelSmall, color = Accent, letterSpacing = 1.6.sp)
                Text("Send to PC", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(
            text = "Open a link in your PC's browser, or copy text to your PC's clipboard.",
            style = MaterialTheme.typography.bodyMedium,
            color = TextSecondary,
        )
        Spacer(Modifier.height(18.dp))
        OutlinedTextField(
            value = text,
            onValueChange = {
                text = it.take(4000)
                error = null
            },
            modifier = Modifier.fillMaxWidth(),
            minLines = 4,
            maxLines = 8,
            label = { Text("Link or text") },
            placeholder = { Text("https://…") },
            isError = error != null,
            supportingText = {
                Text(
                    error ?: if (looksLikeLink) {
                        "Will open in your PC's browser"
                    } else {
                        "Will be copied to your PC's clipboard"
                    },
                )
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
            colors = fieldColors,
            shape = RoundedCornerShape(16.dp),
        )
        Spacer(Modifier.height(14.dp))
        Button(
            onClick = {
                when {
                    trimmed.isEmpty() -> error = "Type or paste something first."
                    !looksLikeLink || trimmed.any { it.isWhitespace() } ->
                        error = "Links must start with http:// or https://"
                    else -> onOpenLink(trimmed)
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
            shape = RoundedCornerShape(16.dp),
            colors = appPrimaryButtonColors(),
        ) {
            Text("Open link")
        }
        Spacer(Modifier.height(10.dp))
        OutlinedButton(
            onClick = {
                if (trimmed.isEmpty()) error = "Type or paste something first." else onCopyText(trimmed)
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, Stroke),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = TextPrimary),
        ) {
            Text("Copy to PC clipboard")
        }
        Spacer(Modifier.height(28.dp))
    }
}

// ---------------------------------------------------------------------------
// PC status dialog
// ---------------------------------------------------------------------------

internal sealed interface StatsState {
    data object Loading : StatsState
    data class Loaded(val stats: PcStats) : StatsState
    data class Failed(val message: String) : StatsState
}

@Composable
internal fun PcStatsDialog(target: PcTarget, onDismiss: () -> Unit) {
    var reload by remember { mutableIntStateOf(0) }
    var state by remember { mutableStateOf<StatsState>(StatsState.Loading) }

    LaunchedEffect(reload) {
        state = StatsState.Loading
        state = when (val result = withContext(Dispatchers.IO) { PcClient.stats(target) }) {
            is PcResult.Ok -> result.stats?.let { StatsState.Loaded(it) }
                ?: StatsState.Failed("Your PC did not return any status.")
            is PcResult.Error -> StatsState.Failed(result.message)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceCard,
        titleContentColor = TextPrimary,
        textContentColor = TextSecondary,
        shape = RoundedCornerShape(28.dp),
        icon = {
            Box(
                modifier = Modifier
                    .size(50.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(LockContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Computer, contentDescription = null, tint = LockIcon, modifier = Modifier.size(26.dp))
            }
        },
        title = { Text("PC status", style = MaterialTheme.typography.titleLarge) },
        text = {
            when (val current = state) {
                StatsState.Loading -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), color = Accent, strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp))
                    Text("Reading your PC's status…", style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                }
                is StatsState.Failed -> Text(current.message, style = MaterialTheme.typography.bodyMedium, color = Danger)
                is StatsState.Loaded -> StatsContent(current.stats)
            }
        },
        confirmButton = {
            TextButton(
                onClick = { reload += 1 },
                colors = ButtonDefaults.textButtonColors(contentColor = Accent),
            ) {
                Text("Refresh")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                colors = ButtonDefaults.textButtonColors(contentColor = TextSecondary),
            ) {
                Text("Close")
            }
        },
    )
}

@Composable
private fun StatsContent(stats: PcStats) {
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        StatsRow("PC", listOfNotNull(stats.hostname, stats.os).joinToString(" · ").ifBlank { "Unknown" })
        stats.user?.let { StatsRow("User", it) }
        stats.uptimeSeconds?.let { StatsRow("Uptime", formatDuration(it)) }
        stats.cpuPercent?.let { StatsRow("CPU", "${String.format(Locale.US, "%.1f", it)} %") }
        if (stats.memTotalMb != null) {
            val total = stats.memTotalMb
            val free = stats.memFreeMb
            StatsRow(
                "Memory",
                if (free != null) "${formatGb(free)} GB free of ${formatGb(total)} GB" else "${formatGb(total)} GB",
            )
        }
        if (stats.diskTotalGb != null) {
            val total = stats.diskTotalGb
            val free = stats.diskFreeGb
            StatsRow(
                "Disk",
                if (free != null) "${formatGb(free)} GB free of ${formatGb(total)} GB" else "${formatGb(total)} GB",
            )
        }
        if (stats.batteryPercent != null) {
            val plug = when (stats.batteryPlugged) {
                true -> " · plugged in"
                false -> " · on battery"
                null -> ""
            }
            StatsRow("Battery", "${stats.batteryPercent}%$plug")
        }
        stats.lastAction?.let { last ->
            StatsRow("Last action", "${actionDisplayName(last.action)} · ${formatAgo(last.atMs)}")
        }
    }
}

@Composable
private fun StatsRow(label: String, value: String) {
    Row(verticalAlignment = Alignment.Top) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary,
            modifier = Modifier.width(84.dp),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = TextPrimary,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f),
        )
    }
}

private fun formatGb(value: Double): String =
    if (value >= 100.0) String.format(Locale.US, "%.0f", value) else String.format(Locale.US, "%.1f", value)

private fun formatAgo(atMs: Long): String {
    val diff = (System.currentTimeMillis() - atMs).coerceAtLeast(0L) / 1000
    return when {
        diff < 60 -> "just now"
        diff < 3600 -> "${diff / 60} min ago"
        diff < 86400 -> "${diff / 3600} h ago"
        else -> "${diff / 86400} d ago"
    }
}

// ---------------------------------------------------------------------------
// Connection doctor: ping, token, version, quick status and LAN discovery in one report
// ---------------------------------------------------------------------------

internal enum class DoctorState { PASS, WARN, FAIL, INFO }

internal data class DoctorCheck(val title: String, val detail: String, val state: DoctorState)

internal fun buildDoctorReport(target: PcTarget, checks: List<DoctorCheck>): String = buildString {
    appendLine("PowerMote connection doctor")
    appendLine("Target: ${target.displayAddress} (${if (target.https) "HTTPS" else "HTTP"})")
    for (check in checks) {
        appendLine("[${check.state}] ${check.title}: ${check.detail}")
    }
}

private fun isPrivateLanHost(host: String): Boolean {
    val parts = host.split(".")
    if (parts.size != 4 || parts.any { it.toIntOrNull() !in 0..255 }) return false
    val first = parts[0].toInt()
    val second = parts[1].toInt()
    return first == 10 ||
        (first == 192 && second == 168) ||
        (first == 172 && second in 16..31)
}

private fun looksLikeTailscale(target: PcTarget): Boolean {
    if (target.host.endsWith(".ts.net", ignoreCase = true)) return true
    val parts = target.host.split(".")
    if (parts.size != 4) return false
    val first = parts[0].toIntOrNull() ?: return false
    val second = parts[1].toIntOrNull() ?: return false
    return first == 100 && second in 64..127
}

internal suspend fun runConnectionDoctor(target: PcTarget, discoveryTimeoutMs: Long = 1500L): List<DoctorCheck> =
    coroutineScope {
        val pingJob = async(Dispatchers.IO) {
            val started = System.nanoTime()
            val result = PcClient.ping(target)
            val elapsed = (System.nanoTime() - started) / 1_000_000
            result to elapsed
        }
        val discoveryJob = async(Dispatchers.IO) {
            if (target.https || !isPrivateLanHost(target.host)) {
                null
            } else {
                runCatching { PcDiscovery.probe(discoveryTimeoutMs) }.getOrNull()
            }
        }
        val (ping, elapsed) = pingJob.await()
        val found = discoveryJob.await()

        val checks = mutableListOf<DoctorCheck>()
        checks.add(
            DoctorCheck(
                "Address",
                "${target.displayAddress} · ${if (target.https) "HTTPS" else "HTTP"}",
                DoctorState.INFO,
            ),
        )
        when (ping) {
            is PcResult.Ok -> {
                val info = ping.info
                checks.add(
                    DoctorCheck(
                        "Server reachable",
                        "Answered in $elapsed ms · PowerMote ${info.serverVersion ?: "?"} (API ${info.apiVersion})",
                        DoctorState.PASS,
                    ),
                )
                checks.add(DoctorCheck("Token accepted", "Paired with ${info.hostname ?: target.host}", DoctorState.PASS))
                if (info.isOutdated) {
                    checks.add(
                        DoctorCheck(
                            "Server is out of date",
                            "This app expects API $MIN_SERVER_API. Update pc_server.py on the PC.",
                            DoctorState.WARN,
                        ),
                    )
                } else {
                    checks.add(DoctorCheck("Server version", "Up to date for this app.", DoctorState.PASS))
                }
                val quick = buildList {
                    info.batteryPercent?.let { add("Battery $it%${if (info.batteryPlugged == true) " charging" else ""}") }
                    info.uptimeSeconds?.let { add("Up ${formatDuration(it)}") }
                }
                if (quick.isNotEmpty()) checks.add(DoctorCheck("PC right now", quick.joinToString(" · "), DoctorState.INFO))
            }
            is PcResult.Error -> {
                val tokenProblem = ping.message.contains("token", ignoreCase = true)
                checks.add(
                    DoctorCheck(
                        if (tokenProblem) "Token rejected" else "Server unreachable",
                        ping.message,
                        DoctorState.FAIL,
                    ),
                )
                checks.add(
                    DoctorCheck(
                        "Checklist",
                        "Is PowerMote.exe (or start_server.bat) running on the PC? Same Wi-Fi / Tailscale connected? " +
                            "Firewall allows TCP 8765 and UDP 8766 (run setup_pc.bat)?",
                        DoctorState.INFO,
                    ),
                )
            }
        }
        if (found == null) {
            checks.add(
                DoctorCheck(
                    "Wi-Fi discovery",
                    "Skipped — LAN discovery only applies to plain HTTP on the local network.",
                    DoctorState.INFO,
                ),
            )
        } else {
            val match = found.firstOrNull { it.address == target.host && it.port == target.port } ?: found.firstOrNull()
            if (match != null) {
                checks.add(DoctorCheck("Wi-Fi discovery", "Found ${match.hostname} at ${match.displayAddress}", DoctorState.PASS))
            } else {
                checks.add(
                    DoctorCheck(
                        "Wi-Fi discovery",
                        "No PowerMote PC answered. Over a VPN this is expected; on Wi-Fi check UDP 8766 / run setup_pc.bat.",
                        DoctorState.WARN,
                    ),
                )
            }
        }
        if (looksLikeTailscale(target)) {
            checks.add(
                DoctorCheck(
                    "Tailscale address",
                    if (target.https) {
                        "HTTPS tunnel: make sure Tailscale is connected on both devices."
                    } else {
                        "Plain 100.x address: run setup_pc.bat tailscale once so the firewall allows TCP 8765."
                    },
                    DoctorState.INFO,
                ),
            )
        }
        checks
    }

@Composable
internal fun ConnectionDoctorDialog(target: PcTarget, onDismiss: () -> Unit) {
    val context: Context = LocalContext.current
    var attempt by remember { mutableIntStateOf(0) }
    var checks by remember { mutableStateOf<List<DoctorCheck>?>(null) }

    LaunchedEffect(attempt) {
        checks = null
        checks = runConnectionDoctor(target)
    }

    val current = checks
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceCard,
        titleContentColor = TextPrimary,
        textContentColor = TextSecondary,
        shape = RoundedCornerShape(28.dp),
        icon = {
            Box(
                modifier = Modifier
                    .size(50.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(SleepContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Computer, contentDescription = null, tint = SleepIcon, modifier = Modifier.size(26.dp))
            }
        },
        title = { Text("Connection doctor", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (current == null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), color = Accent, strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                        Text("Running checks…", style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                    }
                } else {
                    for (check in current) {
                        DoctorRow(check)
                    }
                    TextButton(
                        onClick = { attempt += 1 },
                        colors = ButtonDefaults.textButtonColors(contentColor = Accent),
                    ) {
                        Text("Run again")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                colors = ButtonDefaults.textButtonColors(contentColor = TextSecondary),
            ) {
                Text("Close")
            }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    val report = buildDoctorReport(target, checks.orEmpty())
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    clipboard?.setPrimaryClip(ClipData.newPlainText("PowerMote diagnostics", report))
                    Toast.makeText(context, "Report copied", Toast.LENGTH_SHORT).show()
                },
                enabled = current != null,
                colors = ButtonDefaults.textButtonColors(contentColor = Accent, disabledContentColor = TextSecondary),
            ) {
                Text("Copy report")
            }
        },
    )
}

@Composable
private fun DoctorRow(check: DoctorCheck) {
    val (icon, tint) = when (check.state) {
        DoctorState.PASS -> Icons.Rounded.CheckCircle to Success
        DoctorState.FAIL -> Icons.Rounded.ErrorOutline to Danger
        DoctorState.WARN -> Icons.Rounded.Info to AccentWarm
        DoctorState.INFO -> Icons.Rounded.Info to TextSecondary
    }
    Row(verticalAlignment = Alignment.Top) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(19.dp))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(check.title, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
            Text(check.detail, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
        }
    }
}
