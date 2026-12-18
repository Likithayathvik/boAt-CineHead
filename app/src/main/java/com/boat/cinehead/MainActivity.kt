package com.boat.cinehead

import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.consumeWindowInsets
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.boat.cinehead.net.auth.AuthApi
import com.boat.cinehead.net.auth.ProfileApi
import com.boat.cinehead.ui.login.LoginScreen
import com.boat.cinehead.ui.login.LoginViewModel
import com.boat.cinehead.ui.login.SplashScreen
import com.boat.cinehead.ui.login.VerificationSuccessScreen
import com.boat.cinehead.ui.profile.ProfileScreen
import com.boat.cinehead.ui.profile.ProfileViewModel
import com.boat.cinehead.ui.main.MainShell
import com.boat.cinehead.ui.settings.AboutScreen
import com.boat.cinehead.ui.settings.HelpSupportScreen
import com.boat.cinehead.ui.theme.AiProjectorRemoteTheme
import com.boat.cinehead.ui.wifi.WifiSetupScreen
import com.boat.cinehead.ui.wifi.WifiSetupViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as AiProjectorRemoteApp

        setContent {
            // Settings > App > Appearance: Figma Dark (default) or Light colours, whatever the phone's mode.
            var darkTheme by rememberSaveable { mutableStateOf(app.appSettingsStore.darkTheme) }
            LaunchedEffect(darkTheme) {
                val transparent = android.graphics.Color.TRANSPARENT
                enableEdgeToEdge(
                    statusBarStyle = if (darkTheme) SystemBarStyle.dark(transparent) else SystemBarStyle.light(transparent, transparent),
                    navigationBarStyle = if (darkTheme) SystemBarStyle.dark(transparent) else SystemBarStyle.light(transparent, transparent)
                )
            }
            AiProjectorRemoteTheme(dark = darkTheme) {
                // Figma "Splash": shown over the app for a moment at start; the app loads behind it.
                var showSplash by rememberSaveable { mutableStateOf(true) }
                // 18 Dec 2026: the app screen is built only once the splash is on screen; the loader
                // animation starts after that build and the splash closes when its last frame has
                // played (SplashScreen). Before, a 1.5 s timer started before anything was drawn and
                // the build froze the phone, so the boAt logo never finished drawing.
                var contentStarted by rememberSaveable { mutableStateOf(!showSplash) }
                var playSplash by remember { mutableStateOf(false) }
                LaunchedEffect(Unit) {
                    if (!showSplash) return@LaunchedEffect
                    withFrameNanos { }            // splash's first frame is drawn
                    contentStarted = true         // now build the app behind it
                    withFrameNanos { }
                    withFrameNanos { }            // app screen built and drawn behind the splash
                    playSplash = true
                }
                Box(Modifier.fillMaxSize()) {
                if (contentStarted) Surface(modifier = Modifier.fillMaxSize()) {
                    val navController = rememberNavController()
                    // Full edition: nothing but the login until the user has logged in.
                    val startDestination = remember {
                        if (BuildConfig.LOGIN_REQUIRED && !app.accountStore.isLoggedIn) "login" else "main"
                    }
                    // Log out (Settings, full edition): back to the login with nothing behind it.
                    // The projector link is closed locally; it stays saved for the next login.
                    val onLogOut: (() -> Unit)? = if (BuildConfig.LOGIN_REQUIRED) {
                        {
                            app.accountStore.logOut()
                            com.boat.cinehead.ui.profile.ProfilePhoto.delete(app) // the photo belongs to this account
                            navController.navigate("login") {
                                popUpTo(navController.graph.id) { inclusive = true }
                            }
                            app.connectionManager.cancelAutoConnect()
                            app.connectionManager.disconnect()
                        }
                    } else null
                    NavHost(navController = navController, startDestination = startDestination) {
                        composable("login") {
                            val viewModel: LoginViewModel = viewModel(
                                factory = viewModelFactory {
                                    initializer { LoginViewModel(AuthApi(), app.accountStore) }
                                }
                            )
                            LoginScreen(viewModel) {
                                navController.navigate("verified") {
                                    popUpTo("login") { inclusive = true }
                                }
                            }
                        }
                        // Figma "Verification Successful": after the OTP is accepted, then Projectors.
                        composable("verified") {
                            VerificationSuccessScreen {
                                navController.navigate("main") {
                                    popUpTo("verified") { inclusive = true }
                                }
                            }
                        }
                        // 17 Dec 2026 Figma: one main screen with the 4-tab bottom nav (Projectors,
                        // Remote, Sound, Settings) in place of the separate Discovery and Remote screens.
                        composable("main") {
                            // 18 Dec 2026: phone app update check (GET /appversion/check), once per app run.
                            com.boat.cinehead.ui.help.AppUpdateCheck()
                            MainShell(
                                app = app,
                                darkTheme = darkTheme,
                                onDarkTheme = { darkTheme = it; app.appSettingsStore.darkTheme = it },
                                // Profile: full edition only (it needs the boAt login).
                                onOpenProfile = if (onLogOut != null) {
                                    { navController.navigate("profile") }
                                } else null,
                                onOpenWifi = { navController.navigate("wifi") },
                                onOpenHelp = { navController.navigate("help") },
                                onOpenAbout = { navController.navigate("about") },
                                onLogOut = onLogOut,
                            )
                        }
                        composable("help") {
                            HelpSupportScreen(onBack = { navController.popBackStack() }, onFaq = { navController.navigate("faq") })
                        }
                        composable("faq") { com.boat.cinehead.ui.help.FaqScreen(onBack = { navController.popBackStack() }) }
                        composable("about") { AboutScreen(onBack = { navController.popBackStack() }) }
                        composable("profile") {
                            val viewModel: ProfileViewModel = viewModel(
                                factory = viewModelFactory {
                                    initializer { ProfileViewModel(ProfileApi(app.accountStore), app.accountStore) }
                                }
                            )
                            ProfileScreen(
                                viewModel,
                                onBack = { navController.popBackStack() },
                                onLogOut = { onLogOut?.invoke() }
                            )
                        }
                        composable("wifi") {
                            val viewModel: WifiSetupViewModel = viewModel(
                                factory = viewModelFactory {
                                    initializer { WifiSetupViewModel(app.connectionManager) }
                                }
                            )
                            // 18 Dec 2026 Figma 98:29447: the bottom tabs stay under Projector Wi-Fi; a
                            // tab closes this page and opens that tab.
                            androidx.compose.foundation.layout.Column(Modifier.fillMaxSize()) {
                                Box(
                                    Modifier.weight(1f).consumeWindowInsets(
                                        androidx.compose.foundation.layout.WindowInsets.navigationBars
                                    )
                                ) {
                                    WifiSetupScreen(
                                        viewModel,
                                        onBack = { navController.popBackStack() },
                                        // The main screen moves to Projectors by itself when the link ends.
                                        onDisconnected = { navController.popBackStack("main", inclusive = false) }
                                    )
                                }
                                com.boat.cinehead.ui.common.FigBottomNav(
                                    selected = com.boat.cinehead.ui.main.MainTabs.current,
                                    onSelect = {
                                        com.boat.cinehead.ui.main.MainTabs.requested.value = it
                                        navController.popBackStack("main", inclusive = false)
                                    }
                                )
                            }
                        }
                    }
                }
                if (showSplash) SplashScreen(play = playSplash, onFinished = { showSplash = false })
                }
            }
        }
    }

    // Reconnecting to the saved projector when the app comes to the foreground (and checking a
    // connection that survived the background) is handled by ProjectorConnectionManager, which
    // observes the whole app's lifecycle.
}
