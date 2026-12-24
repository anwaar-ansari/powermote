package com.powermote.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

const val EXTRA_SHORTCUT_ACTION = "shortcut_action"

class MainActivity : ComponentActivity() {

    private val incomingCommand = mutableStateOf<String?>(null)
    private val incomingShare = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        readIncoming(intent)
        val store = SettingsStore(this)
        setContent {
            var themeMode by remember { mutableStateOf(store.themeMode) }
            val systemDark = isSystemInDarkTheme()
            val dark = themeMode.isDark(systemDark)
            SideEffect {
                // The app's dark themes want light system-bar icons; the light theme wants dark ones.
                enableEdgeToEdge(
                    statusBarStyle = if (dark) {
                        SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                    },
                    navigationBarStyle = if (dark) {
                        SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                    },
                )
            }
            PowerMoteTheme(mode = themeMode) {
                PowerMoteApp(
                    store = store,
                    themeMode = themeMode,
                    onThemeModeChange = {
                        themeMode = it
                        store.themeMode = it
                    },
                    incomingCommand = incomingCommand.value,
                    incomingShare = incomingShare.value,
                    onIncomingConsumed = {
                        incomingCommand.value = null
                        incomingShare.value = null
                    },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readIncoming(intent)
    }

    /**
     * Understands three entry points besides the launcher:
     *  - share sheet (ACTION_SEND, text/plain)      -> Send to PC screen, pre-filled
     *  - powermote://sleep / ... / timer / wake     -> confirmation dialog or timer dialog
     *  - app shortcuts (EXTRA_SHORTCUT_ACTION)      -> same as deep links
     */
    private fun readIncoming(intent: Intent?) {
        if (intent == null) return
        if (intent.action == Intent.ACTION_SEND && intent.type?.startsWith("text/") == true) {
            val shared = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim()?.takeIf { it.isNotEmpty() }
            if (shared != null) {
                incomingShare.value = shared.take(4000)
                incomingCommand.value = null
                return
            }
        }
        if (intent.action == Intent.ACTION_VIEW && intent.data?.scheme == "powermote") {
            val token = (intent.data?.host?.takeIf { it.isNotBlank() }
                ?: intent.data?.pathSegments?.firstOrNull()?.takeIf { it.isNotBlank() })
                ?.lowercase()
            if (!token.isNullOrBlank()) {
                incomingCommand.value = token
                incomingShare.value = null
                return
            }
        }
        intent.getStringExtra(EXTRA_SHORTCUT_ACTION)?.let { extra ->
            incomingCommand.value = extra.lowercase()
            incomingShare.value = null
        }
    }
}

// ---------------------------------------------------------------------------
// App state and navigation
// ---------------------------------------------------------------------------

@Composable
internal fun PowerMoteApp(
    store: SettingsStore,
    themeMode: ThemeMode = ThemeMode.Dark,
    onThemeModeChange: (ThemeMode) -> Unit = {},
    incomingCommand: String? = null,
    incomingShare: String? = null,
    onIncomingConsumed: () -> Unit = {},
) {
    val context = LocalContext.current

    var target by remember { mutableStateOf(store.load()) }
    var configured by remember { mutableStateOf(target.isValid) }
    val firstRun = remember { !store.isConfigured }
    var showOnboarding by rememberSaveable { mutableStateOf(!store.isConfigured && !store.onboardingSeen) }
    var showSettings by rememberSaveable { mutableStateOf(!store.isConfigured && store.onboardingSeen) }
    var confirmSleep by remember { mutableStateOf(store.confirmSleep) }
    var pendingAction by remember { mutableStateOf<PcAction?>(null) }
    var pendingCustom by remember { mutableStateOf<String?>(null) }
    var pendingScene by remember { mutableStateOf<PcScene?>(null) }
    var busyKey by remember { mutableStateOf<String?>(null) }
    var online by remember { mutableStateOf<Boolean?>(null) }
    var info by remember { mutableStateOf<PcInfo?>(null) }
    var pendingSleep by remember { mutableStateOf<PendingAction?>(null) }
    var customActions by remember { mutableStateOf(store.loadCustomActions()) }
    var scenes by remember { mutableStateOf(store.loadScenes()) }
    var showTimerDialog by remember { mutableStateOf(false) }
    var showSendDialog by remember { mutableStateOf(false) }
    var sendInitialText by remember { mutableStateOf("") }
    var showStatsDialog by remember { mutableStateOf(false) }
    var refreshCounter by remember { mutableIntStateOf(0) }
    var pendingForNotification by remember { mutableStateOf<PendingAction?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    BackHandler(enabled = showSettings && configured) { showSettings = false }
    BackHandler(enabled = showSendDialog) { showSendDialog = false }

    fun showSnack(message: String, long: Boolean = false) {
        scope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(
                message = message,
                withDismissAction = true,
                duration = if (long) SnackbarDuration.Long else SnackbarDuration.Short,
            )
        }
    }

    fun applyInfo(newInfo: PcInfo) {
        info = newInfo
        customActions = newInfo.customActions
        store.saveCustomActions(newInfo.customActions)
        scenes = newInfo.scenes
        store.saveScenes(newInfo.scenes)
        pendingSleep = newInfo.pending
        WidgetStatus.push(context, newInfo)
    }

    fun runCommand(key: String, call: () -> PcResult, onOk: (PcResult.Ok) -> String) {
        if (busyKey != null) return
        busyKey = key
        scope.launch {
            val result = withContext(Dispatchers.IO) { call() }
            busyKey = null
            when (result) {
                is PcResult.Ok -> {
                    if (key != "wake") online = true
                    val message = onOk(result)
                    if (message.isNotBlank()) showSnack(message)
                }
                is PcResult.Error -> {
                    if (key != "wake" && isNetworkFailure(result.message)) online = false
                    showSnack(result.message, long = true)
                }
            }
        }
    }

    fun sendAction(action: PcAction) {
        val t = target
        if (!t.isValid) {
            showSettings = true
            return
        }
        runCommand("action:${action.wire}", { PcClient.send(t, action) }) { action.successText }
    }

    fun requestAction(action: PcAction) {
        if (!target.isValid) {
            showSettings = true
            return
        }
        if (action == PcAction.SLEEP && !confirmSleep) sendAction(action) else pendingAction = action
    }

    fun sendCustomAction(name: String) {
        val t = target
        if (!t.isValid) {
            showSettings = true
            return
        }
        runCommand("custom:$name", { PcClient.sendCustom(t, name) }) { "Sent: $name" }
    }

    fun sendMedia(key: MediaKey) {
        val t = target
        if (!t.isValid) {
            showSettings = true
            return
        }
        runCommand("media:${key.wire}", { PcClient.sendMedia(t, key) }) { key.sentText }
    }

    // Multi-file picker → WorkManager background upload queue
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
            if (!target.isValid) {
                showSettings = true
            } else {
                UploadQueue.enqueue(context, uris)
                showSnack(
                    if (uris.size == 1) {
                        "Uploading 1 file in the background — progress is in the notification."
                    } else {
                        "Uploading ${uris.size} files in the background — progress is in the notifications."
                    },
                )
            }
        }
    }

