package com.boat.cinehead.ui.login

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.boat.cinehead.R
import com.boat.cinehead.ui.common.*
import com.boat.cinehead.ui.theme.FigmaType
import com.boat.cinehead.ui.theme.Klarheit

/**
 * Login (Figma "Onboarding", 17 Dec 2026), shown before anything else until the user has logged in:
 * India -> phone number + SMS OTP; "Change Location" -> Choose Country -> other countries use email + OTP.
 */
@Composable
fun LoginScreen(viewModel: LoginViewModel, onLoggedIn: () -> Unit) {
    val state by viewModel.state.collectAsState()
    var choosingCountry by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(state.loggedIn) { if (state.loggedIn) onLoggedIn() }
    // Back on the OTP step goes back to the number / email; on the first step it leaves the app as usual.
    BackHandler(enabled = state.otpStep && !choosingCountry) { viewModel.changeEmail() }
    BackHandler(enabled = choosingCountry) { choosingCountry = false }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ColorBg)
            .systemBarsPadding()
            .imePadding()
    ) {
        when {
            choosingCountry -> ChooseCountryScreen(
                selected = state.country,
                onPick = { viewModel.setCountry(it); choosingCountry = false },
                onBack = { choosingCountry = false }
            )
            state.otpStep -> OtpScreen(state, viewModel)
            else -> EntryScreen(state, viewModel, onChangeCountry = { choosingCountry = true })
        }
    }
}

// ---------------------------------------------------------------- phone / email

@Composable
private fun EntryScreen(state: LoginUiState, viewModel: LoginViewModel, onChangeCountry: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(state.usesMobile) { runCatching { focus.requestFocus() } }

    Column(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
        ) {
            // Figma: title 32dp below the status bar, Light 32 / 56.
            Spacer(Modifier.height(32.dp))
            Text(
                if (state.usesMobile) "What’s your phone number?" else "What’s your\nemail ID?",
                style = FigmaType.PageTitle,
                color = ColorTextPrimary
            )
            if (state.usesMobile) {
                Spacer(Modifier.height(40.dp))
                PhoneField(state, viewModel, focus, onChangeCountry)
                Spacer(Modifier.height(24.dp))
                Disclaimer()
                Spacer(Modifier.height(26.dp))
                LocationRow(state, onChangeCountry)
            } else {
                Spacer(Modifier.height(24.dp))
                EmailField(state, viewModel, focus)
                Spacer(Modifier.height(20.dp))
                Disclaimer()
                // Google / Apple sign-in: shown until an email is typed (as in the design); not
                // connected yet (no server API).
                if (state.email.isEmpty()) {
                    Spacer(Modifier.height(35.dp))
                    SocialButtons(enabled = !state.busy)
                }
            }
        }

        BottomArea {
            if (!state.usesMobile) {
                LocationRow(state, onChangeCountry)
                Spacer(Modifier.height(20.dp))
            }
            ErrorCard(state.error)
            AgreeRow(checked = state.agreed, enabled = !state.busy, onChange = viewModel::setAgreed)
            Spacer(Modifier.height(16.dp))
            PrimaryButton(
                text = "Continue",
                enabled = state.canContinue,
                busy = state.busy,
                onClick = viewModel::sendOtp
            )
        }
    }
}

/** "A 4 digit OTP will be sent to verify your profile" - Book 14, secondary, 90 %. */
@Composable
private fun Disclaimer() {
    Text(
        "A 4 digit OTP will be sent to verify your profile",
        style = FigmaType.BodyMedium.copy(fontSize = 14.sp, lineHeight = 19.6.sp),
        color = ColorTextSecondary,
        modifier = Modifier.alpha(0.9f)
    )
}

