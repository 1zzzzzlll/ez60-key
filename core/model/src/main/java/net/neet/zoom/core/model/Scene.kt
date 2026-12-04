package net.neet.zoom.core.model

/**
 * 一步场景。`cmd` 为空表示纯等待步。
 * `waitMs` 是这一步下发成功后再等多久，给车端留执行时间。
 *
 * [requires] 是这一步依赖的功能开关，从 [SceneAction] 带下来。
 * 存下来才能在执行前判定：自定义场景是按 key 序列化的，
 * 老场景里可能留着本车其实没有的能力。
 */
data class SceneStep(
    val label: String,
    val cmd: ControlCmd? = null,
    val args: Map<String, String> = emptyMap(),
    val waitMs: Long = 0,
    val requires: String = "",
)

data class Scene(
    val id: String,
    val name: String,
    val sub: String,
    val steps: List<SceneStep>,
)

/**
 * 场景执行进度。`index` 是当前正在做的第几步，从 0 起。
 *
 * 失败不再只有一种：预检就被拦住（[blockedReason]）、跳过已达成的步骤（[skipped]）、
 * 回执成功但车况没跟上（[unverified]）是三件不同的事，界面得分开说。
 */
data class SceneRun(
    val sceneId: String,
    val index: Int,
    val total: Int,
    val label: String,
    val failed: Boolean = false,
    val done: Boolean = false,
    /** 一步都没发就被拦下的原因。非空时 [failed] 也为 true。 */
    val blockedReason: String = "",
    /** 车况已是目标态、直接跳过的步骤下标。 */
    val skipped: List<Int> = emptyList(),
    /** 车端回执成功、但补读车况后仍没到目标态的步骤下标。 */
    val unverified: List<Int> = emptyList(),
    /** 照发了但车况看着不对劲的步骤下标，配 [Verdict.Risky]。 */
    val risky: List<Int> = emptyList(),
)

/**
 * 场景是本地编排，不是云端能力：每一步都走已经验证过的单条远控指令。
 * 步与步之间留间隔，通过串行队列顺序下发，避免并发冲突。
 */
object Scenes {
    val summerCool = Scene(
        id = "summer",
        name = "夏日速冷",
        sub = "先排热风再制冷，上车即凉",
        steps = listOf(
            SceneStep("开车窗", ControlCmd.OpenWindow, waitMs = 30_000),
            SceneStep("关车窗", ControlCmd.CloseWindow, waitMs = 3_000),
            SceneStep("空调 22°", ControlCmd.OpenAir, mapOf("temperature" to "22")),
        ),
    )

    val winterWarm = Scene(
        id = "winter",
        name = "冬日暖车",
        sub = "空调、座椅、方向盘一起加热",
        steps = listOf(
            SceneStep("空调 26°", ControlCmd.OpenAir, mapOf("temperature" to "26"), waitMs = 3_000),
            SceneStep("主驾加热 2 档", ControlCmd.SeatHeating, mapOf("lfSeatStatus" to "2"), waitMs = 3_000),
            // `steeringWheelHeating` 是「0=开，1=关」，别按直觉填 1。
            SceneStep(
                "方向盘加热",
                ControlCmd.SteeringWheelHeating,
                mapOf("steeringWheelHeating" to "0"),
                requires = "#SteeringWheelHeat",
            ),
        ),
    )

    val leaveSafe = Scene(
        id = "leave",
        name = "安心离车",
        sub = "关窗、锁车、开哨兵一条链",
        steps = listOf(
            SceneStep("关车窗", ControlCmd.CloseWindow, waitMs = 3_000),
            SceneStep("锁车", ControlCmd.LockDoor, waitMs = 3_000),
            SceneStep("开启哨兵", ControlCmd.SetSentryMode, mapOf("sts" to "1")),
        ),
    )

    val all = listOf(summerCool, winterWarm, leaveSafe)

    fun byId(id: String): Scene? = all.firstOrNull { it.id == id }
}

/**
 * 编辑器里能选的步骤。
 *
 * 故意做成**固定模板**而不是让用户自己填参数：这套远控对参数很挑，
 * 温度必须整度、座椅关是 `0` 而车况是 `6`、方向盘加热 `0` 才是开。
 * 让用户自由填，等于把这些坑重新交回给用户。
 */
data class SceneAction(
    val key: String,
    val label: String,
    val cmd: ControlCmd?,
    val args: Map<String, String> = emptyMap(),
    /** 这一步之后建议等待多久（秒）。用户还能改。 */
    val defaultWaitSec: Int = 3,
    /** 需要哪个功能开关；空表示不限。 */
    val requires: String = "",
) {
    fun toStep(waitSec: Int): SceneStep =
        SceneStep(label = label, cmd = cmd, args = args, waitMs = waitSec * 1000L, requires = requires)
}

object SceneActions {
    private fun air(temp: Int) = SceneAction(
        key = "air$temp",
        label = "空调 $temp°",
        cmd = ControlCmd.OpenAir,
        args = mapOf("temperature" to temp.toString()),
        defaultWaitSec = 3,
    )

    private fun seat(zone: String, zoneLabel: String, level: Int, vent: Boolean) = SceneAction(
        key = (if (vent) "vent" else "heat") + zone + level,
        label = "$zoneLabel${if (vent) "通风" else "加热"} $level 档",
        cmd = if (vent) ControlCmd.SeatVentilation else ControlCmd.SeatHeating,
        args = mapOf("${zone}SeatStatus" to level.toString()),
    )

