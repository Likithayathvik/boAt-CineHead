package com.boat.cinehead.ui.main

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.clickable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.boat.cinehead.AiProjectorRemoteApp
import com.boat.cinehead.net.ConnectionState
import com.boat.cinehead.net.ProtocolVersion
import com.boat.cinehead.ui.common.ColorBg
import com.boat.cinehead.ui.common.EmptyStateScreen
import com.boat.cinehead.ui.common.FigBottomNav
import com.boat.cinehead.ui.common.FigHeader
import com.boat.cinehead.ui.common.FigTab
import com.boat.cinehead.ui.common.SubtitleText
import com.boat.cinehead.ui.discovery.DiscoveryScreen
import com.boat.cinehead.ui.discovery.DiscoveryViewModel
import com.boat.cinehead.ui.equalizer.EqualizerScreen
import com.boat.cinehead.ui.equalizer.EqualizerViewModel
import com.boat.cinehead.ui.remote.RemoteScreen
import com.boat.cinehead.ui.remote.RemoteViewModel
import com.boat.cinehead.ui.settings.SettingsScreen

/** A projector session the Remote / Sound tabs can show (incl. the short reconnect and the update notice). */
private fun ConnectionState.isSession() = this is ConnectionState.Connected || this is ConnectionState.Reconnecting ||
    (this is ConnectionState.Error && ProtocolVersion.isUpdateMessage(message))

/**
 * 17 Dec 2026 Figma: the app's main screen with the 4-tab bottom nav - Projectors (Discover),
 * Remote, Sound (equalizer), Settings. Connecting jumps to Remote, as the old Discovery → Remote
 * route did; losing the projector on Remote or Sound goes back to Projectors, as before.
 */
@Composable
fun MainShell(
    app: AiProjectorRemoteApp,
    darkTheme: Boolean,
    onDarkTheme: (Boolean) -> Unit,
    onOpenProfile: (() -> Unit)?,
    onOpenWifi: () -> Unit,
    onOpenHelp: () -> Unit,
    onOpenAbout: () -> Unit,
    onLogOut: (() -> Unit)?,
) {
    val discoveryVm: DiscoveryViewModel = viewModel(factory = viewModelFactory {
        initializer { DiscoveryViewModel(app, app.connectionManager, app.lastConnectedStore) }
    })
    val remoteVm: RemoteViewModel = viewModel(factory = viewModelFactory {
        initializer { RemoteViewModel(app.connectionManager, app.appSettingsStore) }
    })
    val equalizerVm: EqualizerViewModel = viewModel(factory = viewModelFactory {
        initializer { EqualizerViewModel(app.connectionManager) }
    })

    val state by app.connectionManager.state.collectAsState()
    val lastConnected by discoveryVm.lastConnected.collectAsState()
    var tab by rememberSaveable { mutableStateOf(if (state.isSession()) FigTab.Remote else FigTab.Projectors) }
    // 18 Dec 2026: pages opened over the tabs (Projector Wi-Fi) show the bottom tabs too (Figma
    // 98:29447); they read the current tab here and ask for a new one through MainTabs.requested.
    LaunchedEffect(tab) { MainTabs.current = tab }
    val requested = MainTabs.requested.value
    LaunchedEffect(requested) {
        if (requested != null) { tab = requested; MainTabs.requested.value = null }
    }
    var hadSession by remember { mutableStateOf(state.isSession()) }
    LaunchedEffect(state) {
        val now = state.isSession()
        if (now && !hadSession && state is ConnectionState.Connected) tab = FigTab.Remote
        if (!now && hadSession && (tab == FigTab.Remote || tab == FigTab.Sound)) tab = FigTab.Projectors
        hadSession = now
    }
    // Back from another tab goes to Projectors first; from Projectors it leaves the app.
    BackHandler(enabled = tab != FigTab.Projectors) { tab = FigTab.Projectors }

    val connectedName = (state as? ConnectionState.Connected)?.deviceName
    val nav: @Composable () -> Unit = { FigBottomNav(tab, onSelect = { tab = it }) }
    val findProjectors = { tab = FigTab.Projectors }
    var choosing by remember { mutableStateOf(false) }

    when (tab) {
        FigTab.Remote -> if (state.isSession()) {
            RemoteScreen(
                remoteVm, equalizerVm,
                onOpenWifiSetup = onOpenWifi,
                onLogOut = onLogOut,
                navBar = nav,
                // Figma: the projector name on Remote opens the "Choose projector" drawer.
                onOpenProjectors = { choosing = true },
            ) { if (tab == FigTab.Remote) tab = FigTab.Projectors }
        } else WithNav(nav) {
            EmptyStateScreen(
                header = { FigHeader("Remote", subtitle = { SubtitleText("No projector connected") }) },
                title = "No projector\nconnected",
                body = "Connect to a CineHead projector to use the remote, launch apps and switch sources.",
                button = "Find projectors",
                onButton = findProjectors
            )
        }

        FigTab.Sound -> WithNav(nav) {
            // Re-read the equalizer each time Sound opens while connected (the view model is created
            // at app start, before the projector connects, so its first read can fail), as the old
            // Equalizer tab did.
            val connected = state is ConnectionState.Connected
            LaunchedEffect(connected) { if (connected) equalizerVm.refresh() }
            if (state.isSession()) {
                Column(Modifier.fillMaxSize().background(ColorBg).statusBarsPadding()) {
                    FigHeader("Sound", subtitle = {
                        connectedName?.let { com.boat.cinehead.ui.common.ConnectedSubtitle(it, onChevron = { choosing = true }) } ?: SubtitleText("Reconnecting…")
                    })
                    Box(Modifier.weight(1f)) { EqualizerScreen(equalizerVm) }
                }
            } else {
                EmptyStateScreen(
                    header = { FigHeader("Sound", subtitle = { SubtitleText("No projector connected") }) },
                    title = "No projector\nconnected",
                    body = "Connect to a CineHead projector to tune its equalizer and sound presets.",
                    button = "Find projectors",
                    onButton = findProjectors
                )
            }
        }

        FigTab.Projectors -> WithNav(nav) {
            DiscoveryScreen(
                discoveryVm,
                onOpenRemote = { tab = FigTab.Remote },
                onDisconnect = { remoteVm.disconnect() }
            )
        }

        FigTab.Settings -> WithNav(nav) {
            SettingsScreen(
                connectedName = connectedName,
                darkTheme = darkTheme,
                onDarkTheme = onDarkTheme,
                onOpenProfile = onOpenProfile,
                onOpenProjectors = findProjectors,
                onOpenWifi = onOpenWifi,
                onDisconnect = { remoteVm.disconnect() },
                onOpenHelp = onOpenHelp,
                onOpenAbout = onOpenAbout,
            )
        }
    }

    if (choosing) {
        val devices by discoveryVm.devices.collectAsState()
        ChooseProjectorSheet(
            connectedName = connectedName,
            // 17 Dec 2026: match by projector ID, not name - two projectors can share a name (two "CineHead E1"s).
            others = devices.filter { connectedName == null || it.deviceId != lastConnected?.deviceId },
            onPick = { choosing = false; discoveryVm.connect(it) },
            onFindMore = { choosing = false; tab = FigTab.Projectors },
            onDismiss = { choosing = false }
        )
    }
}

