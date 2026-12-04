package net.neet.zoom.ui

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import net.neet.zoom.core.auth.VehicleRepository
import net.neet.zoom.core.common.Outcome
import net.neet.zoom.core.control.VehicleController
import net.neet.zoom.core.model.ControlCmd
import net.neet.zoom.core.model.ControlRequest
import net.neet.zoom.core.model.Scene
import net.neet.zoom.core.model.SceneGuard
import net.neet.zoom.core.model.SceneRun
import net.neet.zoom.core.model.SceneStep

/**
 * 场景是本地指令链：一步一步走已验证的单条远控，任一步失败就停在那一步。
 * 不并发下发——车端对连发很敏感，按串行队列逐条执行。
 *
 * 中间步骤**不**调 [VehicleSync.settle]：它一上来就发 `UpCarCondition`，那条要占着网关几秒，
 * 下一步隔几秒发出去就被顶回「上一条指令还没执行完」。
 * 「安心离车」的锁车→开哨兵正好卡在这上面。
 *
 * 但**读**车况是免费的：`car/data` 不经过网关。所以开跑前拉一次真实车况做整链预检，
 * 长等待步的末尾再顺手补读一次，都不会顶掉下一步。
 *
 * 只写 [AppUiState] 的 `sceneRun`，车况回填交给 [VehicleSync]。
 */
