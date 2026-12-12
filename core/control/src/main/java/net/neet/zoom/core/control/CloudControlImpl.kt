package net.neet.zoom.core.control

import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import net.neet.zoom.core.auth.SessionStore
import net.neet.zoom.core.auth.VdpMqttClient
import net.neet.zoom.core.common.Diag
import net.neet.zoom.core.common.Outcome
import net.neet.zoom.core.model.ConfirmLevel
import net.neet.zoom.core.model.ControlCmd
import net.neet.zoom.core.model.ControlRequest
import net.neet.zoom.core.model.HudStage
import net.neet.zoom.core.model.Session
import net.neet.zoom.core.network.client.IovClient
import net.neet.zoom.core.network.crypto.RsaSafe
import net.neet.zoom.core.network.json.str
import net.neet.zoom.core.network.json.strAny
import net.neet.zoom.core.network.json.unwrapData
import net.neet.zoom.core.network.json.unwrapDeep
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 云端远控主流程（双模式）：
 * - 普通版（`netLinkCar=1`）：`createPinVerifyCode → security/key → RSA 加密 POST v4/execute → 轮询回执`
 * - 激光版（`netLinkCar=0`）：`security/key → RSA 加密 POST v2/vot-pin/check-pin → VDP MQTT commands/req → 等待 commands/res`
 * 首次请求可传空 PIN；服务端返回 code=3 时再引导用户输入 PIN。
 */
