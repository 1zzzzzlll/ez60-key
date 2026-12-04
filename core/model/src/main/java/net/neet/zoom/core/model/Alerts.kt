package net.neet.zoom.core.model

enum class AlertRule(val label: String, val desc: String, val target: AlertTarget) {
    LockedWithWindowOpen("锁车未关窗", "锁上后车窗/遮阳帘还开着就提醒", AlertTarget.Home),
    ChargeDone("充电完成", "充电结束后提醒", AlertTarget.Energy),
    GunUnplugged("充电枪已拔出", "插枪状态消失时提醒", AlertTarget.Energy),
    LowBattery("低电量", "SOC 掉到 20% 以下", AlertTarget.Energy),
    LeftUnlocked("离车未锁", "熄火后主驾门锁仍是未锁", AlertTarget.Home),
    SentryTriggered("哨兵意外退出", "锁车停放时哨兵自己关了", AlertTarget.Guard),
}

/** 点提醒（通知栏或提醒页）落到哪一页。 */
enum class AlertTarget { Home, Energy, Guard }

data class AlertItem(
    val rule: AlertRule,
    val title: String,
    val body: String,
    val at: String = "",
)

/**
 * 只在**状态发生跳变**的那一次报，不按当前状态反复报。
 * 判定用的字段语义全部沿用已核实的那套：门锁 0=锁，车窗 1=开，
 * 充电看 `batteryChargeStatus` 而不是 `chargeStatus`。
 *
 * [gapMs] 是 [prev] 那份车况拉到现在隔了多久。App 退后台时轮询常被系统掐网，
 * 一隔几十分钟，两份车况之间可能开过一趟车——这时的「跳变」不是刚发生的事。
 */
fun evaluateAlerts(prev: VehicleSnapshot, next: VehicleSnapshot, gapMs: Long = 0L): List<AlertItem> {
    // 首帧没有可比状态，先不报，否则一打开 App 就是一串提醒。
    if (prev.stale || next.stale) return emptyList()
    val out = mutableListOf<AlertItem>()

    if (!prev.doorsLocked && next.doorsLocked && (next.windowsOpen || next.sunroofOpen)) {
        val what = listOfNotNull(
            "车窗".takeIf { next.windowsOpen },
            "遮阳帘".takeIf { next.sunroofOpen },
        ).joinToString("和")
        out += AlertItem(AlertRule.LockedWithWindowOpen, "锁车了但${what}还开着", "位置：${next.address}")
    }

    if (prev.charging && !next.charging) {
        out += AlertItem(
            AlertRule.ChargeDone,
            if (next.socDsp >= 95) "充电完成" else "充电已停止",
            "当前电量 ${next.socDsp}% · 续航 ${next.remainedPowerMile} km",
        )
    }

    if (prev.gunConnected && !next.gunConnected) {
        out += AlertItem(AlertRule.GunUnplugged, "充电枪已拔出", "当前电量 ${next.socDsp}%")
    }

    if (prev.socDsp >= LOW_SOC && next.socDsp in 1 until LOW_SOC) {
        out += AlertItem(AlertRule.LowBattery, "电量低于 $LOW_SOC%", "剩余 ${next.socDsp}% · 续航 ${next.remainedPowerMile} km")
    }

    // 熄火那一刻门还没锁。engineStatus 只在这里当「刚停车」用，不做别的推断。
    if (prev.engineStatus == 1 && next.engineStatus != 1 && !next.doorsLocked) {
        out += AlertItem(AlertRule.LeftUnlocked, "车已熄火但没锁", "位置：${next.address}")
    }

    // 本车上电开走时会自己退出哨兵，那不是意外。只认停着、锁着、前后两次轮询紧挨着的那一下。
    if (prev.sentry == 1 && next.sentry != 1 && next.sentryFromCloud &&
        prev.doorsLocked && next.doorsLocked && !next.poweredOn && !next.moving &&
        gapMs <= SENTRY_GAP_MS
    ) {
        out += AlertItem(AlertRule.SentryTriggered, "哨兵退出了", "车还锁着，哨兵却关了。如需继续守护请重新开启")
    }

    return out
}

/**
 * 已经发出去的提醒，哪些在 [now] 这份车况下已经过时、该从通知栏撤掉。
 * 没有推送，只能靠轮询发现「事情已经好了」，所以每次拉到车况都要过一遍。
 */
fun resolvedAlerts(now: VehicleSnapshot): Set<AlertRule> {
    if (now.stale) return emptySet()
    return AlertRule.entries.filterTo(mutableSetOf()) { rule ->
        when (rule) {
            AlertRule.LockedWithWindowOpen -> !now.doorsLocked || (!now.windowsOpen && !now.sunroofOpen)
            AlertRule.ChargeDone -> now.charging || !now.gunConnected
            AlertRule.GunUnplugged -> now.gunConnected
            AlertRule.LowBattery -> now.socDsp >= LOW_SOC || now.charging
            // 不能用 poweredOn：熄火后 ACC 还会亮一会儿，这条刚报出来就会被自己撤掉。
            AlertRule.LeftUnlocked -> now.doorsLocked || now.engineStatus == 1
            // 人回到车边解了锁，这条就没意义了。
            AlertRule.SentryTriggered -> now.sentry == 1 || !now.doorsLocked || now.poweredOn
        }
    }
}

private const val LOW_SOC = 20

/** 后台轮询 30 秒一次，留够几次失败的余量。 */
private const val SENTRY_GAP_MS = 3 * 60 * 1000L
