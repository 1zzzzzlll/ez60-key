package net.neet.zoom.core.designsystem.theme

import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import net.neet.zoom.core.designsystem.R

/** 数字字体。中文仍走系统字体；Manrope 只排数字和单位缩写。 */
@OptIn(ExperimentalTextApi::class)
val ZoomNumFamily: FontFamily = FontFamily(
    listOf(200, 300, 400, 500, 600, 700, 800).map { w ->
        Font(
            R.font.manrope,
            weight = FontWeight(w),
            variationSettings = FontVariation.Settings(FontVariation.weight(w)),
        )
    },
)

/**
 * 字号只有 8 级，页面里不再写死 fontSize。
 * 颜色不放在这里，由调用处按 text / text2 / text3 选。
 */
object ZoomType {
    val display = TextStyle(fontFamily = ZoomNumFamily, fontWeight = FontWeight.SemiBold, fontSize = 56.sp, lineHeight = 56.sp, letterSpacing = (-0.035).em, fontFeatureSettings = "tnum")
    val title1 = TextStyle(fontWeight = FontWeight.Bold, fontSize = 28.sp, lineHeight = 32.sp, letterSpacing = (-0.02).em)
    val title2 = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 25.sp, letterSpacing = (-0.01).em)
    val headline = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 17.sp, lineHeight = 22.sp)
    val body = TextStyle(fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 22.sp)
    val subhead = TextStyle(fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 18.sp)

    /** 首页车下那一行状态：比 [caption] 大一号，贴着车也读得清。 */
    val footnote = TextStyle(fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp)
    val caption = TextStyle(fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 15.sp, letterSpacing = 0.02.em)

    /** 首页续航：超细大字，只此一处。 */
    val hero = TextStyle(fontFamily = ZoomNumFamily, fontWeight = FontWeight.ExtraLight, fontSize = 88.sp, lineHeight = 81.sp, letterSpacing = (-0.045).em, fontFeatureSettings = "tnum")
}

/** 正文里的数字：同字号，换成等宽数字字体。 */
fun TextStyle.num(): TextStyle = copy(fontFamily = ZoomNumFamily, fontFeatureSettings = "tnum")
