package net.neet.zoom.ui.login

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import net.neet.zoom.core.auth.AuthRepository
import net.neet.zoom.core.common.Outcome
import net.neet.zoom.core.common.friendlyMessage
import javax.inject.Inject

data class LoginUiState(
    val phone: String = "",
    val code: String = "",
    val sending: Boolean = false,
    val loggingIn: Boolean = false,
    val countdown: Int = 0,
    val error: String? = null,
)

@HiltViewModel
class LoginViewModel @Inject constructor(
    private val auth: AuthRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(LoginUiState())
    val state = _state.asStateFlow()
    private var timer: Job? = null

    init {
        viewModelScope.launch {
            auth.expired.collect { expired ->
                if (!expired) return@collect
                _state.update {
                    it.copy(
                        phone = it.phone.ifBlank { auth.lastMobile() },
                        code = "",
                        loggingIn = false,
                        error = "登录已失效，请重新登录",
                    )
                }
                auth.ackExpired()
            }
        }
    }

    fun onPhone(v: String) = _state.update { it.copy(phone = v.filter { ch -> ch.isDigit() || ch == ' ' }.take(13), error = null) }
    fun onCode(v: String) = _state.update { it.copy(code = v.filter(Char::isDigit).take(6), error = null) }

    fun sendSms(onOk: () -> Unit = {}) {
        val s = _state.value
        if (s.countdown > 0 || s.sending) return
        val phone = s.phone.filter(Char::isDigit)
        if (phone.length != 11) {
            _state.update { it.copy(error = "请输入 11 位手机号") }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(sending = true, error = null) }
            when (val r = auth.requestSms(s.phone)) {
                is Outcome.Ok -> {
                    _state.update { it.copy(sending = false) }
                    startCountdown()
                    onOk()
                }
                is Outcome.Err -> _state.update { it.copy(sending = false, error = friendlyMessage(r.message)) }
            }
        }
    }

    fun login(onDone: () -> Unit) {
        val s = _state.value
        if (s.loggingIn) return
        val phone = s.phone.filter(Char::isDigit)
        val code = s.code.filter(Char::isDigit)
        if (phone.length != 11) {
            _state.update { it.copy(error = "请输入 11 位手机号") }
            return
        }
        if (code.length != 6) {
            _state.update { it.copy(error = "请输入 6 位短信验证码") }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(loggingIn = true, error = null) }
            when (val r = auth.login(s.phone, s.code)) {
                is Outcome.Ok -> {
                    _state.update { it.copy(loggingIn = false) }
                    onDone()
                }
                is Outcome.Err -> _state.update { it.copy(loggingIn = false, error = friendlyMessage(r.message)) }
            }
        }
    }

    private fun startCountdown() {
        timer?.cancel()
        timer = viewModelScope.launch {
            for (i in 60 downTo 1) {
                _state.update { it.copy(countdown = i) }
                delay(1000)
            }
            _state.update { it.copy(countdown = 0) }
        }
    }
}