/** Figma phone "Input field": [flag] IN v +91 | Phone Number, surface-raised pill, 56dp. */
@Composable
private fun PhoneField(state: LoginUiState, viewModel: LoginViewModel, focus: FocusRequester, onChangeCountry: () -> Unit) {
    val fieldText = FigmaType.BodyLarge.copy(lineHeight = 22.4.sp, color = ColorTextPrimary)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp)
            .background(ColorSurfaceRaised, RoundedCornerShape(32.dp))
            .border(1.dp, if (state.error != null) ColorAccent else Color.Transparent, RoundedCornerShape(32.dp))
            .padding(start = 16.dp, end = 16.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.clickable(enabled = !state.busy, onClick = onChangeCountry)
        ) {
            Text(CountryCodes.flag(state.country), fontSize = 24.sp)
            Spacer(Modifier.width(8.dp))
            Text(state.country, style = fieldText)
            Icon(
                painterResource(R.drawable.fig_ic_dropdown),
                contentDescription = "Change country",
                tint = ColorTextPrimary,
                modifier = Modifier.size(24.dp)
            )
            Text(CountryCodes.dial(state.country), style = fieldText)
        }
        Spacer(Modifier.width(10.dp))
        Box(Modifier.width(1.dp).height(24.dp).background(Divider))
        Spacer(Modifier.width(10.dp))
        BasicTextField(
            value = state.mobile,
            onValueChange = viewModel::setMobile,
            enabled = !state.busy,
            singleLine = true,
            textStyle = fieldText,
            cursorBrush = SolidColor(ColorAccent),
            visualTransformation = PhoneGrouping,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { viewModel.sendOtp() }),
            modifier = Modifier
                .weight(1f)
                .focusRequester(focus),
            decorationBox = { field ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (state.mobile.isEmpty()) {
                        Text(
                            "Phone Number",
                            style = FigmaType.BodyMedium.copy(fontSize = 14.sp, lineHeight = 19.6.sp, letterSpacing = (-0.02).em),
                            color = Grey5A
                        )
                    }
                    field()
                }
            }
        )
    }
}

/** Shows "8200000182" as "82000 00182" (the value itself stays 10 digits). */
private object PhoneGrouping : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val raw = text.text
        val out = if (raw.length > 5) raw.substring(0, 5) + " " + raw.substring(5) else raw
        val mapping = object : OffsetMapping {
            override fun originalToTransformed(offset: Int) = if (offset > 5) offset + 1 else offset
            override fun transformedToOriginal(offset: Int) = if (offset > 5) (offset - 1).coerceAtMost(raw.length) else offset
        }
        return TransformedText(AnnotatedString(out), mapping)
    }
}

/** Figma "Input field" (Type=text): surface pill, radius 40, 56dp, padding 16, hint Book 16 secondary. */
@Composable
private fun EmailField(state: LoginUiState, viewModel: LoginViewModel, focus: FocusRequester) {
    BasicTextField(
        value = state.email,
        onValueChange = viewModel::setEmail,
        enabled = !state.busy,
        singleLine = true,
        textStyle = FigmaType.BodyLarge.copy(lineHeight = 22.4.sp, color = ColorTextPrimary),
        cursorBrush = SolidColor(ColorAccent),
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Email,
            imeAction = ImeAction.Done,
            autoCorrectEnabled = false
        ),
        keyboardActions = KeyboardActions(onDone = { viewModel.sendOtp() }),
        modifier = Modifier
            .fillMaxWidth()
            .focusRequester(focus),
        decorationBox = { field ->
            Box(
                contentAlignment = Alignment.CenterStart,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .background(ColorSurface, RoundedCornerShape(40.dp))
                    .border(1.dp, if (state.error != null) ColorAccent else Color.Transparent, RoundedCornerShape(40.dp))
                    .padding(horizontal = 16.dp)
            ) {
                if (state.email.isEmpty()) {
                    Text("Enter Email Id", style = FigmaType.BodyLarge.copy(lineHeight = 22.4.sp), color = ColorTextSecondary)
                }
                field()
            }
        }
    )
}