@Singleton
class CloudControlImpl @Inject constructor(
    private val client: IovClient,
    private val store: SessionStore,
    private val mqtt: VdpMqttClient,
) : CloudControl {
    override suspend fun execute(
        session: Session,
        request: ControlRequest,
        onStage: (HudStage) -> Unit,
        awaitAck: Boolean,
        onPinAccepted: () -> Unit,
    ): Outcome<Unit> {
        if (session.token.isBlank() || session.carId.isBlank()) {
            return Outcome.Err("未绑定车辆，无法下发")
        }
        val pin = request.pin?.filter(Char::isDigit).orEmpty()
        if (request.cmd.level == ConfirmLevel.Pin && pin.length != 6) {
            return Outcome.Err(PIN_REQUIRED)
        }
        if (session.useMqttCondition) {
            return executeMqtt(session, request, pin, onStage, awaitAck, onPinAccepted)
        }
        onStage(HudStage.Auth)
        Diag.i(
            "cloud",
            "exec ${request.cmd.cloud} hasPin=${pin.length == 6} awaitAck=$awaitAck",
        )
        val sent = sendV4(session, request, pin)
        val taskId = when (sent) {
            is Outcome.Ok -> sent.value
            is Outcome.Err -> return sent
        }
        if (taskId.isBlank()) return Outcome.Err("服务未返回任务号")
        if (pin.length == 6) onPinAccepted()
        onStage(HudStage.Send)
        if (!awaitAck) return Outcome.Ok(Unit)
        return pollResult(session, taskId, request.cmd)
    }

    private suspend fun executeMqtt(
        session: Session,
        request: ControlRequest,
        pin: String,
        onStage: (HudStage) -> Unit,
        awaitAck: Boolean,
        onPinAccepted: () -> Unit,
    ): Outcome<Unit> {
        if (request.cmd == ControlCmd.UpCarCondition) {
            onStage(HudStage.Send)
            return mqtt.requestPropertyReload(session)
        }
        val spec = toMqttSpec(request)
            ?: return Outcome.Err("当前车型暂不支持此远程指令")
        onStage(HudStage.Auth)
        Diag.i(
            "cloud",
            "exec-mqtt ${request.cmd.cloud} -> ${spec.serviceCode}/${spec.commandCode} hasPin=${pin.length == 6} awaitAck=$awaitAck",
        )
        if (spec.needPinCheck) {
            val checked = checkMqttPin(session, request.cmd.cloud, pin)
            if (checked is Outcome.Err) return checked
            if (pin.length == 6) onPinAccepted()
        }
        onStage(HudStage.Send)
        return mqtt.sendCommand(
            session = session,
            serviceCode = spec.serviceCode,
            commandCode = spec.commandCode,
            commandName = spec.commandName,
            params = spec.params,
            awaitAck = awaitAck,
        )
    }

    private suspend fun checkMqttPin(session: Session, cmdType: String, pin: String): Outcome<Unit> {
        val hadPin = pin.length == 6
        val verifyCode = if (hadPin) {
            val verify = client.postForm(
                "/app-third/api/control/createPinVerifyCode",
                mapOf("token" to session.token, "carId" to session.carId),
            )
            when (verify) {
                is Outcome.Ok -> unwrapData(verify.value).str("pinVerifyCode", "verifyCode", "data")
                    .ifBlank { verify.value.str("data") }
                is Outcome.Err -> return mapControlUnitErr(verify, hadPin = false)
            }
        } else {
            ""
        }
        val key = client.get(
            "/app-third/api/v2/security/key",
            mapOf("token" to session.token, "carId" to session.carId, "mobile" to session.mobile),
        )
        val pub = when (key) {
            is Outcome.Ok -> unwrapData(key.value).str("publicKey", "pubKey", "data")
                .ifBlank { key.value.str("data") }
            is Outcome.Err -> return mapControlUnitErr(key, hadPin = false)
        }
        if (pub.isBlank()) return Outcome.Err("未拿到控车公钥")
        val payload = buildJsonObject {
            put("deviceId", store.deviceId())
            put("type", cmdType)
            if (hadPin) {
                put("pin", pin)
                if (verifyCode.isNotBlank()) put("pinVerifyCode", verifyCode)
            }
        }.toString()
        val encrypted = runCatching { RsaSafe.encrypt(payload, pub) }
            .getOrElse { return Outcome.Err("控车鉴权加密失败", it) }
        val r = client.postForm(
            "/app-third/api/v2/vot-pin/check-pin",
            mapOf(
                "s" to encrypted,
                "carId" to session.carId,
                "token" to session.token,
                "isNev" to "0",
            ),
        )
        return when (r) {
            is Outcome.Ok -> Outcome.Ok(Unit)
            is Outcome.Err -> mapControlUnitErr(r, hadPin)
        }
    }

    private data class MqttCmdSpec(
        val serviceCode: String,
        val commandCode: String,
        val commandName: String,
        val params: JsonObject,
        val needPinCheck: Boolean = true,
    )

    private fun toMqttSpec(request: ControlRequest): MqttCmdSpec? {
        val args = request.args
        return when (request.cmd) {
            ControlCmd.OpenAir -> {
                val defrost = args["frontDefrostStatus"]
                if (!defrost.isNullOrBlank()) {
                    val defrostVal = defrost.toIntOrNull() ?: 0
                    MqttCmdSpec(
                        serviceCode = "AC_Service",
                        commandCode = "OpenAir",
                        commandName = "打开空调",
                        params = buildJsonObject {
                            put("cmdOverTime", 180)
                            put("airRunTime", 0)
                            put("airMode", 0)
                            put("airOption", 0)
                            put("airTemperature", 250)
                            put("airWind", 0)
                            put("frontDefrostStatus", defrostVal)
                        },
                    )
                } else {
                    val temp = (args["temperature"]?.toIntOrNull() ?: 25).coerceIn(18, 32)
                    val supp = args["airTempSupplement"]?.toIntOrNull() ?: 0
                    MqttCmdSpec(
                        serviceCode = "AC_Service",
                        commandCode = "OpenAir",
                        commandName = "打开空调",
                        params = buildJsonObject {
                            put("cmdOverTime", 180)
                            put("airRunTime", 0)
                            put("airMode", 0)
                            put("airOption", 0)
                            put("airTemperature", temp * 10 + supp)
                            put("airWind", 0)
                            put("frontDefrostStatus", 0)
                        },
                    )
                }
            }
            ControlCmd.CloseAir -> MqttCmdSpec(
                serviceCode = "AC_Service",
                commandCode = "CloseAir",
                commandName = "远程关闭空调",
                params = buildJsonObject {
                    put("cmdOverTime", 180)
                },
                needPinCheck = false,
            )
            ControlCmd.LockDoor -> MqttCmdSpec(
                serviceCode = "THU_Service",
                commandCode = "DoorLockControl",
                commandName = "远程解闭锁",
                params = buildJsonObject {
                    put("cmdOverTime", 180)
                    put("doorLock", 0)
                },
            )
            ControlCmd.UnLockDoor -> MqttCmdSpec(
                serviceCode = "THU_Service",
                commandCode = "DoorLockControl",
                commandName = "远程解闭锁",
                params = buildJsonObject {
                    put("cmdOverTime", 180)
                    put("doorLock", 1)
                },
            )
            ControlCmd.CloseWindow -> MqttCmdSpec(
                serviceCode = "BDC_Service",
                commandCode = "CloseWindow",
                commandName = "关闭车窗",
                params = buildJsonObject {
                    put("cmdOverTime", 180)
                },
            )
            ControlCmd.OpenWindow, ControlCmd.WindowSlit -> MqttCmdSpec(
                serviceCode = "BDC_Service",
                commandCode = "OpenWindow",
                commandName = "远程打开车窗",
                params = buildJsonObject {
                    put("cmdOverTime", 180)
                    put("windowControl", if (request.cmd == ControlCmd.WindowSlit) 2 else 1)
                },
            )
            ControlCmd.RemoteSearchCar, ControlCmd.FlashLight, ControlCmd.Whistle -> MqttCmdSpec(
                serviceCode = "BDC_Service",
                commandCode = "RemoteSearchCar",
                commandName = "远程寻车（闪灯鸣笛）",
                params = buildJsonObject {
                    put("cmdOverTime", 180)
                },
                needPinCheck = false,
            )
            ControlCmd.RearDefrostCtl -> MqttCmdSpec(
                serviceCode = "THU_Service",
                commandCode = "RearDefrostCtl",
                commandName = "后除霜远程控制",
                params = buildJsonObject {
                    put("openOrClose", args["openOrClose"]?.toIntOrNull() ?: 1)
                },
            )
            ControlCmd.SeatHeating, ControlCmd.SeatVentilation -> MqttCmdSpec(
                serviceCode = "BDC_Service",
                commandCode = "SeatHeating",
                commandName = "座椅通风加热控制",
                params = buildJsonObject {
                    put("SeatStatus", if (request.cmd == ControlCmd.SeatVentilation) 2 else 1)
                    put("lfSeatStatus", args["lfSeatStatus"]?.toIntOrNull() ?: 0)
                    put("rfSeatStatus", args["rfSeatStatus"]?.toIntOrNull() ?: 0)
                    put("HeatingOrVentilationRunTime", 0)
                    put("cmdOverTime", 180)
                },
            )
            ControlCmd.UnlockChargingGun -> MqttCmdSpec(
                serviceCode = "BMS_Service",
                commandCode = "ControlElectronicLock",
                commandName = "远程控制电子枪",
                params = buildJsonObject {
                    put("cmdOverTime", 180)
                },
            )
            ControlCmd.RemotePreWake -> MqttCmdSpec(
                serviceCode = "THU_Service",
                commandCode = "remotePreWakeCtl",
                commandName = "远程预唤醒",
                params = buildJsonObject {
                    put("cmdOverTime", 180)
                },
                needPinCheck = false,
            )
            ControlCmd.SetSentryMode -> MqttCmdSpec(
                serviceCode = "ActSenMode",
                commandCode = "Cnr_ActSenMoInfoSet",
                commandName = "主动哨兵模式开关设置",
                params = buildJsonObject {
                    put("cmdOverTime", 180)
                    args["sendSentryModeSwitchSts"]?.toIntOrNull()?.let { put("sendSentryModeSwitchSts", it) }
                    args["sendSentryModeSensitivity"]?.toIntOrNull()?.let { put("sendSentryModeSensitivity", it) }
                },
            )
            else -> null
        }
    }

    private fun mapControlUnitErr(err: Outcome.Err, hadPin: Boolean = false): Outcome<Unit> =
        when (val mapped = mapControlErr(err, hadPin)) {
            is Outcome.Ok -> Outcome.Ok(Unit)
            is Outcome.Err -> mapped
        }

    override suspend fun sendRiskSms(session: Session): Outcome<Unit> {
        if (session.token.isBlank() || session.carId.isBlank()) {
            return Outcome.Err("未绑定车辆")
        }
        if (session.mobile.isBlank()) return Outcome.Err("没有手机号，无法发验证码")
        return when (
            val r = client.postForm(
                "/app-third/api/code/sms",
                mapOf(
                    "token" to session.token,
                    "carId" to session.carId,
                    "mobile" to session.mobile,
                ),
            )
        ) {
            is Outcome.Ok -> Outcome.Ok(Unit)
            is Outcome.Err -> r
        }
    }

    override suspend fun verifyRiskSms(session: Session, code: String, type: String): Outcome<Unit> {
        val sms = code.filter(Char::isDigit)
        if (sms.length != 6) return Outcome.Err("请输入 6 位短信验证码")
        val key = client.get(
            "/app-third/api/v2/security/key",
            mapOf("token" to session.token, "carId" to session.carId, "mobile" to session.mobile),
        )
        val pub = when (key) {
            is Outcome.Ok -> unwrapData(key.value).str("publicKey", "pubKey", "data")
                .ifBlank { key.value.str("data") }
            is Outcome.Err -> return key
        }
        if (pub.isBlank()) return Outcome.Err("未拿到控车公钥")
        val device = runCatching { RsaSafe.encrypt(store.deviceId(), pub) }
            .getOrElse { return Outcome.Err("设备号加密失败", it) }
        return when (
            val r = client.postForm(
                "/app-third/api/v4/control/auth",
                mapOf(
                    "token" to session.token,
                    "carId" to session.carId,
                    "verifyCode" to sms,
                    "deviceId" to device,
                    "type" to type,
                ),
            )
        ) {
            is Outcome.Ok -> Outcome.Ok(Unit)
            is Outcome.Err -> r
        }
    }

    private suspend fun sendV4(session: Session, request: ControlRequest, pin: String): Outcome<String> {
        val hadPin = pin.length == 6
        val verify = client.postForm(
            "/app-third/api/control/createPinVerifyCode",
            mapOf("token" to session.token, "carId" to session.carId),
        )
        val verifyCode = when (verify) {
            is Outcome.Ok -> unwrapData(verify.value).str("pinVerifyCode", "verifyCode", "data")
                .ifBlank { verify.value.str("data") }
            is Outcome.Err -> return mapControlErr(verify)
        }
        val key = client.get(
            "/app-third/api/v2/security/key",
            mapOf("token" to session.token, "carId" to session.carId, "mobile" to session.mobile),
        )
        val pub = when (key) {
            is Outcome.Ok -> unwrapData(key.value).str("publicKey", "pubKey", "data")
                .ifBlank { key.value.str("data") }
            is Outcome.Err -> return mapControlErr(key)
        }
        if (pub.isBlank()) return Outcome.Err("未拿到控车公钥")
        val payload = buildJsonObject {
            put("cmd", request.cmd.cloud)
            put("type", request.cmd.cloud)
            put("pin", pin)
            put("deviceId", store.deviceId())
            if (verifyCode.isNotBlank()) put("pinVerifyCode", verifyCode)
            ENCRYPT_KEYS.forEach { k ->
                request.args[k]?.let { put(k, it) }
            }
        }.toString()
        val encrypted = runCatching { RsaSafe.encrypt(payload, pub) }
            .getOrElse { return Outcome.Err("PIN 加密失败", it) }
        val fields = linkedMapOf(
            "s" to encrypted,
            "carId" to session.carId,
            "token" to session.token,
            // 网关要求固定传 "0"
            "isNev" to "0",
        )
        request.args.forEach { (k, v) ->
            if (k !in ENCRYPT_KEYS && k !in LOCAL_ONLY_KEYS) fields.putIfAbsent(k, v)
        }
        return when (val r = client.postForm("/app-third/api/v4/control/execute", fields)) {
            is Outcome.Ok -> Outcome.Ok(taskIdOf(r.value))
            is Outcome.Err -> mapControlErr(r, hadPin)
        }
    }

    private suspend fun pollResult(session: Session, taskId: String, cmd: ControlCmd): Outcome<Unit> {
        val waitMs = ackWaitMs(cmd)
        val started = System.currentTimeMillis()
        var seen = ""
        var handle = ""
        var msg = ""
        while (System.currentTimeMillis() - started < waitMs) {
            delay(800)
            val r = client.postForm(
                "/app-third/api/control-result/get-control-result",
                mapOf("token" to session.token, "carId" to session.carId, "id" to taskId),
            )
            val root = (r as? Outcome.Ok)?.value ?: continue
            val data = unwrapDeep(root)
            handle = data.strAny("handleStatus")
            msg = data.strAny("handleStatusDesc", "msg", "message", "errorMsg", "resultMsg")
                .ifBlank { root.str("msg", "message") }
            // 成功的轮询在 HTTP 日志里是略过的；车端迟迟不回执时，全靠这几条看它一直停在哪。
            if (handle != seen) {
                seen = handle
                Diag.i("cloud", "ack ${cmd.cloud} +${System.currentTimeMillis() - started}ms status=${handle.ifBlank { "空" }} msg=$msg")
            }
            val outcome = ackOutcome(handle, msg)
            if (outcome != null) return outcome
        }
        Diag.w("cloud", "ack ${cmd.cloud} timeout ${waitMs}ms status=${handle.ifBlank { "空" }} msg=$msg")
        return Outcome.Err("车辆可能未联网或休眠")
    }

    private fun mapControlErr(err: Outcome.Err, hadPin: Boolean = false): Outcome<String> =
        mapControlError(err, hadPin)

    private fun taskIdOf(root: kotlinx.serialization.json.JsonObject): String {
        val data = unwrapData(root)
        return data.str("taskId", "id", "controlId")
    }

    companion object {
        const val PIN_REQUIRED = "需要控车 PIN"
        const val PIN_WRONG_CODE = "PIN_WRONG"
        const val SMS_REQUIRED = "需要短信验证"

        /**
         * 网关当下不收这条：车端还在跑上一条，或者这条被限频
         * （实测过 "15分钟内已下发与预备唤醒"）。`msg` 是中文原话，直接透传给用户。
         * 这类失败过一会儿再发就好，值得重试；其它错误码不要照抄这个行为。
         */
        const val BUSY_CODE = "4000"
        private val ENCRYPT_KEYS = setOf("wifiPassword", "appId", "random", "timestamp")
        private val LOCAL_ONLY_KEYS = setOf("sts", "lv", "lf", "rf", "v")
    }
}