internal class SceneRunner(
    private val scope: CoroutineScope,
    private val state: MutableStateFlow<AppUiState>,
    private val controller: VehicleController,
    private val vehicleRepo: VehicleRepository,
    private val sync: VehicleSync,
    private val enrich: (ControlCmd, Map<String, String>) -> Map<String, String>,
    private val onToast: (String, ToastKind) -> Unit,
) {
    private var job: Job? = null

    private fun toast(message: String, kind: ToastKind = ToastKind.Info) = onToast(message, kind)

    fun run(scene: Scene) {
        if (job?.isActive == true) {
            toast("有场景正在执行")
            return
        }
        job = scope.launch { drive(scene) }
    }

    fun cancel() {
        job?.cancel()
        job = null
        state.update { it.copy(sceneRun = null) }
        toast("场景已中止")
    }

    private suspend fun drive(scene: Scene) {
        val steps = scene.steps
        progress(scene, 0, "检查车况")
        // 预检要用当下的车况，不能拿上一次 30 秒轮询的旧值。这是纯读，不占网关。
        sync.pull(quiet = true)
        val plan = SceneGuard.simulate(steps, state.value.vehicle, state.value.features)
        SceneGuard.firstBlocked(plan).takeIf { it >= 0 }?.let { at ->
            val why = "第 ${at + 1} 步「${steps[at].label}」${plan[at].reason}"
            progress(scene, at, steps[at].label, failed = true, blockedReason = why)
            toast(why)
            delay(HOLD_FAIL_MS)
            state.update { it.copy(sceneRun = null) }
            return
        }

        val skipped = mutableListOf<Int>()
        val risky = mutableListOf<Int>()
        val sent = mutableListOf<Int>()

        steps.forEachIndexed { i, step ->
            // 每步重判，不吃预检的结论：前面几步的乐观回填已经改了车况，
            // 而长等待步末尾的补读还可能带回真值。
            val v = SceneGuard.check(step, state.value.vehicle, state.value.features)
            if (v.skip) {
                skipped += i
                progress(scene, i, "${step.label} · ${v.reason}", skipped, risky)
                // 跳过的步骤不等待：`waitMs` 是给车端留的执行时间，这一步压根没发出去。
                return@forEachIndexed
            }
            if (v.warn) risky += i
            progress(scene, i, if (v.warn) "${step.label} · ${v.reason}" else step.label, skipped, risky)
            val cmd = step.cmd
            if (cmd != null) {
                val request = ControlRequest(cmd, enrich(cmd, step.args))
                controller.awaitGatewayIdle()
                when (val r = controller.submit(request)) {
                    is Outcome.Ok -> {
                        sync.applied(request)
                        sent += i
                    }
                    is Outcome.Err -> {
                        progress(scene, i, step.label, skipped, risky, failed = true)
                        toast("${step.label}失败：${r.message}", ToastKind.Fail)
                        delay(HOLD_FAIL_MS)
                        state.update { it.copy(sceneRun = null) }
                        return
                    }
                }
            }
            wait(step)
        }
        reconcile(scene, steps, skipped, risky, sent)
    }

    /**
     * 步间等待。等够之后，如果这一步本来就要等很久（>= [RECHECK_MS]），
     * 顺手读一次车况：纯读不占网关，而这么久之后 TBox 多半已经把新状态传上来了，
     * 下一步的判定就能用上真值，而不是只靠乐观回填。
     */
    private suspend fun wait(step: SceneStep) {
        if (step.waitMs <= 0) return
        delay(step.waitMs)
        if (step.waitMs >= RECHECK_MS) sync.pull(ignoreHud = true, quiet = true)
    }

    /**
     * 链跑完的对账。[VehicleSync.settle] 会捅一条 `UpCarCondition` 再分三次补读，
     * 等它把新值拉回来之后，逐步问一句「目标态到了吗」。
     *
     * 关键是**不能拿界面上的车况来对账**：那份快照过了乐观保持，
     * 里面还钉着这次下发的目标态（要钉 2 分钟），拿它比等于自己考自己。
     * 所以这里直接问一次仓库拿原始车况，只用于判定，不写回界面。
     */
    private suspend fun reconcile(
        scene: Scene,
        steps: List<SceneStep>,
        skipped: List<Int>,
        risky: List<Int>,
        sent: List<Int>,
    ) {
        toast("${scene.name} 执行完成", ToastKind.Ok)
        sync.settle()
        if (sent.isEmpty()) {
            progress(scene, steps.size, "完成", skipped, risky, done = true)
            delay(HOLD_DONE_MS)
            state.update { it.copy(sceneRun = null) }
            return
        }
        progress(scene, steps.size, "完成，正在核对车况", skipped, risky, done = true)
        delay(RECONCILE_MS)
        val actual = (vehicleRepo.refresh() as? Outcome.Ok)?.value
        val missed = if (actual == null) emptyList() else sent.filter { !SceneGuard.landed(steps[it], actual) }
        if (missed.isEmpty()) {
            progress(scene, steps.size, "完成", skipped, risky, done = true)
            delay(HOLD_DONE_MS)
        } else {
            val names = missed.joinToString("、") { steps[it].label }
            progress(
                scene,
                steps.size,
                "已下发，但$names 的车况没跟上",
                skipped,
                risky,
                unverified = missed,
                done = true,
            )
            toast("$names 已下发，车况暂未跟上")
            delay(HOLD_FAIL_MS)
        }
        state.update { it.copy(sceneRun = null) }
    }

    private fun progress(
        scene: Scene,
        index: Int,
        label: String,
        skipped: List<Int> = emptyList(),
        risky: List<Int> = emptyList(),
        unverified: List<Int> = emptyList(),
        failed: Boolean = false,
        done: Boolean = false,
        blockedReason: String = "",
    ) {
        state.update {
            it.copy(
                sceneRun = SceneRun(
                    sceneId = scene.id,
                    index = index,
                    total = scene.steps.size,
                    label = label,
                    failed = failed,
                    done = done,
                    blockedReason = blockedReason,
                    skipped = skipped.toList(),
                    unverified = unverified.toList(),
                    risky = risky.toList(),
                ),
            )
        }
    }

    private companion object {
        /**
         * 等待这么久的步骤，末尾顺手补读一次车况，见 [wait]。
         * 门槛取 20 秒：比 [VehicleSync.UPLOAD_SETTLE_MS] 高一截，太短的等待读回来还是旧值。
         */
        const val RECHECK_MS = 20_000L

        /**
         * 链跑完等多久再对账。[VehicleSync.settle] 在 1.2s / 8s / 20s 各补读一次，
         * 要等它把最后那次读完，否则比的还是旧车况。
         */
        const val RECONCILE_MS = 22_000L

        /** 完成卡片停留时间。 */
        const val HOLD_DONE_MS = 1_600L

        /** 失败或有步骤没落地时停久一点，让人看完那句原因。 */
        const val HOLD_FAIL_MS = 2_600L
    }
}
