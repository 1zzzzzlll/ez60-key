package net.neet.zoom.ui

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 单页 ViewModel 弹提示的出口。气泡队列只有 [AppViewModel] 一份，
 * 它订阅这里再排进去，免得每个页面各管一套去重和计时。
 */
@Singleton
class Toaster @Inject constructor() {
    private val _events = MutableSharedFlow<Pair<String, ToastKind>>(extraBufferCapacity = 8)
    val events: SharedFlow<Pair<String, ToastKind>> = _events.asSharedFlow()

    fun show(message: String, kind: ToastKind = ToastKind.Info) {
        _events.tryEmit(message to kind)
    }
}