internal fun mapControlError(err: Outcome.Err, hadPin: Boolean = false): Outcome<String> {
    val code = err.code
    val m = err.message
    return when {
        code == "1004" || code == "1005" ->
            Outcome.Err(CloudControlImpl.SMS_REQUIRED, code = if (code == "1005") "1005" else "1004")
        code == "5" -> Outcome.Err("尚未设置控车 PIN，请先在官方 App 里设置", code = code)
        m.contains("短信") -> Outcome.Err(CloudControlImpl.SMS_REQUIRED, code = "1004")
        code == "3" || needsPinMessage(m) ->
            if (hadPin && reportsWrongPin(m, code)) {
                Outcome.Err(
                    CloudControlImpl.PIN_REQUIRED,
                    cause = IllegalStateException(m.ifBlank { "控车 PIN 码错误，请重试" }),
                    code = CloudControlImpl.PIN_WRONG_CODE,
                )
            } else {
                Outcome.Err(CloudControlImpl.PIN_REQUIRED, code = code)
            }
        else -> err
    }
}

private fun needsPinMessage(message: String): Boolean {
    val m = message.lowercase()
    return m.contains("pin") || m.contains("控车码") || m.contains("控车密码")
}

private fun reportsWrongPin(message: String, code: String): Boolean {
    val m = message.lowercase()
    if (m.contains("验证码") || m.contains("verifycode") || m.contains("challenge")) return false
    if (needsPinMessage(m) &&
        listOf("错误", "不正确", "不匹配", "不一致", "wrong", "incorrect", "mismatch").any(m::contains)
    ) return true
    // Code 3 also represents an initial challenge. A continued challenge, expired nonce or
    // transport/auth failure must not erase a PIN that previously worked.
    return code == "3" && (m.isBlank() || m == "密码错误")
}

