package com.boat.cinehead.ui.profile

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.boat.cinehead.net.auth.AccountStore
import com.boat.cinehead.net.auth.AuthApi
import com.boat.cinehead.net.auth.AuthResult
import com.boat.cinehead.net.auth.ProfileApi
import com.boat.cinehead.net.auth.UserProfile
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class DeleteStep { NONE, CONFIRM, SEND_OTP, OTP, DONE }

data class ProfileUiState(
    val loading: Boolean = true,
    /** From GET /users/self; null until loaded (or when loading failed). */
    val profile: UserProfile? = null,
    /** "+91 ••••••7788" / "ba•••••@gmail.com", shown until the profile has loaded. */
    val maskedLogin: String? = null,
    val loadError: String? = null,
    /** The Name field on Personal Information. */
    val nameDraft: String = "",
    /** The Email field (18 Dec 2026): typed by phone-login users; the login email can't be changed. */
    val emailDraft: String = "",
    val saving: Boolean = false,
    val saveError: String? = null,
    /** One-shot: the name was saved (the screen shows a toast and resets it). */
    val savedNotice: Boolean = false,
    val deleting: Boolean = false,
    val deleteError: String? = null,
    /** Figma delete flow (17 Dec 2026): Delete Account? -> Send OTP to Delete -> OTP Verification -> Account Deleted. */
    val deleteStep: DeleteStep = DeleteStep.NONE,
    val deleteOtp: String = "",
    val deleteOtpWrong: Boolean = false,
    val deleteResendIn: Int = 0,
) {
    val deleteOtpComplete: Boolean get() = deleteOtp.length == OTP_LENGTH
    /** Where the OTP goes: the phone number for phone logins, else the email. */
    val deleteUsesMobile: Boolean get() = profile?.mobile?.isNotBlank() == true
    val deleteOtpTarget: String get() = profile?.let { if (it.mobile.isNotBlank()) "(${it.countryCode.ifBlank { "+91" }} ) ${it.mobile}" else it.email }.orEmpty()

    val name: String get() = profile?.fullName.orEmpty()
    /** "+91 8123456789", else the email, else the masked login. */
    val contact: String get() = profile?.let { p ->
        when {
            p.mobile.isNotBlank() -> "${p.countryCode.ifBlank { "+91" }} ${p.mobile}"
            p.email.isNotBlank() -> p.email
            else -> null
        }
    } ?: maskedLogin.orEmpty()
    val nameValid: Boolean get() = nameDraft.trim().length in 1..MAX_NAME
    val nameChanged: Boolean get() = profile != null && nameDraft.trim() != name
    /** Email can be typed when it isn't the login: phone-login accounts. */
    val emailEditable: Boolean get() = profile?.mobile?.isNotBlank() == true
    val emailValid: Boolean get() = emailDraft.isBlank() || EMAIL_PATTERN.matches(emailDraft.trim())
    val emailChanged: Boolean get() = emailEditable && emailDraft.trim().isNotEmpty() &&
        !emailDraft.trim().equals(profile?.email.orEmpty(), ignoreCase = true)
    val canSave: Boolean get() = nameValid && emailValid && (nameChanged || emailChanged) && !saving

    companion object {
        const val MAX_NAME = 60
        const val OTP_LENGTH = 4
        const val MAX_EMAIL = 100
        private val EMAIL_PATTERN = Regex("^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")
    }
}

