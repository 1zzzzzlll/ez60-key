package net.neet.zoom.ui.settings

import android.content.Context
import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import net.neet.zoom.data.DiagFiles
import net.neet.zoom.ui.Toaster
import javax.inject.Inject

/** 设置页底部的诊断日志：导出、清空、显示当前大小。 */
@HiltViewModel
class DiagViewModel @Inject constructor(
    private val toaster: Toaster,
) : ViewModel() {
    private val _hint = MutableStateFlow<String>(DiagFiles.hint())
    val hint: StateFlow<String> = _hint.asStateFlow()

    fun refresh() {
        _hint.value = DiagFiles.hint()
    }

    fun share(context: Context) {
        val msg = DiagFiles.share(context)
        refresh()
        toaster.show(msg)
    }

    fun clear() {
        DiagFiles.clear()
        refresh()
        toaster.show("日志已清空")
    }
}