    // Notification permission for the "scheduled" notification with Cancel
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val waiting = pendingForNotification
        pendingForNotification = null
        if (granted && waiting != null) TimerNotifier.show(context, waiting)
    }

    LaunchedEffect(pendingSleep) {
        val current = pendingSleep
        if (current == null) {
            TimerNotifier.cancel(context)
        } else if (
            Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            pendingForNotification = current
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            TimerNotifier.show(context, current)
        }
    }

    // Refresh PC status (online/offline, MAC, custom buttons, schedules, scenes, pending timer)
    LaunchedEffect(target.host, target.port, target.token, target.https, target.basePath, refreshCounter) {
        val t = target
        if (!t.isValid) return@LaunchedEffect
        when (val result = withContext(Dispatchers.IO) { PcClient.ping(t) }) {
            is PcResult.Ok -> {
                online = true
                val newInfo = result.info
                applyInfo(newInfo)
                val newMac = newInfo.mac
                if (!newMac.isNullOrBlank() && newMac != t.mac) {
                    val updated = t.copy(mac = newMac)
                    target = updated
                    store.save(updated)
                }
            }
            is PcResult.Error -> {
                online = false
                if (isNetworkFailure(result.message)) WidgetStatus.pushOffline(context)
            }
        }
    }

    // Deep links, shortcuts and shared text
    LaunchedEffect(incomingCommand, incomingShare, configured, showSettings, showOnboarding) {
        if (incomingCommand != null || incomingShare != null) {
            if (configured && !showSettings && !showOnboarding) {
                when (val command = incomingCommand) {
                    "timer" -> showTimerDialog = true
                    "wake" -> {
                        val t = target
                        if (!t.mac.isNullOrBlank()) {
                            runCommand("wake", { PcClient.wake(t.mac) }) { it.message }
                        }
                    }
                    null -> Unit
                    else -> pcActionForWire(command)?.let { requestAction(it) }
                }
                if (incomingShare != null) {
                    sendInitialText = incomingShare
                    showSendDialog = true
                }
            }
            onIncomingConsumed()
        }
    }

    Scaffold(
        containerColor = Bg,
        snackbarHost = {
            SnackbarHost(snackbarHostState) { data ->
                Snackbar(
                    snackbarData = data,
                    containerColor = SurfaceRaised,
                    contentColor = TextPrimary,
                    actionColor = Accent,
                    dismissActionContentColor = TextSecondary,
                    shape = RoundedCornerShape(16.dp),
                )
            }
        },
    ) { inner ->
        if (showOnboarding) {
            OnboardingScreen(
                modifier = Modifier.padding(inner),
                onFinish = {
                    store.onboardingSeen = true
                    showOnboarding = false
                    showSettings = true
                },
            )
        } else if (showSendDialog) {
            SendToPcScreen(
                initialText = sendInitialText,
                modifier = Modifier.padding(inner),
                onBack = { showSendDialog = false },
                onOpenLink = { url ->
                    showSendDialog = false
                    val t = target
                    runCommand("send:open", { PcClient.openUrl(t, url) }) { it.message }
                },
                onCopyText = { text ->
                    showSendDialog = false
                    val t = target
                    runCommand("send:clip", { PcClient.setClipboard(t, text) }) { it.message }
                },
            )
        } else if (showSettings) {
            SettingsScreen(
                initial = target,
                firstRun = firstRun,
                showBack = !firstRun || configured,
                confirmSleep = confirmSleep,
                themeMode = themeMode,
                modifier = Modifier.padding(inner),
                onBack = { showSettings = false },
                onSave = { newTarget ->
                    val sameEndpoint = target.host == newTarget.host &&
                        target.port == newTarget.port &&
                        target.https == newTarget.https &&
                        target.basePath == newTarget.basePath
                    val withMac = newTarget.copy(mac = target.mac.takeIf { sameEndpoint })
                    store.save(withMac)
                    target = withMac
                    configured = true
                    showSettings = false
                    showSnack("Saved. Your PC is at ${withMac.displayAddress}.")
                },
                onTested = { newTarget, newInfo ->
                    val withMac = newTarget.copy(mac = newInfo.mac ?: target.mac.takeIf { target.host == newTarget.host })
                    store.save(withMac)
                    target = withMac
                    configured = true
                    online = true
                    applyInfo(newInfo)
                },
                onPaired = { newTarget, newInfo ->
                    val withMac = newTarget.copy(mac = newInfo.mac ?: newTarget.mac)
                    store.save(withMac)
                    target = withMac
                    configured = true
                    online = true
                    applyInfo(newInfo)
                    showSettings = false
                    showSnack("Paired with ${newInfo.hostname ?: withMac.host}.")
                },
                onConfirmSleepChange = { value ->
                    confirmSleep = value
                    store.confirmSleep = value
                },
                onThemeModeChange = onThemeModeChange,
            )
        } else {
            HomeScreen(
                target = target,
                online = online,
                info = info,
                pending = pendingSleep,
                customActions = customActions,
                scenes = scenes,
                busyKey = busyKey,
                modifier = Modifier.padding(inner),
                onAction = { action -> requestAction(action) },
                onWake = {
                    val t = target
                    runCommand("wake", { PcClient.wake(t.mac.orEmpty()) }) { it.message }
                },
                onTimer = { showTimerDialog = true },
                onSend = {
                    sendInitialText = ""
                    showSendDialog = true
                },
                onDropFile = {
                    if (!target.isValid) showSettings = true else filePicker.launch(arrayOf("*/*"))
                },
                onStats = {
                    if (target.isValid) showStatsDialog = true else showSettings = true
                },
                onMedia = { key -> sendMedia(key) },
                onCancelPending = {
                    val t = target
                    runCommand("cancel", { PcClient.cancelPending(t) }) {
                        pendingSleep = null
                        "Scheduled action cancelled."
                    }
                },
                onSkipSchedule = { id ->
                    val t = target
                    runCommand("skip:$id", { PcClient.skipSchedule(t, id) }) {
                        refreshCounter += 1
                        "Skipped the next run."
                    }
                },
                onScene = { id ->
                    scenes.firstOrNull { it.id == id }?.let { pendingScene = it }
                },
                onCustom = { name -> pendingCustom = name },
                onOpenSettings = { showSettings = true },
                onRefresh = { refreshCounter += 1 },
            )
        }
    }

    val actionToConfirm = pendingAction
    if (actionToConfirm != null) {
        ConfirmDialog(
            action = actionToConfirm,
            onDismiss = { pendingAction = null },
            onConfirm = {
                pendingAction = null
                sendAction(actionToConfirm)
            },
        )
    }

    val sceneToConfirm = pendingScene
    if (sceneToConfirm != null) {
        AlertDialog(
            onDismissRequest = { pendingScene = null },
            containerColor = SurfaceCard,
            titleContentColor = TextPrimary,
            textContentColor = TextSecondary,
            shape = RoundedCornerShape(28.dp),
            icon = {
                Box(
                    modifier = Modifier
                        .size(50.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(RestartContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Bolt, contentDescription = null, tint = RestartIcon, modifier = Modifier.size(26.dp))
                }
            },
            title = { Text("Run \"${sceneToConfirm.label}\"?", style = MaterialTheme.typography.titleLarge) },
            text = {
                Text(
                    "This runs: ${sceneStepsText(sceneToConfirm.steps)} on your PC, one after another.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingScene = null
                        val t = target
                        runCommand("scene:${sceneToConfirm.id}", { PcClient.runScene(t, sceneToConfirm.id) }) {
                            "Scene \"${sceneToConfirm.label}\" started."
                        }
                    },
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = AccentOn),
                ) {
                    Text("Run scene")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingScene = null },
                    colors = ButtonDefaults.textButtonColors(contentColor = TextSecondary),
                ) {
                    Text("Cancel")
                }
            },
        )
    }

    val customToConfirm = pendingCustom
    if (customToConfirm != null) {
        CustomConfirmDialog(
            name = customToConfirm,
            onDismiss = { pendingCustom = null },
            onConfirm = {
                pendingCustom = null
                sendCustomAction(customToConfirm)
            },
        )
    }

    if (showTimerDialog) {
        ActionTimerDialog(
            pending = pendingSleep,
            onDismiss = { showTimerDialog = false },
            onPick = { action, minutes ->
                showTimerDialog = false
                val t = target
                runCommand("timer", { PcClient.send(t, action, delaySeconds = minutes * 60) }) { ok ->
                    val runAt = ok.scheduledForMs ?: (System.currentTimeMillis() + minutes * 60_000L)
                    pendingSleep = PendingAction(action.wire, runAt)
                    "${action.label} scheduled for ${formatClock(runAt)}."
                }
            },
        )
    }

    if (showStatsDialog) {
        PcStatsDialog(target = target, onDismiss = { showStatsDialog = false })
    }
}

/** Used by the onboarding screen's exit action if it ever needs a target-free launch. */
internal fun isTargetConfigured(context: Context): Boolean =
    SettingsStore(context.applicationContext).isConfigured
