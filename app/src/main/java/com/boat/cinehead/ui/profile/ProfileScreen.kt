package com.boat.cinehead.ui.profile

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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.NorthEast
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Phone
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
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
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.draw.blur
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.boat.cinehead.BuildConfig
import com.boat.cinehead.ui.common.*
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val SUPPORT_EMAIL = "info@imaginemarketingindia.com"

/** The pages inside Profile (one nav route; Back goes to the main page, then out). */
private enum class Page { MAIN, EDIT, HELP, FAQ, FEEDBACK, ABOUT }

/**
 * Profile (23 Nov 2026 "Profile UI PIC"), opened from the person icon on Projector Discovery.
 * Main page: name + number, Help & Support, About, Share this app, Logout, Delete Account, version.
 * Not used from the design: Downloads, Offline Maps, the bottom tab bar, "How to install your dashcam".
 */
@Composable
fun ProfileScreen(
    viewModel: ProfileViewModel,
    onBack: () -> Unit,
    onLogOut: () -> Unit,
) {
    val state by viewModel.state.collectAsState()
    val context = LocalContext.current
    var page by rememberSaveable { mutableStateOf(Page.MAIN) }
    var confirmLogout by remember { mutableStateOf(false) }
    // Delete Account follows the Figma flow, kept in the view model (state.deleteStep).
    val confirmDelete = state.deleteStep == DeleteStep.CONFIRM || state.deleteStep == DeleteStep.SEND_OTP || state.deleteStep == DeleteStep.DONE

    // Profile photo (17 Dec 2026): Android's photo picker or the system camera app, kept on this
    // phone only (ProfilePhoto). No storage or camera permission is asked.
    var photoSheet by remember { mutableStateOf(false) }
    var photoVersion by remember { mutableIntStateOf(ProfilePhoto.version) }
    val photo: ImageBitmap? = remember(photoVersion) { ProfilePhoto.load(context)?.asImageBitmap() }
    val scope = rememberCoroutineScope()
    val savePhoto: (Uri) -> Unit = { uri ->
        scope.launch {
            val ok = withContext(Dispatchers.IO) { ProfilePhoto.save(context, uri) }
            if (!ok) Toast.makeText(context, "Couldn't use this photo. Please try another one.", Toast.LENGTH_SHORT).show()
            photoVersion = ProfilePhoto.version
        }
    }
    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) savePhoto(uri)
    }
    var cameraUri by rememberSaveable { mutableStateOf<String?>(null) }
    val takePhoto = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { taken ->
        val uri = cameraUri?.let(Uri::parse)
        if (taken && uri != null) savePhoto(uri)
        cameraUri = null
    }

    val back: () -> Unit = {
        when (page) {
            Page.MAIN -> onBack()
            Page.EDIT -> { viewModel.discardName(); page = Page.MAIN }
            Page.FAQ, Page.FEEDBACK -> page = Page.HELP
            else -> page = Page.MAIN
        }
    }
    BackHandler(enabled = !confirmLogout && !confirmDelete && state.deleteStep != DeleteStep.OTP) { back() }
    BackHandler(enabled = state.deleteStep == DeleteStep.OTP) { viewModel.cancelDelete() }

    LaunchedEffect(state.savedNotice) {
        if (state.savedNotice) {
            Toast.makeText(context, "Changes saved", Toast.LENGTH_SHORT).show()
            viewModel.savedNoticeShown()
            page = Page.MAIN
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Bg)
            // The design blurs the profile behind the Logout / Delete Account question.
            .then(if (confirmLogout || confirmDelete) Modifier.blur(12.dp) else Modifier)
            .systemBarsPadding()
            .imePadding()
    ) {
        when (page) {
            Page.MAIN -> MainPage(
                state = state,
                onRetry = viewModel::load,
                onEdit = { page = Page.EDIT },
                photo = photo,
                onPhoto = { photoSheet = true },
                onHelp = { page = Page.HELP },
                onAbout = { page = Page.ABOUT },
                onShare = { shareApp(context) },
                onLogout = { confirmLogout = true },
                onDelete = { viewModel.startDelete() },
                onBack = onBack
            )
            Page.EDIT -> EditPage(state, viewModel, photo, onBack = back)
            Page.HELP -> HelpPage(
                onBack = back,
                onFaq = { page = Page.FAQ },
                onFeedback = { page = Page.FEEDBACK },
                onEmail = { emailSupport(context) }
            )
            // 18 Dec 2026: FAQs from the Unified App server (GET /faq). Feedback: empty page for now.
            Page.FAQ -> com.boat.cinehead.ui.help.FaqScreen(onBack = back)
            Page.FEEDBACK -> BlankPage("Feedback", onBack = back)
            Page.ABOUT -> AboutPage(onBack = back, onOpen = { openUrl(context, it) })
        }
        // Figma OTP-04 "OTP Verification" for Delete Account, over the profile page.
        if (state.deleteStep == DeleteStep.OTP) {
            Box(Modifier.fillMaxSize().background(Bg)) { DeleteOtpPage(state, viewModel) }
        }
    }

    if (photoSheet) {
        FigSheet(title = "Profile photo", onDismiss = { photoSheet = false }) {
            ListGroup {
                ListRow("Take photo", icon = com.boat.cinehead.R.drawable.fig_icon_camera, divider = true, chevron = false, onClick = {
                    photoSheet = false
                    val uri = ProfilePhoto.newCameraUri(context)
                    cameraUri = uri.toString()
                    try { takePhoto.launch(uri) } catch (e: ActivityNotFoundException) {
                        cameraUri = null
                        Toast.makeText(context, "No camera app found on this phone.", Toast.LENGTH_SHORT).show()
                    }
                })
                ListRow("Choose from gallery", icon = com.boat.cinehead.R.drawable.fig_icon_gallery, divider = photo != null, chevron = false, onClick = {
                    photoSheet = false
                    pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                })
                if (photo != null) {
                    ListRow("Remove photo", icon = com.boat.cinehead.R.drawable.fig_icon_trash, chevron = false, onClick = {
                        photoSheet = false
                        ProfilePhoto.delete(context)
                        photoVersion = ProfilePhoto.version
                    })
                }
            }
        }
    }

    if (confirmLogout) {
        ConfirmDialog(
            title = "Logout?",
            message = "You'll need to log in again with your phone number or email and an OTP to use the remote.",
            confirmText = "Logout",
            busy = false,
            error = null,
            onConfirm = { confirmLogout = false; onLogOut() },
            onDismiss = { confirmLogout = false }
        )
    }
    when (state.deleteStep) {
        DeleteStep.CONFIRM -> ConfirmDialog(
            title = "Delete Account?",
            message = "By deleting your account, all associated information will be deleted.\n\nWould you like to proceed?", // Figma 111:24532: blank line
            confirmText = "Continue",
            busy = false,
            error = state.deleteError,
            onConfirm = viewModel::confirmDelete,
            onDismiss = viewModel::cancelDelete
        )
        DeleteStep.SEND_OTP -> ConfirmDialog(
            title = "Send OTP to Delete",
            message = "A verification code will be sent to your registered contact details.\n\nPlease verify to proceed with deletion of your account",
            confirmText = "Send OTP",
            busy = state.deleting,
            error = state.deleteError,
            onConfirm = viewModel::sendDeleteOtp,
            onDismiss = viewModel::cancelDelete
        )
        // Figma "Type=Success" dialog: title, message and one full-width Okay.
        DeleteStep.DONE -> ConfirmDialog(
            title = "Account Deleted",
            message = "Your account has been successfully deleted. We're sorry to see you go!",
            confirmText = "Okay",
            busy = false,
            error = null,
            showCancel = false,
            onConfirm = { viewModel.cancelDelete(); onLogOut() },
            onDismiss = { viewModel.cancelDelete(); onLogOut() }
        )
        else -> Unit
    }
}

