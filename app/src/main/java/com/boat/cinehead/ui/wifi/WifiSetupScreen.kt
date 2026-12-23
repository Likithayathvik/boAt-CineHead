package com.boat.cinehead.ui.wifi

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.boat.cinehead.R
import com.boat.cinehead.net.ConnectionState
import com.boat.cinehead.ui.common.*
import com.boat.cinehead.ui.theme.FigmaType

/** What the join dialog is asking for: a listed network, or one typed in by hand. */
private data class JoinTarget(val ssid: String, val security: String, val manual: Boolean)

/**
 * Figma "Wi-Fi · Networks" / "Wi-Fi · Connected" (98:29414, 98:29447) with the Wi-Fi password /
 * Add network sheets and the Connecting, Projector is online and network-details dialogs.
 * The flow and messages are unchanged (WifiSetupViewModel).
 */
@Composable
fun WifiSetupScreen(
    viewModel: WifiSetupViewModel,
    onBack: () -> Unit,
    onDisconnected: () -> Unit
) {
    val state by viewModel.state.collectAsState()
    val connectionState by viewModel.connectionState.collectAsState()
    var target by remember { mutableStateOf<JoinTarget?>(null) }
    /** The projector's current network, tapped: ask Disconnect / Cancel instead of a password. */
    var connectedTapped by remember { mutableStateOf<String?>(null) }

    // FLAG_SECURE while this screen is open: no screenshots, screen recording or recent-apps
    // preview of the Wi-Fi setup (the password sheet sets it on its own window too).
    val context = LocalContext.current
    DisposableEffect(Unit) {
        val window = context.findActivity()?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }

    LaunchedEffect(connectionState) {
        if (connectionState is ConnectionState.Disconnected || connectionState is ConnectionState.Lost ||
            connectionState is ConnectionState.Busy
        ) {
            onDisconnected()
        }
    }
    BackHandler(onBack = onBack)
    val deviceName = (connectionState as? ConnectionState.Connected)?.deviceName ?: "the projector"
    val busy = state.scanning || state.joining != null || state.disconnecting != null

    Column(Modifier.fillMaxSize().background(ColorBg).statusBarsPadding().navigationBarsPadding()) {
        // Figma "Header · Wi-Fi": back, Light 32 title, refresh; "Networks for <projector>".
        Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().height(56.dp)) {
                BackButton(onBack = onBack)
                Spacer(Modifier.width(12.dp))
                Text("Wi-Fi", style = FigmaType.PageTitle, color = ColorTextPrimary, modifier = Modifier.weight(1f))
                FigRoundAction(R.drawable.fig_icon_refresh, "Scan again", enabled = !busy) { viewModel.refresh() }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.height(20.dp)) {
                Text("Networks for", style = FigmaType.BodyMedium, color = ColorTextSecondary)
                Text(deviceName, style = FigmaType.BodyMediumStrong, color = ColorTextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        LazyColumn(
            modifier = Modifier.fillMaxWidth().weight(1f),
            contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 32.dp, bottom = 24.dp)
        ) {
            item { StatusCard(state) }
            item {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 16.dp)) {
                    Box(Modifier.weight(1f)) { SectionLabel("Networks the projector can see") }
                    if (state.scanning) CircularProgressIndicator(color = ColorTextPrimary, modifier = Modifier.padding(bottom = 8.dp).size(16.dp), strokeWidth = 2.dp)
                }
            }
            state.scanError?.let { item { Text(it, style = FigmaType.Caption, color = ColorAccentSoft, modifier = Modifier.padding(start = 4.dp, bottom = 8.dp)) } }
            item {
                ListGroup {
                    state.networks.forEach { network ->
                        val isCurrent = network.ssid == state.currentSsid
                        NetworkRow(network, isCurrent = isCurrent) {
                            if (isCurrent) connectedTapped = network.ssid
                            else target = JoinTarget(network.ssid, network.security, manual = false)
                        }
                    }
                    ListRow("Add network (type the name)", icon = R.drawable.fig_icon_plus, chevron = false, enabled = state.joining == null) {
                        target = JoinTarget("", SECURITY_WPA, manual = true)
                    }
                }
            }
        }
    }

    target?.let { t ->
        JoinSheet(
            target = t,
            onDismiss = { target = null },
            onJoin = { ssid, security, password ->
                target = null
                viewModel.join(ssid, security, password, hidden = t.manual)
            }
        )
    }

    connectedTapped?.let { ssid ->
        val network = state.networks.firstOrNull { it.ssid == ssid }
        FigStatusDialog(
            title = ssid,
            message = "Connected · " + signalWord(network?.signal ?: 4) + " signal · " + securityWord(network?.security ?: SECURITY_WPA) +
                "\nThe projector will leave this network. It may join another saved Wi-Fi network by itself.",
            cancel = "Close", onCancel = { connectedTapped = null },
            confirm = "Disconnect", onConfirm = { connectedTapped = null; viewModel.disconnect(ssid) },
            onDismiss = { connectedTapped = null }
        )
    }

    // Figma "Overlay · Scanning networks" (98:29633); can be closed, the scan carries on.
    var scanPopupClosed by remember { mutableStateOf(false) }
    LaunchedEffect(state.scanning) { if (state.scanning) scanPopupClosed = false }
    if (state.scanning && !scanPopupClosed && state.joining == null && state.disconnecting == null) {
        FigStatusDialog(
            title = "Scanning", message = "The projector is looking for Wi-Fi networks.", spinner = true,
            onDismiss = { scanPopupClosed = true }
        )
    }

    state.disconnecting?.let { ssid ->
        FigStatusDialog(title = "Disconnecting", message = "Disconnecting the projector from $ssid.", spinner = true)
    }

    state.joining?.let { ssid ->
        FigStatusDialog(title = "Connecting", message = "Connecting the projector to $ssid. This can take up to 30 seconds.", spinner = true)
    }

    when (val result = state.result) {
        is JoinResult.Connected -> FigStatusDialog(
            title = "Projector is online",
            message = "The projector is connected to ${result.ssid}" + (if (result.ip.isNotBlank()) " (${result.ip})." else "."),
            badge = true,
            confirm = "Done", onConfirm = { viewModel.dismissResult(); onBack() },
            onDismiss = { viewModel.dismissResult() }
        )
        is JoinResult.Failed -> FigStatusDialog(
            title = "Couldn't connect",
            message = result.message,
            cancel = "Close", onCancel = { viewModel.dismissResult() },
            confirm = "Try again", onConfirm = {
                viewModel.dismissResult()
                val known = state.networks.firstOrNull { it.ssid == result.ssid }
                target = JoinTarget(result.ssid, known?.security ?: SECURITY_WPA, manual = known == null)
            },
            onDismiss = { viewModel.dismissResult() }
        )
        is JoinResult.Disconnected -> FigStatusDialog(
            title = "Disconnected",
            message = disconnectedMessage(result.ssid, result.joinedSsid),
            confirm = "OK", onConfirm = { viewModel.dismissResult() },
            onDismiss = { viewModel.dismissResult() }
        )
        is JoinResult.DisconnectFailed -> FigStatusDialog(
            title = "Couldn't disconnect",
            message = result.message,
            confirm = "Close", onConfirm = { viewModel.dismissResult() },
            onDismiss = { viewModel.dismissResult() }
        )
        null -> {}
    }
}

