package com.powermote.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke as DrawStroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private data class OnboardStep(
    val icon: ImageVector,
    val start: Color,
    val end: Color,
    val tint: Color,
    val title: String,
    val body: String,
)

private val ONBOARD_STEPS = listOf(
    OnboardStep(
        icon = Icons.Rounded.Computer,
        start = SleepContainer,
        end = SleepContainerEnd,
        tint = SleepIcon,
        title = "Start the server on your PC",
        body = "Double-click setup_pc.bat once (or PowerMote.exe). It adds itself to startup, opens the firewall and shows a pairing code at http://127.0.0.1:8765/ on the PC.",
    ),
    OnboardStep(
        icon = Icons.Rounded.Wifi,
        start = LockContainer,
        end = LockContainerEnd,
        tint = LockIcon,
        title = "Same Wi-Fi — or Tailscale",
        body = "At home, keep the phone on the same Wi-Fi as the PC. Away from home, install Tailscale on both and use the PC's 100.x address or HTTPS address in settings.",
    ),
    OnboardStep(
        icon = Icons.Rounded.Lock,
        start = RestartContainer,
        end = RestartContainerEnd,
        tint = RestartIcon,
        title = "Pair in seconds",
        body = "Tap Find my PC on Wi-Fi, pick your PC and type the 6-digit code shown on it — or type the address, port and token by hand.",
    ),
)

/**
 * Three illustrated steps shown once before the first connection.
 * A giant ghost numeral and signal rings frame the step icon, like a
 * cover page for each part of the setup.
 */
@Composable
internal fun OnboardingScreen(
    modifier: Modifier = Modifier,
    onFinish: () -> Unit,
) {
    var stepIndex by rememberSaveable { mutableStateOf(0) }
    val step = ONBOARD_STEPS[stepIndex]
    val last = stepIndex == ONBOARD_STEPS.lastIndex

    Box(modifier = modifier.fillMaxSize()) {
        BlueprintBackdrop(Modifier.matchParentSize())
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp),
        ) {
            Spacer(Modifier.height(18.dp))
            PowerMoteBrand()

            Spacer(Modifier.weight(0.55f))

            // -- Illustration stage: signal rings, ghost numeral, icon tile -----
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(228.dp),
            ) {
                Canvas(Modifier.matchParentSize()) {
                    val stageCenter = Offset(84.dp.toPx(), size.height / 2f)
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                Accent.copy(alpha = if (currentPaletteIsDark) 0.20f else 0.10f),
                                Color.Transparent,
                            ),
                            center = stageCenter,
                            radius = 190.dp.toPx(),
                        ),
                        radius = 190.dp.toPx(),
                        center = stageCenter,
                    )
                    for (radius in listOf(96.dp, 136.dp, 176.dp)) {
                        drawCircle(
                            color = Accent.copy(alpha = 0.14f),
                            radius = radius.toPx(),
                            center = stageCenter,
                            style = DrawStroke(width = 1.dp.toPx()),
                        )
                    }
                }
                Text(
                    text = "0${stepIndex + 1}",
                    modifier = Modifier.align(Alignment.CenterEnd),
                    style = MaterialTheme.typography.displayLarge.copy(
                        fontSize = 132.sp,
                        lineHeight = 132.sp,
                        letterSpacing = (-5).sp,
                    ),
                    color = Accent.copy(alpha = if (currentPaletteIsDark) 0.16f else 0.12f),
                    maxLines = 1,
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .padding(start = 10.dp)
                        .size(148.dp)
                        .clip(RoundedCornerShape(44.dp))
                        .background(Brush.linearGradient(listOf(step.start, step.end)))
                        .border(1.dp, step.tint.copy(alpha = 0.30f), RoundedCornerShape(44.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(step.icon, contentDescription = null, tint = step.tint, modifier = Modifier.size(64.dp))
                }
            }

            Spacer(Modifier.height(22.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "STEP ${stepIndex + 1} OF ${ONBOARD_STEPS.size}",
                    style = MaterialTheme.typography.labelSmall,
                    color = Accent,
                    letterSpacing = 1.6.sp,
                )
                Spacer(Modifier.width(10.dp))
                Box(
                    Modifier
                        .weight(1f)
                        .height(1.dp)
                        .background(Stroke),
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(step.title, style = MaterialTheme.typography.headlineMedium, color = TextPrimary)
            Spacer(Modifier.height(10.dp))
            Text(step.body, style = MaterialTheme.typography.bodyMedium, color = TextSecondary)

            Spacer(Modifier.weight(1f))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp),
            ) {
                for (index in ONBOARD_STEPS.indices) {
                    Box(
                        modifier = Modifier
                            .height(6.dp)
                            .width(if (index == stepIndex) 28.dp else 8.dp)
                            .clip(RoundedCornerShape(50))
                            .background(if (index == stepIndex) Accent else Stroke),
                    )
                }
            }

            Spacer(Modifier.height(18.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(
                    onClick = onFinish,
                    colors = ButtonDefaults.textButtonColors(contentColor = TextSecondary),
                ) {
                    Text("Skip")
                }
                Spacer(Modifier.weight(1f))
                Button(
                    onClick = {
                        if (last) onFinish() else stepIndex += 1
                    },
                    modifier = Modifier.height(54.dp),
                    shape = RoundedCornerShape(18.dp),
                    colors = appPrimaryButtonColors(),
                    contentPadding = PaddingValues(horizontal = 28.dp),
                ) {
                    Text(if (last) "Connect my PC" else "Next")
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}