/**
 * Figma "Drawer · Choose projector" (104:17019): grabber, "Choose projector", a surface-raised list
 * group; each 72dp row has the 42dp round projector photo, the name (Book 16) and, on the connected
 * one, a 24dp accent tick. Picking another projector connects to it (the current one is dropped
 * first, as on Discover). Projectors come from the last Discover scan; "Find more projectors" opens it.
 */
@Composable
private fun ChooseProjectorSheet(
    connectedName: String?,
    others: List<com.boat.cinehead.net.ble.BleProjector>,
    onPick: (com.boat.cinehead.net.ble.BleProjector) -> Unit,
    onFindMore: () -> Unit,
    onDismiss: () -> Unit,
) {
    com.boat.cinehead.ui.common.FigSheet("Choose projector", onDismiss = onDismiss) {
        Column(
            Modifier.fillMaxWidth().background(com.boat.cinehead.ui.common.ColorSurfaceRaised, androidx.compose.foundation.shape.RoundedCornerShape(32.dp))
        ) {
            val rows = listOfNotNull(connectedName?.let { it to null }) + others.map { it.name to it }
            rows.forEachIndexed { i, (name, projector) ->
                PickRow(name, selected = projector == null, divider = i < rows.lastIndex) { projector?.let(onPick) ?: onDismiss() }
            }
            if (rows.isEmpty()) PickRow("No projectors found yet", selected = false, divider = false, onClick = onFindMore)
        }
        com.boat.cinehead.ui.common.SecondaryPill("Find more projectors", Modifier.fillMaxWidth(), onClick = onFindMore)
    }
}

@Composable
private fun PickRow(name: String, selected: Boolean, divider: Boolean, onClick: () -> Unit) {
    Box {
        androidx.compose.foundation.layout.Row(
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(16.dp),
            modifier = Modifier.fillMaxWidth().height(72.dp).clickable(onClick = onClick).padding(horizontal = 20.dp)
        ) {
            // Figma "image 43863": 54dp photo offset -6,-11 inside a 42dp white circle.
            Box(Modifier.size(42.dp).clip(androidx.compose.foundation.shape.CircleShape).background(androidx.compose.ui.graphics.Color.White)) {
                androidx.compose.foundation.Image(
                    androidx.compose.ui.res.painterResource(com.boat.cinehead.R.drawable.fig_proj_thumb), contentDescription = null,
                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                    modifier = Modifier.requiredSize(54.dp).offset(x = 0.dp, y = (-5).dp)
                )
            }
            androidx.compose.material3.Text(
                name, style = com.boat.cinehead.ui.theme.FigmaType.BodyLarge, color = com.boat.cinehead.ui.common.ColorTextPrimary,
                maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
            )
            if (selected) Box(
                contentAlignment = androidx.compose.ui.Alignment.Center,
                modifier = Modifier.size(24.dp).background(com.boat.cinehead.ui.common.ColorAccent, androidx.compose.foundation.shape.CircleShape)
            ) {
                com.boat.cinehead.ui.common.FigIcon(com.boat.cinehead.R.drawable.fig_icon_check, size = 14, tint = androidx.compose.ui.graphics.Color.White)
            }
        }
        if (divider) Box(Modifier.align(androidx.compose.ui.Alignment.BottomCenter).padding(horizontal = 20.dp).fillMaxWidth().height(1.dp).background(com.boat.cinehead.ui.common.ColorLine))
    }
}

@Composable
private fun WithNav(nav: @Composable () -> Unit, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize().background(ColorBg)) {
        Box(Modifier.weight(1f)) { content() }
        nav()
    }
}

/** The main screen's selected tab, shared with pages opened over it (Projector Wi-Fi). */
object MainTabs {
    @Volatile var current: FigTab = FigTab.Projectors
    /** A tab picked on such a page; the main screen switches to it when the page closes. */
    val requested = androidx.compose.runtime.mutableStateOf<FigTab?>(null)
}
