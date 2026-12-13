package net.neet.zoom.core.control

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull
import net.neet.zoom.core.blekey.BleKeyGateway
import net.neet.zoom.core.blekey.BleLinkState
import net.neet.zoom.core.common.Outcome
import net.neet.zoom.core.common.friendlyMessage
import net.neet.zoom.core.model.ControlChannel
import net.neet.zoom.core.model.ControlCmd
import net.neet.zoom.core.model.ControlRequest
import net.neet.zoom.core.model.HudStage
import net.neet.zoom.core.model.HudState
import net.neet.zoom.core.model.Session
import net.neet.zoom.core.model.waitingHud
import javax.inject.Inject
import javax.inject.Singleton

interface CloudControl {
    /**
     * [awaitAck] 为 false 时只把指令送到，不等车端回执。
     * 回执要靠轮询 `get-control-result`，车端真正执行完往往要十几秒；
     * 唤醒和主动上传车况这类没人等结果的指令不该为此挂着。
     */
    suspend fun execute(
        session: Session,
        request: ControlRequest,
        onStage: (HudStage) -> Unit = {},
        awaitAck: Boolean = true,
        onPinAccepted: () -> Unit = {},
    ): Outcome<Unit>

    suspend fun sendRiskSms(session: Session): Outcome<Unit>

    suspend fun verifyRiskSms(session: Session, code: String, type: String): Outcome<Unit>
}

/**
 * 串行队列 + 策略：BLE 能处理则走钥匙，否则云端。HUD 跟着真实网络步骤走。
 */
