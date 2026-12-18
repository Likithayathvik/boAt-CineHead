package com.boat.cinehead.ui.settings

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.boat.cinehead.BuildConfig
import com.boat.cinehead.R
import com.boat.cinehead.net.LastConnectedProjector
import com.boat.cinehead.ui.common.CardRow
import com.boat.cinehead.ui.common.ColorAccent
import com.boat.cinehead.ui.common.ColorAccentSoft
import com.boat.cinehead.ui.common.ColorBg
import com.boat.cinehead.ui.common.ColorSurface
import com.boat.cinehead.ui.common.ColorTextInverse
import com.boat.cinehead.ui.common.ColorTextPrimary
import com.boat.cinehead.ui.common.ColorTextSecondary
import com.boat.cinehead.ui.common.ConfirmSheet
import com.boat.cinehead.ui.common.ConnectedSubtitle
import com.boat.cinehead.ui.common.FigHeader
import com.boat.cinehead.ui.common.FigIcon
import com.boat.cinehead.ui.common.ListGroup
import com.boat.cinehead.ui.common.ListRow
import com.boat.cinehead.ui.common.LocalFigPalette
import com.boat.cinehead.ui.common.PRIVACY_URL
import com.boat.cinehead.ui.common.SectionLabel
import com.boat.cinehead.ui.common.SubtitleText
import com.boat.cinehead.ui.common.TERMS_URL
import com.boat.cinehead.ui.common.TopBar
import com.boat.cinehead.ui.remote.AppPackageSettings
import com.boat.cinehead.ui.theme.FigmaType

/** Figma Help & Support "Support Email". */
private const val SUPPORT_EMAIL = "info@imaginemarketingindia.com"

/**
 * Figma "Settings" tab (Setting & Profile board 180:15097): Profile, Projector (device + Wi-Fi),
 * Disconnect Projector, Support, App > Appearance (Dark / Light), About, Share this App.
 * 17 Dec 2026: the extra "More" section (Quick Launch package names, forget the saved projector)
 * was removed - not in the Figma (user).
 */
@Composable
fun SettingsScreen(
    connectedName: String?,
    darkTheme: Boolean,
    onDarkTheme: (Boolean) -> Unit,
    onOpenProfile: (() -> Unit)?,
    onOpenProjectors: () -> Unit,
    onOpenWifi: () -> Unit,
    onDisconnect: () -> Unit,
    onOpenHelp: () -> Unit,
    onOpenAbout: () -> Unit,
) {
    val context = LocalContext.current
    var confirmDisconnect by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().background(ColorBg).statusBarsPadding()) {
        Box {
            FigHeader(
                "Settings",
                subtitle = { if (connectedName != null) ConnectedSubtitle(connectedName) else SubtitleText("No projector connected") }
            )
            if (onOpenProfile != null) {
                Avatar(Modifier.align(Alignment.TopEnd).padding(top = 31.dp, end = 24.dp), onOpenProfile)
            }
        }
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
        ) {
            Spacer(Modifier.height(32.dp))
            if (onOpenProfile != null) {
                SectionLabel("Profile")
                ListGroup { ListRow("My Profile", icon = R.drawable.fig_icon_user, onClick = onOpenProfile) }
                Spacer(Modifier.height(16.dp))
            }

            SectionLabel("Projector")
            ListGroup {
                ListRow(
                    connectedName ?: "No projector connected", icon = R.drawable.fig_icon_lens, divider = true,
                    onClick = onOpenProjectors
                )
                ListRow("Projector Wi-Fi", icon = R.drawable.fig_icon_wifi, enabled = connectedName != null, onClick = onOpenWifi)
            }
            if (connectedName != null) {
                Spacer(Modifier.height(24.dp))
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(64.dp)
                        .background(ColorSurface, RoundedCornerShape(32.dp))
                        .clickable { confirmDisconnect = true }
                ) {
                    Text("Disconnect Projector", style = FigmaType.BodyLargeStrong, color = ColorAccentSoft)
                }
            }

            Spacer(Modifier.height(24.dp))
            SectionLabel("Support")
            ListGroup { ListRow("Help & Support", icon = R.drawable.fig_icon_help, onClick = onOpenHelp) }

            Spacer(Modifier.height(16.dp))
            SectionLabel("App")
            ListGroup {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().height(72.dp).padding(start = 20.dp, end = 6.dp)
                ) {
                    Text("Appearance", style = FigmaType.BodyLarge, color = ColorTextPrimary, modifier = Modifier.weight(1f))
                    AppearanceSwitch(darkTheme, onDarkTheme)
                }
            }

            Spacer(Modifier.height(16.dp))
            ListGroup {
                ListRow("About", icon = R.drawable.fig_icon_info, divider = true, onClick = onOpenAbout)
                ListRow("Share this App", icon = R.drawable.fig_icon_share) { shareApp(context) } // 18 Dec 2026 Figma 180:15097: with arrow
            }

            Spacer(Modifier.height(24.dp))
        }
    }

    if (confirmDisconnect && connectedName != null) {
        ConfirmSheet(
            icon = R.drawable.fig_icon_unplug,
            title = "Disconnect $connectedName?",
            body = "You will no longer be able to control this projector from this App.",
            confirm = "Disconnect",
            onConfirm = { confirmDisconnect = false; onDisconnect() },
            onDismiss = { confirmDisconnect = false }
        )
    }
}