// ---------------------------------------------------------------- delete: OTP Verification

/** Figma OTP-04 (Delete account): title "OTP Verification", 4 boxes 82dp below, "OTP sent to ...",
 *  "Resend OTP via SMS", and a full-width "Delete Account" pill at the bottom (half-faded until 4 digits). */
@Composable
private fun DeleteOtpPage(state: ProfileUiState, viewModel: ProfileViewModel) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Column(Modifier.fillMaxSize()) {
        TopBar(title = "OTP Verification", enabled = !state.deleting, onBack = viewModel::cancelDelete)
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp)
        ) {
            Spacer(Modifier.height(82.dp))
            BasicTextField(
                value = state.deleteOtp,
                onValueChange = viewModel::setDeleteOtp,
                enabled = !state.deleting,
                singleLine = true,
                cursorBrush = SolidColor(Color.Transparent),
                textStyle = com.boat.cinehead.ui.theme.FigmaType.BodyLarge.copy(color = Color.Transparent),
                keyboardOptions = KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.NumberPassword, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { viewModel.verifyAndDelete() }),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
                decorationBox = {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        repeat(ProfileUiState.OTP_LENGTH) { i ->
                            Box(
                                Modifier.size(width = 46.dp, height = 56.dp)
                                    .background(ColorSurfaceRaised, RoundedCornerShape(10.dp))
                                    .border(1.dp, if (state.deleteOtpWrong) ColorAccent else Color.Transparent, RoundedCornerShape(10.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    state.deleteOtp.getOrNull(i)?.toString() ?: "",
                                    style = com.boat.cinehead.ui.theme.FigmaType.Key.copy(fontSize = 20.sp), color = ColorTextPrimary
                                )
                            }
                        }
                    }
                }
            )
            Spacer(Modifier.height(16.dp))
            val bold = androidx.compose.ui.text.SpanStyle(fontWeight = FontWeight.SemiBold, color = ColorTextPrimary)
            Text(
                androidx.compose.ui.text.buildAnnotatedString {
                    append("OTP sent to ")
                    withStyle(bold) { append(state.deleteOtpTarget) }
                    if (state.deleteUsesMobile) { append(" via "); withStyle(bold) { append("SMS") } }
                },
                style = com.boat.cinehead.ui.theme.FigmaType.BodyMedium.copy(fontSize = 14.sp, lineHeight = 19.6.sp),
                color = ColorTextSecondary
            )
            Spacer(Modifier.height(24.dp))
            val small = com.boat.cinehead.ui.theme.FigmaType.Caption.copy(fontSize = 12.sp, lineHeight = 16.8.sp)
            if (state.deleteResendIn > 0) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.alpha(0.9f)) {
                    Text("Resend OTP in ", style = small, color = ColorTextSecondary)
                    Text(
                        "%02d:%02d".format(state.deleteResendIn / 60, state.deleteResendIn % 60),
                        style = small.copy(fontWeight = FontWeight.SemiBold), color = ColorTextPrimary,
                        modifier = Modifier.background(ColorLine, RoundedCornerShape(8.dp)).padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.alpha(0.9f).clickable(enabled = !state.deleting, onClick = viewModel::resendDeleteOtp).padding(vertical = 6.dp)
                ) {
                    Text("Resend OTP", style = small, color = ColorTextSecondary, textDecoration = TextDecoration.Underline)
                    if (state.deleteUsesMobile) Text(" via SMS", style = small, color = ColorTextSecondary)
                }
            }
        }
        Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 24.dp)) {
            ErrorCard(state.deleteError)
            PrimaryButton(
                text = "Delete Account",
                enabled = state.deleteOtpComplete,
                busy = state.deleting,
                onClick = viewModel::verifyAndDelete
            )
        }
    }
}