private fun signalWord(signal: Int) = when (signal.coerceIn(1, 4)) { 4 -> "Strong"; 3 -> "Good"; 2 -> "Fair"; else -> "Weak" }
private fun securityWord(security: String) = when (security) { SECURITY_SAE -> "WPA3"; SECURITY_OPEN -> "Open"; else -> "WPA2" }

/** Figma "Status card": surface, radius 32, padding 20; 44dp accent-wash badge, Medium 16 title, Book 13 detail. */
@Composable
private fun StatusCard(state: WifiSetupUiState) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxWidth().background(ColorSurface, RoundedCornerShape(32.dp)).padding(20.dp)
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(44.dp).background(ColorAccentWash, CircleShape)) {
            FigIcon(if (state.currentSsid != null) R.drawable.fig_icon_wifi else R.drawable.fig_icon_wifi_off, size = 22, tint = ColorAccentSoft)
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                when {
                    !state.statusKnown -> "Checking the projector's Wi-Fi…"
                    state.currentSsid != null -> "Connected to ${state.currentSsid}"
                    else -> "Not connected to Wi-Fi"
                },
                style = FigmaType.BodyLargeStrong, color = ColorTextPrimary
            )
            val detail = when {
                state.currentSsid != null && state.currentIp.isNotBlank() -> "IP address ${state.currentIp}"
                state.statusKnown && state.currentSsid == null -> "Pick a network below to connect."
                else -> null
            }
            detail?.let { Text(it, style = FigmaType.Caption, color = ColorTextSecondary) }
        }
    }
}

