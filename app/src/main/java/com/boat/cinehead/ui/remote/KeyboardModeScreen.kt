package com.boat.cinehead.ui.remote

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.activity.compose.BackHandler
import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.boat.cinehead.net.FocusedTextField

/**
 * Shown only after the phone's Search button opened a search screen on the projector - never
 * just because a field (login, password) got focused there. The caller (RemoteScreen) drives it
 * from RemoteViewModel.keyboardMode, and Back closes it until Search is pressed again.
 * A real full-screen destination rather than a Dialog overlay - takes over the whole screen, with
 * its own back action, instead of popping up on top of the remote controls.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KeyboardModeScreen(
    field: FocusedTextField,
    isSending: Boolean,
    onSend: (String) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    // The phone's Back button closes Keyboard Mode and returns to the remote, like the back
    // arrow at the top (without this it left the app). While the phone keyboard is open, the
    // first Back only hides the keyboard (Android handles that before this).
    BackHandler(onBack = onBack)
    // Pre-filled from the projector's field only when a different field is focused: after a
    // Send the projector re-reports the same field holding the sent text, which must not land
    // back in this box (it is cleared on Send, ready for the next query).
    var text by remember(field.packageName, field.isPassword) { mutableStateOf(field.text) }
    val send: (String) -> Unit = { value ->
        onSend(value)
        text = ""
    }
    var micError by remember { mutableStateOf<String?>(null) }
    var micListening by remember { mutableStateOf(false) }
    var liveTranscript by remember { mutableStateOf("") }
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current

    // The whole point of this screen is typing, so focus the field and raise the phone's
    // keyboard as soon as it appears (and again for each newly focused projector field)
    // instead of waiting for the user to tap into it.
    LaunchedEffect(field) {
        focusRequester.requestFocus()
        keyboardController?.show()
    }

    // Starting/stopping the mic or a send finishing can pull focus off the field; put it back
    // and keep the phone keyboard up the whole time the user is on this screen.
    LaunchedEffect(micListening, isSending) {
        focusRequester.requestFocus()
        keyboardController?.show()
    }

    // Voice input ends on its own once the user pauses, and goes straight to the projector -
    // no extra mic tap or Send needed.
    val onSpeechResult = rememberUpdatedState<(String) -> Unit> { result -> send(result) }
    val speechToText = remember {
        SpeechToText(
            context = context,
            onResult = { onSpeechResult.value(it) },
            onError = { micError = it },
            onListeningChanged = {
                micListening = it
                liveTranscript = ""
            },
            onPartial = { liveTranscript = it }
        )
    }
    val micPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) speechToText.toggle()
        else micError = "Microphone permission denied"
    }

    // Figma "Overlay · Keyboard": surface drawer (32dp top corners) with grabber, Light 28 title,
    // the text input (surface-raised, accent border, radius 24) and Voice / Send circles; the phone's
    // own keyboard sits below it.
    Column(
        Modifier
            .fillMaxSize()
            .background(com.boat.cinehead.ui.common.ColorBg)
            .statusBarsPadding()
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 16.dp, top = 16.dp)) {
            com.boat.cinehead.ui.common.BackButton(onBack = onBack)
        }
        Spacer(Modifier.weight(1f))
        Column(
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .background(com.boat.cinehead.ui.common.ColorSurface, RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp))
                .navigationBarsPadding()
                .imePadding()
                .padding(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 24.dp)
        ) {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Box(Modifier.size(40.dp, 4.dp).background(com.boat.cinehead.ui.common.ColorTextDisabled, RoundedCornerShape(2.dp)))
            }
            Text(
                if (field.isPassword) "Keyboard · Password" else "Keyboard",
                style = com.boat.cinehead.ui.common.SheetTitle, color = com.boat.cinehead.ui.common.ColorTextPrimary
            )
            Box(
                contentAlignment = Alignment.CenterStart,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp)
                    .background(com.boat.cinehead.ui.common.ColorSurfaceRaised, RoundedCornerShape(24.dp))
                    .border(1.dp, com.boat.cinehead.ui.common.ColorAccent, RoundedCornerShape(24.dp))
                    .padding(horizontal = 20.dp)
            ) {
                val shown = if (micListening) liveTranscript else text
                if (shown.isEmpty()) Text(
                    if (micListening) "Listening…" else if (field.isPassword) "Password" else "Search OTT series" /* Figma "OTT · Keyboard" */,
                    style = com.boat.cinehead.ui.theme.FigmaType.BodyLarge, color = com.boat.cinehead.ui.common.ColorTextSecondary
                )
                // Not readOnly while listening - a readOnly field drops the phone keyboard, and
                // it should stay up through voice input and sends alike. Typing during capture
                // is simply ignored by onValueChange.
                androidx.compose.foundation.text.BasicTextField(
                    value = shown,
                    onValueChange = { if (!micListening) text = it },
                    singleLine = true,
                    textStyle = com.boat.cinehead.ui.theme.FigmaType.BodyLarge.copy(color = com.boat.cinehead.ui.common.ColorTextPrimary),
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(com.boat.cinehead.ui.common.ColorAccent),
                    visualTransformation = if (field.isPassword) PasswordVisualTransformation() else VisualTransformation.None,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Send),
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSend = { if (text.isNotBlank()) send(text) }),
                    modifier = Modifier.fillMaxWidth().focusRequester(focusRequester)
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(44.dp)
                        .background(
                            if (micListening) com.boat.cinehead.ui.common.ColorAccentWash else com.boat.cinehead.ui.common.ColorSurfaceRaised,
                            androidx.compose.foundation.shape.CircleShape
                        )
                        .clickable {
                            val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                            if (granted) speechToText.toggle() else micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        }
                ) {
                    // Figma Overlay · Keyboard "Voice": crossed-out mic (20dp, grey); the live mic while listening.
                    if (micListening) com.boat.cinehead.ui.common.FigIcon(com.boat.cinehead.R.drawable.fig_icon_mic, size = 30, tint = com.boat.cinehead.ui.common.ColorAccentSoft, description = "Stop listening")
                    else com.boat.cinehead.ui.common.FigIcon(com.boat.cinehead.R.drawable.fig_icon_mic_off, size = 20, tint = com.boat.cinehead.ui.common.ColorTextPrimary, description = "Speak") // Figma 3:1839 #F4F2EE
                }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(44.dp)
                        .background(com.boat.cinehead.ui.common.ColorAccent, androidx.compose.foundation.shape.CircleShape)
                        .clickable(enabled = !isSending) { if (text.isNotBlank()) send(text) }
                ) {
                    if (isSending) CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                    else com.boat.cinehead.ui.common.FigIcon(com.boat.cinehead.R.drawable.fig_icon_send, size = 20, tint = Color.White, description = "Send")
                }
            }
        }
    }

    micError?.let { message ->
        com.boat.cinehead.ui.common.FigStatusDialog(
            title = "Microphone", message = message,
            confirm = "OK", onConfirm = { micError = null }, onDismiss = { micError = null }
        )
    }
}