class ProfileViewModel(
    private val api: ProfileApi,
    private val store: AccountStore,
    private val authApi: AuthApi = AuthApi(),
) : ViewModel() {

    private var deleteCountdown: Job? = null

    private val _state = MutableStateFlow(ProfileUiState(maskedLogin = store.maskedLogin))
    val state: StateFlow<ProfileUiState> = _state

    init { load() }

    fun load() {
        _state.update { it.copy(loading = true, loadError = null) }
        viewModelScope.launch {
            when (val r = api.load()) {
                is AuthResult.Ok -> _state.update {
                    it.copy(loading = false, profile = r.value, nameDraft = r.value.fullName, emailDraft = r.value.email)
                }
                is AuthResult.Error -> _state.update { it.copy(loading = false, loadError = r.message) }
            }
        }
    }

    /** Letters, spaces and . ' - only (no digits or symbols), at most [ProfileUiState.MAX_NAME]. */
    fun setName(value: String) {
        val clean = value.filter { it.isLetter() || it == ' ' || it == '.' || it == '\'' || it == '-' }
            .replace(Regex(" {2,}"), " ")
            .take(ProfileUiState.MAX_NAME)
        _state.update { it.copy(nameDraft = clean, saveError = null) }
    }

    /** Resets the Name field to the saved name (leaving Personal Information without saving). */
    fun discardName() = _state.update { it.copy(nameDraft = it.name, emailDraft = it.profile?.email.orEmpty(), saveError = null) }

    /** Email field: no spaces, at most [ProfileUiState.MAX_EMAIL]. */
    fun setEmail(value: String) {
        _state.update { it.copy(emailDraft = value.filterNot { c -> c.isWhitespace() }.take(ProfileUiState.MAX_EMAIL), saveError = null) }
    }

    fun save() {
        val s = _state.value
        if (!s.canSave) return
        val name = s.nameDraft.trim()
        // One Name field in the design: the first word is the first name, the rest the last name.
        val first = name.substringBefore(' ')
        val last = name.substringAfter(' ', "").trim()
        val email = if (s.emailChanged) s.emailDraft.trim().lowercase(java.util.Locale.ROOT) else null
        _state.update { it.copy(saving = true, saveError = null) }
        viewModelScope.launch {
            when (val r = api.saveName(first, last, email)) {
                is AuthResult.Ok -> _state.update {
                    it.copy(
                        saving = false,
                        savedNotice = true,
                        profile = it.profile?.copy(firstName = first, lastName = last, email = email ?: it.profile.email),
                        nameDraft = name,
                        emailDraft = email ?: it.emailDraft
                    )
                }
                is AuthResult.Error -> _state.update { it.copy(saving = false, saveError = r.message) }
            }
        }
    }

    fun savedNoticeShown() = _state.update { it.copy(savedNotice = false) }

    // ------------------------------------------------ Delete Account (Figma flow)

    /** "Delete Account" tapped: the first question. */
    fun startDelete() = _state.update {
        it.copy(deleteStep = DeleteStep.CONFIRM, deleteError = null, deleteOtp = "", deleteOtpWrong = false)
    }

    /** Cancel on a question, Back on the OTP page. */
    fun cancelDelete() {
        if (_state.value.deleting) return
        deleteCountdown?.cancel()
        _state.update { it.copy(deleteStep = DeleteStep.NONE, deleteError = null, deleteOtp = "", deleteOtpWrong = false, deleteResendIn = 0) }
    }

    /** "Delete Account?" -> Confirm: the second question ("Send OTP to Delete"). */
    fun confirmDelete() {
        if (_state.value.profile == null) {
            _state.update { it.copy(deleteError = it.loadError ?: "Your profile hasn't loaded yet. Please try again.") }
            return
        }
        _state.update { it.copy(deleteStep = DeleteStep.SEND_OTP, deleteError = null) }
    }

    /** "Send OTP to Delete" -> Confirm: sends the OTP (same server call as login) and opens OTP Verification. */
    fun sendDeleteOtp() {
        if (_state.value.deleting) return
        _state.update { it.copy(deleting = true, deleteError = null) }
        viewModelScope.launch {
            when (val r = requestDeleteOtp()) {
                is AuthResult.Ok -> {
                    _state.update { it.copy(deleting = false, deleteStep = DeleteStep.OTP, deleteOtp = "", deleteOtpWrong = false) }
                    startDeleteCountdown()
                }
                is AuthResult.Error -> _state.update { it.copy(deleting = false, deleteError = r.message) }
            }
        }
    }

    fun resendDeleteOtp() {
        val s = _state.value
        if (s.deleteResendIn > 0 || s.deleting) return
        _state.update { it.copy(deleting = true, deleteError = null, deleteOtp = "", deleteOtpWrong = false) }
        viewModelScope.launch {
            when (val r = requestDeleteOtp()) {
                is AuthResult.Ok -> { _state.update { it.copy(deleting = false) }; startDeleteCountdown() }
                is AuthResult.Error -> _state.update { it.copy(deleting = false, deleteError = r.message) }
            }
        }
    }

    fun setDeleteOtp(value: String) {
        val digits = value.filter { it.isDigit() }.take(ProfileUiState.OTP_LENGTH)
        _state.update { it.copy(deleteOtp = digits, deleteError = null, deleteOtpWrong = false) }
    }

    /** OTP page -> "Delete Account": checks the OTP with the server, then deletes the account. */
    fun verifyAndDelete() {
        val s = _state.value
        val profile = s.profile ?: return
        if (s.deleting || !s.deleteOtpComplete) return
        _state.update { it.copy(deleting = true, deleteError = null) }
        viewModelScope.launch {
            val checked = if (profile.mobile.isNotBlank()) {
                authApi.verifyMobileOtp(profile.mobile, s.deleteOtp, profile.countryCode.ifBlank { AuthApi.INDIA_CODE })
            } else {
                authApi.verifyOtp(profile.email.lowercase(java.util.Locale.ROOT), s.deleteOtp)
            }
            when (checked) {
                is AuthResult.Error -> {
                    _state.update { it.copy(deleting = false, deleteOtpWrong = true, deleteError = checked.message) }
                    return@launch
                }
                // The OTP check hands back fresh tokens: use them for the delete call.
                is AuthResult.Ok -> store.updateTokens(checked.value.accessToken, checked.value.refreshToken)
            }
            when (val r = api.deleteAccount(profile)) {
                is AuthResult.Ok -> {
                    deleteCountdown?.cancel()
                    _state.update { it.copy(deleting = false, deleteStep = DeleteStep.DONE, deleteOtp = "") }
                }
                is AuthResult.Error -> _state.update { it.copy(deleting = false, deleteError = r.message) }
            }
        }
    }

    private suspend fun requestDeleteOtp(): AuthResult<Unit> {
        val p = _state.value.profile ?: return AuthResult.Error("Your profile hasn't loaded yet. Please try again.")
        return if (p.mobile.isNotBlank()) authApi.requestMobileOtp(p.mobile, p.countryCode.ifBlank { AuthApi.INDIA_CODE })
        else authApi.requestOtp(p.email.lowercase(java.util.Locale.ROOT))
    }

    private fun startDeleteCountdown() {
        deleteCountdown?.cancel()
        deleteCountdown = viewModelScope.launch {
            for (left in 30 downTo 0) {
                _state.update { it.copy(deleteResendIn = left) }
                if (left > 0) delay(1_000)
            }
        }
    }

    fun clearDeleteError() = _state.update { it.copy(deleteError = null) }
}