@Composable
private fun SocialButtons(enabled: Boolean) {
    val context = LocalContext.current
    val comingSoon = { name: String ->
        Toast.makeText(context, "Sign in with $name is coming soon. Please use your email ID.", Toast.LENGTH_SHORT).show()
    }
    Column {
        SocialButton(enabled = enabled, onClick = { comingSoon("Google") }) {
            Image(painterResource(R.drawable.fig_google), contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(10.dp))
            Text("Continue with Google", style = SocialText, color = ColorTextPrimary)
        }
        Spacer(Modifier.height(19.dp))
        SocialButton(enabled = enabled, onClick = { comingSoon("Apple") }) {
            Icon(
                painterResource(R.drawable.fig_ic_apple),
                contentDescription = null,
                tint = ColorTextPrimary,
                modifier = Modifier.size(width = 14.652.dp, height = 18.dp)
            )
            Spacer(Modifier.width(10.dp))
            Text("Continue with Apple", style = SocialText, color = ColorTextPrimary)
        }
    }
}

/** Figma: Klarheit Bold 14 / 1.4 (Bold is drawn with SemiBold, the heaviest weight bundled). */
private val SocialText = FigmaType.Caption.copy(fontSize = 14.sp, lineHeight = 19.6.sp, fontWeight = FontWeight.SemiBold)

/** Figma "button": surface pill, 60dp tall. */
@Composable
private fun SocialButton(enabled: Boolean, onClick: () -> Unit, content: @Composable () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
        modifier = Modifier
            .fillMaxWidth()
            .height(60.dp)
            .background(ColorSurface, RoundedCornerShape(999.dp))
            .clickable(enabled = enabled, onClick = onClick)
    ) { content() }
}

/**
 * Figma location row: 40dp grey circle with the pin, then
 * "Country [flag] India" / "Not here? Change Location >". Opens Choose Country.
 */
