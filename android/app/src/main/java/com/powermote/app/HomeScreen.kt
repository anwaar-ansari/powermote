package com.powermote.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Power
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke as DrawStroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

@Composable
internal fun HomeScreen(
    target: PcTarget,
    online: Boolean?,
    info: PcInfo?,
    pending: PendingAction?,
    customActions: List<String>,
    scenes: List<PcScene>,
    busyKey: String?,
    modifier: Modifier = Modifier,
    onAction: (PcAction) -> Unit,
    onWake: () -> Unit,
    onTimer: () -> Unit,
    onSend: () -> Unit,
    onDropFile: () -> Unit,
    onStats: () -> Unit,
    onMedia: (MediaKey) -> Unit,
    onCancelPending: () -> Unit,
    onSkipSchedule: (String) -> Unit,
    onScene: (String) -> Unit,
    onCustom: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onRefresh: () -> Unit,
) {
    val idle = busyKey == null
    val schedules = info?.schedules.orEmpty()

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp),
    ) {
        Spacer(Modifier.height(12.dp))

        // -- Top stage: blueprint backdrop, brand header, PC hero card ----
        Box(modifier = Modifier.fillMaxWidth()) {
            BlueprintBackdrop(Modifier.matchParentSize())
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    PowerMoteBrand(Modifier.weight(1f))
                    IconButton(onClick = onOpenSettings, modifier = Modifier.size(40.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.Settings,
                            contentDescription = "PC settings",
                            tint = TextPrimary,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }

                Spacer(Modifier.height(16.dp))

                PcHeroCard(
                    target = target,
                    online = online,
                    info = info,
                    onRefresh = onRefresh,
                )
            }
        }

        Spacer(Modifier.height(26.dp))

        Eyebrow("01", "Commands")
        Spacer(Modifier.height(6.dp))
        Text(
            text = "What should\nyour PC do?",
            style = MaterialTheme.typography.headlineLarge,
            color = TextPrimary,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "Tap a command and confirm. Your phone sends it straight to your PC.",
            style = MaterialTheme.typography.bodyMedium,
            color = TextSecondary,
        )

        Spacer(Modifier.height(20.dp))

        // -- Main command bento: Sleep leads, Lock sits beside it ----------
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                ActionButton(
                    action = PcAction.SLEEP,
                    modifier = Modifier.weight(1.45f),
                    busy = busyKey == "action:${PcAction.SLEEP.wire}",
                    enabled = idle,
                    index = "01",
                    height = 150.dp,
                    featured = true,
                    onClick = { onAction(PcAction.SLEEP) },
                )
                ActionButton(
                    action = PcAction.LOCK,
                    modifier = Modifier.weight(1f),
                    busy = busyKey == "action:${PcAction.LOCK.wire}",
                    enabled = idle,
                    index = "02",
                    height = 150.dp,
                    onClick = { onAction(PcAction.LOCK) },
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                ActionButton(
                    action = PcAction.SHUTDOWN,
                    modifier = Modifier.weight(1f),
                    busy = busyKey == "action:${PcAction.SHUTDOWN.wire}",
                    enabled = idle,
                    index = "03",
                    height = 132.dp,
                    onClick = { onAction(PcAction.SHUTDOWN) },
                )
                ActionButton(
                    action = PcAction.RESTART,
                    modifier = Modifier.weight(1f),
                    busy = busyKey == "action:${PcAction.RESTART.wire}",
                    enabled = idle,
                    index = "04",
                    height = 132.dp,
                    onClick = { onAction(PcAction.RESTART) },
                )
            }
        }

        Spacer(Modifier.height(22.dp))
        Eyebrow("02", "Quick tools")
        Spacer(Modifier.height(10.dp))

        // -- Tools + extra actions (scrollable sideways) ------------------
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ExtraChip("Timer", Icons.Rounded.Timer, Accent, busy = busyKey == "timer", enabled = idle, onClick = onTimer)
            if (!target.mac.isNullOrBlank()) {
                ExtraChip("Wake PC", Icons.Rounded.Power, Success, busy = busyKey == "wake", enabled = idle, onClick = onWake)
            }
            ExtraChip("Send to PC", Icons.AutoMirrored.Rounded.Send, Accent, busy = false, enabled = idle, onClick = onSend)
            ExtraChip("Drop file", Icons.Rounded.Upload, AccentWarm, busy = busyKey == "upload", enabled = idle, onClick = onDropFile)
            ExtraChip("PC stats", Icons.Rounded.Computer, Success, busy = false, enabled = idle, onClick = onStats)
            for (extra in listOf(PcAction.HIBERNATE, PcAction.SIGNOUT, PcAction.MONITOR_OFF)) {
                ExtraChip(
                    label = extra.label,
                    icon = extra.icon,
                    tint = extra.style.icon,
                    busy = busyKey == "action:${extra.wire}",
                    enabled = idle,
                    onClick = { onAction(extra) },
                )
            }
        }

        Spacer(Modifier.height(20.dp))
        Eyebrow("03", "Media")
        Spacer(Modifier.height(10.dp))

        // -- Media bar -----------------------------------------------------
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = SurfaceCard,
            border = BorderStroke(1.dp, Stroke),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                for (key in MediaKey.entries) {
                    val busy = busyKey == "media:${key.wire}"
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(46.dp)
                            .alpha(if (idle || busy) 1f else 0.5f)
                            .clip(RoundedCornerShape(16.dp))
                            .clickable(enabled = idle, role = Role.Button, onClick = { onMedia(key) }),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (busy) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), color = Accent, strokeWidth = 2.dp)
                        } else {
                            Icon(
                                imageVector = key.icon,
                                contentDescription = key.label,
                                tint = if (idle) TextPrimary else TextSecondary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }
        }

        if (pending != null) {
            Spacer(Modifier.height(14.dp))
            PendingBanner(
                pending = pending,
                busy = busyKey == "cancel",
                enabled = idle,
                onCancel = onCancelPending,
            )
        }

        if (info != null && info.isOutdated) {
            Spacer(Modifier.height(14.dp))
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = AccentWarm.copy(alpha = 0.08f),
                border = BorderStroke(1.dp, AccentWarm.copy(alpha = 0.30f)),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Icon(Icons.Rounded.Info, contentDescription = null, tint = AccentWarm, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text("PC server is out of date", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                        Text(
                            "Update pc_server.py on your PC to use scheduling, media keys, file drop and stats.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                        )
                    }
                }
            }
        }

        var nextSection = 3

        if (schedules.isNotEmpty()) {
            nextSection += 1
            Spacer(Modifier.height(24.dp))
            Eyebrow(nextSection.toString().padStart(2, '0'), "Schedules")
            Spacer(Modifier.height(10.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (schedule in schedules) {
                    ScheduleRow(
                        schedule = schedule,
                        busy = busyKey == "skip:${schedule.id}",
                        enabled = idle,
                        onSkip = { onSkipSchedule(schedule.id) },
                    )
                }
            }
        }

        if (scenes.isNotEmpty()) {
            nextSection += 1
            Spacer(Modifier.height(24.dp))
            Eyebrow(nextSection.toString().padStart(2, '0'), "Scenes")
            Spacer(Modifier.height(10.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (scene in scenes) {
                    SceneRow(
                        scene = scene,
                        busy = busyKey == "scene:${scene.id}",
                        enabled = idle,
                        onClick = { onScene(scene.id) },
                    )
                }
            }
        }

        if (customActions.isNotEmpty()) {
            nextSection += 1
            Spacer(Modifier.height(24.dp))
            Eyebrow(nextSection.toString().padStart(2, '0'), "On your PC")
            Spacer(Modifier.height(10.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (name in customActions) {
                    CustomActionRow(
                        name = name,
                        busy = busyKey == "custom:$name",
                        enabled = idle,
                        onClick = { onCustom(name) },
                    )
                }
            }
        }

        Spacer(Modifier.height(24.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Lock, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(13.dp))
            Spacer(Modifier.width(6.dp))
            Text(
                text = "Local network or Tailscale  ·  token protected",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
            )
        }
        Spacer(Modifier.height(22.dp))
    }
}

/**
 * Faint blueprint grid and a cool ambient glow behind the top of the screen —
 * the visual thread that ties the app to the PC status page.
 */
@Composable
internal fun BlueprintBackdrop(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val fadeHeight = 560.dp.toPx().coerceAtMost(size.height)
        val gridColor = Stroke
        if (currentPaletteIsDark) {
            val glowCenter = Offset(size.width * 0.12f, 0f)
            val glowRadius = size.width * 0.95f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Accent.copy(alpha = 0.20f), Color.Transparent),
                    center = glowCenter,
                    radius = glowRadius,
                ),
                radius = glowRadius,
                center = glowCenter,
            )
        }
        val step = 44.dp.toPx()
        var x = size.width * 0.09f
        while (x < size.width) {
            drawLine(
                brush = Brush.verticalGradient(
                    colors = listOf(gridColor.copy(alpha = 0.70f), Color.Transparent),
                    startY = 0f,
                    endY = fadeHeight,
                ),
                start = Offset(x, 0f),
                end = Offset(x, fadeHeight),
                strokeWidth = 1f,
            )
            x += step
        }
        var y = 10.dp.toPx()
        while (y < fadeHeight) {
            val fade = 1f - y / fadeHeight
            drawLine(
                color = gridColor.copy(alpha = 0.65f * fade),
                start = Offset(0f, y),
                end = Offset(size.width, y),
                strokeWidth = 1f,
            )
            y += step
        }
    }
}

