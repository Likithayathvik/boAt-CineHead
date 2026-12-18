package com.boat.cinehead.ui.remote

import kotlinx.coroutines.flow.first
import androidx.compose.animation.core.animateFloat

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.graphicsLayer
import android.Manifest
import android.os.Build
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import com.boat.cinehead.BuildConfig
import com.boat.cinehead.net.ConnectionState
import com.boat.cinehead.net.ProtocolVersion
import com.boat.cinehead.net.FocusedTextField
import com.boat.cinehead.ui.theme.RemoteBlack
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.saveable.rememberSaveable
import com.boat.cinehead.ui.equalizer.EqualizerScreen
import com.boat.cinehead.ui.equalizer.EqualizerViewModel
import com.boat.cinehead.ui.login.AccountRow
import kotlinx.coroutines.launch

/** Placeholder field the shared [KeyboardModeScreen] renders for the timer-driven
 *  [KeyboardMode.SearchQuery] flow (YouTube TV), which has no real focused field on the
 *  projector: plain (non-password) with an empty prefill. */
private val SEARCH_QUERY_FIELD = FocusedTextField(packageName = "", isPassword = false, text = "")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RemoteScreen(
    viewModel: RemoteViewModel,
    equalizerViewModel: EqualizerViewModel,
    onOpenWifiSetup: () -> Unit,
    onLogOut: (() -> Unit)? = null,
    // 17 Dec 2026 Figma: the app's 4-tab bottom nav (MainShell), drawn under the chat bar.
    navBar: @Composable () -> Unit = {},
    onOpenProjectors: () -> Unit = {},
    onDisconnected: () -> Unit
) {
    // Equalizer is its own tab now (Sound, MainShell); Settings too.
    val tab = MainTab.Remote
    val context = LocalContext.current
    val connectionState by viewModel.connectionState.collectAsState()
    val chatMessages by viewModel.chatMessages.collectAsState()
    val isSending by viewModel.isSending.collectAsState()
    val volume by viewModel.volume.collectAsState()
    val isMuted by viewModel.isMuted.collectAsState()
    val usbSupported by viewModel.usbSupported.collectAsState()
    val menuSupported by viewModel.menuSupported.collectAsState()
    val mouseSupported by viewModel.mouseSupported.collectAsState()
    val mouseOn by viewModel.mouseOn.collectAsState()
    val isPlaying by viewModel.isPlaying.collectAsState()
    val canNext by viewModel.canNext.collectAsState()
    val canPrevious by viewModel.canPrevious.collectAsState()
    val canSeek by viewModel.canSeek.collectAsState()
    val focusSupported by viewModel.focusSupported.collectAsState()
    val isPoweringOff by viewModel.isPoweringOff.collectAsState()
    val statusMessage by viewModel.statusMessage.collectAsState()
    val actionPopup by viewModel.actionPopup.collectAsState()
    // (no agent/server connection concept anymore — commands route on-device)
    val keyboardMode by viewModel.keyboardMode.collectAsState()
    val isSendingText by viewModel.isSendingText.collectAsState()

    val projectorOnWifi by viewModel.projectorOnWifi.collectAsState()
    val showWifiPrompt by viewModel.showWifiPrompt.collectAsState()
    // Also runs when coming back from the Wi-Fi setup screen.
    LaunchedEffect(Unit) { if (connectionState is ConnectionState.Connected) viewModel.refreshProjectorWifi() }
    var micError by remember { mutableStateOf<String?>(null) }
    var confirmPower by remember { mutableStateOf(false) }
    /** Figma "Overlay · Opening app": shown from an app-tile tap until the projector has answered. */
    var openingApp by remember { mutableStateOf<String?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }
    // Indian English voice pack download popup (Android 14+), see VoicePack.
    var voiceDownload by remember { mutableStateOf<VoicePack.DownloadUi?>(null) }
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current

    // 3 Dec 2026: every connect on Android 13+ until installed - check the Indian English on-device voice
    // pack; start its download if available, else remember the phone doesn't have it (VoicePack).
    LaunchedEffect(connectionState is ConnectionState.Connected) {
        if (connectionState !is ConnectionState.Connected) return@LaunchedEffect
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || !VoicePack.needsFirstCheck(context)) return@LaunchedEffect
        // Messages come from VoicePack only when something really happened (see its rules).
        VoicePack.runFirstCheck(
            context,
            lifecycleOwner.lifecycle,
            onMessage = { message -> launch { snackbarHostState.showSnackbar(message) } },
            onDownload = { voiceDownload = it },
        )
    }
    VoiceDownloadPopup(voiceDownload, onClose = { voiceDownload = null })

    LaunchedEffect(connectionState) {
        if (connectionState is ConnectionState.Disconnected || connectionState is ConnectionState.Lost ||
            connectionState is ConnectionState.Busy
        ) {
            onDisconnected()
        }
    }

    // Lite shows the equalizer's sound modes on the remote itself, so read them on every connect.
    val equalizerState by equalizerViewModel.state.collectAsState()
    LaunchedEffect(connectionState) {
        if (BuildConfig.LITE && connectionState is ConnectionState.Connected) equalizerViewModel.refresh()
    }
    // e.g. "Dolby Audio turned off" when a sound mode replaces Dolby - lite has no Equalizer tab to show it.
    LaunchedEffect(equalizerState.notice) {
        if (BuildConfig.LITE) equalizerState.notice?.let {
            snackbarHostState.showSnackbar(it)
            equalizerViewModel.consumeNotice()
        }
    }

    LaunchedEffect(statusMessage) {
        statusMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.consumeStatusMessage()
        }
    }

    var micListening by remember { mutableStateOf(false) }
    var liveTranscript by remember { mutableStateOf("") }
    // Voice: the best guess plus speech recognition's other guesses (used to fix misheard titles).
    val onSpeechResult = rememberUpdatedState<(String, List<String>) -> Unit> { text, others ->
        viewModel.sendChat(text, others)
    }
    val speechToText = remember {
        SpeechToText(
            context = context,
            onResult = { onSpeechResult.value(it, emptyList()) },
            onError = { micError = it },
            onListeningChanged = {
                micListening = it
                liveTranscript = ""
            },
            onPartial = { liveTranscript = it },
            onResultWithAlternatives = { text, others -> onSpeechResult.value(text, others) }
        )
    }
    val micPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) speechToText.toggle()
        else micError = "Microphone permission denied"
    }

    // Keyboard Mode takes over the whole screen rather than popping up on top of the remote
    // controls - render it in place of everything below and stop here. The LaunchedEffects
    // above still keep running across recompositions regardless of this early return, since
    // Compose identifies them by call-site position, not by what runs after them.
    when (val mode = keyboardMode) {
        is KeyboardMode.FieldFocused -> {
            KeyboardModeScreen(
                field = mode.field,
                isSending = isSendingText,
                onSend = { text -> viewModel.sendKeyboardText(text) },
                onBack = { viewModel.cancelSearchKeyboard() }
            )
            return
        }
        KeyboardMode.SearchQuery -> {
            KeyboardModeScreen(
                field = SEARCH_QUERY_FIELD,
                isSending = isSendingText,
                onSend = { text -> viewModel.sendSearchQuery(text) },
                onBack = { viewModel.cancelSearchKeyboard() }
            )
            return
        }
        null -> {}
    }

    Scaffold(
        containerColor = if (BuildConfig.LITE) MaterialTheme.colorScheme.background else com.boat.cinehead.ui.common.ColorBg,
        topBar = {
            if (BuildConfig.LITE) TopAppBar(
                title = { Text("Projector Remote") },
                actions = {
                    IconButton(onClick = onOpenWifiSetup) {
                        Icon(
                            if (projectorOnWifi == false) Icons.Filled.WifiOff else Icons.Filled.Wifi,
                            contentDescription = "Projector Wi-Fi"
                        )
                    }
                    TextButton(onClick = { viewModel.disconnect() }) { Text("Disconnect") }
                }
            ) else Box(Modifier.statusBarsPadding()) {
                // Figma "Header" Type=Device: name + chevron (switch projector), Wi-Fi, Power.
                FigRemoteHeader(
                    name = remember(connectionState) { viewModel.projectorName() } ?: "Projector",
                    wifiOff = projectorOnWifi == false,
                    onSwitchProjector = onOpenProjectors,
                    onWifi = onOpenWifiSetup,
                    onPower = { confirmPower = true },
                    connected = connectionState is ConnectionState.Connected
                )
            }
        },
        bottomBar = {
            // Lite: no chat/voice and no Equalizer tab, so no bottom bar at all.
            if (!BuildConfig.LITE) Column(modifier = Modifier.fillMaxWidth().imePadding()) {
                // The chat bar belongs to the Remote tab only.
                if (tab == MainTab.Remote) {
                    FigCommandBar(
                        isSending = isSending,
                        onSend = { viewModel.sendChat(it) },
                        onMicClick = {
                            val granted = ContextCompat.checkSelfPermission(
                                context, Manifest.permission.RECORD_AUDIO
                            ) == PackageManager.PERMISSION_GRANTED
                            if (granted) speechToText.toggle()
                            else micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        },
                        isListening = micListening,
                        liveTranscript = liveTranscript,
                        modifier = Modifier
                            .background(com.boat.cinehead.ui.common.ColorBg)
                            .padding(horizontal = 16.dp, vertical = 6.dp)
                    )
                }
                navBar()
            }
        }
    ) { padding ->
        when (tab) {
            MainTab.Equalizer -> Box(Modifier.fillMaxSize().padding(padding)) { EqualizerScreen(equalizerViewModel) }
            // Lite: one screen, no scrolling - the remote takes the height the rows below leave.
            MainTab.Remote -> if (BuildConfig.LITE) Column(modifier = Modifier.fillMaxSize().padding(padding)) {
                val projectorName = remember(connectionState) { viewModel.projectorName() }
                RemoteControlPad(volume, isMuted, usbSupported, menuSupported, projectorName, mouseSupported = mouseSupported, mouseOn = mouseOn, modifier = Modifier.weight(1f), onHoldPress = { tool, label -> viewModel.pressButton(tool, label) }, onHoldOk = { down -> viewModel.holdOkKey(down) }, onHoldKey = { key, down -> viewModel.holdDpadKey(key, down) }) { tool, label -> viewModel.pressButton(tool, label) }
                Text(
                    "Media Controls",
                    // 2sp under the other section titles (titleLarge, 22sp).
                    style = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp),
                    modifier = Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp)
                )
                PlayControlRow(isPlaying, canNext, canPrevious, canSeek, onHoldSeek = { forward, down -> viewModel.holdSeekKey(forward, down) }) { tool, label -> viewModel.pressButton(tool, label) }
                SoundModeRow(equalizerState) { equalizerViewModel.selectMode(it) }
                QuickLaunchRow(focusSupported, onFocus = { plus, down -> viewModel.holdFocusKey(plus, down) }) { tool, label -> viewModel.pressButton(tool, label) }
                Spacer(Modifier.height(14.dp))
            } else Box(modifier = Modifier.fillMaxWidth().padding(padding)) {
            LazyColumn(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(bottom = 16.dp)
            ) {
                item { Spacer(Modifier.height(12.dp)) }
                item {
                    // Figma "Remote V1": same tools and hold behaviour as the old pad / rows.
                    FigRemoteBody(
                        volume = volume, isMuted = isMuted, usbSupported = usbSupported, menuSupported = menuSupported,
                        mouseSupported = mouseSupported, mouseOn = mouseOn, isPlaying = isPlaying,
                        canNext = canNext, canPrevious = canPrevious, canSeek = canSeek, focusSupported = focusSupported,
                        onPress = { tool, label ->
                            if (tool.startsWith("launch_")) openingApp = label
                            viewModel.pressButton(tool, label)
                        },
                        onHoldPress = { tool, label -> viewModel.pressButton(tool, label) },
                        onHoldOk = { down -> viewModel.holdOkKey(down) },
                        onHoldKey = { key, down -> viewModel.holdDpadKey(key, down) },
                        onHoldSeek = { forward, down -> viewModel.holdSeekKey(forward, down) },
                        onFocus = { plus, down -> viewModel.holdFocusKey(plus, down) },
                    )
                }
                if (chatMessages.isNotEmpty()) {
                    item {
                        Text(
                            "Conversation",
                            style = com.boat.cinehead.ui.theme.FigmaType.Caption,
                            color = com.boat.cinehead.ui.common.ColorTextSecondary,
                            modifier = Modifier.padding(start = 28.dp, top = 12.dp, bottom = 4.dp)
                        )
                    }
                    items(chatMessages) { message ->
                        Text(
                            text = (if (message.isUser) "You: " else "Agent: ") + message.text,
                            color = com.boat.cinehead.ui.common.ColorTextPrimary,
                            style = com.boat.cinehead.ui.theme.FigmaType.BodyMedium,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 28.dp, vertical = 4.dp)
                        )
                    }
                }
            }
        }
        }
    }

    // Figma "Toast": messages show as a pill near the top of the screen.
    Box(
        Modifier.fillMaxSize().statusBarsPadding().padding(top = 60.dp),
        contentAlignment = Alignment.TopCenter
    ) {
        SnackbarHost(snackbarHostState) { data -> FigToast(data.visuals.message) }
    }

    // 15 Dec 2026: CineAgent on the projector needs its force update (UPDATE_REQUIRED push, or
    // refused while reconnecting). The link is already closed; OK goes back to the projector list.
    (connectionState as? ConnectionState.Error)?.takeIf { ProtocolVersion.isUpdateMessage(it.message) }?.let {
        com.boat.cinehead.ui.common.FigStatusDialog(
            title = "Update required",
            message = "CineAgent on the projector must be updated before you can use the remote. " +
                "Please update it from the app store on the projector, then connect again.",
            confirm = "OK", onConfirm = { viewModel.acknowledgeUpdateRequired() }
        )
    }

    // Popup shown only when a chat/voice command isn't a supported action.
    actionPopup?.let { message ->
        com.boat.cinehead.ui.common.FigStatusDialog(
            title = "Can't do that yet", message = message,
            confirm = "OK", onConfirm = { viewModel.consumeActionPopup() }, onDismiss = { viewModel.consumeActionPopup() }
        )
    }

    micError?.let { message ->
        com.boat.cinehead.ui.common.FigStatusDialog(
            title = "Microphone", message = message,
            confirm = "OK", onConfirm = { micError = null }, onDismiss = { micError = null }
        )
    }

    // Figma "Projector isn't on Wi-Fi".
    if (showWifiPrompt) {
        com.boat.cinehead.ui.common.FigStatusDialog(
            title = "Projector isn’t on Wi-Fi",
            message = "Connect it to your Wi-Fi now? Apps and streaming on the projector need it.",
            cancel = "Later", onCancel = { viewModel.dismissWifiPrompt() },
            confirm = "Set up Wi-Fi", onConfirm = { viewModel.dismissWifiPrompt(); onOpenWifiSetup() },
            onDismiss = { viewModel.dismissWifiPrompt() }
        )
    }

    // Figma "Overlay · Voice": the drawer while the mic listens. Cancel (or Back / tap outside)
    // stops it WITHOUT sending what was heard (17 Dec 2026: it used to send it).
    if (micListening && !BuildConfig.LITE) VoiceDrawer(liveTranscript) { speechToText.cancel() }

    openingApp?.let { app ->
        LaunchedEffect(app) {
            kotlinx.coroutines.delay(700)
            androidx.compose.runtime.snapshotFlow { isSending }.first { !it }
            openingApp = null
        }
        com.boat.cinehead.ui.common.FigStatusDialog(title = "Opening", message = "Opening $app on the projector.", spinner = true)
    }

    // Figma "Turn off <projector>?" before Power (header action).
    if (confirmPower) {
        com.boat.cinehead.ui.common.FigStatusDialog(
            title = "Turn off ${viewModel.projectorName() ?: "the projector"}?",
            message = "It will stop playing. Wake it with its power button.",
            cancel = "Cancel", onCancel = { confirmPower = false },
            confirm = "Turn off", onConfirm = { confirmPower = false; viewModel.pressButton("power", "Power") },
            onDismiss = { confirmPower = false }
        )
    }

    if (connectionState is ConnectionState.Reconnecting && !isPoweringOff) {
        com.boat.cinehead.ui.common.FigStatusDialog(
            title = "Connecting",
            message = "Reconnecting to ${viewModel.projectorName() ?: "the projector"} over Bluetooth.",
            spinner = true
        )
    }

    // Shown for the few seconds between sending POWER and the app disconnecting - the
    // projector itself takes a moment to click through its power dialog.
    if (isPoweringOff) {
        com.boat.cinehead.ui.common.FigStatusDialog(title = "Turning off", message = "Sending power off to the projector.", spinner = true)
    }
}

