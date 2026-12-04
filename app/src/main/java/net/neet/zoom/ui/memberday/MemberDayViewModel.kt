package net.neet.zoom.ui.memberday

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import net.neet.zoom.core.auth.MemberDayRepository
import net.neet.zoom.core.common.Outcome
import net.neet.zoom.core.common.friendlyMessage
import net.neet.zoom.core.model.EnrollField
import net.neet.zoom.core.model.MemberDayItem
import javax.inject.Inject

data class MemberDayListUi(
    val items: List<MemberDayItem> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
)

data class MemberDayDetailUi(
    val item: MemberDayItem? = null,
    val fields: List<EnrollField> = emptyList(),
    val loading: Boolean = false,
    val enrolling: Boolean = false,
    val error: String? = null,
    val askCalendar: Boolean = false,
)

@HiltViewModel
class MemberDayListViewModel @Inject constructor(
    private val repo: MemberDayRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(MemberDayListUi(loading = true))
    val state = _state.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        if (_state.value.loading && _state.value.items.isNotEmpty()) return
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            when (val r = repo.list()) {
                is Outcome.Ok -> _state.update { it.copy(items = r.value, loading = false) }
                is Outcome.Err -> _state.update {
                    it.copy(loading = false, error = friendlyMessage(r.message))
                }
            }
        }
    }
}

@HiltViewModel
class MemberDayDetailViewModel @Inject constructor(
    private val repo: MemberDayRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(MemberDayDetailUi(loading = true))
    val state = _state.asStateFlow()
    private var bound = ""
    private var loadJob: Job? = null

    fun bind(id: String) {
        if (id.isBlank()) return
        val already = bound == id && _state.value.item?.id == id && !_state.value.loading
        if (already) return
        bound = id
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            _state.update {
                it.copy(
                    loading = true,
                    error = null,
                    item = it.item?.takeIf { cur -> cur.id == id },
                    fields = if (it.item?.id == id) it.fields else emptyList(),
                )
            }
            when (val r = repo.detail(id)) {
                is Outcome.Ok -> {
                    if (bound != id) return@launch
                    val fields = (repo.fields(id) as? Outcome.Ok)?.value.orEmpty()
                    if (bound != id) return@launch
                    _state.update { it.copy(item = r.value.copy(id = id), fields = fields, loading = false) }
                }
                is Outcome.Err -> {
                    if (bound != id) return@launch
                    _state.update { it.copy(loading = false, error = friendlyMessage(r.message)) }
                }
            }
        }
    }

    fun onField(id: String, value: String) {
        _state.update { s ->
            s.copy(fields = s.fields.map { if (it.id == id) it.copy(value = value) else it })
        }
    }

    fun enroll() {
        val item = _state.value.item ?: return
        if (_state.value.enrolling) return
        viewModelScope.launch {
            _state.update { it.copy(enrolling = true, error = null) }
            when (val r = repo.enroll(item.id, _state.value.fields)) {
                is Outcome.Ok -> _state.update {
                    it.copy(
                        enrolling = false,
                        item = it.item?.copy(entered = true, canEnter = false, registerStatus = "已报名"),
                        askCalendar = CalendarReminder.startMillis(item) != null,
                    )
                }
                is Outcome.Err -> _state.update {
                    it.copy(enrolling = false, error = friendlyMessage(r.message))
                }
            }
        }
    }

    fun dismissCalendar() = _state.update { it.copy(askCalendar = false) }
}