/** Bolt tile + wordmark, shared by Home, Onboarding and the top of inner screens. */
@Composable
internal fun PowerMoteBrand(modifier: Modifier = Modifier) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(13.dp))
                .background(Accent),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.Bolt, contentDescription = null, tint = AccentOn, modifier = Modifier.size(24.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column {
            Text("PowerMote", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
            Text(
                text = "PC REMOTE",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
                letterSpacing = 1.6.sp,
            )
        }
    }
}

/**
 * The control-deck hero: hostname in display type, status pill, signal arcs,
 * and a stat band (battery, uptime, schedules) whenever the PC is answering.
 */
@Composable
private fun PcHeroCard(
    target: PcTarget,
    online: Boolean?,
    info: PcInfo?,
    onRefresh: () -> Unit,
) {
    val pillText: String
    val pillTint: Color
    when {
        !target.isValid -> {
            pillText = "Not set"
            pillTint = TextSecondary
        }
        online == true -> {
            pillText = "Online"
            pillTint = Success
        }
        online == false -> {
            pillText = "Offline"
            pillTint = Danger
        }
        else -> {
            pillText = "Checking"
            pillTint = TextSecondary
        }
    }
    val pcName = info?.hostname?.takeIf { it.isNotBlank() }
    val name = when {
        !target.isValid -> "No PC set up yet"
        pcName != null -> pcName
        else -> "Your PC"
    }
    val live = online == true && info != null
    val battery = info?.batteryPercent
    val uptime = info?.uptimeSeconds
    val schedules = info?.schedules.orEmpty()
    val hasStats = live && (battery != null || uptime != null || schedules.isNotEmpty())
    // The stat band carries battery and uptime, so the line under the PC name stays the address.
    val subtitle = if (hasStats) target.displayAddress else statusMetaLine(target, info, online)
    val eyebrow = when {
        !target.isValid -> "SET UP"
        live -> "CONNECTED TO"
        online == false -> "NOT REACHABLE"
        else -> "CONNECTING"
    }
    val shape = RoundedCornerShape(28.dp)

    Surface(shape = shape, color = SurfaceCard, border = BorderStroke(1.dp, Stroke)) {
        Box(Modifier.fillMaxWidth()) {
            // Signal arcs + glow radiating from the bottom-right corner.
            Canvas(Modifier.matchParentSize()) {
                val arcColor = when {
                    online == true -> Accent
                    online == false -> Danger
                    else -> TextSecondary
                }
                val origin = Offset(size.width - 18.dp.toPx(), size.height + 26.dp.toPx())
                if (online == true) {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(Success.copy(alpha = 0.18f), Color.Transparent),
                            center = origin,
                            radius = 230.dp.toPx(),
                        ),
                        radius = 230.dp.toPx(),
                        center = origin,
                    )
                }
                for (radius in listOf(96.dp, 148.dp, 200.dp)) {
                    drawCircle(
                        color = arcColor.copy(alpha = 0.12f),
                        radius = radius.toPx(),
                        center = origin,
                        style = DrawStroke(width = 1.dp.toPx()),
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 18.dp, end = 10.dp, top = 12.dp, bottom = 18.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = eyebrow,
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                        letterSpacing = 1.6.sp,
                    )
                    StatusPill(text = pillText, tint = pillTint)
                    IconButton(onClick = onRefresh, enabled = target.isValid, modifier = Modifier.size(38.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Refresh PC status",
                            tint = if (target.isValid) TextPrimary else TextSecondary,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                }

                Spacer(Modifier.height(4.dp))

                Row(
                    modifier = Modifier.padding(end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(54.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(if (online == true) SleepContainer else SurfaceRaised),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Computer,
                            contentDescription = null,
                            tint = if (online == true) SleepIcon else TextSecondary,
                            modifier = Modifier.size(27.dp),
                        )
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = name,
                            style = MaterialTheme.typography.displaySmall,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                if (hasStats) {
                    Spacer(Modifier.height(16.dp))
                    HorizontalDivider(color = Stroke, modifier = Modifier.padding(end = 8.dp))
                    Spacer(Modifier.height(14.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        HeroStat(
                            label = "BATTERY",
                            value = battery?.let { "$it%" } ?: "—",
                            modifier = Modifier.weight(1f),
                            tint = if (info?.batteryPlugged == true) Success else TextPrimary,
                        )
                        StatDivider()
                        HeroStat(
                            label = "UPTIME",
                            value = uptime?.let { formatUptimeShort(it) } ?: "—",
                            modifier = Modifier.weight(1f),
                        )
                        StatDivider()
                        HeroStat(
                            label = "SCHEDULES",
                            value = if (schedules.isEmpty()) "None" else schedules.size.toString(),
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusPill(text: String, tint: Color) {
    Surface(
        shape = RoundedCornerShape(50),
        color = tint.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, tint.copy(alpha = 0.32f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(tint),
            )
            Spacer(Modifier.width(6.dp))
            Text(text, style = MaterialTheme.typography.labelSmall, color = tint, maxLines = 1)
        }
    }
}

@Composable
private fun HeroStat(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    tint: Color = TextPrimary,
) {
    Column(modifier = modifier) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = TextSecondary,
            letterSpacing = 1.2.sp,
            maxLines = 1,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            color = tint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun StatDivider() {
    Box(
        modifier = Modifier
            .padding(horizontal = 10.dp)
            .width(1.dp)
            .height(28.dp)
            .background(Stroke),
    )
}

/** Numbered eyebrow: "01 — Commands". */
@Composable
private fun Eyebrow(index: String, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = index,
            style = MaterialTheme.typography.labelSmall,
            color = Accent,
            letterSpacing = 1.4.sp,
        )
        Spacer(Modifier.width(8.dp))
        Box(
            modifier = Modifier
                .width(18.dp)
                .height(1.dp)
                .background(Stroke),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = TextSecondary,
            letterSpacing = 0.8.sp,
        )
    }
}

@Composable
private fun ActionButton(
    action: PcAction,
    modifier: Modifier = Modifier,
    busy: Boolean,
    enabled: Boolean,
    index: String,
    height: Dp,
    featured: Boolean = false,
    onClick: () -> Unit,
) {
    val style = action.style
    val shape = RoundedCornerShape(28.dp)
    Box(
        modifier = modifier
            .height(height)
            .alpha(if (enabled || busy) 1f else 0.55f)
            .clip(shape)
            .background(Brush.linearGradient(listOf(style.container, style.containerEnd)))
            .border(1.dp, style.icon.copy(alpha = 0.24f), shape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
    ) {
        if (featured) {
            // Quiet oversized echo of the action icon — the tile's own glow.
            Icon(
                imageVector = action.icon,
                contentDescription = null,
                tint = style.icon.copy(alpha = 0.10f),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 4.dp, bottom = 2.dp)
                    .size(104.dp),
            )
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Box(
                    modifier = Modifier
                        .size(if (featured) 46.dp else 42.dp)
                        .clip(RoundedCornerShape(if (featured) 16.dp else 14.dp))
                        .background(style.icon.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center,
                ) {
                    if (busy) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp), color = style.icon, strokeWidth = 2.5.dp)
                    } else {
                        Icon(
                            imageVector = action.icon,
                            contentDescription = null,
                            tint = style.icon,
                            modifier = Modifier.size(if (featured) 26.dp else 23.dp),
                        )
                    }
                }
                Text(
                    text = index,
                    style = MaterialTheme.typography.labelSmall,
                    color = style.label.copy(alpha = 0.55f),
                    letterSpacing = 1.2.sp,
                )
            }
            Column {
                Text(
                    text = action.label,
                    style = if (featured) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium,
                    color = style.label,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = action.tagline,
                    style = MaterialTheme.typography.bodySmall,
                    color = style.label.copy(alpha = 0.72f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun ExtraChip(
    label: String,
    icon: ImageVector,
    tint: Color,
    busy: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(50)
    Surface(
        modifier = Modifier
            .height(44.dp)
            .alpha(if (enabled || busy) 1f else 0.5f)
            .clip(shape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        shape = shape,
        color = SurfaceCard,
        border = BorderStroke(1.dp, Stroke),
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, end = 15.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (busy) {
                CircularProgressIndicator(modifier = Modifier.size(15.dp), color = tint, strokeWidth = 2.dp)
            } else {
                Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(17.dp))
            }
            Spacer(Modifier.width(7.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, color = TextPrimary, maxLines = 1)
        }
    }
}

@Composable
private fun PendingBanner(
    pending: PendingAction,
    busy: Boolean,
    enabled: Boolean,
    onCancel: () -> Unit,
) {
    var now by remember(pending.runAtMs) { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(pending.runAtMs) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1000L)
        }
    }
    val remaining = pending.runAtMs - now
    val subtitle = if (remaining > 0) {
        "Runs on the PC in ${formatRemaining(remaining)} — tap Cancel to stop it."
    } else {
        "Runs on the PC any moment now — tap Cancel to stop it."
    }
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = Accent.copy(alpha = 0.10f),
        border = BorderStroke(1.dp, Accent.copy(alpha = 0.30f)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Accent.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Timer, contentDescription = null, tint = Accent, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = "${actionDisplayName(pending.action)} scheduled for ${formatClock(pending.runAtMs)}",
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                )
            }
            TextButton(
                onClick = onCancel,
                enabled = enabled,
                colors = ButtonDefaults.textButtonColors(contentColor = Accent, disabledContentColor = TextSecondary),
            ) {
                if (busy) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), color = Accent, strokeWidth = 2.dp)
                } else {
                    Text("Cancel")
                }
            }
        }
    }
}

@Composable
private fun ScheduleRow(
    schedule: PcSchedule,
    busy: Boolean,
    enabled: Boolean,
    onSkip: () -> Unit,
) {
    val title = schedule.label ?: actionDisplayName(schedule.action)
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = SurfaceCard,
        border = BorderStroke(1.dp, Stroke),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(13.dp))
                    .background(SleepContainer),
                contentAlignment = Alignment.Center,
            ) {
                if (busy) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), color = SleepIcon, strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Rounded.Timer, contentDescription = null, tint = SleepIcon, modifier = Modifier.size(19.dp))
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = "$title · ${schedule.at}",
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${actionDisplayName(schedule.action)} ${schedule.days} · next ${formatNextRun(schedule.nextRunAtMs)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            TextButton(
                onClick = onSkip,
                enabled = enabled,
                colors = ButtonDefaults.textButtonColors(contentColor = Accent, disabledContentColor = TextSecondary),
            ) {
                Text("Skip next")
            }
        }
    }
}

