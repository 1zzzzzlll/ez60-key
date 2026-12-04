package net.neet.zoom.core.model

/**
 * 一步场景在给定车况下值不值得发。
 *
 * 分档看的是**确定性**，不是严重程度：一部分可直接由车况枚举推出，另一部分只是合理推断；
 * 混在一起硬拦容易误伤正常控车。
 */
sealed interface Verdict {

    /** 给界面看的一句话。[Ok] 没什么可说的。 */
    val reason: String

    data object Ok : Verdict {
        override val reason: String get() = ""
    }

    /**
     * 本车没有这个能力。`get-detail-by-vin` 的 `json` 开关已明确为关闭，
     * 发出去必然无效，所以这是唯一硬拦的一档。
     */
    data class Blocked(override val reason: String) : Verdict

    /**
     * 车况已经是目标态。车端自己也认这个概念：`get-control-result` 回
     * 「已处于目标状态」时 `CloudControlImpl` 就当成功放过，
     * 所以直接跳过是安全的，还省下最多 32 秒轮询。
     */
    data class Redundant(override val reason: String) : Verdict

    /** 同一条链里后面某步会把这步的效果整个盖掉，发了也留不下。 */
    data class Overridden(override val reason: String) : Verdict

    /**
     * 车况看起来不满足。这一档属于保守推断，所以只提示、不拦截，
     * 让车端返回明确的拒绝提示即可。
     */
    data class Risky(override val reason: String) : Verdict

    /** 别发，整条链也别往下走。 */
    val hardStop: Boolean get() = this is Blocked

    /** 不用发，但链要继续。 */
    val skip: Boolean get() = this is Redundant || this is Overridden

    /** 照发，只是界面上要提一句。 */
    val warn: Boolean get() = this is Risky
}

/**
 * 场景可行性判定。执行链和编辑器共用这一份，规则只写一遍。
 *
 * 判定用的车况可能滞后十几秒：TBox 不主动上传时云端就是旧值，且无实时推送。
 * 所以这里只能挡住**明显**的矛盾，挡不住「车刚被人开走」这种竞态。定位是省掉无谓的等待和白发的指令，
 * 不是安全保证。
 */
object SceneGuard {

    /**
     * 一条指令的目标态。
     *
     * 预检问的是「已经到了吗，那就别发」，对账问的是「发完到了吗」——同一个判据，
     * 所以只写这一张表。[reason] 只在 [at] 为 true 时有意义。
     */
    private class Target(
        val at: Boolean,
        val reason: String,
        /**
         * 已在目标态时能不能直接跳过。
         * 开车窗是唯一的例外：车况分不出「整扇放下」和「留一条缝」，
         * 跳过会把「夏日速冷」想要的排热悄悄吃掉，所以它只用于对账、不用于跳过。
         */
        val skippable: Boolean = true,
    )

    /**
     * 单步判定。[state] 应当是**推演态**——链里前面几步的乐观结果已经叠上去了，
     * 所以「锁车 → 开哨兵」判到哨兵那步时看到的是已锁车，不会误报。
     */
    fun check(step: SceneStep, state: VehicleSnapshot, features: CarFeatures): Verdict {
        val cmd = step.cmd ?: return Verdict.Ok
        // 和 `SceneActions.available` 保持同一套宽松口径：拿不到 json 时按「有」处理，
        // 不能因为配置没同步上来就把已验证可用的功能拦掉。
        if (step.requires.isNotBlank() && features.flags[step.requires] == false) {
            return Verdict.Blocked("本车没有这个功能")
        }
        target(cmd, step.args, state)
            ?.takeIf { it.at && it.skippable }
            ?.let { return Verdict.Redundant(it.reason) }
        risky(cmd, step.args, state)?.let { return Verdict.Risky(it) }
        return Verdict.Ok
    }

