package net.neet.zoom.core.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * 场景判定的回归。
 *
 * 这里守的不是「代码跑不跑」，是**枚举方向**：门锁 0=锁、净化 0=开、方向盘 0=开、
 * 前除霜开发 2、座椅下发关是 0 而车况关是 6。这一串反直觉的取值只要错一个，
 * 场景就会安静地把开写成关，或者把该发的步骤当成多余跳掉。
 */
class SceneGuardTest {

    /** 停在车位上的车：锁着、窗关着、空调关着、哨兵关着、什么都没开。 */
    private val parked = VehicleSnapshot(
        driverDoorLock = IovSignals.DoorLock.LOCKED,
        passengerDoorLock = IovSignals.DoorLock.LOCKED,
        leftRearDoorLock = IovSignals.DoorLock.LOCKED,
        rightRearDoorLock = IovSignals.DoorLock.LOCKED,
        diverWindow = IovSignals.Window.CLOSE,
        passengerWindow = IovSignals.Window.CLOSE,
        leftRearWindow = IovSignals.Window.CLOSE,
        rightRearWindow = IovSignals.Window.CLOSE,
        sunroof = IovSignals.Window.CLOSE,
        trunk = IovSignals.Door.CLOSE,
        airStatus = 0,
        lfSeat = IovSignals.Seat.OFF_RAW,
        rfSeat = IovSignals.Seat.OFF_RAW,
        lfSeatVent = IovSignals.Seat.OFF_RAW,
        rfSeatVent = IovSignals.Seat.OFF_RAW,
        wheelHeat = 0,
        sentry = IovSignals.Sentry.OFF,
        frontDefrosterSwitch = IovSignals.Defrost.OFF,
        rearDefrosterSwitch = IovSignals.Defrost.OFF,
        airPurifierStatus = IovSignals.Purifier.OFF,
    )

    private val allFeatures = CarFeatures.Empty

    private fun run(scene: Scene, state: VehicleSnapshot = parked) =
        SceneGuard.simulate(scene.steps, state, allFeatures)

    // ---- 三个内置预设 ----

    /**
     * 「夏日速冷」是开窗排热 30 秒再关窗制冷。开窗和关窗改的是同一路状态，
     * 很容易被「后面盖前面」的规则误杀——那 30 秒等待正是它的目的。
     */
    @Test
    fun `夏日速冷三步全都要发`() {
        val v = run(Scenes.summerCool)
        assertTrue(v.all { it is Verdict.Ok }, "夏日速冷不该有任何步骤被跳过或拦下：$v")
    }

    /** 车窗本来关着，第一步开窗也不能被当成多余——车况分不出全开和留缝。 */
    @Test
    fun `车窗全开时开窗步骤仍然要发`() {
        val open = parked.copy(
            diverWindow = IovSignals.Window.OPEN,
            passengerWindow = IovSignals.Window.OPEN,
        )
        val v = run(Scenes.summerCool, open)
        assertIs<Verdict.Ok>(v[0], "开窗不可跳过，否则排热就没了")
    }

    /**
     * 「安心离车」的关窗→锁车。`applyControl(LockDoor)` 会顺手把车窗标成关
     * （那是近车闭锁的建模，不是云端锁车的保证），所以关窗不能被判成被锁车盖掉。
     */
    @Test
    fun `安心离车的关窗不会被锁车盖掉`() {
        val windowsOpen = parked.copy(
            driverDoorLock = IovSignals.DoorLock.UNLOCKED,
            diverWindow = IovSignals.Window.OPEN,
        )
        val v = run(Scenes.leaveSafe, windowsOpen)
        assertIs<Verdict.Ok>(v[0], "关窗是独立的一步")
        assertIs<Verdict.Ok>(v[1], "锁车要发")
        assertIs<Verdict.Ok>(v[2], "哨兵要发")
    }

    /** 链里前面刚锁了车，后面的哨兵就不该再被说成「车还没锁」。 */
    @Test
    fun `哨兵在同链锁车之后不算可疑`() {
        val unlocked = parked.copy(driverDoorLock = IovSignals.DoorLock.UNLOCKED)
        val v = run(Scenes.leaveSafe, unlocked)
        assertFalse(v[2].warn, "锁车已经在推演态里生效了：${v[2]}")
    }