@Composable
private fun SceneRow(
    scene: PcScene,
    busy: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(18.dp)
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .height(62.dp)
            .alpha(if (enabled || busy) 1f else 0.55f)
            .clip(shape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        shape = shape,
        color = SurfaceCard,
        border = BorderStroke(1.dp, Stroke),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(13.dp))
                    .background(RestartContainer),
                contentAlignment = Alignment.Center,
            ) {
                if (busy) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), color = RestartIcon, strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Rounded.Bolt, contentDescription = null, tint = RestartIcon, modifier = Modifier.size(20.dp))
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = scene.label,
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = sceneStepsText(scene.steps),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun CustomActionRow(
    name: String,
    busy: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(18.dp)
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .height(54.dp)
            .alpha(if (enabled || busy) 1f else 0.55f)
            .clip(shape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        shape = shape,
        color = SurfaceCard,
        border = BorderStroke(1.dp, Stroke),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(SleepContainer),
                contentAlignment = Alignment.Center,
            ) {
                if (busy) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), color = SleepIcon, strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = SleepIcon, modifier = Modifier.size(19.dp))
                }
            }
            Spacer(Modifier.width(12.dp))
            Text(
                text = name,
                style = MaterialTheme.typography.titleSmall,
                color = TextPrimary,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(18.dp))
        }
    }
}
