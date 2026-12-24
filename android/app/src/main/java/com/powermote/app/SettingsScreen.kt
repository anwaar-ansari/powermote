package com.powermote.app

import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun SettingsScreen(
    initial: PcTarget,
    firstRun: Boolean,
    showBack: Boolean,
    confirmSleep: Boolean,
    modifier: Modifier = Modifier,
    themeMode: ThemeMode = ThemeMode.Dark,
    onBack: () -> Unit,
    onSave: (PcTarget) -> Unit,
    onTested: (PcTarget, PcInfo) -> Unit,
    onPaired: (PcTarget, PcInfo) -> Unit,
    onConfirmSleepChange: (Boolean) -> Unit,
    onThemeModeChange: (ThemeMode) -> Unit = {},
) {
    val context: Context = LocalContext.current

    var host by rememberSaveable { mutableStateOf(initial.host) }
    var portText by rememberSaveable { mutableStateOf(initial.port.toString()) }
    var token by rememberSaveable { mutableStateOf(initial.token) }
    var tokenVisible by rememberSaveable { mutableStateOf(false) }
    var useHttps by rememberSaveable { mutableStateOf(initial.https) }
    var pathPrefix by rememberSaveable { mutableStateOf(initial.basePath) }
    var showErrors by rememberSaveable { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<PcResult?>(null) }
    var doctorTarget by remember { mutableStateOf<PcTarget?>(null) }

    // Find on Wi-Fi + pairing code
    var discovering by remember { mutableStateOf(false) }
    var discoveryDone by remember { mutableStateOf(false) }
    var foundPcs by remember { mutableStateOf<List<DiscoveredPc>>(emptyList()) }
    var selectedPc by remember { mutableStateOf<DiscoveredPc?>(null) }
    var pairCode by rememberSaveable { mutableStateOf("") }
    var pairing by remember { mutableStateOf(false) }
    var pairError by remember { mutableStateOf<String?>(null) }

    val scope = rememberCoroutineScope()
    val busy = testing || pairing || discovering

    fun selectPc(pc: DiscoveredPc) {
        selectedPc = pc
        host = pc.address
        portText = pc.port.toString()
        useHttps = false
        pathPrefix = ""
        pairCode = ""
        pairError = null
        showErrors = false
        testResult = null
    }

    fun startDiscovery() {
        if (busy) return
        discovering = true
        discoveryDone = false
        foundPcs = emptyList()
        selectedPc = null
        pairError = null
        scope.launch {
            val pcs = withContext(Dispatchers.IO) { PcDiscovery.discover(context) }
            discovering = false
            discoveryDone = true
            foundPcs = pcs
            if (pcs.size == 1) selectPc(pcs[0])
        }
    }

    fun startPairing() {
        val pc = selectedPc
        if (pc == null || pairCode.length != 6 || busy) return
        pairing = true
        pairError = null
        scope.launch {
            val result = withContext(Dispatchers.IO) { PcClient.pair(pc.address, pc.port, pairCode) }
            pairing = false
            when (result) {
                is PcResult.Ok -> {
                    val newToken = result.info.token
                    if (newToken.isNullOrBlank()) {
                        pairError = "Your PC did not return a token. Update pc_server.py on the PC and try again."
                    } else {
                        onPaired(
                            PcTarget(pc.address, pc.port, newToken, result.info.mac, https = false, basePath = ""),
                            result.info,
                        )
                    }
                }
                is PcResult.Error -> pairError = result.message
            }
        }
    }

    val hostError = when {
        host.isBlank() -> "Enter your PC's address"
        host.any { it.isWhitespace() || it == '/' || it == ':' } -> "Just the address, e.g. 192.168.1.50 or my-pc.ts.net"
        else -> null
    }
    val portError = if (portText.toIntOrNull() in 1..65535) null else "1 to 65535"
    val tokenError = if (token.isBlank()) "Enter the token shown on the PC" else null
    val pathError = if (pathPrefix.any { it.isWhitespace() || it == '?' || it == '#' } || pathPrefix.trim('/').length > 100) {
        "No spaces or ? # — leave empty for Tailscale serve"
    } else {
        null
    }
    val fieldColors = appTextFieldColors()
    val switchColors = SwitchDefaults.colors(
        checkedThumbColor = AccentOn,
        checkedTrackColor = Accent,
        uncheckedThumbColor = TextSecondary,
        uncheckedTrackColor = SurfaceRaised,
        uncheckedBorderColor = Stroke,
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .imePadding()
            .padding(horizontal = 20.dp),
    ) {
        Spacer(Modifier.height(10.dp))

        Row(verticalAlignment = Alignment.CenterVertically) {
            if (showBack) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = TextPrimary)
                }
                Spacer(Modifier.width(4.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(
                    text = "PC REMOTE",
                    style = MaterialTheme.typography.labelSmall,
                    color = Accent,
                    letterSpacing = 1.6.sp,
                )
                Text(
                    text = if (firstRun) "Connect your PC" else "PC settings",
                    style = MaterialTheme.typography.headlineSmall,
                    color = TextPrimary,
                )
            }
        }

        Spacer(Modifier.height(8.dp))
        Text(
            text = if (firstRun) {
                "Start the PowerMote server on your PC, then let the app find it on your Wi-Fi. No typing the address or token."
            } else {
                "Change the address, port or token, pair with a new code, or switch to HTTPS for Tailscale and tunnels."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = TextSecondary,
        )

        Spacer(Modifier.height(16.dp))

        // -- Find on Wi-Fi + pairing code ----------------------------------
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = SurfaceCard,
            border = BorderStroke(1.dp, Stroke),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("Pair on your Wi-Fi", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                Text(
                    text = "Both devices must be on the same Wi-Fi network. The PC shows a 6-digit pairing code at http://127.0.0.1:${portText.ifBlank { SettingsStore.DEFAULT_PORT.toString() }}/ (or in its console window).",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                )

                OutlinedButton(
                    onClick = { startDiscovery() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    enabled = !busy,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, Stroke),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = TextPrimary,
                        disabledContentColor = TextSecondary,
                    ),
                ) {
                    if (discovering) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), color = Accent, strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("Searching your Wi-Fi…", maxLines = 1)
                    } else {
                        Icon(Icons.Rounded.Wifi, contentDescription = null, tint = Accent, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Find my PC on Wi-Fi", maxLines = 1)
                    }
                }

                if (discoveryDone && foundPcs.isEmpty() && !discovering) {
                    Text(
                        text = "No PowerMote PC answered. Check that the server is running on the PC, and that the phone is on the same Wi-Fi (not mobile data or a guest network).",
                        style = MaterialTheme.typography.bodySmall,
                        color = Danger,
                    )
                }

                for (pc in foundPcs) {
                    val selected = selectedPc == pc
                    val shape = RoundedCornerShape(14.dp)
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(shape)
                            .clickable(enabled = !busy, role = Role.Button, onClick = { selectPc(pc) }),
                        shape = shape,
                        color = if (selected) Accent.copy(alpha = 0.12f) else SurfaceRaised,
                        border = BorderStroke(1.dp, if (selected) Accent.copy(alpha = 0.6f) else Stroke),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Computer,
                                contentDescription = null,
                                tint = if (selected) Accent else TextSecondary,
                                modifier = Modifier.size(22.dp),
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = pc.hostname,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(pc.displayAddress, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                            }
                            if (selected) {
                                Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = Accent, modifier = Modifier.size(20.dp))
                            }
                        }
                    }
                }

                val chosen = selectedPc
                if (chosen != null) {
                    Text(
                        text = "Enter the 6-digit pairing code shown at http://127.0.0.1:${chosen.port}/ on your PC, or in the server window.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedTextField(
                            value = pairCode,
                            onValueChange = {
                                pairCode = it.filter(Char::isDigit).take(6)
                                pairError = null
                            },
                            modifier = Modifier.weight(1f),
                            enabled = !busy,
                            singleLine = true,
                            label = { Text("Pairing code") },
                            placeholder = { Text("123456") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
                            colors = fieldColors,
                            shape = RoundedCornerShape(16.dp),
                        )
                        Button(
                            onClick = { startPairing() },
                            modifier = Modifier.height(56.dp),
                            enabled = pairCode.length == 6 && !busy,
                            shape = RoundedCornerShape(16.dp),
                            colors = appPrimaryButtonColors(),
                            contentPadding = PaddingValues(horizontal = 18.dp),
                        ) {
                            if (pairing) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), color = AccentOn, strokeWidth = 2.dp)
                                Spacer(Modifier.width(8.dp))
                                Text("Pairing…", maxLines = 1)
                            } else {
                                Text("Pair", maxLines = 1)
                            }
                        }
                    }
                    val error = pairError
                    if (error != null) {
                        Text(error, style = MaterialTheme.typography.bodySmall, color = Danger)
                    }
                    TextButton(
                        onClick = {
                            selectedPc = null
                            pairCode = ""
                            pairError = null
                        },
                        enabled = !pairing,
                        contentPadding = PaddingValues(0.dp),
                        colors = ButtonDefaults.textButtonColors(contentColor = TextSecondary),
                    ) {
                        Text("Clear selection")
                    }
                }
            }
        }

        Spacer(Modifier.height(18.dp))

        Row(verticalAlignment = Alignment.CenterVertically) {
            HorizontalDivider(modifier = Modifier.weight(1f), color = Stroke)
            Text("  or enter it manually  ", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            HorizontalDivider(modifier = Modifier.weight(1f), color = Stroke)
        }

        Spacer(Modifier.height(14.dp))

        OutlinedTextField(
            value = host,
            onValueChange = { host = it.take(120) },
            modifier = Modifier.fillMaxWidth(),
            enabled = !busy,
            singleLine = true,
            label = { Text("PC address") },
            placeholder = { Text("192.168.1.50") },
            isError = showErrors && hostError != null,
            supportingText = {
                Text(if (showErrors && hostError != null) hostError else "LAN IP, Tailscale 100.x address or MagicDNS name")
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
            colors = fieldColors,
            shape = RoundedCornerShape(16.dp),
        )

        Spacer(Modifier.height(6.dp))

        OutlinedTextField(
            value = portText,
            onValueChange = { portText = it.filter(Char::isDigit).take(5) },
            modifier = Modifier.fillMaxWidth(),
            enabled = !busy,
            singleLine = true,
            label = { Text("Port") },
            placeholder = { Text(SettingsStore.DEFAULT_PORT.toString()) },
            isError = showErrors && portError != null,
            supportingText = {
                Text(if (showErrors && portError != null) portError else "Usually 8765 on LAN, or 443 with Tailscale serve / HTTPS")
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
            colors = fieldColors,
            shape = RoundedCornerShape(16.dp),
        )

        Spacer(Modifier.height(6.dp))

        OutlinedTextField(
            value = token,
            onValueChange = { token = it.take(128) },
            modifier = Modifier.fillMaxWidth(),
            enabled = !busy,
            singleLine = true,
            label = { Text("Token") },
            placeholder = { Text("Paste the token") },
            isError = showErrors && tokenError != null,
            supportingText = {
                Text(if (showErrors && tokenError != null) tokenError else "Shown on the status page or in the server window")
            },
            visualTransformation = if (tokenVisible) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                IconButton(onClick = { tokenVisible = !tokenVisible }) {
                    Icon(
                        imageVector = if (tokenVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                        contentDescription = if (tokenVisible) "Hide token" else "Show token",
                        tint = TextSecondary,
                    )
                }
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
            colors = fieldColors,
            shape = RoundedCornerShape(16.dp),
        )

        Spacer(Modifier.height(10.dp))

        // -- HTTPS / remote access -----------------------------------------
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = SurfaceCard,
            border = BorderStroke(1.dp, Stroke),
        ) {
            Column(Modifier.fillMaxWidth().padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Use HTTPS", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                        Text(
                            "For Tailscale serve, a tunnel or a reverse proxy. LAN pairing stays on HTTP.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Switch(
                        checked = useHttps,
                        onCheckedChange = {
                            useHttps = it
                            testResult = null
                        },
                        enabled = !busy,
                        colors = switchColors,
                        modifier = Modifier.testTag("https-switch"),
                    )
                }
                if (useHttps) {
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = pathPrefix,
                        onValueChange = { pathPrefix = it.take(100) },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !busy,
                        singleLine = true,
                        label = { Text("URL path (optional)") },
                        placeholder = { Text("/powermote") },
                        isError = showErrors && pathError != null,
                        supportingText = {
                            Text(
                                if (showErrors && pathError != null) {
                                    pathError
                                } else {
                                    "Only if your proxy serves PowerMote under a sub-path. Tailscale serve needs no path."
                                },
                            )
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
                        colors = fieldColors,
                        shape = RoundedCornerShape(16.dp),
                    )
                }
            }
        }

        Spacer(Modifier.height(16.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(
                onClick = {
                    showErrors = true
                    val parsed = parseTarget(host, portText, token, useHttps, pathPrefix)
                    if (parsed != null) {
                        testResult = null
                        testing = true
                        scope.launch {
                            val result = withContext(Dispatchers.IO) { PcClient.ping(parsed) }
                            testing = false
                            testResult = result
                            if (result is PcResult.Ok) {
                                onTested(parsed.copy(mac = result.info.mac), result.info)
                            }
                        }
                    }
                },
                modifier = Modifier
                    .weight(1f)
                    .height(52.dp),
                enabled = !busy,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, Stroke),
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = TextPrimary,
                    disabledContentColor = TextSecondary,
                ),
                contentPadding = PaddingValues(horizontal = 10.dp),
            ) {
                if (testing) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), color = Accent, strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text("Testing…", maxLines = 1)
                } else {
                    Text("Test connection", maxLines = 1)
                }
            }

            Button(
                onClick = {
                    showErrors = true
                    testResult = null
                    val parsed = parseTarget(host, portText, token, useHttps, pathPrefix)
                    if (parsed != null) onSave(parsed)
                },
                modifier = Modifier
                    .weight(1f)
                    .height(52.dp),
                enabled = !busy,
                shape = RoundedCornerShape(16.dp),
                colors = appPrimaryButtonColors(),
                contentPadding = PaddingValues(horizontal = 10.dp),
            ) {
                Text(if (firstRun) "Save & connect" else "Save", maxLines = 1)
            }
        }

        val result = testResult
        if (result != null) {
            Spacer(Modifier.height(16.dp))
            TestResultCard(result)
        }

        Spacer(Modifier.height(12.dp))
        OutlinedButton(
            onClick = {
                showErrors = true
                val parsed = parseTarget(host, portText, token, useHttps, pathPrefix)
                val targetForDoctor = parsed ?: initial.takeIf { it.isValid }
                if (targetForDoctor != null) doctorTarget = targetForDoctor
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp),
            enabled = !busy,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, Stroke),
            colors = ButtonDefaults.outlinedButtonColors(
                contentColor = TextPrimary,
                disabledContentColor = TextSecondary,
            ),
        ) {
            Icon(Icons.Rounded.Computer, contentDescription = null, tint = Accent, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Connection doctor")
        }

        Spacer(Modifier.height(20.dp))

        // -- Behaviour -----------------------------------------------------
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = SurfaceCard,
            border = BorderStroke(1.dp, Stroke),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Ask before Sleep", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                    Text(
                        "When off, tapping Sleep sends it right away. Other actions always ask.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                    )
                }
                Spacer(Modifier.width(10.dp))
                Switch(
                    checked = confirmSleep,
                    onCheckedChange = onConfirmSleepChange,
                    colors = switchColors,
                    modifier = Modifier.testTag("sleep-confirm-switch"),
                )
            }
        }

        Spacer(Modifier.height(14.dp))

        Surface(
            shape = RoundedCornerShape(24.dp),
            color = SurfaceCard,
            border = BorderStroke(1.dp, Stroke),
        ) {
            Column(Modifier.fillMaxWidth().padding(14.dp)) {
                Text("Appearance", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                Spacer(Modifier.height(2.dp))
                Text(
                    "Follows the phone in System mode. Pure black saves OLED power.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                )
                Spacer(Modifier.height(12.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (row in ThemeMode.entries.chunked(2)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            for (option in row) {
                                ThemeOption(
                                    mode = option,
                                    selected = themeMode == option,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("theme-option-${option.storage}"),
                                    onClick = { onThemeModeChange(option) },
                                )
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(28.dp))
    }

    val doctor = doctorTarget
    if (doctor != null) {
        ConnectionDoctorDialog(target = doctor, onDismiss = { doctorTarget = null })
    }
}

@Composable
private fun ThemeOption(
    mode: ThemeMode,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(14.dp)
    Surface(
        modifier = modifier
            .height(44.dp)
            .clip(shape)
            .clickable(role = Role.RadioButton, onClick = onClick),
        shape = shape,
        color = if (selected) Accent.copy(alpha = 0.14f) else SurfaceRaised,
        border = BorderStroke(1.dp, if (selected) Accent else Stroke),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            if (selected) {
                Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = Accent, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(6.dp))
            }
            Text(
                text = mode.label,
                style = MaterialTheme.typography.labelMedium,
                color = if (selected) TextPrimary else TextSecondary,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun TestResultCard(result: PcResult) {
    val ok = result is PcResult.Ok
    val tint = if (ok) Success else Danger
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = tint.copy(alpha = 0.09f),
        border = BorderStroke(1.dp, tint.copy(alpha = 0.3f)),
    ) {
        Row(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.Top) {
            Icon(
                imageVector = if (ok) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(22.dp),
            )
            Spacer(Modifier.width(10.dp))
            Column {
                Text(
                    text = if (ok) "Connected" else "Connection failed",
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = when (result) {
                        is PcResult.Ok -> listOfNotNull(result.info.hostname, result.info.os)
                            .joinToString("  ·  ")
                            .ifBlank { result.message }
                        is PcResult.Error -> result.message
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                )
                if (result is PcResult.Ok && result.info.isOutdated) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "This PC server is older than the app. Update pc_server.py to unlock every feature.",
                        style = MaterialTheme.typography.bodySmall,
                        color = AccentWarm,
                    )
                }
            }
        }
    }
}