    /** 单独开哨兵、车又没锁，这才该提醒。 */
    @Test
    fun `没锁车就开哨兵会被提醒`() {
        val unlocked = parked.copy(driverDoorLock = IovSignals.DoorLock.UNLOCKED)
        val step = SceneStep("开启哨兵", ControlCmd.SetSentryMode, mapOf("sts" to "1"))
        assertIs<Verdict.Risky>(SceneGuard.check(step, unlocked, allFeatures))
    }

    @Test
    fun `冬日暖车三步全都要发`() {
        val v = run(Scenes.winterWarm)
        assertTrue(v.all { it is Verdict.Ok }, "冬日暖车不该有步骤被跳过：$v")
    }

    /** `#SteeringWheelHeat=0` 的车上，方向盘那步必须硬拦，而不是发出去等失败。 */
    @Test
    fun `本车没有方向盘加热时那一步被拦下`() {
        val without = CarFeatures(mapOf("#SteeringWheelHeat" to false))
        val v = SceneGuard.simulate(Scenes.winterWarm.steps, parked, without)
        assertIs<Verdict.Blocked>(v[2])
        assertEquals(2, SceneGuard.firstBlocked(v))
    }

    // ---- 已达成就跳过 ----

    @Test
    fun `车已经锁了就跳过锁车`() {
        val step = SceneStep("锁车", ControlCmd.LockDoor)
        assertIs<Verdict.Redundant>(SceneGuard.check(step, parked, allFeatures))
    }

    @Test
    fun `哨兵已在守护就跳过开哨兵`() {
        val on = parked.copy(sentry = IovSignals.Sentry.ON)
        val step = SceneStep("开启哨兵", ControlCmd.SetSentryMode, mapOf("sts" to "1"))
        assertIs<Verdict.Redundant>(SceneGuard.check(step, on, allFeatures))
    }

    /** 空调已经开在同一温度才算多余；温度不同要照发。 */
    @Test
    fun `空调只在同温度时算多余`() {
        val on22 = parked.copy(airStatus = 1, airConditioningSetTemperature = "22.0")
        val same = SceneStep("空调 22°", ControlCmd.OpenAir, mapOf("temperature" to "22"))
        val other = SceneStep("空调 26°", ControlCmd.OpenAir, mapOf("temperature" to "26"))
        assertIs<Verdict.Redundant>(SceneGuard.check(same, on22, allFeatures))
        assertIs<Verdict.Ok>(SceneGuard.check(other, on22, allFeatures))
    }

    // ---- 编辑器会编出来的坏组合 ----

    @Test
    fun `同一路状态被后一步覆盖`() {
        val steps = listOf(
            SceneStep("空调 22°", ControlCmd.OpenAir, mapOf("temperature" to "22"), waitMs = 3_000),
            SceneStep("空调 26°", ControlCmd.OpenAir, mapOf("temperature" to "26")),
        )
        val v = SceneGuard.simulate(steps, parked, allFeatures)
        assertIs<Verdict.Overridden>(v[0])
        assertIs<Verdict.Ok>(v[1])
    }

    /** 前除霜也走 `OpenAir`，但和设温度是两路，不能互相覆盖。 */
    @Test
    fun `前除霜和开空调不算同一路`() {
        val steps = listOf(
            SceneStep("空调 22°", ControlCmd.OpenAir, mapOf("temperature" to "22"), waitMs = 3_000),
            SceneStep("前除霜", ControlCmd.OpenAir, mapOf("frontDefrostStatus" to "2")),
        )
        val v = SceneGuard.simulate(steps, parked, allFeatures)
        assertTrue(v.all { it is Verdict.Ok }, "两条 OpenAir 改的不是同一路：$v")
    }

    /** 同一个座位的加热和通风互斥，后发的把先发的归零。 */
    @Test
    fun `同座位加热被通风覆盖`() {
        val steps = listOf(
            SceneStep("主驾加热 2 档", ControlCmd.SeatHeating, mapOf("lfSeatStatus" to "2"), waitMs = 3_000),
            SceneStep("主驾通风 2 档", ControlCmd.SeatVentilation, mapOf("lfSeatStatus" to "2")),
        )
        val v = SceneGuard.simulate(steps, parked, allFeatures)
        assertIs<Verdict.Overridden>(v[0])
    }

