package com.boat.cinehead.ui.remote

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.speech.ModelDownloadListener
import android.speech.RecognitionSupport
import android.speech.RecognitionSupportCallback
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * 3 Dec 2026: voice language rules (user decision).
 *  - Internet available: online recognition in Indian English, on every phone.
 *  - No internet: Android 13+ uses on-device recognition - Indian English if the phone has its
 *    pack, else the phone's default language; older phones say voice isn't supported.
 *  - First connect (Android 13+), once: check the Indian English on-device pack with the speech
 *    service voice actually uses. Installed -> use it offline. Available -> start its download
 *    (in the background, no waiting). Not available / can't be checked -> save "no en-IN" and
 *    offline goes straight to the phone's default language.
 *  - The download only happens when the user taps Download in the phone's own dialog. Android 14+
 *    tells the app what happened: "Downloading" is shown only once the download really started,
 *    Cancel -> "no en-IN". Android 13 doesn't tell the app, so it only asks the user to tap Download.
 *  - Cancel (user, 3 Dec 17:15): a popup says offline voice uses the phone's language (e.g. English
 *    (United States)) and the phone is never asked again. Android 14+ hears the Cancel directly;
 *    Android 13 can't (user, 4 Dec: same popup as Android 14+): the phone's dialog covers our
 *    screen, so when the screen comes back the pack is checked - not installed and not pending =
 *    Cancel -> the popup. If the dialog was never seen, "asked last connect, still not downloaded"
 *    counts as Cancel, saved silently (no popup on a later connect, user 4 Dec).
 *  - No answer from the phone / download failed: checked again at the next connect.
 * Android 12 and older: to be looked at later.
 */
object VoicePack {
    /** Android 14+: the download popup on the remote screen (user, 3 Dec: shown until finished). */
    sealed interface DownloadUi {
        /** [percent] null = not known yet; [waitingForInternet] = the phone paused it until online. */
        data class Downloading(val percent: Int?, val waitingForInternet: Boolean) : DownloadUi
        data object Finished : DownloadUi
        /** User tapped Cancel: offline uses the phone's language [language]; not asked again. */
        data class UsingDefault(val language: String) : DownloadUi
    }

    const val LANGUAGE = "en-IN"
    private const val TAG = "VoicePack"
    private const val PREFS = "voice_pack"
    private const val KEY_STATE = "en_in_state"

    /** Saved state of the on-device Indian English pack. */
    const val INSTALLED = "installed"
    const val DOWNLOADING = "downloading"
    const val MISSING = "missing"      // phone can't have it, or user tapped Cancel - never asked again
    const val DECLINED = "declined"    // not installed (no answer / download failed) - asked again next connect

    // The service needs a moment to take the download request before it is unbound.
    private const val DOWNLOAD_HANDOFF_MS = 5_000L
    private const val CHECK_TIMEOUT_MS = 5_000L
    private const val ERROR_GRACE_MS = 2_000L
    private const val PENDING_POLL_MS = 3_000L
    // Android 14+: no dialog and no listener answer within this = Android blocked the phone's dialog.
    private const val BLOCKED_CHECK_MS = 2_000L
    // Speech Services' dialog (exported, accepts EXTRA_LANGUAGE - motorola tested 4 Dec).
    private const val ACTION_DOWNLOAD_LANGUAGE = "com.google.recognition.action.DOWNLOAD_LANGUAGE"
    private const val DIALOG_APPEAR_MS = 8_000L   // A13: time for the phone's Download dialog to cover our screen
    private const val AFTER_DIALOG_CHECKS = 2     // A13: checks after the dialog closes (pending can show up late)
    private const val AFTER_DIALOG_GAP_MS = 500L  // user 4 Dec: popup came late with 3 x 1.5 s

