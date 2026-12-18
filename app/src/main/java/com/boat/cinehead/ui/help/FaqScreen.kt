package com.boat.cinehead.ui.help

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.boat.cinehead.AiProjectorRemoteApp
import com.boat.cinehead.BuildConfig
import com.boat.cinehead.R
import com.boat.cinehead.net.auth.AppUpdate
import com.boat.cinehead.net.auth.AuthResult
import com.boat.cinehead.net.auth.Faq
import com.boat.cinehead.net.auth.ProfileApi
import com.boat.cinehead.ui.common.ColorAccent
import com.boat.cinehead.ui.common.ColorBg
import com.boat.cinehead.ui.common.ColorSurface
import com.boat.cinehead.ui.common.ColorTextPrimary
import com.boat.cinehead.ui.common.ColorTextSecondary
import com.boat.cinehead.ui.common.FigDialog
import com.boat.cinehead.ui.common.FigIcon
import com.boat.cinehead.ui.common.PrimaryButton
import com.boat.cinehead.ui.common.TopBar
import com.boat.cinehead.ui.theme.FigmaType

/**
 * 18 Dec 2026: FAQs from the Unified App server (GET /faq, ProfileApi.faqs). Opened from
 * Settings > Help & Support and from Profile > Help and Support. Tap a question to show its answer.
 */
@Composable
fun FaqScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val api = remember { ProfileApi((context.applicationContext as AiProjectorRemoteApp).accountStore) }
    var faqs by remember { mutableStateOf<List<Faq>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    var open by rememberSaveable { mutableIntStateOf(-1) }
    BackHandler(onBack = onBack)
    LaunchedEffect(attempt) {
        error = null
        faqs = null
        when (val r = api.faqs()) {
            is AuthResult.Ok -> faqs = r.value
            is AuthResult.Error -> error = r.message
        }
    }
    Column(Modifier.fillMaxSize().background(ColorBg).statusBarsPadding().navigationBarsPadding()) {
        TopBar("FAQs", onBack = onBack)
        val list = faqs
        when {
            error != null -> CenterMessage(error!!, retry = { attempt++ })
            list == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = ColorAccent)
            }
            list.isEmpty() -> CenterMessage("No FAQs yet.", retry = null)
            else -> LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                itemsIndexed(list) { i, faq ->
                    FaqCard(faq, expanded = open == i, onClick = { open = if (open == i) -1 else i })
                }
            }
        }
    }
}

@Composable
private fun FaqCard(faq: Faq, expanded: Boolean, onClick: () -> Unit) {
    Column(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .background(ColorSurface, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .animateContentSize()
            .padding(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(faq.question, style = FigmaType.BodyLargeStrong, color = ColorTextPrimary, modifier = Modifier.weight(1f))
            FigIcon(
                R.drawable.fig_icon_chevron_right, size = 24, tint = ColorTextSecondary,
                modifier = Modifier.rotate(if (expanded) 270f else 90f)
            )
        }
        if (expanded && faq.answer.isNotBlank()) {
            Text(faq.answer, style = FigmaType.BodyMedium, color = ColorTextSecondary)
        }
    }
}

@Composable
private fun CenterMessage(text: String, retry: (() -> Unit)?) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically),
        modifier = Modifier.fillMaxSize().padding(24.dp)
    ) {
        Text(text, style = FigmaType.BodyMedium, color = ColorTextSecondary, textAlign = TextAlign.Center)
        if (retry != null) PrimaryButton("Try again", enabled = true, onClick = retry, modifier = Modifier.size(160.dp, 48.dp))
    }
}

/**
 * 18 Dec 2026: OFF for now (user). The server's /appversion/check has no app or product id and answers
 * with the Unified App's own version (latestVersion 7.10.0), so every CineHead user would be told to
 * update. Turn on once the server can answer for CineHead.
 */
private const val APP_UPDATE_POPUP_ON = false

/** Once per app run: false until the check has been made (and an optional update closed). */
private object AppUpdateState {
    var checked = false
    var result: AppUpdate? = null
}

/**
 * 18 Dec 2026: phone app update check (GET /appversion/check, ProfileApi.checkAppVersion), once per
 * app run after login. Optional update: "Later" / "Update". Forced update (the server says this
 * version is no longer supported): "Update" only, and the popup can't be closed.
 */
@Composable
fun AppUpdateCheck() {
    if (!APP_UPDATE_POPUP_ON || BuildConfig.LITE || !BuildConfig.LOGIN_REQUIRED) return
    val context = LocalContext.current
    var update by remember { mutableStateOf(AppUpdateState.result) }
    LaunchedEffect(Unit) {
        if (AppUpdateState.checked) return@LaunchedEffect
        val api = ProfileApi((context.applicationContext as AiProjectorRemoteApp).accountStore)
        val r = api.checkAppVersion()
        // Only a real answer counts: after a failed check (no internet, expired login) the next
        // visit to the main screen tries again.
        if (r is AuthResult.Ok) AppUpdateState.checked = true
        if (r is AuthResult.Ok && r.value.update) {
            AppUpdateState.result = r.value
            update = r.value
        }
    }
    val u = update ?: return
    val version = u.latestVersion?.let { " ($it)" }.orEmpty()
    if (u.force) {
        FigDialog(
            title = "Update required",
            message = "This version of CineHead is no longer supported. Please update the app$version to keep using it.",
            confirm = "Update",
            onConfirm = { openStore(context, u.storeUrl) },
            onDismiss = {},
            cancel = null,
        )
    } else {
        FigDialog(
            title = "Update available",
            message = "A new version of CineHead$version is available. Update now to get the latest features and fixes.",
            confirm = "Update",
            onConfirm = { openStore(context, u.storeUrl); AppUpdateState.result = null; update = null },
            onDismiss = { AppUpdateState.result = null; update = null },
            cancel = "Later",
        )
    }
}

private fun openStore(context: Context, url: String?) {
    val pkg = context.packageName
    val targets = listOfNotNull(url, "market://details?id=$pkg", "https://play.google.com/store/apps/details?id=$pkg")
    for (t in targets) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(t)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        } catch (_: ActivityNotFoundException) {
        }
    }
}
