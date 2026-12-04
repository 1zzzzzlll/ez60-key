package net.neet.zoom.ui.manual

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.launch
import net.neet.zoom.core.auth.ManualRepository
import net.neet.zoom.core.common.Outcome
import net.neet.zoom.core.model.ManualDoc
import net.neet.zoom.ui.ToastKind
import net.neet.zoom.ui.Toaster
import javax.inject.Inject

/** 说明书列表只在第一次打开时拉，之后用缓存；下载中再点不重复发。 */
@HiltViewModel
class ManualViewModel @Inject constructor(
    private val repo: ManualRepository,
    private val toaster: Toaster,
) : ViewModel() {
    private var docs: List<ManualDoc> = emptyList()
    private var busy = false

    fun openDrivingGuide(
        onPdf: (path: String, title: String) -> Unit,
        onWeb: (url: String, title: String) -> Unit,
    ) {
        if (busy) return
        busy = true
        viewModelScope.launch {
            try {
                if (docs.isEmpty()) {
                    when (val r = repo.load()) {
                        is Outcome.Ok -> docs = r.value
                        is Outcome.Err -> {
                            toaster.show(r.message, ToastKind.Fail)
                            return@launch
                        }
                    }
                }
                val doc = docs.firstOrNull { it.readable }
                if (doc == null) {
                    toaster.show("暂无驾驶指南")
                    return@launch
                }
                if (!doc.isPdf) {
                    onWeb(doc.manualUrl, doc.title)
                    return@launch
                }
                toaster.show("正在下载说明书")
                when (val r = repo.cachePdf(doc)) {
                    is Outcome.Ok -> onPdf(r.value.absolutePath, doc.title)
                    is Outcome.Err -> toaster.show(r.message, ToastKind.Fail)
                }
            } finally {
                busy = false
            }
        }
    }
}