    /**
     * 整链推演，返回和 [steps] 一一对应的判定。
     *
     * 两轮：先顺着走一遍，每步在前面几步都生效之后的车况上判；再回头找被覆盖的步骤。
     */
    fun simulate(
        steps: List<SceneStep>,
        state: VehicleSnapshot,
        features: CarFeatures,
    ): List<Verdict> {
        val out = MutableList<Verdict>(steps.size) { Verdict.Ok }
        var cur = state
        steps.forEachIndexed { i, step ->
            val v = check(step, cur, features)
            out[i] = v
            // 跳过和硬拦的步骤不推进车况：它们不会真的发出去。
            if (!v.skip && !v.hardStop) cur = apply(step, cur)
        }
        markOverridden(steps, out)
        return out
    }

    /** 整链里第一个硬拦的下标，没有则 -1。有硬拦就一步都不发。 */
    fun firstBlocked(verdicts: List<Verdict>): Int = verdicts.indexOfFirst { it.hardStop }

    /**
     * 这一步的目标态在 [actual] 里成立了吗。
     *
     * 没有可观测终态的指令（寻车、鸣笛、闪灯）一律当落地，不参与对账——
     * 它们在 `applyControl` 里也是 `else -> this`，本来就没有能回读的痕迹。
     */
    fun landed(step: SceneStep, actual: VehicleSnapshot): Boolean {
        val cmd = step.cmd ?: return true
        return target(cmd, step.args, actual)?.at ?: true
    }

    private fun apply(step: SceneStep, s: VehicleSnapshot): VehicleSnapshot {
        val cmd = step.cmd ?: return s
        return s.applyControl(ControlRequest(cmd, step.args))
    }

    /** 返回 null 表示这条指令没有可观测的目标态。 */
    private fun target(cmd: ControlCmd, args: Map<String, String>, s: VehicleSnapshot): Target? = when (cmd) {
        ControlCmd.LockDoor -> Target(s.doorsLocked, "车已经锁了")
        ControlCmd.UnLockDoor -> Target(!s.doorsLocked, "车本来就没锁")
        ControlCmd.CloseWindow -> Target(s.windowsClosed, "车窗都是关的")
        ControlCmd.OpenWindow -> Target(s.windowsOpen, "车窗已经开着", skippable = false)
        ControlCmd.OpenTrunk -> Target(s.trunkOpen, "尾门已经开着")
        ControlCmd.CloseTrunk -> Target(!s.trunkOpen, "尾门已经关着")
        ControlCmd.SkyWindowLiftUp -> Target(s.sunroofOpen, "遮阳帘已经开着")
        ControlCmd.CloseDormer -> Target(!s.sunroofOpen, "遮阳帘已经关着")
        ControlCmd.CloseAir -> Target(!s.airOn, "空调本来就没开")
        ControlCmd.OpenAir -> openAir(args, s)
        ControlCmd.SetSentryMode -> sentry(args, s)
        ControlCmd.RearDefrostCtl -> rearDefrost(args, s)
        ControlCmd.OpenClosePurifier -> purifier(args, s)
        ControlCmd.SteeringWheelHeating -> wheel(args, s)
        ControlCmd.SeatHeating -> seat(args, s, vent = false)
        ControlCmd.SeatVentilation -> seat(args, s, vent = true)
        else -> null
    }

    /** `OpenAir` 有两支：带 `frontDefrostStatus` 的是前除霜，带 `temperature` 的是开空调。 */
    private fun openAir(args: Map<String, String>, s: VehicleSnapshot): Target? {
        args["frontDefrostStatus"]?.takeIf { it.isNotBlank() }?.let { want ->
            return when (want) {
                DEFROST_ON -> Target(s.frontDefrostOn, "前除霜已经开着")
                DEFROST_OFF -> Target(!s.frontDefrostOn, "前除霜本来就没开")
                else -> null
            }
        }
        val want = args["temperature"]?.takeIf { it.isNotBlank() }
            ?.let { splitAirTemperature(it).first }
            ?: return null
        return Target(s.airOn && s.airTempText == want, "空调已经开在 ${want}°")
    }