@Composable
private fun LocationRow(state: LoginUiState, onChangeCountry: () -> Unit) {
    val small = FigmaType.Caption.copy(lineHeight = 18.2.sp)
    Row(
        verticalAlignment = Alignment.Top,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = !state.busy, onClick = onChangeCountry)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(40.dp)
                .background(ColorSurfaceRaised, CircleShape) // Figma grey-24 in Dark; follows the theme
        ) {
            Icon(
                painterResource(R.drawable.fig_ic_location),
                contentDescription = null,
                tint = ColorTextPrimary,
                modifier = Modifier.size(24.dp)
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.padding(top = 3.dp).alpha(0.9f)) {
            Text(
                "Country  ${CountryCodes.flag(state.country)}  ${CountryCodes.name(state.country)}",
                style = small,
                color = ColorTextSecondary
            )
            Spacer(Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Not here?  ", style = small, color = ColorTextSecondary)
                Text(
                    "Change Location",
                    style = small,
                    color = ColorTextPrimary,
                    textDecoration = TextDecoration.Underline
                )
                Spacer(Modifier.width(6.dp))
                Icon(
                    painterResource(R.drawable.fig_ic_chevron_right),
                    contentDescription = null,
                    tint = Color.Unspecified,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

// ---------------------------------------------------------------- OTP

@Composable
private fun OtpScreen(state: LoginUiState, viewModel: LoginViewModel) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    Column(modifier = Modifier.fillMaxSize()) {
        TopBar(title = "OTP Verification", enabled = !state.busy, onBack = viewModel::changeEmail)
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
        ) {
            // Figma: boxes 82dp below the title row.
            Spacer(Modifier.height(82.dp))
            OtpBoxes(state, viewModel, focus)
            Spacer(Modifier.height(16.dp))
            val bold = SpanStyle(fontWeight = FontWeight.SemiBold, color = ColorTextPrimary)
            Text(
                buildAnnotatedString {
                    append("OTP sent to ")
                    withStyle(bold) {
                        append(if (state.usesMobile) "(+91 ) ${state.mobile}" else state.email)
                    }
                    if (state.usesMobile) {
                        append(" via ")
                        withStyle(bold) { append("SMS") }
                    }
                },
                style = FigmaType.BodyMedium.copy(fontSize = 14.sp, lineHeight = 19.6.sp),
                color = ColorTextSecondary
            )
            Spacer(Modifier.height(24.dp))
            ResendRow(state, viewModel)
        }

        BottomArea {
            ErrorCard(state.error)
            PrimaryButton(
                text = "Verify OTP",
                enabled = state.otpComplete,
                busy = state.busy,
                onClick = viewModel::verify
            )
        }
    }
}

/** One hidden text field drawn as 4 boxes (46 x 56, radius 10), so typing, deleting and pasting all just work. */
@Composable
private fun OtpBoxes(state: LoginUiState, viewModel: LoginViewModel, focus: FocusRequester) {
    BasicTextField(
        value = state.otp,
        onValueChange = viewModel::setOtp,
        enabled = !state.busy,
        singleLine = true,
        cursorBrush = SolidColor(Color.Transparent),
        textStyle = FigmaType.BodyLarge.copy(color = Color.Transparent),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { viewModel.verify() }),
        modifier = Modifier
            .fillMaxWidth()
            .focusRequester(focus),
        decorationBox = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                repeat(LoginUiState.OTP_LENGTH) { i ->
                    val char = state.otp.getOrNull(i)
                    // Wrong OTP: the boxes get a red border (design OTP-05).
                    Box(
                        modifier = Modifier
                            .size(width = 46.dp, height = 56.dp)
                            .background(ColorSurfaceRaised, RoundedCornerShape(10.dp))
                            .border(1.dp, if (state.otpWrong) ColorAccent else Color.Transparent, RoundedCornerShape(10.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(char?.toString() ?: "", style = FigmaType.Key.copy(fontSize = 20.sp), color = ColorTextPrimary)
                    }
                }
            }
        }
    )
}

/** "Resend OTP in [00:30]" while counting, then an underlined "Resend OTP" + "via SMS" for phone. */
@Composable
private fun ResendRow(state: LoginUiState, viewModel: LoginViewModel) {
    val text = FigmaType.Caption.copy(fontSize = 12.sp, lineHeight = 16.8.sp)
    if (state.resendIn > 0) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.alpha(0.9f)) {
            Text("Resend OTP in ", style = text, color = ColorTextSecondary)
            Text(
                "%02d:%02d".format(state.resendIn / 60, state.resendIn % 60),
                style = text.copy(fontWeight = FontWeight.SemiBold),
                color = ColorTextPrimary,
                modifier = Modifier
                    .background(ColorLine, RoundedCornerShape(8.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }
    } else {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .alpha(0.9f)
                .clickable(enabled = !state.busy, onClick = viewModel::resendOtp)
                .padding(vertical = 6.dp)
        ) {
            Text(
                "Resend OTP",
                style = text,
                color = if (state.busy) ColorTextSecondary else ColorTextSecondary,
                textDecoration = TextDecoration.Underline
            )
            if (state.usesMobile) Text(" via SMS", style = text, color = ColorTextSecondary)
        }
    }
}

// ---------------------------------------------------------------- Choose Country

@Composable
private fun ChooseCountryScreen(selected: String, onPick: (String) -> Unit, onBack: () -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val list = remember(query) { CountryCodes.search(query) }

    Column(modifier = Modifier.fillMaxSize()) {
        TopBar(title = "Choose Country", enabled = true, onBack = onBack)
        Text(
            "Choose your location",
            style = FigmaType.BodyMedium,
            color = ColorTextSecondary,
            modifier = Modifier.padding(start = 24.dp, top = 4.dp, bottom = 16.dp)
        )
        // Figma "Search and Filters": surface pill 48dp, dark round search icon.
        BasicTextField(
            value = query,
            onValueChange = { query = it.take(40) },
            singleLine = true,
            textStyle = FigmaType.BodyMediumStrong.copy(fontSize = 14.sp, lineHeight = 19.6.sp, color = ColorTextPrimary),
            cursorBrush = SolidColor(ColorAccent),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search, autoCorrectEnabled = false),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            decorationBox = { field ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .background(ColorSurface, RoundedCornerShape(24.dp))
                        .padding(4.dp)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(40.dp)
                            .background(ColorBg, CircleShape)
                    ) {
                        Icon(
                            painterResource(R.drawable.fig_ic_search),
                            contentDescription = null,
                            tint = ColorTextPrimary,
                            modifier = Modifier.size(32.dp)
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Box(modifier = Modifier.weight(1f)) {
                        if (query.isEmpty()) {
                            Text("Search", style = FigmaType.BodyMediumStrong.copy(fontSize = 14.sp, lineHeight = 19.6.sp), color = ColorTextSecondary)
                        }
                        field()
                    }
                }
            }
        )
        Spacer(Modifier.height(24.dp))
        if (list.isEmpty()) {
            Text(
                "No country found",
                style = FigmaType.BodyMedium,
                color = ColorTextSecondary,
                modifier = Modifier.padding(horizontal = 24.dp)
            )
        }
        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 16.dp)
        ) {
            items(list, key = { it.code }) { c ->
                val isSelected = c.code == selected
                // Figma "Stats" card: surface, radius 16, 72dp, flag at 16, name at 70.
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(72.dp)
                        .background(ColorSurface, RoundedCornerShape(16.dp))
                        .border(1.dp, if (isSelected) ColorAccent else Color.Transparent, RoundedCornerShape(16.dp))
                        .clickable { onPick(c.code) }
                        .padding(horizontal = 16.dp)
                ) {
                    Box(Modifier.size(42.dp), contentAlignment = Alignment.Center) {
                        Text(CountryCodes.flag(c.code), fontSize = 30.sp)
                    }
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(c.name, style = CountryName, color = ColorTextPrimary)
                        if (c.dial.isNotEmpty()) Text(c.dial, style = CountryDial, color = ColorTextSecondary)
                    }
                }
            }
            item { Spacer(Modifier.height(16.dp)) }
        }
    }
}