// ---------------------------------------------------------------- main page

/** Figma "Profile" (99:12657): 96dp avatar with an accent edit badge, Light 24 name, contact,
 *  "Personal details" list (Name / Phone / Email), Logout pill, Delete Account pill, app version.
 *  Help, About and Share moved to the Settings tab (Figma 180:15097). */
@Composable
private fun MainPage(
    state: ProfileUiState,
    onRetry: () -> Unit,
    onEdit: () -> Unit,
    photo: ImageBitmap?,
    onPhoto: () -> Unit,
    onHelp: () -> Unit,
    onAbout: () -> Unit,
    onShare: () -> Unit,
    onLogout: () -> Unit,
    onDelete: () -> Unit,
    onBack: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        TopBar(title = "Profile", onBack = onBack)
        Column(modifier = Modifier.padding(horizontal = 24.dp)) {
            Spacer(Modifier.height(24.dp))
            Box(Modifier.align(Alignment.CenterHorizontally).size(98.dp)) {
                Avatar(state.name, size = 96, photo = photo, modifier = Modifier.clickable(onClick = onPhoto))
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .size(36.dp)
                        .background(com.boat.cinehead.ui.common.ColorBg, CircleShape)
                        .padding(3.dp)
                        .background(com.boat.cinehead.ui.common.ColorAccent, CircleShape)
                        .clickable(onClick = onPhoto)
                ) {
                    com.boat.cinehead.ui.common.FigIcon(com.boat.cinehead.R.drawable.fig_icon_pencil_small, size = 12, tint = Color.White, description = "Change profile photo")
                }
            }
            Spacer(Modifier.height(6.dp))
            NameAndContact(state, modifier = Modifier.fillMaxWidth())
            if (state.loadError != null && state.profile == null) {
                Spacer(Modifier.height(16.dp))
                ErrorCard(state.loadError)
                Text(
                    "Try again",
                    color = BoatRed,
                    style = com.boat.cinehead.ui.theme.FigmaType.BodyMediumStrong,
                    textDecoration = TextDecoration.Underline,
                    modifier = Modifier.clickable(enabled = !state.loading, onClick = onRetry).padding(vertical = 4.dp)
                )
            }
            Spacer(Modifier.height(24.dp))
            com.boat.cinehead.ui.common.SectionLabel("Personal details")
            com.boat.cinehead.ui.common.ListGroup {
                DetailRow(com.boat.cinehead.R.drawable.fig_icon_user, "Name", state.name.ifBlank { "Add your name" }, strong = true, divider = true) {
                    Box(Modifier.clickable(onClick = onEdit).padding(4.dp)) {
                        com.boat.cinehead.ui.common.FigIcon(com.boat.cinehead.R.drawable.fig_icon_edit, size = 16, tint = com.boat.cinehead.ui.common.ColorTextSecondary, description = "Edit name")
                    }
                }
                val phone = state.profile?.mobile?.takeIf { it.isNotBlank() }?.let { "${state.profile.countryCode.ifBlank { "+91" }} $it" }
                DetailRow(com.boat.cinehead.R.drawable.fig_icon_phone, "Phone", phone ?: "Not added", divider = true)
                val email = state.profile?.email?.takeIf { it.isNotBlank() }
                // Figma "Row Email": "Not added" with a red "Add" (Medium 15) when there is no email.
                DetailRow(com.boat.cinehead.R.drawable.fig_icon_mail, "Email", email ?: "Not added",
                    trailing = if (email == null) ({
                        Text("Add", style = com.boat.cinehead.ui.theme.FigmaType.BodyMediumStrong, color = com.boat.cinehead.ui.common.ColorAccent,
                            modifier = Modifier.clickable(onClick = onEdit).padding(4.dp))
                    }) else null)
            }
            Spacer(Modifier.height(40.dp))
            com.boat.cinehead.ui.common.PrimaryButton("Logout", enabled = true, onClick = onLogout)
            Spacer(Modifier.height(16.dp))
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .background(com.boat.cinehead.ui.common.ColorLine, RoundedCornerShape(32.dp))
                    .clickable(onClick = onDelete)
            ) {
                Text("Delete Account", style = com.boat.cinehead.ui.theme.FigmaType.BodyLargeStrong, color = com.boat.cinehead.ui.common.ColorAccentSoft)
            }
            Spacer(Modifier.height(16.dp))
            Text("App version ${BuildConfig.VERSION_NAME}", style = com.boat.cinehead.ui.theme.FigmaType.Caption, color = Color(0xFF5C5C63))
            Spacer(Modifier.height(24.dp))
        }
    }
}