    /** `sts` 是本地简写键，`enrich` 之后会转成 `sendSentryModeSwitchSts`，两边都认。 */
    private fun sentry(args: Map<String, String>, s: VehicleSnapshot): Target? {
        val on = s.sentry == IovSignals.Sentry.ON
        return when (args["sts"] ?: args["sendSentryModeSwitchSts"]) {
            "1" -> Target(on, "哨兵已经在守护")
            "0" -> Target(!on, "哨兵本来就是关的")
            else -> null
        }
    }

    /** `openOrClose` 开→1、关→0。 */
    private fun rearDefrost(args: Map<String, String>, s: VehicleSnapshot): Target? =
        when (args["openOrClose"]) {
            "1" -> Target(s.rearDefrostOn, "后除霜已经开着")
            "0" -> Target(!s.rearDefrostOn, "后除霜本来就没开")
            else -> null
        }

    private fun purifier(args: Map<String, String>, s: VehicleSnapshot): Target? =
        when (args["airPurifierStatus"]?.toIntOrNull()) {
            IovSignals.Purifier.ON -> Target(s.purifierOn, "净化已经开着")
            IovSignals.Purifier.OFF -> Target(!s.purifierOn, "净化本来就没开")
            else -> null
        }

    /** 下发 `steeringWheelHeating` 0=开、1=关；车况侧 `wheelHeat` 已经被归一成 1=开。 */
    private fun wheel(args: Map<String, String>, s: VehicleSnapshot): Target? =
        when (args["steeringWheelHeating"]?.toIntOrNull()) {
            IovSignals.Steering.ON -> Target(s.wheelHeat == 1, "方向盘已经在加热")
            IovSignals.Steering.OFF -> Target(s.wheelHeat != 1, "方向盘加热本来就没开")
            else -> null
        }

    /** 下发值 0=关、1..3=档；车况侧 6=关，`*SeatUi` 已经折算成 0 和 1..3。 */
    private fun seat(args: Map<String, String>, s: VehicleSnapshot, vent: Boolean): Target? {
        val lf = (args["lfSeatStatus"] ?: args["lf"])?.toIntOrNull()
        val rf = (args["rfSeatStatus"] ?: args["rf"])?.toIntOrNull()
        if (lf == null && rf == null) return null
        val lfNow = if (vent) s.lfSeatVentUi else s.lfSeatUi
        val rfNow = if (vent) s.rfSeatVentUi else s.rfSeatUi
        val what = if (vent) "通风" else "加热"
        val at = (lf == null || lf == lfNow) && (rf == null || rf == rfNow)
        val who = when {
            lf != null && rf != null -> "座椅"
            lf != null -> "主驾"
            else -> "副驾"
        }
        return Target(at, "${who}${what}已经是这一档")
    }

    /**
     * 推断档。判据本身（车速、门锁）都是实测字段，不确定的是**车端到底会不会因此拒绝**，
     * 所以只提示不硬拦。
     */
    private fun risky(cmd: ControlCmd, args: Map<String, String>, s: VehicleSnapshot): String? = when {
        cmd in MOVING_SENSITIVE && s.moving -> "车辆似乎在行驶中"
        cmd == ControlCmd.SetSentryMode && wantsSentryOn(args) && !s.doorsLocked ->
            "车还没锁，哨兵可能不会进入守护"
        else -> null
    }

    private fun wantsSentryOn(args: Map<String, String>): Boolean =
        (args["sts"] ?: args["sendSentryModeSwitchSts"]) == "1"