private val CountryName = FigmaType.BodyLargeStrong.copy(fontSize = 18.sp, lineHeight = 23.4.sp)
private val CountryDial = FigmaType.BodyMediumStrong.copy(fontSize = 15.sp, lineHeight = 19.5.sp)

// ---------------------------------------------------------------- shared pieces

@Composable
private fun BottomArea(content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
        content = content
    )
}

/** Figma "text+checkbox": 20dp checkbox + "By continuing, you agree to the T&C and Privacy Policy" (links open in the browser). */
@Composable
private fun AgreeRow(checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    val link = TextLinkStyles(SpanStyle(color = ColorAccent))
    val text = buildAnnotatedString {
        append("By continuing, you agree to the ")
        withLink(LinkAnnotation.Url(TERMS_URL, link)) { append("T&C") }
        append(" and\n")
        withLink(LinkAnnotation.Url(PRIVACY_URL, link)) { append("Privacy Policy") }
    }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Icon(
            painterResource(if (checked) R.drawable.fig_ic_checkbox_on else R.drawable.fig_ic_checkbox_off),
            contentDescription = if (checked) "Agreed" else "Not agreed",
            // Ticked box keeps its own red + white; the empty box follows the theme (Light mode).
            tint = if (checked) Color.Unspecified else com.boat.cinehead.ui.common.ColorTextDisabled,
            modifier = Modifier
                .size(20.dp)
                .clickable(enabled = enabled) { onChange(!checked) }
        )
        Spacer(Modifier.width(8.dp))
        Text(text, style = FigmaType.Caption.copy(lineHeight = 20.8.sp), color = ColorTextSecondary)
    }
}

// ---------------------------------------------------------------- Splash + Verification Success

/** Figma "Splash" (98:29229): the 80x90 "Splash loader" (35 frames at 24 fps, played once) at y 349
 *  and the "CineHead" wordmark (Light 28, +2 %) at y 464, centred. */
