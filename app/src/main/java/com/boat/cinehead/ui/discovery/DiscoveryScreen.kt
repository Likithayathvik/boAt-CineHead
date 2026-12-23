package com.boat.cinehead.ui.discovery

import androidx.compose.ui.draw.drawBehind
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.boat.cinehead.R
import com.boat.cinehead.net.ConnectionState
import com.boat.cinehead.net.ble.BleProjector
import com.boat.cinehead.net.ble.BleProjectorScanner
import com.boat.cinehead.ui.common.ColorAccent
import com.boat.cinehead.ui.common.ColorBg
import com.boat.cinehead.ui.common.ColorConnected
import com.boat.cinehead.ui.common.ColorLine
import com.boat.cinehead.ui.common.ColorSurface
import com.boat.cinehead.ui.common.ColorSurfaceRaised
import com.boat.cinehead.ui.common.ColorTextDisabled
import com.boat.cinehead.ui.common.ColorTextPrimary
import com.boat.cinehead.ui.common.ColorTextSecondary
import com.boat.cinehead.ui.common.ConfirmSheet
import com.boat.cinehead.ui.common.ConnectedSubtitle
import com.boat.cinehead.ui.common.EmptyStateScreen
import com.boat.cinehead.ui.common.EmptyTitle36
import com.boat.cinehead.ui.common.FigDialog
import com.boat.cinehead.ui.common.FigHeader
import com.boat.cinehead.ui.common.FigIcon
import com.boat.cinehead.ui.common.FigRoundAction
import com.boat.cinehead.ui.common.PrimaryButton
import com.boat.cinehead.ui.common.ProjectorSilhouette
import com.boat.cinehead.ui.common.SelectedTileBrush
import com.boat.cinehead.ui.common.SubtitleText
import com.boat.cinehead.ui.theme.Book
import com.boat.cinehead.ui.theme.FigmaType
import com.boat.cinehead.ui.theme.Klarheit

/**
 * Figma "Discover" (Projectors tab): No projector / Searching empty states, then the device strip
 * (216dp photo tiles + "Scan again"), page indicator and the "Projector sheet" with the projectors
 * found and Connect. While connected it shows that projector with Open remote / Disconnect.
 * Scanning, permissions and connecting are unchanged (DiscoveryViewModel).
 */