@Singleton
class VehicleController @Inject constructor(
    private val ble: BleKeyGateway,
    private val cloud: CloudControl,
    private val sessions: net.neet.zoom.core.auth.SessionStore,
) {
    private val _hud = MutableStateFlow(HudState())
    private val gate = ControlGate(_hud)
    val hud: StateFlow<HudState> = _hud.asStateFlow()
    val bleState: StateFlow<BleLinkState> = ble.state

    /**
     * [submitSilent] 送到就返回，车端还要接着跑几秒，而网关一次只认一条在途指令。
     * 闸门只挡住了「同时发」，挡不住「车还没跑完就发下一条」——
     * 那种情况服务端回 code=4000，这里转成等待并自动重发。
     */
    @Volatile
    private var gatewayBusyUntil = 0L

    /**
     * 用户点的指令。上一条没跑完时这条不丢：提示后转为等待执行，上一条结束后自动发出。
     * [onWaiting] 在这条被迫等待时调用一次——排在别的指令后面，或被网关以
     * 「上一条未完成」顶回。返回值始终是这一条自己的执行结果。
     */
    suspend fun submit(
        request: ControlRequest,
        discoverBle: Boolean = false,
        bleOnly: Boolean = false,
        onCloudResult: (Outcome<Unit>) -> Unit = {},
        onPinAccepted: () -> Unit = {},
        onWaiting: suspend () -> Unit = {},
    ): Outcome<Unit> {
        val session = sessions.current() ?: return Outcome.Err("未登录")
        var prompted = false
        val announce: suspend () -> Unit = {
            if (!prompted) {
                prompted = true
                onWaiting()
            }
        }
        return gate.enter(request.copy(pin = null), announce) {
            val active = sessions.current()
            if (active == null || active.carId != session.carId || active.iovUserId != session.iovUserId ||
                active.mobile != session.mobile
            ) return@enter Outcome.Err("控车账号或车辆已切换")
            runCommand(request, active, announce, discoverBle, bleOnly, onCloudResult, onPinAccepted)
        }
    }

    /**
     * 拿到闸门之后真正下发。网关回「上一条未完成」不当失败：
     * 转为等待并自动重发，直到车端收下或等满 [BUSY_WAIT_MS]，见 [sendWhenPreviousDone]。
     */
    private suspend fun runCommand(
        request: ControlRequest,
        session: Session,
        announce: suspend () -> Unit,
        discoverBle: Boolean,
        bleOnly: Boolean,
        onCloudResult: (Outcome<Unit>) -> Unit,
        onPinAccepted: () -> Unit,
    ): Outcome<Unit> {
        val cmd = request.cmd
        var channel = ControlChannel.Cloud
        var first = true
        try {
            val sent = sendWhenPreviousDone(
                waitMs = BUSY_WAIT_MS,
                retryMs = BUSY_RETRY_MS,
                attempt = attempt@{
                    val preferBle = ble.canHandle(cmd, discover = discoverBle && !bleOnly)
                    channel = if (preferBle || bleOnly) ControlChannel.Ble else ControlChannel.Cloud
                    if (first) {
                        net.neet.zoom.core.common.Diag.i(
                            "ctl",
                            "submit ${cmd.cloud} preferBle=$preferBle rke=${ble.rkeReady.value} " +
                                "ble=${ble.state.value} offline=${ble.offlineLeft.value} hasPin=${!request.pin.isNullOrBlank()}",
                        )
                        emit(
                            HudState(
                                visible = true,
                                title = titleOf(cmd, channel),
                                subtitle = step(HudStage.Wake, channel),
                                stage = HudStage.Wake,
                                running = true,
                                channel = channel,
                                queued = gate.queued,
                            ),
                        )
                    }

                    // 已经鉴权就直接写 RKE；刚走远回来还是 Idle/Nearby，HUD 停在「查找车辆」
                    // 让 sendRke 当场扫描握手。以前这里一律切到 Auth，还没连上的人会以为在鉴权，
                    // 实际却因为 canHandle 要求已连接而根本没走蓝牙。
                    val out = if (preferBle) {
                        if (first && ble.rkeReady.value) showStage(cmd, HudStage.Auth, ControlChannel.Ble)
                        val bleOut = ble.sendRke(cmd, discover = discoverBle && !bleOnly)
                        if (bleOut.isSuccess) {
                            net.neet.zoom.core.common.Diag.i("ctl", "ble ok ${cmd.cloud}")
                            channel = ControlChannel.Ble
                            Outcome.Ok(Unit)
                        } else {
                            // 带上蓝牙那边的原话。「近车未响应」把「钥匙额度用尽」「鉴权失败」
                            // 这些能说清的原因全盖掉了，用户只会觉得站在车边还要输 PIN 莫名其妙。
                            val why = bleOut.exceptionOrNull()?.message?.takeIf { it.isNotBlank() } ?: "近车未响应"
                            if (bleOnly) return@attempt Outcome.Err(why)
                            net.neet.zoom.core.common.Diag.w("ctl", "ble fail ${cmd.cloud}: $why → cloud")
                            channel = ControlChannel.Cloud
                            if (first) {
                                patch {
                                    it.copy(
                                        title = titleOf(cmd, channel),
                                        channel = channel,
                                        subtitle = "$why，改走云端",
                                    )
                                }
                            }
                            sendViaCloud(request, session, first, onPinAccepted).also(onCloudResult)
                        }
                    } else if (bleOnly) {
                        Outcome.Err("蓝牙未就绪，云端开尾门请长按确认")
                    } else {
                        sendViaCloud(request, session, first, onPinAccepted).also(onCloudResult)
                    }
                    first = false
                    out
                },
                onWaiting = announce,
                waiting = {
                    net.neet.zoom.core.common.Diag.i("ctl", "wait previous ${cmd.cloud}")
                    emit(request.copy(pin = null).waitingHud(gate.queued))
                },
            )
            finish(cmd, channel, sent)
            return sent
        } catch (e: CancellationException) {
            // 场景被中止这类情况：不清的话 HUD 会一直停在「执行中」。
            emit(HudState())
            throw e
        }
    }

    private suspend fun sendViaCloud(
        request: ControlRequest, session: Session, first: Boolean, onPinAccepted: () -> Unit,
    ): Outcome<Unit> =
        cloud.execute(
            session,
            request,
            onStage = { stage ->
                // 重发那几轮停在「等待执行」，直到网关真的收下（Send）才切回正常进度。
                if (!first && stage != HudStage.Send) return@execute
                showStage(request.cmd, stage, ControlChannel.Cloud)
            },
            onPinAccepted = onPinAccepted,
        )

    private fun showStage(cmd: ControlCmd, stage: HudStage, channel: ControlChannel) {
        patch {
            it.copy(
                title = titleOf(cmd, channel),
                stage = stage,
                subtitle = step(stage, channel),
                running = true,
                waiting = false,
                channel = channel,
            )
        }
    }

    private suspend fun finish(cmd: ControlCmd, channel: ControlChannel, result: Outcome<Unit>) {
        when (result) {
            is Outcome.Ok -> {
                net.neet.zoom.core.common.Diag.i("ctl", "ok ${cmd.cloud} via=$channel")
                patch {
                    it.copy(
                        title = titleOf(cmd, channel),
                        stage = HudStage.Ack,
                        subtitle = step(HudStage.Ack, channel),
                        done = true,
                        running = false,
                        waiting = false,
                    )
                }
                holdThenClear(900)
            }
            is Outcome.Err -> {
                net.neet.zoom.core.common.Diag.w(
                    "ctl",
                    "err ${cmd.cloud} via=$channel code=${result.code} ${result.message}",
                )
                if (result.message == CloudControlImpl.PIN_REQUIRED ||
                    result.message == CloudControlImpl.SMS_REQUIRED
                ) {
                    emit(HudState())
                } else {
                    patch {
                        it.copy(
                            title = titleOf(cmd, channel),
                            failed = true,
                            running = false,
                            waiting = false,
                            subtitle = friendlyMessage(result.message),
                            done = false,
                        )
                    }
                    holdThenClear(1400)
                }
            }
        }
    }

    /** 结束态停一会儿让人看清再收起。期间下一条已经接手 HUD 的话就不动它。 */
    private suspend fun holdThenClear(ms: Long) {
        val end = _hud.value
        delay(ms)
        if (_hud.value == end) emit(HudState())
    }

    /**
     * 后台指令：不显示 HUD、不回落 BLE、**不等回执**。
     * 给预唤醒和主动上传车况用，静默下发不展示进度条。
     *
     * 只等"送到"这一步（三个请求，约一两秒），拿到任务号就返回。
     * 等回执是错的：车端执行完要十几秒，而这类指令没人等结果，
     * 死等只会让下拉刷新一直转，还攥着锁让用户点的控车按不动。
     *
     * [timeoutMs] 只是网络卡死时的兜底，不是给车端留的时间。
     */
    suspend fun submitSilent(
        request: ControlRequest,
        timeoutMs: Long = 10_000,
    ): Outcome<Unit> {
        val session = sessions.current() ?: return Outcome.Err("未登录")
        val out = gate.silent {
            withTimeoutOrNull(timeoutMs) { cloud.execute(session, request, awaitAck = false) }
                ?: Outcome.Err(SILENT_TIMEOUT)
        }
        if (out is Outcome.Ok) gatewayBusyUntil = System.currentTimeMillis() + SILENT_BUSY_MS
        return out
    }

    /**
     * 给桌面小组件用的快速通道：近车优先走 BLE 数字钥匙（免 PIN、秒回），
     * 不可用或超时再回落云端快发（不等长轮询，防止 BroadcastReceiver 超时），
     * 并把真实结果（含需要 PIN / 短信验证 / 网关忙）返回给小组件做提示或跳转。
     *
     * 和 [submit] 一样不插队：上一条没跑完时先调 [onWaiting]，随后自动执行。
     */
    suspend fun submitQuick(
        request: ControlRequest,
        bleTimeoutMs: Long = 4_500,
        cloudTimeoutMs: Long = 6_000,
        onWaiting: suspend () -> Unit = {},
    ): Outcome<ControlChannel> {
        val session = sessions.current() ?: return Outcome.Err("未登录")
        var prompted = false
        val announce: suspend () -> Unit = {
            if (!prompted) {
                prompted = true
                onWaiting()
            }
        }
        val giveUpAt = System.currentTimeMillis() + QUICK_BUDGET_MS
        return withTimeoutOrNull(QUICK_BUDGET_MS) {
            gate.enter(request, announce) {
                sendQuick(request, session, bleTimeoutMs, cloudTimeoutMs, giveUpAt, announce)
            }
        } ?: Outcome.Err(QUICK_TIMEOUT)
    }

    private suspend fun sendQuick(
        request: ControlRequest,
        session: Session,
        bleTimeoutMs: Long,
        cloudTimeoutMs: Long,
        giveUpAt: Long,
        announce: suspend () -> Unit,
    ): Outcome<ControlChannel> {
        while (true) {
            var left = giveUpAt - System.currentTimeMillis()
            if (left <= 0) return Outcome.Err(QUICK_TIMEOUT)
            if (ble.canHandle(request.cmd)) {
                net.neet.zoom.core.common.Diag.i("ctl", "quick ble ${request.cmd.cloud}")
                val bleOut = withTimeoutOrNull(minOf(bleTimeoutMs, left)) { ble.sendRke(request.cmd) }
                if (bleOut?.isSuccess == true) {
                    net.neet.zoom.core.common.Diag.i("ctl", "quick ble ok ${request.cmd.cloud}")
                    return Outcome.Ok(ControlChannel.Ble)
                }
                val why = bleOut?.exceptionOrNull()?.message ?: "蓝牙超时"
                net.neet.zoom.core.common.Diag.w("ctl", "quick ble fail ${request.cmd.cloud}: $why → cloud")
            }
            left = giveUpAt - System.currentTimeMillis()
            if (left <= 0) return Outcome.Err(QUICK_TIMEOUT)
            val out = withTimeoutOrNull(minOf(cloudTimeoutMs, left)) { cloud.execute(session, request, awaitAck = false) }
                ?: Outcome.Err(SILENT_TIMEOUT)
            when (out) {
                is Outcome.Ok -> {
                    gatewayBusyUntil = System.currentTimeMillis() + SILENT_BUSY_MS
                    net.neet.zoom.core.common.Diag.i("ctl", "quick cloud ok ${request.cmd.cloud}")
                    return Outcome.Ok(ControlChannel.Cloud)
                }
                is Outcome.Err -> {
                    if (!isPreviousUnfinished(out)) {
                        net.neet.zoom.core.common.Diag.w("ctl", "quick cloud err ${request.cmd.cloud} code=${out.code} ${out.message}")
                        return out
                    }
                    net.neet.zoom.core.common.Diag.i("ctl", "quick wait previous ${request.cmd.cloud}: ${out.message}")
                    announce()
                    val wait = minOf(QUICK_RETRY_MS, giveUpAt - System.currentTimeMillis())
                    if (wait <= 0) return out
                    delay(wait)
                }
            }
        }
    }

    /**
     * 等车端把静默指令跑完再继续。给要连着下发第二条的调用方用——
     * 自动补哨兵、场景链。用户自己点的单条指令不用等：他按的时候网关多半已经空了，
     * 为一个猜测让按钮卡上几秒，比偶尔被顶回来更难受。
     */
    suspend fun awaitGatewayIdle() {
        val wait = gatewayBusyUntil - System.currentTimeMillis()
        if (wait > 0) delay(wait.coerceAtMost(SILENT_BUSY_MS))
    }

    suspend fun sendRiskSms(): Outcome<Unit> {
        val session = sessions.current() ?: return Outcome.Err("未登录")
        return cloud.sendRiskSms(session)
    }

    suspend fun verifyRiskSms(code: String, type: String): Outcome<Unit> {
        val session = sessions.current() ?: return Outcome.Err("未登录")
        return cloud.verifyRiskSms(session, code, type)
    }

    /**
     * 车况轮询成功就说明手机联网、token 也有效，正好是数字钥匙「离线额度」该归零的时机。
     * 挂在这里而不是挂在钥匙下载上：下载有本地缓存短路，不发请求，证明不了联网。
     */
    fun markBleOnline() = ble.markOnline()

    suspend fun connectBle(): Outcome<Unit> = ble.connect()

    suspend fun downloadBleKey(): Outcome<String> = ble.downloadKey()

    suspend fun probeBle(urgent: Boolean = false, force: Boolean = false) =
        ble.probeNearby(urgent = urgent, force = force)

    /** 诊断构建专用：地址过滤没扫到车时，再不带过滤扫一轮，记录车端广播的特征。 */
    suspend fun probeNeighborhoodForDiag() = ble.scanNeighborhoodForDiag()

    fun setBleForeground(foreground: Boolean) = ble.setForeground(foreground)

    fun setBleAutoConnect(enabled: Boolean) = ble.setAutoConnect(enabled)

    fun setBlePresenceWatch(on: Boolean, fast: Boolean = false) = ble.setPresenceWatch(on, fast)

    val bleKeyReady: StateFlow<Boolean> = ble.keyReady
    val bleKeyMac: StateFlow<String> = ble.keyMac
    val bleOfflineLeft: StateFlow<Int> = ble.offlineLeft

    /** 数字钥匙链路的实时信号强度（dBm），自动开闭锁与设置页展示用。 */
    val bleRssi: StateFlow<Int?> = ble.connectedRssi

    /** 自动开闭锁专用：只走蓝牙 RKE，失败不回落云端、不弹 PIN。 */
    suspend fun sendBleRke(cmd: ControlCmd): Result<Unit> = ble.sendRke(cmd)

    /** 界面拿它把长按降级成单击，见 `ControlCmd.confirmVia`。 */
    val bleRkeReady: StateFlow<Boolean> = ble.rkeReady

    fun disconnectBle() = ble.disconnect()

    fun syncBleKey() = ble.syncFromSession()

    private fun emit(state: HudState) {
        _hud.value = state
    }

    /** 排队那一行是闸门在别的协程里维护的，改 HUD 一律合并着改，免得把它冲掉。 */
    private fun patch(block: (HudState) -> HudState) {
        _hud.update(block)
    }

    private fun titleOf(cmd: ControlCmd, channel: ControlChannel): String =
        cmd.label + if (channel == ControlChannel.Ble) " · 近车蓝牙" else " · 云端控车"

    private fun step(stage: HudStage, channel: ControlChannel): String = when (stage) {
        // 这一段以前写「唤醒车辆」，但这里并没有发唤醒。
        // 预唤醒 `remotePreWakeCtl` 在进 App 时发一次（见 AppViewModel.preWake），不在单条控车链路上。
        HudStage.Wake -> if (channel == ControlChannel.Ble) "查找车辆" else "建立控车会话"
        HudStage.Auth -> if (channel == ControlChannel.Ble) "数字钥匙鉴权" else "PIN · RSA"
        HudStage.Send -> if (channel == ControlChannel.Ble) "GATT 写入 fffd" else "已下发，等待回执"
        HudStage.Ack -> if (channel == ControlChannel.Ble) "notify fffe" else "车辆已执行"
    }

    companion object {
        /** 静默指令没等到回执。不是失败，只是别再等了。 */
        const val SILENT_TIMEOUT = "静默指令超时"

        /**
         * 送到之后还要给车端留多久。通常 `cmdSendTime`→`cmdFinishTime` 是 1~6 秒，
         * 往上取整留一点余量。
         */
        private const val SILENT_BUSY_MS = 8_000L

        /** 网关回「上一条未完成」时最多等多久、隔多久重发一次。 */
        private const val BUSY_WAIT_MS = 30_000L
        private const val BUSY_RETRY_MS = 2_500L

        /**
         * 小组件的广播只给十来秒：等闸门、蓝牙、云端、重发都从这一份时间里扣。
         * 到点还没发出去就如实回报，不能拖到广播超时。
         */
        private const val QUICK_BUDGET_MS = 10_000L
        private const val QUICK_RETRY_MS = 2_200L

        /** 等上一条的时间用完了，这条没发出去。 */
        const val QUICK_TIMEOUT = "上一条指令未完成，这条没发出去，请稍后重试"
    }
}