@Composable
fun SplashScreen(play: Boolean = true, onFinished: () -> Unit = {}) {
    // 18 Dec 2026: the Figma loader (35 frames, 24 fps) plays ONCE, start to finish, and only then
    // [onFinished]. Frames follow the clock, so a slow frame skips ahead instead of stretching the
    // animation; it starts only when [play] is true (after the app has been built behind the splash).
    var frame by remember { mutableStateOf(0) }
    val finished by rememberUpdatedState(onFinished)
    LaunchedEffect(play) {
        if (!play) return@LaunchedEffect
        val start = withFrameNanos { it }
        val last = SPLASH_FRAMES.size - 1
        while (frame < last) {
            withFrameNanos { now -> frame = minOf(last, ((now - start) * 24 / 1_000_000_000L).toInt()) }
        }
        kotlinx.coroutines.delay(SPLASH_HOLD_MS) // let the finished logo be seen
        finished()
    }
    Box(Modifier.fillMaxSize().background(ColorBg), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Image(painterResource(SPLASH_FRAMES[frame]), contentDescription = null, modifier = Modifier.size(80.dp, 90.dp))
            Spacer(Modifier.height(25.dp))
            Text(
                "CineHead",
                style = FigmaType.HeadlineMedium.copy(fontFamily = Klarheit, fontWeight = FontWeight.Light, fontSize = 28.sp, lineHeight = 37.sp, letterSpacing = 0.02.em),
                color = ColorTextPrimary
            )
        }
    }
}

/** How long the finished logo stays after the last loader frame. */
private const val SPLASH_HOLD_MS = 300L

private val SPLASH_FRAMES = listOf(
    R.drawable.fig_splash_00,
    R.drawable.fig_splash_01,
    R.drawable.fig_splash_02,
    R.drawable.fig_splash_03,
    R.drawable.fig_splash_04,
    R.drawable.fig_splash_05,
    R.drawable.fig_splash_06,
    R.drawable.fig_splash_07,
    R.drawable.fig_splash_08,
    R.drawable.fig_splash_09,
    R.drawable.fig_splash_10,
    R.drawable.fig_splash_11,
    R.drawable.fig_splash_12,
    R.drawable.fig_splash_13,
    R.drawable.fig_splash_14,
    R.drawable.fig_splash_15,
    R.drawable.fig_splash_16,
    R.drawable.fig_splash_17,
    R.drawable.fig_splash_18,
    R.drawable.fig_splash_19,
    R.drawable.fig_splash_20,
    R.drawable.fig_splash_21,
    R.drawable.fig_splash_22,
    R.drawable.fig_splash_23,
    R.drawable.fig_splash_24,
    R.drawable.fig_splash_25,
    R.drawable.fig_splash_26,
    R.drawable.fig_splash_27,
    R.drawable.fig_splash_28,
    R.drawable.fig_splash_29,
    R.drawable.fig_splash_30,
    R.drawable.fig_splash_31,
    R.drawable.fig_splash_32,
    R.drawable.fig_splash_33,
    R.drawable.fig_splash_34
)

/**
 * Figma "Verification Successful" (after the OTP is accepted): badge + "Your profile has been
 * successfully verified.", "Continue to Pairing" and "Skip" - both go on to Projectors.
 */
@Composable
fun VerificationSuccessScreen(onContinue: () -> Unit) {
    BackHandler(onBack = onContinue)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ColorBg)
            .systemBarsPadding()
    ) {
        TopBar(title = "Verification Successful", onBack = onContinue)
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            // Figma: badge top 260 in the frame = 144dp below the title row.
            Spacer(Modifier.height(144.dp))
            Image(
                painterResource(R.drawable.fig_verified_badge),
                contentDescription = null,
                modifier = Modifier.size(133.dp)
            )
            Spacer(Modifier.height(13.dp))
            Text(
                "Your profile has been successfully verified.",
                style = FigmaType.BodyMedium.copy(fontSize = 14.sp, lineHeight = 22.4.sp),
                color = ColorTextPrimary,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier
                    .width(266.dp)
                    .alpha(0.9f)
            )
        }
        Column(modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 24.dp)) {
            PrimaryButton(text = "Continue to Pairing", enabled = true, onClick = onContinue)
            Spacer(Modifier.height(22.dp))
            TextButtonFig(text = "Skip", onClick = onContinue)
        }
    }
}
