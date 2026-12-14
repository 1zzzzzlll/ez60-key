package net.neet.zoom.ui.trips

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import net.neet.zoom.core.designsystem.component.ZoomBottomSheet
import net.neet.zoom.core.designsystem.component.ZoomButton
import net.neet.zoom.core.designsystem.component.ZoomIcon
import net.neet.zoom.core.designsystem.component.zoomClickable
import net.neet.zoom.core.designsystem.icon.ZoomIcons
import net.neet.zoom.core.designsystem.theme.ZoomTheme
import net.neet.zoom.core.designsystem.theme.ZoomType
import net.neet.zoom.data.TripStore

/**
 * 月报顶部的一次性提示：数据是手机上推算的，不是车上读的。
 * 关掉就不再出现，说明本身随时能从右上角 ⓘ 打开。
 */
@Composable
internal fun ReportNote(onMore: () -> Unit, onClose: () -> Unit) {
    val c = ZoomTheme.colors
    val shape = RoundedCornerShape(ZoomTheme.dimens.rCard)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .clip(shape)
            .background(c.live.copy(alpha = 0.09f))
            .border(1.dp, c.live.copy(alpha = 0.22f), shape)
            .padding(start = 14.dp, top = 12.dp, end = 8.dp, bottom = 12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        ZoomIcon(ZoomIcons.Phone, Modifier.padding(top = 1.dp).size(18.dp), c.ink)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            BasicText(
                buildAnnotatedString {
                    append("月报由 zoom 在这台手机上记录，")
                    withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append("不是从车辆读取的") }
                    append("，可能有漏记。")
                },
                style = ZoomType.subhead.copy(color = c.text),
            )
            Spacer(Modifier.height(6.dp))
            BasicText(
                "怎么算的",
                modifier = Modifier.zoomClickable(onClick = onMore),
                style = ZoomType.subhead.copy(color = c.ink, fontWeight = FontWeight.SemiBold),
            )
        }
        Box(
            Modifier
                .size(28.dp)
                .zoomClickable(scale = 0.9f, onClick = onClose),
            contentAlignment = Alignment.Center,
        ) {
            ZoomIcon(ZoomIcons.Close, Modifier.size(16.dp), c.text3)
        }
    }
}

/** 「月报是怎么记出来的」。规则和 [TripStore] 的阈值同源，改阈值这里跟着变。 */
@Composable
internal fun ReportHowSheet(onDismiss: () -> Unit) {
    val c = ZoomTheme.colors
    val idleMin = TripStore.IDLE_MS / 60_000L
    ZoomBottomSheet(onDismiss = onDismiss) {
        BasicText("月报是怎么记出来的", style = ZoomType.title2.copy(color = c.text))
        Spacer(Modifier.height(6.dp))
        BasicText("车辆不提供行程数据，这页是 zoom 自己推算的", style = ZoomType.subhead.copy(color = c.text2))
        Spacer(Modifier.height(10.dp))
        Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
            HowItem(ZoomIcons.Phone, "只在 App 里记录", "zoom 每次拉取车况时，记一下当时的总里程和电量。不读取车辆的行程记录，也不上传。")
            HowItem(
                ZoomIcons.Odo,
                "总里程变多，就算在开车",
                "总里程增加或车速不为零时开始记录。下电后稍等车况补齐；连续 $idleMin 分钟没移动也会结束。不到 ${TripStore.MIN_KM} km 的挪车不计。",
            )
            HowItem(ZoomIcons.Eye, "没打开 App 的时候不记", "zoom 不在后台常驻，也不用定位。几趟之间都没打开过 App，就会合成一段；很久没打开，可能整段漏掉。")
            HowItem(ZoomIcons.Batt, "电耗是估算的", "用出发和停车时采到的电量算掉电，再乘以你填的电池容量；采样不完整时会有误差，插枪后的电量不算。")
            HowItem(ZoomIcons.Shield, "数据只存在这台手机", "卸载或清除数据后会清空，换手机不会同步。", divider = false)
        }
        Spacer(Modifier.height(14.dp))
        ZoomButton("知道了", onDismiss, Modifier.fillMaxWidth())
    }
}

@Composable
private fun HowItem(icon: ImageVector, title: String, body: String, divider: Boolean = true) {
    val c = ZoomTheme.colors
    Column {
        Row(Modifier.padding(vertical = 10.dp)) {
            Box(
                Modifier
                    .size(32.dp)
                    .clip(RoundedCornerShape(ZoomTheme.dimens.rXs))
                    .background(c.card2),
                contentAlignment = Alignment.Center,
            ) {
                ZoomIcon(icon, Modifier.size(18.dp), c.text)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                BasicText(title, style = ZoomType.body.copy(color = c.text, fontWeight = FontWeight.SemiBold))
                Spacer(Modifier.height(3.dp))
                BasicText(body, style = ZoomType.subhead.copy(color = c.text2))
            }
        }
        if (divider) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 44.dp)
                    .height(1.dp)
                    .background(c.line),
            )
        }
    }
}