@Composable
fun DiscoveryScreen(
    viewModel: DiscoveryViewModel,
    onOpenRemote: () -> Unit,
    onDisconnect: () -> Unit,
) {
    val context = LocalContext.current
    val devices by viewModel.devices.collectAsState()
    val isScanning by viewModel.isScanning.collectAsState()
    val connectionState by viewModel.connectionState.collectAsState()
    val readiness by viewModel.readiness.collectAsState()
    val connectError by viewModel.connectError.collectAsState()
    var permissionAsked by rememberSaveable { mutableStateOf(false) }
    var permissionDialogClosed by rememberSaveable { mutableStateOf(false) }
    var bluetoothDialogClosed by rememberSaveable { mutableStateOf(false) }
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmDisconnect by remember { mutableStateOf(false) }
    /** Name of the projector the user tapped Connect on (Figma "Connecting" popup). */
    var connectingName by remember { mutableStateOf<String?>(null) }
    /** A scan the user started (refresh / Scan tile): Figma "Scanning" popup while it runs. */
    var manualScan by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        permissionAsked = true
        viewModel.refreshReadiness()
    }
    val enableBluetoothLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        viewModel.refreshReadiness()
    }
    fun askPermission() {
        if (permissionAsked) {
            // Denied before: Android may no longer show the prompt, so go to the app's settings.
            context.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } else {
            permissionLauncher.launch(BleProjectorScanner.requiredPermissions())
        }
    }

    // Search only while this screen is really in front (also after coming back from another app).
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_START) viewModel.setVisible(true)
            if (event == androidx.lifecycle.Lifecycle.Event.ON_STOP) viewModel.setVisible(false)
        }
        lifecycleOwner.lifecycle.addObserver(observer) // replays ON_START when already started
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.setVisible(false)
        }
    }
    /** Nothing heard for a while: say what to check, the search goes on. */
    var searchingLong by remember { mutableStateOf(false) }
    LaunchedEffect(isScanning) {
        searchingLong = false
        if (isScanning) {
            kotlinx.coroutines.delay(20_000L)
            searchingLong = true
        }
    }

    val connected = connectionState as? ConnectionState.Connected
    val isConnecting = connectionState is ConnectionState.Connecting
    val autoConnecting by viewModel.autoConnecting.collectAsState()
    // Only a tap on Connect locks the list: during the silent reconnect to the saved projector the
    // user can still pick another one (that stops the reconnect first).
    val connectLocked = isConnecting && !autoConnecting
    val isSearching = isScanning || isConnecting

    val header: @Composable () -> Unit = {
        FigHeader(
            "Discover",
            subtitle = {
                when {
                    connected != null -> ConnectedSubtitle(connected.deviceName)
                    isConnecting -> SubtitleText("Connecting…")
                    isSearching -> SubtitleText("Searching nearby…")
                    else -> SubtitleText("Nearby CineHead projectors")
                }
            },
            actions = {
                FigRoundAction(
                    R.drawable.fig_icon_refresh, "Scan",
                    enabled = !isConnecting && connected == null && readiness == BluetoothReadiness.READY
                ) { manualScan = true; viewModel.scan() }
            }
        )
    }

    when {
        connected != null -> ConnectedView(header, connected.deviceName, onOpenRemote) { confirmDisconnect = true }

        readiness != BluetoothReadiness.READY -> EmptyStateScreen(
            header = header,
            title = "No projector\nconnected",
            titleStyle = EmptyTitle36,
            body = when (readiness) {
                BluetoothReadiness.NEEDS_PERMISSION -> "CineHead finds and controls your projector over Bluetooth. Allow access to nearby devices to continue."
                BluetoothReadiness.OFF -> "Bluetooth is off. CineHead needs it to find and control your projector."
                else -> "This phone doesn't support Bluetooth Low Energy, which CineHead needs."
            },
            button = when (readiness) {
                BluetoothReadiness.NEEDS_PERMISSION -> if (permissionAsked) "Open app settings" else "Allow Bluetooth"
                BluetoothReadiness.OFF -> "Turn on Bluetooth"
                else -> "Bluetooth not supported"
            },
            buttonEnabled = readiness != BluetoothReadiness.UNSUPPORTED,
            onButton = {
                if (readiness == BluetoothReadiness.NEEDS_PERMISSION) askPermission()
                else enableBluetoothLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
            }
        )

        devices.isEmpty() && isSearching -> EmptyStateScreen(
            header = header,
            title = if (isConnecting) "Connecting to\nyour projector…" else "Looking for\nprojectors…",
            titleStyle = EmptyTitle36,
            body = if (searchingLong) "Still looking. Check that the projector is switched on and close to your phone."
                else "Keep the projector switched on and nearby. This only takes a few seconds.",
            button = if (isConnecting) "Connecting…" else "Scanning…",
            buttonEnabled = false,
            onButton = {},
            cardOverlay = {
                CircularProgressIndicator(
                    color = ColorTextPrimary, strokeWidth = 2.dp,
                    modifier = Modifier.offset(y = 6.dp).size(30.dp)
                )
            }
        )

        devices.isEmpty() -> EmptyStateScreen(
            header = header,
            title = "No projector\nconnected",
            titleStyle = EmptyTitle36,
            body = if (BleProjectorScanner.locationNeededButOff(context)) {
                "Turn on Location: on this Android version it's needed to find Bluetooth devices."
            } else {
                "Switch on your CineHead projector and keep it close to your phone. We'll find it for you."
            },
            button = "Scan for projectors",
            onButton = { viewModel.scan() }
        )

        else -> DevicesView(
            header = header,
            devices = devices,
            selectedId = selectedId?.takeIf { id -> devices.any { it.deviceId == id } },
            locked = connectLocked,
            connecting = connectLocked,
            onSelect = { selectedId = it.deviceId },
            onScan = { manualScan = true; viewModel.scan() },
            onConnect = { connectingName = it.name; viewModel.connect(it) }
        )
    }

    // Figma "Overlay · Scanning projectors" (98:29630), for a scan the user started from the list.
    // The popup covers the first scan only; checking for projectors not heard yet goes on quietly.
    LaunchedEffect(isScanning, manualScan) {
        if (!isScanning) manualScan = false
        else if (manualScan) {
            kotlinx.coroutines.delay(BleProjectorScanner.SCAN_WINDOW_MS)
            manualScan = false
        }
    }
    if (manualScan && isScanning && devices.isNotEmpty() && connected == null && !isConnecting) {
        com.boat.cinehead.ui.common.FigStatusDialog(
            title = "Scanning", message = "Looking for CineHead projectors nearby.", spinner = true,
            onDismiss = { manualScan = false }
        )
    }
    // Figma "Overlay · Connecting projector" (98:29640) after Connect.
    if (connectLocked && devices.isNotEmpty()) {
        com.boat.cinehead.ui.common.FigStatusDialog(
            title = "Connecting",
            message = "Pairing with ${connectingName ?: "the projector"} over Bluetooth.",
            spinner = true
        )
    }

    // Figma "Permission Required" dialogs; Dev Note: shown at once when a mandatory permission is missing.
    if (readiness == BluetoothReadiness.NEEDS_PERMISSION && !permissionDialogClosed) {
        FigDialog(
            title = "Permission Required",
            message = "Allow access to\u00a0detect and connect to nearby bluetooth devices.",
            confirm = "Confirm", cancel = "Not Now",
            onConfirm = { permissionDialogClosed = true; askPermission() },
            onDismiss = { permissionDialogClosed = true }
        )
    }
    if (readiness == BluetoothReadiness.OFF && !bluetoothDialogClosed) {
        FigDialog(
            title = "Permission Required",
            message = "Please turn on your phone’s Bluetooth to connect and communicate with your device.",
            confirm = "Confirm", cancel = "Not Now",
            onConfirm = {
                bluetoothDialogClosed = true
                enableBluetoothLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
            },
            onDismiss = { bluetoothDialogClosed = true }
        )
    }

    (connectionState as? ConnectionState.Busy)?.let { busy ->
        FigDialog(
            title = "Projector already connected",
            message = "${busy.deviceName.ifBlank { "This projector" }} is already connected to another phone. " +
                "Disconnect it on that phone first, then try again.",
            confirm = "OK", cancel = null,
            onConfirm = { viewModel.dismissBusy() },
            onDismiss = { viewModel.dismissBusy() }
        )
    }

    connectError?.let { message ->
        FigDialog(
            title = "Couldn't connect",
            message = message,
            confirm = "OK", cancel = null,
            onConfirm = { viewModel.dismissConnectError() },
            onDismiss = { viewModel.dismissConnectError() }
        )
    }

    if (confirmDisconnect && connected != null) {
        ConfirmSheet(
            icon = R.drawable.fig_icon_unplug,
            title = "Disconnect ${connected.deviceName}?",
            body = "You will no longer be able to control this projector from this App.",
            confirm = "Disconnect",
            onConfirm = { confirmDisconnect = false; onDisconnect() },
            onDismiss = { confirmDisconnect = false }
        )
    }
}