    val all: List<SceneAction> = buildList {
        add(SceneAction("lock", "锁车", ControlCmd.LockDoor))
        add(SceneAction("unlock", "解锁", ControlCmd.UnLockDoor))
        add(SceneAction("closeWindow", "关车窗", ControlCmd.CloseWindow))
        add(SceneAction("openWindow", "开车窗", ControlCmd.OpenWindow, defaultWaitSec = 30))
        add(SceneAction("slit", "车窗留缝", ControlCmd.WindowSlit, requires = "#WindowSeamsBtn"))
        add(SceneAction("closeTrunk", "关尾门", ControlCmd.CloseTrunk))
        add(SceneAction("openTrunk", "开尾门", ControlCmd.OpenTrunk))
        (18..32).forEach { add(air(it)) }
        add(SceneAction("closeAir", "关空调", ControlCmd.CloseAir))
        // 下面三条的取值方向以 `ClimateScreen` 为准，那条链路是实车点通过的。
        // 场景是「一键设成这样」，所以一律发**开**，不做按当前状态取反的 toggle。
        add(
            SceneAction(
                "frontDefrost",
                "前除霜",
                ControlCmd.OpenAir,
                // `frontDefrostStatus` 开→2、关→1，且这条不带温度。曾经这里写 1，
                // 名字叫「前除霜」实际发的是关。
                mapOf("frontDefrostStatus" to "2"),
                requires = "#frontDefrost",
            ),
        )
        add(
            SceneAction(
                "rearDefrost",
                "后除霜",
                ControlCmd.RearDefrostCtl,
                // `openOrClose` 开→1、关→0。曾经这里写 0，同样是把开写成了关。
                mapOf("openOrClose" to "1"),
                requires = "#rearDefrost",
            ),
        )
        add(
            SceneAction(
                "purifier",
                "空气净化",
                ControlCmd.OpenClosePurifier,
                // 参数名是 `airPurifierStatus`，不是 `openOrClose`——写错的键会被原样当表单字段
                // 发出去，车端收不到该收的那个。值 0=开、1=关，反直觉但实测如此。
                mapOf("airPurifierStatus" to IovSignals.Purifier.ON.toString()),
            ),
        )
        (1..3).forEach { add(seat("lf", "主驾", it, vent = false)) }
        (1..3).forEach { add(seat("rf", "副驾", it, vent = false)) }
        (1..3).forEach { add(seat("lf", "主驾", it, vent = true)) }
        (1..3).forEach { add(seat("rf", "副驾", it, vent = true)) }
        add(
            SceneAction(
                "wheelHeat",
                "方向盘加热",
                ControlCmd.SteeringWheelHeating,
                // `steeringWheelHeating` 是 0=开、1=关。
                mapOf("steeringWheelHeating" to "0"),
                requires = "#SteeringWheelHeat",
            ),
        )
        add(SceneAction("sentryOn", "开启哨兵", ControlCmd.SetSentryMode, mapOf("sts" to "1")))
        add(SceneAction("sentryOff", "关闭哨兵", ControlCmd.SetSentryMode, mapOf("sts" to "0")))
        add(SceneAction("find", "寻车", ControlCmd.RemoteSearchCar))
        add(SceneAction("flash", "闪灯", ControlCmd.FlashLight))
        add(SceneAction("whistle", "鸣笛", ControlCmd.Whistle))
        add(SceneAction("wait", "只等待", null, defaultWaitSec = 10))
    }

    fun byKey(key: String): SceneAction? = all.firstOrNull { it.key == key }

    /** 按本车功能开关过滤，本车没有的能力不出现在编辑器里。 */
    fun available(features: CarFeatures): List<SceneAction> = all.filter {
        it.requires.isBlank() || features.flags[it.requires] != false
    }
}

/** 自定义场景的一步：只记模板 key 和等待时间，参数由模板决定。 */
data class CustomStep(val actionKey: String, val waitSec: Int)

/**
 * 展开成可判定的一步。编辑器要拿它跑 [SceneGuard.simulate]。
 * 模板认不出来（存过的 key 后来被删了）就退化成一个纯等待步，不要凭空造指令。
 */
fun CustomStep.toSceneStep(): SceneStep =
    SceneActions.byKey(actionKey)?.toStep(waitSec)
        ?: SceneStep(label = actionKey, waitMs = waitSec * 1000L)

data class CustomScene(
    val id: String,
    val name: String,
    val steps: List<CustomStep>,
) {
    fun toScene(): Scene = Scene(
        id = id,
        name = name,
        sub = steps.mapNotNull { SceneActions.byKey(it.actionKey)?.label }.joinToString(" → ").ifBlank { "空场景" },
        steps = steps.mapNotNull { s ->
            SceneActions.byKey(s.actionKey)?.toStep(s.waitSec)
        },
    )

    /** `id|名称|key:秒,key:秒`。名称里的分隔符会被清掉，避免存坏。 */
    fun serialize(): String = listOf(
        id,
        name.replace('|', ' ').replace('\n', ' '),
        steps.joinToString(",") { "${it.actionKey}:${it.waitSec}" },
    ).joinToString("|")

    companion object {
        fun parse(raw: String): CustomScene? {
            val parts = raw.split('|')
            if (parts.size < 3) return null
            val steps = parts[2].split(',').mapNotNull { chunk ->
                if (chunk.isBlank()) return@mapNotNull null
                val key = chunk.substringBefore(':')
                val sec = chunk.substringAfter(':', "3").toIntOrNull() ?: 3
                if (SceneActions.byKey(key) == null) null else CustomStep(key, sec.coerceIn(0, 300))
            }
            if (parts[0].isBlank()) return null
            return CustomScene(parts[0], parts[1].ifBlank { "自定义场景" }, steps)
        }
    }
}
