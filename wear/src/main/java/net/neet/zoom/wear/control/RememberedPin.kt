package net.neet.zoom.wear.control

import net.neet.zoom.core.common.Outcome
import net.neet.zoom.core.control.CloudControlImpl
import net.neet.zoom.core.model.ControlRequest

internal suspend fun submitWithRememberedPin(
    request: ControlRequest,
    remembered: String?,
    save: (String) -> Unit,
    clear: (String) -> Unit,
    submit: suspend (ControlRequest, (Outcome<Unit>) -> Unit, () -> Unit) -> Outcome<Unit>,
): Outcome<Unit> {
    val sent = request.copy(pin = request.pin ?: remembered)
    val result = submit(
        sent,
        { cloud ->
            if (cloud is Outcome.Err && cloud.code == CloudControlImpl.PIN_WRONG_CODE) sent.pin?.let(clear)
        },
        { request.pin?.let(save) },
    )
    if (remembered != null && result is Outcome.Err && result.message == CloudControlImpl.PIN_REQUIRED &&
        result.code != CloudControlImpl.PIN_WRONG_CODE
    ) return Outcome.Err("未能验证已保存的控车码，请稍后重试")
    return result
}