/** Figma "Row Name / Phone / Email": 72dp, 22dp icon, Book 13 label over a Book 16 value. */
@Composable
private fun DetailRow(icon: Int, label: String, value: String, strong: Boolean = false, divider: Boolean = false, trailing: (@Composable () -> Unit)? = null) {
    Box {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.fillMaxWidth().height(72.dp).padding(horizontal = 20.dp)
        ) {
            com.boat.cinehead.ui.common.FigIcon(icon, size = 22)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(label, style = com.boat.cinehead.ui.theme.FigmaType.Caption, color = com.boat.cinehead.ui.common.ColorTextSecondary)
                Text(
                    value, style = com.boat.cinehead.ui.theme.FigmaType.BodyLarge,
                    color = if (strong) com.boat.cinehead.ui.common.ColorTextPrimary else Color(0xFF5C5C63),
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
            trailing?.invoke()
        }
        if (divider) Box(Modifier.align(Alignment.BottomCenter).padding(horizontal = 20.dp).fillMaxWidth().height(1.dp).background(com.boat.cinehead.ui.common.ColorLine))
    }
}

/** Figma "Avatar": #3A3A40→#26262B gradient circle, 60 % accent ring, Medium initials ("JD") or the person icon. */
@Composable
private fun Avatar(name: String, size: Int, photo: ImageBitmap? = null, modifier: Modifier = Modifier) {
    val initials = name.split(' ').filter { it.isNotBlank() }.take(2).joinToString("") { it.first().uppercase() }
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(size.dp)
            .background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(Color(0xFF3A3A40), Color(0xFF26262B))), CircleShape)
            .border(2.dp, com.boat.cinehead.ui.common.ColorAccent.copy(alpha = 0.6f), CircleShape)
    ) {
        if (photo != null) {
            Image(photo, contentDescription = "Profile photo", contentScale = ContentScale.Crop, modifier = Modifier.size(size.dp).clip(CircleShape))
        } else if (initials.isNotEmpty()) {
            Text(initials, color = Color(0xFFF4F2EE), fontSize = (size * 0.31f).sp, fontFamily = com.boat.cinehead.ui.theme.Klarheit, fontWeight = FontWeight.Medium)
        } else {
            com.boat.cinehead.ui.common.FigIcon(com.boat.cinehead.R.drawable.fig_icon_avatar, size = (size * 0.53f).toInt(), tint = Color(0xFFF4F2EE))
        }
    }
}

