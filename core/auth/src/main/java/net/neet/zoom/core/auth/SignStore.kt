package net.neet.zoom.core.auth

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import net.neet.zoom.core.model.SignKind
import net.neet.zoom.core.model.SignUiState
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SignStore @Inject constructor(
    @ApplicationContext context: Context,
) {
    private val prefs = context.getSharedPreferences("zoom_sign", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(read())
    val state: StateFlow<SignUiState> = _state.asStateFlow()

    fun today(): String = LocalDate.now(ZONE).toString()

    fun alreadyToday(): Boolean = _state.value.kind == SignKind.Signed && _state.value.date == today()

    fun checking() {
        _state.value = SignUiState(SignKind.Checking, date = today())
    }

    fun signed(date: String = today()) {
        prefs.edit().putString(DATE, date).remove(ERROR).apply()
        _state.value = SignUiState(SignKind.Signed, date = date)
    }

    fun failed(message: String) {
        prefs.edit().putString(ERROR, message).apply()
        _state.value = SignUiState(SignKind.Failed, date = today(), error = message)
    }

    fun hide() {
        _state.value = SignUiState()
    }

    fun clear() {
        prefs.edit().clear().apply()
        _state.value = SignUiState()
    }

    private fun read(): SignUiState {
        val date = prefs.getString(DATE, "").orEmpty()
        return if (date == today()) SignUiState(SignKind.Signed, date = date) else SignUiState()
    }

    private companion object {
        val ZONE: ZoneId = ZoneId.systemDefault()
        const val DATE = "signed_date"
        const val ERROR = "error"
    }
}