/** Product photo for a projector name (cosmetic only: CineAgent devices advertise their own name). */
private fun photoFor(name: String): Int? {
    // 18 Dec 2026: spaces ignored, so Figma's "F 1 Neo" also gets the F1 Neo photo.
    val n = name.replace(" ", "")
    return when {
        n.contains("E1", ignoreCase = true) -> R.drawable.fig_proj_e1
        n.contains("M1", ignoreCase = true) -> R.drawable.fig_proj_m1
        n.contains("F1", ignoreCase = true) -> R.drawable.fig_proj_f1neo
        else -> null
    }
}

/** Figma "Tile <model>": 216dp, radius 16; photo 230dp overflowing by 7dp; accent gradient when selected. */
@Composable
private fun ProjectorTile(name: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(216.dp)
            .clip(RoundedCornerShape(16.dp))
            .then(if (selected) Modifier.background(SelectedTileBrush) else Modifier.background(ColorSurface))
            .clickable(onClick = onClick)
    ) {
        val photo = photoFor(name)
        if (photo != null) {
            Image(
                painterResource(photo), contentDescription = name, contentScale = ContentScale.FillBounds,
                modifier = Modifier.requiredSize(230.dp)
            )
        } else {
            ProjectorSilhouette(Modifier.size(150.dp, 120.dp))
        }
    }
}