    /** 不同座位互不相干。 */
    @Test
    fun `主副驾座椅各走各的`() {
        val steps = listOf(
            SceneStep("主驾加热 2 档", ControlCmd.SeatHeating, mapOf("lfSeatStatus" to "2"), waitMs = 3_000),
            SceneStep("副驾加热 2 档", ControlCmd.SeatHeating, mapOf("rfSeatStatus" to "2")),
        )
        val v = SceneGuard.simulate(steps, parked, allFeatures)
        assertTrue(v.all { it is Verdict.Ok }, "主副驾是两路：$v")
    }

    /** 寻车、鸣笛这类没有可回读状态的指令，重复出现也不该被判成白发。 */
    @Test
    fun `没有可观测状态的指令不参与覆盖判定`() {
        val steps = listOf(
            SceneStep("寻车", ControlCmd.RemoteSearchCar, waitMs = 3_000),
            SceneStep("寻车", ControlCmd.RemoteSearchCar),
        )
        val v = SceneGuard.simulate(steps, parked, allFeatures)
        assertTrue(v.all { it is Verdict.Ok }, "寻车没有终态可覆盖：$v")
    }

    // ---- 模板参数方向 ----

    /**
     * 编辑器模板里这三条的取值方向最容易写反，而且写反了界面完全看不出来：
     * 名字叫「前除霜」的步骤会安安静静地把前除霜关掉。
     */
    @Test
    fun `除霜与净化模板发的是开而不是关`() {
        listOf("frontDefrost", "rearDefrost", "purifier").forEach { key ->
            val action = requireNotNull(SceneActions.byKey(key)) { "模板 $key 不见了" }
            val step = action.toStep(action.defaultWaitSec)
            assertIs<Verdict.Ok>(
                SceneGuard.check(step, parked, allFeatures),
                "$key 在全关的车上应该有事可做，判成多余说明它发的是关",
            )
            assertTrue(
                SceneGuard.landed(step, parked.applyControl(ControlRequest(step.cmd!!, step.args))),
                "$key 下发后的目标态应当能被回读认出来",
            )
        }
    }

    /** 净化的下发参数名必须是 `airPurifierStatus`，写成 `openOrClose` 车端收不到。 */
    @Test
    fun `净化模板用的是airPurifierStatus`() {
        val action = requireNotNull(SceneActions.byKey("purifier"))
        assertEquals(
            IovSignals.Purifier.ON.toString(),
            action.args["airPurifierStatus"],
            "净化开是 0，参数名是 airPurifierStatus",
        )
    }

    /** 方向盘加热 `0` 才是开。 */
    @Test
    fun `方向盘加热模板发的是0`() {
        val step = Scenes.winterWarm.steps.last()
        assertEquals(IovSignals.Steering.ON.toString(), step.args["steeringWheelHeating"])
        assertIs<Verdict.Ok>(SceneGuard.check(step, parked, allFeatures))
        val heated = parked.copy(wheelHeat = 1)
        assertIs<Verdict.Redundant>(SceneGuard.check(step, heated, allFeatures))
    }

    // ---- 对账 ----

    /** 车况没跟上时 [SceneGuard.landed] 必须报 false，否则对账形同虚设。 */
    @Test
    fun `没生效的步骤对账时报未落地`() {
        val step = SceneStep("锁车", ControlCmd.LockDoor)
        val stillUnlocked = parked.copy(driverDoorLock = IovSignals.DoorLock.UNLOCKED)
        assertFalse(SceneGuard.landed(step, stillUnlocked))
        assertTrue(SceneGuard.landed(step, parked))
    }

    /** 没有可回读痕迹的指令一律当落地，不能把它们算进「没跟上」。 */
    @Test
    fun `寻车不参与对账`() {
        assertTrue(SceneGuard.landed(SceneStep("寻车", ControlCmd.RemoteSearchCar), parked))
    }

    /** 行驶中开窗只提醒、不硬拦：没有实车拒绝样本，不能替车端下结论。 */
    @Test
    fun `行驶中开窗只是可疑不是拦下`() {
        val moving = parked.copy(vehicleSpeed = 42.0)
        val v = SceneGuard.check(SceneStep("开车窗", ControlCmd.OpenWindow), moving, allFeatures)
        assertIs<Verdict.Risky>(v)
        assertFalse(v.hardStop)
    }
}