    /** True when the phone has a working internet connection right now. */
    fun hasInternet(context: Context): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    /** null = not checked yet. */
    fun state(context: Context): String? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_STATE, null)

    fun saveState(context: Context, state: String) {
        Log.i(TAG, "saved $LANGUAGE state=$state")
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_STATE, state).apply()
    }

    /** Offline: ask for Indian English unless the phone is known not to have it. */
    fun offlineUsesIndianEnglish(context: Context): Boolean = state(context).let { it != MISSING && it != DECLINED }

    /** The connect check has to run: not checked yet, or the pack is not installed yet. */
    fun needsFirstCheck(context: Context): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && state(context).let { it != INSTALLED && it != MISSING }

    private fun intent() = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, LANGUAGE)
        putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
    }

    /**
     * Connect check, until the pack is installed (see [needsFirstCheck]). Must run on the main thread. Uses the same speech
     * service as voice commands (the default one), so the answer and any download are for it.
     * [onMessage] is called (main thread) with text to show the user; [onDownload] with the download
     * popup to show (null = none). Android 14+ waits here until the download ends (or the screen
     * goes away). Returns the saved state.
     */
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    suspend fun runFirstCheck(
        context: Context,
        lifecycle: Lifecycle,
        onMessage: (String) -> Unit,
        onDownload: (DownloadUi?) -> Unit,
    ): String {
        val recognizer = SpeechRecognizer.createSpeechRecognizer(context)
        try {
            val before = state(context)
            val support = withTimeoutOrNull(CHECK_TIMEOUT_MS) { check(recognizer) }
            val state = when {
                // Not an answer (OnePlus Nord CE 3 Lite right after Speech Services data was cleared:
                // "checkRecognitionSupport disabled via flag" = only error 14) - try again next connect.
                // User 3 Dec: still show the download - ask the phone anyway; its answer is logged.
                support == null -> {
                    Log.i(TAG, "speech service can't say which packs it has - asking for the download anyway")
                    askDownload(context, lifecycle, recognizer, onMessage, onDownload)
                }
                LANGUAGE in support.installedOnDeviceLanguages -> INSTALLED
                LANGUAGE in support.pendingOnDeviceLanguages -> {
                    Log.i(TAG, "$LANGUAGE download already in progress - not asking again, following it")
                    followPending(recognizer, onDownload)
                }
                // Android 13 can't report Cancel: asked last time, still not there -> it was cancelled.
                before == DOWNLOADING && Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
                    LANGUAGE in support.supportedOnDeviceLanguages -> {
                    // User 4 Dec: no popup on the next connect - just use the phone's language offline.
                    Log.i(TAG, "$LANGUAGE asked last connect but not downloaded - treated as Cancel (silent)")
                    MISSING
                }
                LANGUAGE in support.supportedOnDeviceLanguages -> askDownload(context, lifecycle, recognizer, onMessage, onDownload)
                else -> {
                    Log.i(TAG, "$LANGUAGE not available on this phone - offline uses the default language")
                    MISSING
                }
            }
            saveState(context, state)
            return state
        } finally {
            recognizer.destroy()
        }
    }

    /**
     * Download in progress: no new Download dialog; ask the service every few seconds until the pack
     * is installed, then the green tick. User 4 Dec: no progress popup on any Android version.
     */
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private suspend fun followPending(recognizer: SpeechRecognizer, onDownload: (DownloadUi?) -> Unit): String {
        try {
            while (true) {
                delay(PENDING_POLL_MS)
                val support = withTimeoutOrNull(CHECK_TIMEOUT_MS) { check(recognizer) } ?: continue
                when {
                    LANGUAGE in support.installedOnDeviceLanguages -> {
                        Log.i(TAG, "download finished")
                        onDownload(DownloadUi.Finished)
                        return INSTALLED
                    }
                    LANGUAGE !in support.pendingOnDeviceLanguages -> {
                        Log.i(TAG, "download no longer pending and not installed")
                        onDownload(null)
                        return DECLINED
                    }
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            onDownload(null)
            throw e
        }
    }

    /** User didn't download it: say which language offline voice uses instead. Returns [MISSING]. */
    private fun usingDefault(onDownload: (DownloadUi?) -> Unit): String {
        onDownload(DownloadUi.UsingDefault(java.util.Locale.getDefault().getDisplayName(java.util.Locale.ENGLISH)))
        return MISSING
    }

    /** Asks the phone to download the pack; its own dialog asks the user to tap Download. */
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private suspend fun askDownload(
        context: Context,
        lifecycle: Lifecycle,
        recognizer: SpeechRecognizer,
        onMessage: (String) -> Unit,
        onDownload: (DownloadUi?) -> Unit,
    ): String {
        Log.i(TAG, "$LANGUAGE available - asking the phone to download it (user must tap Download)")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            return downloadAndroid14(context, lifecycle, recognizer, onDownload)
        }
        // Android 13: the phone doesn't tell the app whether the user tapped Download. The first
        // offline command that works in Indian English marks it installed (SpeechToText).
        recognizer.triggerModelDownload(intent())
        onMessage("Tap Download on the phone's screen to use Indian English for voice without internet")
        // User 4 Dec: Cancel shows the same popup as Android 14+. The phone's dialog covers our screen;
        // once it is closed (screen back), ask the service whether the download started.
        val dialogSeen = withTimeoutOrNull(DIALOG_APPEAR_MS) { awaitResumed(lifecycle, resumed = false) } != null
        if (!dialogSeen) {
            Log.i(TAG, "A13: phone's Download dialog not seen - result found out at the next connect")
            delay(DOWNLOAD_HANDOFF_MS)
            return DOWNLOADING
        }
        awaitResumed(lifecycle, resumed = true)
        Log.i(TAG, "A13: Download dialog closed - checking whether the download started")
        // User 4 Dec: green tick on Android 13 too, same as 14+.
        return when (checkAfterDialog(recognizer)) {
            INSTALLED -> {
                onDownload(DownloadUi.Finished)
                INSTALLED
            }
            DOWNLOADING -> {
                saveState(context, DOWNLOADING)
                followPending(recognizer, onDownload)
            }
            else -> {
                Log.i(TAG, "A13: not installed, not pending after the dialog - treated as Cancel")
                usingDefault(onDownload)
            }
        }
    }

    /** After the phone's Download dialog closed: [INSTALLED], [DOWNLOADING] (pending) or null (= Cancel). */
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private suspend fun checkAfterDialog(recognizer: SpeechRecognizer): String? {
        repeat(AFTER_DIALOG_CHECKS) { i ->
            if (i > 0) delay(AFTER_DIALOG_GAP_MS)
            val support = withTimeoutOrNull(CHECK_TIMEOUT_MS) { check(recognizer) } ?: return@repeat
            if (LANGUAGE in support.installedOnDeviceLanguages) return INSTALLED
            if (LANGUAGE in support.pendingOnDeviceLanguages) {
                Log.i(TAG, "download started after the dialog (user tapped Download)")
                return DOWNLOADING
            }
        }
        return null
    }

    /**
     * Android 14+. The phone's own dialog normally opens and the listener reports Download / Cancel.
     * motorola edge 50 fusion (Android 16, 4 Dec): Android blocks Speech Services from opening its dialog
     * ("Background activity launch blocked") and the listener never answers. Then we open the same
     * dialog ourselves (our screen is in front, so it is allowed) and, once it closes, check like Android 13.
     */
    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private suspend fun downloadAndroid14(
        context: Context,
        lifecycle: Lifecycle,
        recognizer: SpeechRecognizer,
        onDownload: (DownloadUi?) -> Unit,
    ): String {
        val result = CompletableDeferred<String>()
        var heard = false          // the listener said anything
        var ignoreListener = false // we decided another way; late listener calls change nothing
        startListenerDownload(context, recognizer,
            onDownload = { if (!ignoreListener) onDownload(it) },
            onHeard = { heard = true },
            onDone = { if (!ignoreListener) result.complete(it) },
        )
        try {
            // Dialog shown = our screen gets paused. Give the phone a moment.
            var covered = false
            val watch = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_PAUSE) covered = true }
            lifecycle.addObserver(watch)
            var waited = 0L
            try {
                while (!heard && !covered && waited < BLOCKED_CHECK_MS) {
                    delay(100); waited += 100
                }
            } finally {
                lifecycle.removeObserver(watch)
            }
            Log.i(TAG, "after ${waited} ms: heard=$heard covered=$covered screen=${lifecycle.currentState}")
            if (heard || covered) return result.await()

            Log.i(TAG, "phone's Download dialog didn't open (blocked by Android?) - opening it ourselves")
            // Events, not states: the screen's state may not read RESUMED here (motorola, 4 Dec).
            val closed = CompletableDeferred<Unit>()
            var paused = false
            val follow = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_PAUSE) paused = true
                if (event == Lifecycle.Event.ON_RESUME && paused) closed.complete(Unit)
            }
            lifecycle.addObserver(follow)
            try {
                if (!openDownloadDialog(context)) return result.await()
                val dialogSeen = withTimeoutOrNull(DIALOG_APPEAR_MS) { while (!paused) delay(100) } != null
                if (!dialogSeen) {
                    Log.i(TAG, "our Download dialog didn't show either - asked again next connect")
                    ignoreListener = true
                    return DECLINED
                }
                closed.await()
            } finally {
                lifecycle.removeObserver(follow)
            }
            if (result.isCompleted) return result.await()
            ignoreListener = true
            Log.i(TAG, "our Download dialog closed - checking whether the download started")
            return when (checkAfterDialog(recognizer)) {
                INSTALLED -> {
                    onDownload(DownloadUi.Finished)
                    INSTALLED
                }
                DOWNLOADING -> {
                    saveState(context, DOWNLOADING)
                    followPending(recognizer, onDownload)
                }
                else -> {
                    Log.i(TAG, "not installed, not pending after our dialog - treated as Cancel")
                    usingDefault(onDownload)
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            // Screen gone / disconnected: hide the popup; next connect sees the download as pending.
            onDownload(null)
            throw e
        } finally {
            ignoreListener = true
        }
    }

    /** Opens Speech Services' "Download <language> update" dialog from our (visible) screen. */
    private fun openDownloadDialog(context: Context): Boolean {
        val service = android.provider.Settings.Secure.getString(context.contentResolver, "voice_recognition_service")
        val pkg = service?.substringBefore('/')?.takeIf { it.isNotBlank() } ?: "com.google.android.tts"
        val dialog = Intent(ACTION_DOWNLOAD_LANGUAGE).setPackage(pkg).putExtra(RecognizerIntent.EXTRA_LANGUAGE, LANGUAGE)
        if (context !is android.app.Activity) dialog.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(dialog)
            Log.i(TAG, "opened $pkg Download dialog for $LANGUAGE")
            true
        } catch (e: Exception) {
            Log.w(TAG, "can't open $pkg Download dialog: $e")
            false
        }
    }

    /** Waits until the screen is resumed ([resumed] true) or covered by something else (false). */
    private suspend fun awaitResumed(lifecycle: Lifecycle, resumed: Boolean) {
        fun matches() = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) == resumed
        if (matches()) return
        suspendCancellableCoroutine { cont ->
            val observer = object : LifecycleEventObserver {
                override fun onStateChanged(source: LifecycleOwner, event: Lifecycle.Event) {
                    if (matches() && cont.isActive) {
                        lifecycle.removeObserver(this)
                        cont.resume(Unit)
                    }
                }
            }
            lifecycle.addObserver(observer)
            cont.invokeOnCancellation { Handler(Looper.getMainLooper()).post { lifecycle.removeObserver(observer) } }
        }
    }

    /** Android 14+: asks for the download with a listener; [onDone] gets the final state. */
    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun startListenerDownload(
        context: Context,
        recognizer: SpeechRecognizer,
        onDownload: (DownloadUi?) -> Unit,
        onHeard: () -> Unit,
        onDone: (String) -> Unit,
    ) {
        val main = Handler(Looper.getMainLooper())
        var started = false
        fun downloading(how: String, ui: DownloadUi.Downloading) {
            onHeard()
            if (!started) {
                started = true
                saveState(context, DOWNLOADING)
            }
            // User 4 Dec: no progress popup on any version - only the green tick when finished.
            Log.i(TAG, "download $how (no popup)")
        }
        recognizer.triggerModelDownload(intent(), { main.post(it) }, object : ModelDownloadListener {
            override fun onProgress(completedPercent: Int) =
                downloading("progress $completedPercent%", DownloadUi.Downloading(completedPercent, false))

            // OnePlus Nord CE 3 Lite: "paused for connectivity" (no internet) comes as scheduled.
            override fun onScheduled() =
                downloading("scheduled by the phone (waiting for internet)", DownloadUi.Downloading(null, true))

            override fun onSuccess() {
                onHeard()
                Log.i(TAG, "download finished")
                onDownload(DownloadUi.Finished)
                onDone(INSTALLED)
            }

            override fun onError(error: Int) {
                onHeard()
                val state = when {
                    // Service can't report: like Android 13, find out at the first offline command.
                    error == SpeechRecognizer.ERROR_CANNOT_LISTEN_TO_DOWNLOAD_EVENTS -> DOWNLOADING
                    started -> DECLINED // download failed: default offline, asked again next connect
                    else -> MISSING     // Cancel (user, 3 Dec): phone's language offline, not asked again
                }
                Log.i(TAG, "download error $error (started=$started) -> $state")
                if (state == MISSING) usingDefault(onDownload) else onDownload(null)
                onDone(state)
            }
        })
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private suspend fun check(recognizer: SpeechRecognizer): RecognitionSupport? =
        suspendCancellableCoroutine { cont ->
            val main = Handler(Looper.getMainLooper())
            recognizer.checkRecognitionSupport(intent(), { main.post(it) }, object : RecognitionSupportCallback {
                override fun onSupportResult(recognitionSupport: RecognitionSupport) {
                    Log.i(
                        TAG, "support: installed=${recognitionSupport.installedOnDeviceLanguages} " +
                            "pending=${recognitionSupport.pendingOnDeviceLanguages} " +
                            "supported=${recognitionSupport.supportedOnDeviceLanguages}"
                    )
                    if (cont.isActive) cont.resume(recognitionSupport)
                }

                override fun onError(error: Int) {
                    // OPPO F19 Pro+ (Speech Services by Google): error 14 first, then the real
                    // answer ~20 ms later - give the answer a moment before treating it as an error.
                    Log.w(TAG, "support check error $error - waiting for a result")
                    main.postDelayed({ if (cont.isActive) cont.resume(null) }, ERROR_GRACE_MS)
                }
            })
        }
}