/** Figma "Scan tile": 216dp, 1.5dp text-disabled border, refresh icon, "Scan again" / hint. */
@Composable
private fun ScanTile(enabled: Boolean, onScan: () -> Unit) {
    Box(
        modifier = Modifier
            .size(216.dp)
            .clip(RoundedCornerShape(16.dp))
            // 18 Dec 2026 Figma Tile Scan (98:29279): dashed border, 6 on / 6 off (was solid).
            .dashedBorder(ColorTextDisabled)
            .clickable(enabled = enabled, onClick = onScan)
            .padding(20.dp)
    ) {
        FigIcon(R.drawable.fig_icon_refresh, size = 20, modifier = Modifier.align(Alignment.TopStart))
        Column(Modifier.align(Alignment.BottomStart), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Scan again", style = FigmaType.BodyLargeStrong, color = ColorTextPrimary)
            Text("Not seeing yours?", style = FigmaType.Caption, color = ColorTextSecondary)
        }
    }
}

/** Figma "Page indicator": equal 4dp segments 6dp apart (surface-raised), accent thumb on the current one. */
@Composable
private fun PageIndicator(count: Int, current: Int) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().height(24.dp).padding(horizontal = 24.dp)
    ) {
        repeat(count.coerceAtLeast(1)) { i ->
            Box(
                Modifier.weight(1f).height(4.dp)
                    .background(if (i == current) ColorAccent else ColorSurfaceRaised, RoundedCornerShape(2.dp))
            )
        }
    }
}

private val SheetName = TextStyle(fontFamily = Klarheit, fontWeight = FontWeight.Book, fontSize = 24.sp, lineHeight = 44.sp, letterSpacing = (-0.03).em)
private val SheetId = TextStyle(fontFamily = Klarheit, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 18.sp, letterSpacing = 0.02.em)
private val BigName = TextStyle(fontFamily = Klarheit, fontWeight = FontWeight.Book, fontSize = 40.sp, lineHeight = 44.sp, letterSpacing = (-0.03).em)

@Composable
private fun DevicesView(
    header: @Composable () -> Unit,
    devices: List<BleProjector>,
    selectedId: String?,
    locked: Boolean,
    connecting: Boolean,
    onSelect: (BleProjector) -> Unit,
    onScan: () -> Unit,
    onConnect: (BleProjector) -> Unit,
) {
    val selected = devices.firstOrNull { it.deviceId == selectedId }
    val strip = rememberLazyListState()
    LaunchedEffect(selectedId) {
        val i = devices.indexOfFirst { it.deviceId == selectedId }
        if (i >= 0) strip.animateScrollToItem(i)
    }
    Column(Modifier.fillMaxSize().background(ColorBg).statusBarsPadding()) {
        header()
        Spacer(Modifier.height(32.dp))
        LazyRow(
            state = strip,
            contentPadding = PaddingValues(horizontal = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(devices, key = { it.deviceId }) { d ->
                ProjectorTile(d.name, selected = d.deviceId == selectedId) { if (!locked) onSelect(d) }
            }
            item { ScanTile(enabled = !locked, onScan = onScan) }
        }
        Spacer(Modifier.height(8.dp))
        PageIndicator(devices.size, devices.indexOfFirst { it.deviceId == selectedId }.coerceAtLeast(0))
        Spacer(Modifier.height(28.dp))
        // Figma "Projector sheet · Discover".
        Column(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .background(ColorSurface, RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp))
        ) {
            Text(
                "CineHead projectors\naround you", style = FigmaType.Caption, color = ColorTextSecondary,
                modifier = Modifier.padding(start = 24.dp, top = 24.dp, bottom = 10.dp)
            )
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                items(devices, key = { it.deviceId }) { d ->
                    DeviceRow(d, selected = d.deviceId == selectedId) { if (!locked) onSelect(d) }
                }
            }
            Box(Modifier.padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 24.dp)) {
                PrimaryButton(
                    if (connecting) "Connecting…" else "Connect",
                    enabled = selected != null && !locked,
                    busy = connecting,
                    height = 56,
                    onClick = { selected?.let(onConnect) }
                )
            }
        }
    }
}

