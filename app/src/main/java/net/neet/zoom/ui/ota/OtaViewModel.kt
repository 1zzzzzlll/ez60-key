package net.neet.zoom.ui.ota

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import net.neet.zoom.core.auth.OtaRepository
import net.neet.zoom.core.common.Outcome
import net.neet.zoom.core.model.OtaInfo
import net.neet.zoom.ui.ToastKind
import net.neet.zoom.ui.Toaster
import javax.inject.Inject

data class OtaUi(val ota: OtaInfo = OtaInfo(), val loading: Boolean = false)

@HiltViewModel
class OtaViewModel @Inject constructor(
    private val repo: OtaRepository,
    private val toaster: Toaster,
) : ViewModel() {
    private val _state = MutableStateFlow(OtaUi())
    val state = _state.asStateFlow()

    /** 进 OTA 页才查，没人看的时候不发这两条请求。 */
    fun load() {
        if (_state.value.loading) return
        viewModelScope.launch {
            _state.update { it.copy(loading = true) }
            try {
                when (val r = repo.load()) {
                    is Outcome.Ok -> _state.update { it.copy(ota = r.value) }
                    is Outcome.Err -> toaster.show(r.message, ToastKind.Fail)
                }
            } finally {
                _state.update { it.copy(loading = false) }
            }
        }
    }
}