/** Figma "Avatar": 54dp circle, #3A3A40→#26262B gradient, 60 % accent ring, 28dp person icon. */
@Composable
private fun Avatar(modifier: Modifier, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(54.dp)
            .background(Brush.linearGradient(listOf(Color(0xFF3A3A40), Color(0xFF26262B))), CircleShape)
            .border(1.2.dp, ColorAccent.copy(alpha = 0.6f), CircleShape)
            .clickable(onClick = onClick)
    ) {
        FigIcon(R.drawable.fig_icon_avatar, size = 28, tint = Color(0xFFF4F2EE), description = "My Profile")
    }
}

/** Figma "Source switch" for Appearance: 177x60 pill, 83x50 thumb under the chosen option. */
@Composable
private fun AppearanceSwitch(dark: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .size(177.dp, 60.dp)
            .background(ColorSurface, RoundedCornerShape(30.dp))
            .border(1.dp, if (LocalFigPalette.current.isDark) Color(0xFF232323) else Color(0xFFD4D4D0), RoundedCornerShape(30.dp))
            .padding(5.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        SwitchOption("Dark", R.drawable.fig_icon_moon, selected = dark) { onChange(true) }
        SwitchOption("Light", R.drawable.fig_icon_sun, selected = !dark) { onChange(false) }
    }
}

@Composable
private fun SwitchOption(label: String, icon: Int, selected: Boolean, onClick: () -> Unit) {
    val tint = if (selected) ColorTextInverse else ColorTextSecondary
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterHorizontally),
        modifier = Modifier
            .size(83.dp, 50.dp)
            .background(if (selected) ColorTextPrimary else Color.Transparent, RoundedCornerShape(25.dp))
            .clickable(onClick = onClick)
    ) {
        FigIcon(icon, size = 22, tint = tint)
        Text(label, style = FigmaType.BodyMediumStrong, color = tint)
    }
}

private fun shareApp(context: Context) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, "CineHead")
        putExtra(Intent.EXTRA_TEXT, "I control my boAt CineHead projector from my phone with the CineHead app.")
    }
    context.startActivity(Intent.createChooser(send, "Share this App").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

private fun openUrl(context: Context, url: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, "No browser found", Toast.LENGTH_SHORT).show()
    }
}

/** Figma "Help & Support" (99:12314): FAQs and Support Email cards. */
@Composable
fun HelpSupportScreen(onBack: () -> Unit, onFaq: () -> Unit) {
    val context = LocalContext.current
    BackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize().background(ColorBg).statusBarsPadding()) {
        TopBar("Help & Support", onBack = onBack)
        Column(Modifier.padding(horizontal = 16.dp).padding(top = 32.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            // 18 Dec 2026: FAQs from the Unified App server (GET /faq).
            CardRow("FAQs", onClick = onFaq)
            CardRow("Support Email", detail = SUPPORT_EMAIL) {
                val mail = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$SUPPORT_EMAIL"))
                    .putExtra(Intent.EXTRA_SUBJECT, "CineHead app ${BuildConfig.VERSION_NAME}")
                try {
                    context.startActivity(Intent.createChooser(mail, "Support Email").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (_: ActivityNotFoundException) {
                    Toast.makeText(context, "No email app found", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
}

/** Figma "About" (99:12478): App Version, Terms of Service, Privacy Policy. */
@Composable
fun AboutScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    BackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize().background(ColorBg).statusBarsPadding()) {
        TopBar("About", onBack = onBack)
        Column(Modifier.padding(horizontal = 16.dp).padding(top = 32.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            CardRow("App Version", value = BuildConfig.VERSION_NAME)
            CardRow("Terms of Service") { openUrl(context, TERMS_URL) }
            CardRow("Privacy Policy") { openUrl(context, PRIVACY_URL) }
        }
    }
}