    /**
     * 同一条链里，后面又出现一条改**同一路状态**的指令，前面这条就白发了。
     *
     * 只比「哪一路」，不去比推演终态。曾经想过「把这步删掉，终态一样就说明它被盖了」，
     * 看着优雅，实际会误判：`applyControl` 里锁车顺手把车窗标成关（那是近车闭锁的
     * 建模方便，不是云端锁车的保证），于是「安心离车」的关窗→锁车里，关窗被说成多余。
     *
     * 后面跟着长等待的步骤不算白发——那段等待本身就是目的，
     * 「夏日速冷」的开窗排热 30 秒正是靠这个豁免。
     */
    private fun markOverridden(steps: List<SceneStep>, out: MutableList<Verdict>) {
        steps.indices.forEach { i ->
            if (out[i] !is Verdict.Ok) return@forEach
            if (steps[i].waitMs >= HOLD_INTENT_MS) return@forEach
            val mine = facet(steps[i]) ?: return@forEach
            val covered = (i + 1..steps.lastIndex).any { j ->
                !out[j].skip && !out[j].hardStop && facet(steps[j]) == mine
            }
            if (covered) out[i] = Verdict.Overridden("后面还有一步会覆盖它")
        }
    }

    /**
     * 这一步改的是哪一路状态。同一路上后发的盖住先发的。
     *
     * `OpenAir` 得拆成两支：带 `frontDefrostStatus` 的是前除霜，和设温度那支互不相干。
     * 座椅按座位分路——同一个座位的加热和通风是互斥的（`applyControl` 会把另一路归零），所以算同一路。
     * 返回 null 表示这条指令没有可覆盖的状态（寻车、鸣笛、闪灯）。
     */
    private fun facet(step: SceneStep): String? {
        val cmd = step.cmd ?: return null
        return when (cmd) {
            ControlCmd.OpenAir ->
                if (step.args["frontDefrostStatus"].isNullOrBlank()) "air" else "frontDefrost"
            ControlCmd.CloseAir -> "air"
            ControlCmd.LockDoor, ControlCmd.UnLockDoor -> "lock"
            ControlCmd.OpenWindow, ControlCmd.CloseWindow, ControlCmd.WindowSlit -> "window"
            ControlCmd.OpenTrunk, ControlCmd.CloseTrunk -> "trunk"
            ControlCmd.SkyWindowLiftUp, ControlCmd.CloseDormer -> "dormer"
            ControlCmd.SeatHeating, ControlCmd.SeatVentilation -> "seat" + seatZone(step.args)
            ControlCmd.SetSentryMode -> "sentry"
            ControlCmd.RearDefrostCtl -> "rearDefrost"
            ControlCmd.OpenClosePurifier -> "purifier"
            ControlCmd.SteeringWheelHeating -> "wheel"
            else -> null
        }
    }

    private fun seatZone(args: Map<String, String>): String {
        val lf = args["lfSeatStatus"] ?: args["lf"]
        val rf = args["rfSeatStatus"] ?: args["rf"]
        val zones = buildString {
            if (!lf.isNullOrBlank()) append("Lf")
            if (!rf.isNullOrBlank()) append("Rf")
        }
        return zones.ifEmpty { "?" }
    }

    /**
     * 这一步之后要等这么久，就说明中间那个状态本身是目的，不算被后面盖掉。
     * 取 10 秒和场景卡片显示「→ 等 N 秒」的门槛一致，看到提示的和被豁免的是同一批。
     */
    private const val HOLD_INTENT_MS = 10_000L

    /** 前除霜的 `frontDefrostStatus`：开→2、关→1。反直觉，以 README 为准。 */
    private const val DEFROST_ON = "2"
    private const val DEFROST_OFF = "1"

    /**
     * 会打开车厢或改变门锁的指令。行驶中下发这些**大概率**被车端拒绝，
     * 但没抓到过拒绝样本，所以只落到 [Verdict.Risky]。
     */
    private val MOVING_SENSITIVE = setOf(
        ControlCmd.OpenWindow,
        ControlCmd.CloseWindow,
        ControlCmd.WindowSlit,
        ControlCmd.LockDoor,
        ControlCmd.UnLockDoor,
        ControlCmd.OpenTrunk,
        ControlCmd.CloseTrunk,
        ControlCmd.StartEngine,
        ControlCmd.UnlockChargingGun,
    )
}