/** Figma sheet row: 77dp, 1dp line border (accent when selected), radius 16; Book 24 name, ID below. */
@Composable
private fun DeviceRow(device: BleProjector, selected: Boolean, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .height(77.dp)
            .clip(RoundedCornerShape(16.dp))
            .border(1.dp, if (selected) ColorAccent else ColorLine, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(start = 17.dp, end = 16.dp)
    ) {
        Column(Modifier.weight(1f)) {
            // Dev Note: marquee when the device name is longer.
            Text(
                device.name.ifBlank { "CineHead projector" }, style = SheetName, color = ColorTextPrimary,
                maxLines = 1, modifier = Modifier.basicMarquee()
            )
            Text(
                "ID ${device.deviceId}" + if (!device.wifiConnected) " · Needs Wi-Fi setup" else "",
                style = SheetId, color = Color(0xFF5C5C63), maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
        FigIcon(R.drawable.fig_icon_chevron_right, size = 18, tint = ColorTextSecondary)
    }
}

/** The connected projector: its tile selected, sheet with status, big name, Open remote / Disconnect. */
@Composable
private fun ConnectedView(header: @Composable () -> Unit, name: String, onOpenRemote: () -> Unit, onDisconnect: () -> Unit) {
    Column(Modifier.fillMaxSize().background(ColorBg).statusBarsPadding()) {
        header()
        Spacer(Modifier.height(32.dp))
        Box(Modifier.padding(horizontal = 24.dp)) { ProjectorTile(name, selected = true, onClick = onOpenRemote) }
        Spacer(Modifier.height(8.dp))
        PageIndicator(1, 0)
        Spacer(Modifier.height(28.dp))
        Column(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .background(ColorSurface, RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp))
                .padding(24.dp)
        ) {
            Row(verticalAlignment = Alignment.Top) {
                Text("Your projector", style = FigmaType.Caption, color = ColorTextSecondary, modifier = Modifier.weight(1f))
                Box(Modifier.clickable(onClick = onOpenRemote)) {
                    FigIcon(R.drawable.fig_icon_arrow_up_right, size = 18, description = "Open remote")
                }
            }
            Spacer(Modifier.weight(1f))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.size(8.dp).background(ColorConnected, CircleShape))
                Text("$name is connected", style = FigmaType.Caption, color = ColorTextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(10.dp))
            Text(name, style = BigName, color = ColorTextPrimary, maxLines = 1, modifier = Modifier.basicMarquee())
            Spacer(Modifier.height(24.dp))
            PrimaryButton("Open remote", enabled = true, height = 56, onClick = onOpenRemote)
            Spacer(Modifier.height(12.dp))
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .background(ColorLine, RoundedCornerShape(999.dp))
                    .clickable(onClick = onDisconnect)
            ) { Text("Disconnect", style = FigmaType.BodyLargeStrong, color = ColorTextPrimary) }
        }
    }
}

/** 1.5dp dashed rounded border (Figma dash 6, gap 6), drawn inside the bounds. */
@Composable
private fun Modifier.dashedBorder(color: androidx.compose.ui.graphics.Color, radius: androidx.compose.ui.unit.Dp = 16.dp): Modifier {
    val density = androidx.compose.ui.platform.LocalDensity.current
    val stroke = with(density) { 1.5.dp.toPx() }
    val dash = with(density) { 6.dp.toPx() }
    val r = with(density) { radius.toPx() }
    return this.drawBehind {
        drawRoundRect(
            color = color,
            topLeft = androidx.compose.ui.geometry.Offset(stroke / 2, stroke / 2),
            size = androidx.compose.ui.geometry.Size(size.width - stroke, size.height - stroke),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(r - stroke / 2),
            style = androidx.compose.ui.graphics.drawscope.Stroke(
                width = stroke,
                pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(dash, dash), 0f)
            )
        )
    }
}