@Composable
private fun NameAndContact(state: ProfileUiState, modifier: Modifier = Modifier) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        when {
            state.name.isNotBlank() -> Text(
                state.name, color = com.boat.cinehead.ui.common.ColorTextPrimary,
                style = androidx.compose.ui.text.TextStyle(fontFamily = com.boat.cinehead.ui.theme.Klarheit, fontWeight = FontWeight.Light, fontSize = 24.sp, lineHeight = 32.sp),
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            state.loading -> CircularProgressIndicator(color = BoatRed, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
            else -> Text("Add your name", color = com.boat.cinehead.ui.common.ColorTextSecondary, fontSize = 20.sp)
        }
        if (state.contact.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(state.contact, style = com.boat.cinehead.ui.theme.FigmaType.BodyMedium.copy(lineHeight = 20.sp), color = com.boat.cinehead.ui.common.ColorTextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        color = BoatRed,
        fontSize = 19.sp,
        fontWeight = FontWeight.Medium,
        modifier = Modifier.padding(top = 28.dp, bottom = 14.dp)
    )
}

/** Dark card with title + description and the red round icon in the top-right corner. */
@Composable
private fun MenuCard(title: String, subtitle: String, icon: ImageVector, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(Card, RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
    ) {
        Column(modifier = Modifier.padding(start = 20.dp, end = 64.dp, top = 20.dp, bottom = 20.dp)) {
            Text(title, color = TextWhite, fontSize = 18.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(6.dp))
            Text(subtitle, color = TextSoft, fontSize = 13.sp, lineHeight = 18.sp)
        }
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 4.dp, end = 4.dp)
                .size(44.dp)
                .background(BoatRed, CircleShape)
        ) {
            Icon(icon, contentDescription = null, tint = TextWhite, modifier = Modifier.size(20.dp))
        }
    }
}

// ---------------------------------------------------------------- Personal Information

