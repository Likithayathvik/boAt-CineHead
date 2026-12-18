package com.boat.cinehead.ui.login

import android.util.Patterns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.boat.cinehead.net.auth.AccountStore
import com.boat.cinehead.net.auth.AuthApi
import com.boat.cinehead.net.auth.AuthResult
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Locale

data class LoginUiState(
    /** False: entering the number / email. True: the OTP was sent, entering it. */
    val otpStep: Boolean = false,
    val email: String = "",
    /** India: 10-digit mobile number (no +91). */
    val mobile: String = "",
    val otp: String = "",
    /** ISO country code, e.g. "IN". */
    val country: String = defaultCountry(),
    /** The "I agree to the T&C and Privacy Policy" box. */
    val agreed: Boolean = false,
    val busy: Boolean = false,
    val error: String? = null,
    /** Seconds until "Resend OTP" can be tapped; 0 = now. */
    val resendIn: Int = 0,
    val loggedIn: Boolean = false,
    /** True once the user picked a country on "Choose Country" (the row then shows "Country <name>"). */
    val countryPicked: Boolean = false,
    /** The last OTP check failed: the 4 boxes turn red, the digits stay until edited. */
    val otpWrong: Boolean = false,
) {
    /** India logs in with a mobile number (the server allows mobile login for +91 only); others with email. */
    val usesMobile: Boolean get() = country == INDIA
    val emailValid: Boolean get() = email.length <= MAX_EMAIL && Patterns.EMAIL_ADDRESS.matcher(email).matches()
    val mobileValid: Boolean get() = MOBILE.matches(mobile)
    val canContinue: Boolean get() = (if (usesMobile) mobileValid else emailValid) && agreed
    /** Where the OTP went, for the OTP step's text. */
    val sentTo: String get() = if (usesMobile) "+91 $mobile" else email
    val otpComplete: Boolean get() = otp.length == OTP_LENGTH

    companion object {
        const val OTP_LENGTH = 4
        const val MAX_EMAIL = 254
        const val MOBILE_LENGTH = 10
        const val INDIA = "IN"
        /** An Indian mobile number: 10 digits starting 6-9. */
        private val MOBILE = Regex("^[6-9][0-9]{9}$")

        private fun defaultCountry(): String =
            Locale.getDefault().country.takeIf { it.length == 2 && it in Locale.getISOCountries() } ?: "IN"
    }
}

/** India: mobile number -> SMS OTP; other countries: email -> emailed OTP. Then logged in.
 *  The number / email and OTP live only in this screen's memory. */
class LoginViewModel(
    private val api: AuthApi,
    private val store: AccountStore,
) : ViewModel() {

    private val _state = MutableStateFlow(LoginUiState())
    val state: StateFlow<LoginUiState> = _state

    private var countdown: Job? = null

    fun setEmail(value: String) {
        val clean = value.trim().replace(" ", "").take(LoginUiState.MAX_EMAIL)
        _state.update { it.copy(email = clean, error = null) }
    }

    fun setMobile(value: String) {
        // Accept a pasted "+91 98765 43210" too: keep the digits, drop a leading 91 / 0.
        var digits = value.filter { it.isDigit() }
        if (digits.length > LoginUiState.MOBILE_LENGTH && digits.startsWith("91")) digits = digits.drop(2)
        if (digits.length > LoginUiState.MOBILE_LENGTH && digits.startsWith("0")) digits = digits.drop(1)
        _state.update { it.copy(mobile = digits.take(LoginUiState.MOBILE_LENGTH), error = null) }
    }

    fun setAgreed(value: Boolean) = _state.update { it.copy(agreed = value, error = null) }

    fun setCountry(code: String) = _state.update { it.copy(country = code, countryPicked = true, error = null) }

    private suspend fun requestOtp(s: LoginUiState) =
        if (s.usesMobile) api.requestMobileOtp(s.mobile) else api.requestOtp(s.email.lowercase(Locale.ROOT))

    fun sendOtp() {
        val s = _state.value
        if (s.busy) return
        if (s.usesMobile && !s.mobileValid) {
            _state.update { it.copy(error = "Enter a valid 10-digit mobile number") }
            return
        }
        if (!s.usesMobile && !s.emailValid) {
            _state.update { it.copy(error = "Enter a valid email ID") }
            return
        }
        if (!s.agreed) {
            _state.update { it.copy(error = "Please accept the T&C and Privacy Policy") }
            return
        }
        _state.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            when (val r = requestOtp(s)) {
                is AuthResult.Ok -> {
                    _state.update { it.copy(busy = false, otpStep = true, otp = "", otpWrong = false) }
                    startResendCountdown()
                }
                is AuthResult.Error -> _state.update { it.copy(busy = false, error = r.message) }
            }
        }
    }

    fun setOtp(value: String) {
        val digits = value.filter { it.isDigit() }.take(LoginUiState.OTP_LENGTH)
        _state.update { it.copy(otp = digits, error = null, otpWrong = false) }
    }

    fun verify() {
        val s = _state.value
        if (s.busy || s.loggedIn) return
        if (!s.otpComplete) {
            _state.update { it.copy(error = "Enter the 4-digit OTP") }
            return
        }
        _state.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            val loginId = if (s.usesMobile) s.mobile else s.email.lowercase(Locale.ROOT)
            val result = if (s.usesMobile) api.verifyMobileOtp(s.mobile, s.otp) else api.verifyOtp(loginId, s.otp)
            when (val r = result) {
                is AuthResult.Ok -> {
                    if (store.save(r.value, loginId, s.country)) {
                        countdown?.cancel()
                        _state.update { it.copy(busy = false, loggedIn = true, otp = "") }
                    } else {
                        _state.update { it.copy(busy = false, error = "Couldn't save the login on this phone. Please try again.") }
                    }
                }
                is AuthResult.Error -> _state.update { it.copy(busy = false, otpWrong = true, error = r.message) }
            }
        }
    }

    fun resendOtp() {
        if (_state.value.resendIn > 0 || _state.value.busy) return
        _state.update { it.copy(busy = true, error = null, otp = "", otpWrong = false) }
        viewModelScope.launch {
            when (val r = requestOtp(_state.value)) {
                is AuthResult.Ok -> {
                    _state.update { it.copy(busy = false) }
                    startResendCountdown()
                }
                is AuthResult.Error -> _state.update { it.copy(busy = false, error = r.message) }
            }
        }
    }

    /** Back to the number / email (the back arrow or the Back key on the OTP step). */
    fun changeEmail() {
        countdown?.cancel()
        _state.update { it.copy(otpStep = false, otp = "", error = null, otpWrong = false, resendIn = 0, busy = false) }
    }

    private fun startResendCountdown() {
        countdown?.cancel()
        countdown = viewModelScope.launch {
            for (left in RESEND_SECONDS downTo 0) {
                _state.update { it.copy(resendIn = left) }
                if (left > 0) delay(1_000)
            }
        }
    }

    companion object {
        private const val RESEND_SECONDS = 30
    }
}