/** Figma "Overlay · Voice": surface drawer, "Listening…", hint (or what was heard), 128dp accent-wash
 *  halo with an 88dp accent mic, Cancel. */
@Composable
private fun VoiceDrawer(heard: String, onCancel: () -> Unit) {
    com.boat.cinehead.ui.common.FigWindowDialog(
        onDismissRequest = onCancel,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .background(com.boat.cinehead.ui.common.ColorSurface, RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp))
                    .navigationBarsPadding()
                    .padding(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 24.dp)
            ) {
                Box(Modifier.size(40.dp, 4.dp).background(com.boat.cinehead.ui.common.ColorTextDisabled, RoundedCornerShape(2.dp)))
                Text("Listening…", style = com.boat.cinehead.ui.common.SheetTitle, color = com.boat.cinehead.ui.common.ColorTextPrimary, modifier = Modifier.fillMaxWidth())
                Text(
                    heard.ifBlank { "Try “Open YouTube” or “Volume up”." },
                    style = com.boat.cinehead.ui.theme.FigmaType.BodyMedium,
                    color = if (heard.isBlank()) com.boat.cinehead.ui.common.ColorTextSecondary else com.boat.cinehead.ui.common.ColorTextPrimary,
                    modifier = Modifier.fillMaxWidth()
                )
                val pulse = androidx.compose.animation.core.rememberInfiniteTransition(label = "pulse")
                val scale by pulse.animateFloat(
                    1f, 1.3f,
                    androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(900), androidx.compose.animation.core.RepeatMode.Reverse),
                    label = "scale"
                )
                Box(contentAlignment = Alignment.Center, modifier = Modifier.size(128.dp).background(com.boat.cinehead.ui.common.ColorAccentWash, CircleShape)) {
                    Box(Modifier.size(88.dp).graphicsLayer { scaleX = scale; scaleY = scale; alpha = 0.5f }.background(com.boat.cinehead.ui.common.ColorAccent, CircleShape))
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(88.dp).background(com.boat.cinehead.ui.common.ColorAccent, CircleShape)) {
                        com.boat.cinehead.ui.common.FigIcon(com.boat.cinehead.R.drawable.fig_icon_mic, size = 36, tint = Color.White)
                    }
                }
                com.boat.cinehead.ui.common.SecondaryPill("Cancel", onClick = onCancel)
            }
        }
    }
}

