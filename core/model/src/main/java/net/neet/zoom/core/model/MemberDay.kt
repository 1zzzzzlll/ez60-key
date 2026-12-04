package net.neet.zoom.core.model

/**
 * 社区「悦马星空会员日丨第 N 期」。活动详情没有 SKU，海报就是官方给的商品页。
 */
data class MemberDayItem(
    val id: String,
    val title: String,
    val bannerUrl: String = "",
    val posterUrl: String = "",
    val startTime: String = "",
    val endTime: String = "",
    val registerStatus: String = "",
    val registerNum: Int = 0,
    val entered: Boolean = false,
    val canEnter: Boolean = false,
) {
    val period: Int?
        get() = PERIOD.find(title)?.groupValues?.get(1)?.toIntOrNull()

    val periodLabel: String
        get() = period?.let { "第 $it 期" }.orEmpty()

    val dateLine: String
        get() = when {
            startTime.isNotBlank() && endTime.isNotBlank() -> "$startTime – $endTime"
            startTime.isNotBlank() -> startTime
            else -> ""
        }

    val imageUrl: String
        get() = posterUrl.ifBlank { bannerUrl }

    val enrollEnded: Boolean
        get() = registerStatus.contains("结束")

    val enrollPending: Boolean
        get() = registerStatus.contains("未开始")

    companion object {
        val PERIOD = Regex("""第\s*(\d+)\s*期""")
        val TITLE = Regex("""会员日.*第\s*\d+\s*期|第\s*\d+\s*期.*会员日""")

        fun isMemberDayTitle(title: String): Boolean = TITLE.containsMatchIn(title)
    }
}

/** 本地记下的最新一期，给「我的」页和后台探测用。 */
data class MemberDayWatch(
    val period: Int = 0,
    val id: String = "",
    val title: String = "",
    val canEnter: Boolean = false,
    val entered: Boolean = false,
    val enrollPending: Boolean = false,
    val enrollEnded: Boolean = false,
) {
    val line: String
        get() = when {
            period <= 0 -> ""
            canEnter && !entered -> "第 $period 期可报名"
            entered -> "第 $period 期已报名"
            enrollPending -> "第 $period 期未开始"
            else -> "最新第 $period 期"
        }

    val alertLine: String
        get() = when {
            period <= 0 -> ""
            canEnter && !entered -> "第 $period 期会员日可以报名了"
            enrollPending -> "第 $period 期会员日已上架"
            else -> "第 $period 期会员日"
        }
}

data class MemberDayProbe(
    val watch: MemberDayWatch,
    val alert: Boolean = false,
    /** App 在前台时弹窗，跟系统通知分开记，关掉通知栏也还能看到。 */
    val offer: Boolean = false,
)

data class EnrollField(
    val id: String,
    val fieldName: String,
    val jsonName: String,
    val value: String,
    val must: Boolean,
    val sourceType: Int,
    val nested: Boolean,
)