@Composable
private fun EditPage(state: ProfileUiState, viewModel: ProfileViewModel, photo: ImageBitmap?, onBack: () -> Unit) {
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current

    Column(modifier = Modifier.fillMaxSize()) {
        TopBar(title = "Personal Information", enabled = !state.saving, onBack = onBack)
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
        ) {
            Spacer(Modifier.height(24.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Avatar(state.name, size = 84, photo = photo)
                Spacer(Modifier.width(16.dp))
                NameAndContact(state, modifier = Modifier.weight(1f))
            }
            if (state.profile == null) {
                Spacer(Modifier.height(24.dp))
                ErrorCard(state.loadError ?: "Loading your profile...")
                return@Column
            }

            FieldLabel("Name")
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .background(Card, RoundedCornerShape(12.dp))
                    .border(1.dp, if (state.saveError != null) BoatRed else Color.Transparent, RoundedCornerShape(12.dp))
                    .padding(horizontal = 16.dp)
            ) {
                Icon(Icons.Outlined.Person, contentDescription = null, tint = BoatRed, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(14.dp))
                BasicTextField(
                    value = state.nameDraft,
                    onValueChange = viewModel::setName,
                    enabled = !state.saving,
                    singleLine = true,
                    textStyle = TextStyle(color = TextWhite, fontSize = 16.sp),
                    cursorBrush = SolidColor(BoatRed),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
                    modifier = Modifier
                        .weight(1f)
                        .focusRequester(focus),
                    decorationBox = { field ->
                        Box(contentAlignment = Alignment.CenterStart) {
                            if (state.nameDraft.isEmpty()) Text("Enter your name", color = Hint, fontSize = 16.sp)
                            field()
                        }
                    }
                )
                Icon(
                    Icons.Outlined.Edit,
                    contentDescription = "Edit name",
                    tint = Hint,
                    modifier = Modifier
                        .size(22.dp)
                        .clickable { runCatching { focus.requestFocus() } }
                )
                // Red tick once a new, valid name has been typed (green in the design).
                if (state.nameChanged && state.nameValid) {
                    Spacer(Modifier.width(10.dp))
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(26.dp)
                            .background(BoatRed, CircleShape)
                    ) {
                        Icon(Icons.Filled.Check, contentDescription = null, tint = TextWhite, modifier = Modifier.size(16.dp))
                    }
                }
            }

            FieldLabel("Phone Number")
            ReadOnlyField(
                Icons.Outlined.Phone,
                state.profile.mobile.takeIf { it.isNotBlank() }
                    ?.let { "${state.profile.countryCode.ifBlank { "+91" }} $it" }
            )

            FieldLabel("Email")
            if (state.emailEditable) {
                // 18 Dec 2026: phone-login users can type their email (saved with PATCH /users/self).
                EmailField(state, viewModel, onDone = { focusManager.clearFocus() })
                if (!state.emailValid) {
                    Text("Enter a valid email ID", color = BoatRed, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
                }
            } else {
                ReadOnlyField(Icons.Outlined.Email, state.profile.email.takeIf { it.isNotBlank() })
            }
        }

        Column(modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 20.dp)) {
            ErrorCard(state.saveError)
            ArrowPillButton(
                text = "Save Changes",
                enabled = state.canSave,
                busy = state.saving,
                onClick = { focusManager.clearFocus(); viewModel.save() }
            )
        }
    }
}

@Composable
private fun FieldLabel(text: String) {
    Text(text, color = TextSoft, fontSize = 15.sp, modifier = Modifier.padding(top = 28.dp, bottom = 12.dp))
}

/** Email field for phone-login accounts: typed like the Name field. */
@Composable
private fun EmailField(state: ProfileUiState, viewModel: ProfileViewModel, onDone: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp)
            .background(Card, RoundedCornerShape(12.dp))
            .border(1.dp, if (!state.emailValid) BoatRed else Color.Transparent, RoundedCornerShape(12.dp))
            .padding(horizontal = 16.dp)
    ) {
        Icon(Icons.Outlined.Email, contentDescription = null, tint = BoatRed, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(14.dp))
        BasicTextField(
            value = state.emailDraft,
            onValueChange = viewModel::setEmail,
            enabled = !state.saving,
            singleLine = true,
            textStyle = TextStyle(color = TextWhite, fontSize = 16.sp),
            cursorBrush = SolidColor(BoatRed),
            keyboardOptions = KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Email, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { onDone() }),
            modifier = Modifier.weight(1f),
            decorationBox = { field ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (state.emailDraft.isEmpty()) Text("Enter your email ID", color = Hint, fontSize = 16.sp)
                    field()
                }
            }
        )
    }
}

/** Phone and email can't be changed here (they are the login). */
@Composable
private fun ReadOnlyField(icon: ImageVector, value: String?) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp)
            .background(Card, RoundedCornerShape(12.dp))
            .padding(horizontal = 16.dp)
    ) {
        Icon(icon, contentDescription = null, tint = BoatRed, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(14.dp))
        Text(value ?: "Not added", color = if (value != null) TextWhite else Hint, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// ---------------------------------------------------------------- Help, About, blank pages

@Composable
private fun HelpPage(onBack: () -> Unit, onFaq: () -> Unit, onFeedback: () -> Unit, onEmail: () -> Unit) {
    Column(modifier = Modifier.fillMaxSize()) {
        TopBar(title = "Help and Support", onBack = onBack)
        Column(
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp)
        ) {
            ListRow("FAQs", null, onFaq)
            ListRow("Feedback", null, onFeedback)
            ListRow("Support Email", SUPPORT_EMAIL, onEmail)
        }
    }
}

@Composable
private fun AboutPage(onBack: () -> Unit, onOpen: (String) -> Unit) {
    Column(modifier = Modifier.fillMaxSize()) {
        TopBar(title = "About", onBack = onBack)
        Column(
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp)
        ) {
            ListRow("App version", BuildConfig.VERSION_NAME, onClick = null)
            ListRow("Terms & Conditions", null) { onOpen(TERMS_URL) }
            ListRow("Privacy Policy", null) { onOpen(PRIVACY_URL) }
        }
    }
}