/**
 * 3 Dec 2026 (user): popup while the Indian English voice pack downloads, kept until it finishes,
 * with a progress bar; "Turn on the internet to download" while the phone has no internet; then
 * "Download finished" with a tick. Not cancellable: the download runs in the phone's speech service.
 */
@Composable
private fun VoiceDownloadPopup(ui: VoicePack.DownloadUi?, onClose: () -> Unit) {
    val context = LocalContext.current
    when (ui) {
        null -> Unit
        is VoicePack.DownloadUi.Downloading -> {
            // Checked live: the phone resumes the download by itself once internet is back.
            var online by remember { mutableStateOf(VoicePack.hasInternet(context)) }
            LaunchedEffect(Unit) {
                while (true) {
                    online = VoicePack.hasInternet(context)
                    kotlinx.coroutines.delay(2_000)
                }
            }
            AlertDialog(
                onDismissRequest = {},
                properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
                icon = if (online) null else {
                    { Icon(Icons.Filled.WifiOff, contentDescription = null, modifier = Modifier.size(40.dp)) }
                },
                title = { Text(if (online) "Downloading voice pack" else "Turn on the internet") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            if (online) "Indian English voice pack" + (ui.percent?.let { " - $it%" } ?: "")
                            else "Turn on the internet to download the Indian English voice pack. " +
                                "It continues by itself once you are online."
                        )
                        if (online && ui.percent != null) {
                            LinearProgressIndicator(
                                progress = { ui.percent / 100f },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        } else if (online) {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                    }
                },
                confirmButton = {},
            )
        }
        VoicePack.DownloadUi.Finished -> AlertDialog(
            onDismissRequest = onClose,
            icon = {
                Icon(
                    Icons.Filled.CheckCircle, contentDescription = null,
                    tint = Color(0xFF43A047), modifier = Modifier.size(48.dp)
                )
            },
            title = { Text("Download finished") },
            text = { Text("Indian English voice pack is ready. Voice commands now work in Indian English without internet too.") },
            confirmButton = { TextButton(onClick = onClose) { Text("OK") } },
        )
        is VoicePack.DownloadUi.UsingDefault -> AlertDialog(
            onDismissRequest = onClose,
            title = { Text("Indian English not downloaded") },
            text = {
                Text(
                    "Without internet, voice commands will use your phone's language: ${ui.language}. " +
                        "With internet, Indian English is used as usual."
                )
            },
            confirmButton = { TextButton(onClick = onClose) { Text("OK") } },
        )
    }
}