/**
 * 车端是不是还在跑上一条。是的话这条不该报失败，该提示后转为等待，上一条结束再自动发。
 *
 * `4000` 是网关「现在不收」，但它同时用于长周期的限频
 * （实测过「15分钟内已下发与预备唤醒」），那种等多久都没用，先排除掉。
 * 激光版走 MQTT，车端拒绝时回的是原话而不是 `4000`，所以也认明确指向「上一条没完成」的说法。
 */
internal fun isPreviousUnfinished(err: Outcome.Err): Boolean {
    val m = err.message
    if (LONG_LIMIT_WORDS.any { it in m }) return false
    if (err.code == CloudControlImpl.BUSY_CODE) return true
    return PREVIOUS_WORDS.any { it in m } && UNFINISHED_WORDS.any { it in m }
}

private val LONG_LIMIT_WORDS = listOf("分钟", "小时", "今日", "每天", "次数", "上限")
private val PREVIOUS_WORDS = listOf("上一条", "上一个", "上条", "前一条", "前一个")
private val UNFINISHED_WORDS = listOf("未完成", "没完成", "还没", "尚未", "未结束", "执行中", "进行中", "处理中")

/**
 * 等车端回报多久。实测遮阳帘的开合指令下发后，网关要到 60 秒左右才不再把它算作在途；
 * 按普通指令的时长收工，等到的只能是「车辆可能未联网或休眠」，真正的结果还没出来。
 */
internal fun ackWaitMs(cmd: ControlCmd): Long = when (cmd) {
    ControlCmd.OpenDormer, ControlCmd.CloseDormer -> SLOW_ACK_WAIT_MS
    else -> ACK_WAIT_MS
}

private const val ACK_WAIT_MS = 36_000L
private const val SLOW_ACK_WAIT_MS = 75_000L

/** 回执到了终态就给出结果；还在执行的返回 null，接着轮询。 */
internal fun ackOutcome(handle: String, msg: String): Outcome<Unit>? = when (handle.lowercase()) {
    "completed", "success", "ok" -> Outcome.Ok(Unit)
    "runfailure", "failure", "fail", "failed" ->
        if (msg.contains("已处于") && msg.contains("目标状态")) Outcome.Ok(Unit) else Outcome.Err(msg.ifBlank { "车辆拒绝" })
    // 车端收了指令却一直没执行时，服务端最后会判超时并附一句说明，原样给用户。
    "timeout" -> Outcome.Err(msg.ifBlank { "车辆未在规定时间内执行该指令" })
    else -> null
}