/** Title-only page (FAQs, Feedback) until there is content for it. */
@Composable
private fun BlankPage(title: String, onBack: () -> Unit) {
    Column(modifier = Modifier.fillMaxSize()) {
        TopBar(title = title, onBack = onBack)
    }
}

/** Dark row with a title, an optional red line under it and a red ">" (none when not tappable). */
@Composable
private fun ListRow(title: String, detail: String?, onClick: (() -> Unit)?) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .background(Card, RoundedCornerShape(12.dp))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 18.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = TextWhite, fontSize = 16.sp)
            if (detail != null) {
                Spacer(Modifier.height(6.dp))
                Text(detail, color = BoatRed, fontSize = 12.sp)
            }
        }
        if (onClick != null) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = BoatRed, modifier = Modifier.size(24.dp))
        }
    }
}

// ---------------------------------------------------------------- confirm dialog

/** The Logout / Delete Account question, over the blurred profile. */
@Composable
private fun ConfirmDialog(
    title: String,
    message: String,
    confirmText: String,
    busy: Boolean,
    error: String?,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    showCancel: Boolean = true,
) {
    // Figma "Delete Account?" dialog: surface-raised card, radius 32, Light 28 title, Book 14 #CCCCCC text.
    com.boat.cinehead.ui.common.FigWindowDialog(onDismissRequest = onDismiss, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier
                .padding(horizontal = 24.dp)
                .fillMaxWidth()
                .background(com.boat.cinehead.ui.common.ColorSurfaceRaised, RoundedCornerShape(32.dp))
                .padding(24.dp)
        ) {
            Text(title, style = com.boat.cinehead.ui.common.SheetTitle, color = com.boat.cinehead.ui.common.ColorTextPrimary)
            Text(
                message, color = if (com.boat.cinehead.ui.common.LocalFigPalette.current.isDark) Color(0xFFCCCCCC) else com.boat.cinehead.ui.common.ColorTextSecondary,
                style = com.boat.cinehead.ui.theme.FigmaType.BodyMedium.copy(fontSize = 14.sp, lineHeight = 19.6.sp)
            )
            if (error != null) ErrorCard(error)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (showCancel) com.boat.cinehead.ui.common.SecondaryPill("Cancel", Modifier.weight(1f), enabled = !busy, onClick = onDismiss)
                com.boat.cinehead.ui.common.PrimaryButton(confirmText, enabled = !busy, busy = busy, onClick = onConfirm, height = 56, modifier = Modifier.weight(1f))
            }
        }
    }
}

// ---------------------------------------------------------------- intents

private fun shareApp(context: Context) {
    val send = Intent(Intent.ACTION_SEND)
        .setType("text/plain")
        .putExtra(Intent.EXTRA_SUBJECT, "boAt AI Remote")
        .putExtra(Intent.EXTRA_TEXT, "I control my boAt projector from my phone with the boAt AI Remote app. Try it!")
    start(context, Intent.createChooser(send, "Share this app"))
}

private fun emailSupport(context: Context) {
    val mail = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$SUPPORT_EMAIL"))
        .putExtra(Intent.EXTRA_SUBJECT, "boAt AI Remote - Support (app ${BuildConfig.VERSION_NAME})")
    start(context, mail, "No email app found. Please write to $SUPPORT_EMAIL")
}

private fun openUrl(context: Context, url: String) =
    start(context, Intent(Intent.ACTION_VIEW, Uri.parse(url)), "No browser found to open the page.")

private fun start(context: Context, intent: Intent, notFound: String = "Couldn't open this on your phone.") {
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, notFound, Toast.LENGTH_LONG).show()
    }
}