/** Figma signal: four 4dp bars (6/10/14/18 high, 2dp apart); lit bars primary (accent when connected). */
@Composable
private fun SignalBars(signal: Int, lit: Color) {
    val off = ColorTextDisabled
    Row(Modifier.size(22.dp, 22.dp).padding(top = 2.dp), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.Bottom) {
        listOf(6, 10, 14, 18).forEachIndexed { i, h ->
            Box(Modifier.width(4.dp).height(h.dp).background(if (i < signal.coerceIn(1, 4)) lit else off, RoundedCornerShape(1.dp)))
        }
    }
}

@Composable
private fun NetworkRow(network: WifiNetwork, isCurrent: Boolean, onClick: () -> Unit) {
    Box {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.fillMaxWidth().height(72.dp)
                .clickable(enabled = network.isSupported) { onClick() }
                .padding(horizontal = 20.dp)
        ) {
            SignalBars(network.signal, if (isCurrent) ColorAccent else ColorTextPrimary)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(network.ssid, style = FigmaType.BodyLarge, color = ColorTextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val detail = when {
                    isCurrent -> "Connected"
                    !network.isSupported -> "Not supported from the phone"
                    network.security == SECURITY_SAE -> "WPA3"
                    network.isSecured -> "Secured"
                    else -> "Open"
                }
                Text(detail, style = FigmaType.Caption, color = if (isCurrent) ColorAccent else ColorTextSecondary)
            }
            if (network.isSecured) FigIcon(R.drawable.fig_icon_lock, size = 20, tint = ColorTextSecondary, description = "Secured")
        }
        Box(Modifier.align(Alignment.BottomCenter).padding(horizontal = 20.dp).fillMaxWidth().height(1.dp).background(ColorLine))
    }
}

private fun Context.findActivity(): Activity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}

/** Figma "Overlay · Wi-Fi password" / "Add network". The password lives only in this sheet's state:
 *  never saved (no rememberSaveable), never logged, gone as soon as it closes. Its window is FLAG_SECURE. */
@Composable
private fun JoinSheet(target: JoinTarget, onDismiss: () -> Unit, onJoin: (ssid: String, security: String, password: String) -> Unit) {
    var ssid by remember { mutableStateOf(target.ssid) }
    var security by remember { mutableStateOf(target.security) }
    var password by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    val needsPassword = security != SECURITY_OPEN
    val valid = ssid.isNotEmpty() && isValidWifiPassword(security, password)
    val close = { password = ""; onDismiss() }

    FigSheet(if (target.manual) "Add network" else target.ssid, onDismiss = close, secure = true) {
        if (target.manual) {
            FigTextField("Network name", ssid, { ssid = it })
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(SECURITY_WPA to "WPA/WPA2", SECURITY_SAE to "WPA3", SECURITY_OPEN to "Open").forEach { (value, label) ->
                    val on = security == value
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .height(40.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(if (on) ColorAccentWash else Color.Transparent)
                            .border(1.dp, if (on) Color.Transparent else ColorLine, RoundedCornerShape(999.dp))
                            .clickable { security = value }
                            .padding(horizontal = 16.dp)
                    ) {
                        if (on) FigIcon(R.drawable.fig_icon_check, size = 14, tint = ColorAccentSoft)
                        Text(label, style = FigmaType.Caption, color = if (on) ColorAccentSoft else ColorTextPrimary)
                    }
                }
            }
        }
        if (needsPassword) {
            FigTextField(
                "Password", password, { password = it },
                visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                // Password keyboard with autocorrect off, so it isn't learned or suggested.
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false, imeAction = ImeAction.Done),
                trailing = {
                    Box(Modifier.clickable { showPassword = !showPassword }) {
                        FigIcon(R.drawable.fig_icon_eye, size = 22, tint = if (showPassword) ColorAccentSoft else ColorTextSecondary,
                            description = if (showPassword) "Hide password" else "Show password")
                    }
                }
            )
            Text("Sent to the projector over the encrypted Bluetooth link", style = FigmaType.Caption, color = ColorTextSecondary)
        } else {
            Text("This is an open network: anyone nearby can join it.", style = FigmaType.Caption, color = ColorTextSecondary)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
            SecondaryPill("Cancel", Modifier.weight(1f), onClick = close)
            if (valid) {
                PrimaryButton("Connect", enabled = true, height = 56, modifier = Modifier.weight(1f), onClick = {
                    val typed = password
                    password = ""
                    onJoin(ssid, security, typed)
                })
            } else {
                SecondaryPill("Connect", Modifier.weight(1f), enabled = false) {}
            }
        }
    }
}
