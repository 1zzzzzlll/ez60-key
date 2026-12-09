package net.neet.zoom.ui.me

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.Color
import net.neet.zoom.core.designsystem.component.zoomClickable
import net.neet.zoom.core.designsystem.theme.num
import net.neet.zoom.ui.paint.PaintSwatch
import java.util.Locale
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import net.neet.zoom.core.designsystem.component.PillKind
import net.neet.zoom.core.designsystem.component.ZoomCard
import net.neet.zoom.core.designsystem.component.ZoomIcon
import net.neet.zoom.core.designsystem.component.ZoomListRow
import net.neet.zoom.core.designsystem.component.ZoomPageHeader
import net.neet.zoom.core.designsystem.component.ZoomPill
import net.neet.zoom.core.designsystem.component.zoomChip
import net.neet.zoom.core.designsystem.icon.ZoomIcons
import net.neet.zoom.core.designsystem.theme.ZoomTheme
import net.neet.zoom.core.designsystem.theme.ZoomType
import net.neet.zoom.core.model.PaintId
import net.neet.zoom.core.model.Session
import net.neet.zoom.core.model.SignKind

@Composable
fun MeScreen(
    session: Session?,
    paint: PaintId,
    sign: SignKind = SignKind.Hidden,
    memberDayLine: String = "",
    points: Long? = null,
    onHealth: () -> Unit,
    onManuals: () -> Unit,
    onNotify: () -> Unit,
    onSettings: () -> Unit,
    onWidget: () -> Unit,
    onOta: () -> Unit = {},
    onMemberDay: () -> Unit = {},
    onPaint: () -> Unit = {},
    updateTag: String = "",
    onOpenUpdate: () -> Unit = {},
) {
    val c = ZoomTheme.colors
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    // 悬浮标签栏占 64dp 高 + 12dp 下边距 = 76dp，底部留齐它，让版本号在卡片与标签栏之间严格上下居中。
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = ZoomTheme.dimens.pagePad,
            end = ZoomTheme.dimens.pagePad,
            bottom = 76.dp + navBottom,
        ),
    ) {
        item { ZoomPageHeader("我的") }
        item {
            ZoomCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RemoteAvatar(session?.avatarHttpUrl.orEmpty(), avatarInitial(session))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        BasicText(
                            session?.accountName ?: "未登录",
                            style = ZoomType.body.copy(color = c.text, fontWeight = FontWeight.SemiBold),
                        )
                        Spacer(Modifier.height(3.dp))
                        BasicText(
                            accountSubtitle(session),
                            style = ZoomType.caption.copy(color = c.text2),
                        )
                    }
                    if (points != null && session?.loggedIn == true) {
                        PointsPill(points)
                        Spacer(Modifier.width(6.dp))
                    }
                    val (pill, kind) = accountPill(session, sign)
                    ZoomPill(pill, kind)
                }
            }
        }
        item {
            Spacer(Modifier.height(12.dp))
            ZoomCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BoxIcon()
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        BasicText(session?.displayName ?: "爱车", style = ZoomType.body.copy(color = c.text, fontWeight = FontWeight.SemiBold))
                        Spacer(Modifier.height(3.dp))
                        BasicText(
                            session?.displaySeries?.ifBlank { null } ?: "车型未同步",
                            style = ZoomType.caption.copy(color = c.text2),
                        )
                    }
                    PaintChip(paint, onPaint)
                }
            }
        }
        item {
            Spacer(Modifier.height(12.dp))
            ZoomCard(padding = PaddingValues(12.dp)) {
                ZoomListRow("车辆健康", "报警位 · 故障码 · 胎压 · 电池组", ZoomIcons.Batt, divider = false, onClick = onHealth)
                ZoomListRow(
                    "会员日",
                    memberDayLine.ifBlank { "看海报 · 报名 · 日历提醒" },
                    ZoomIcons.Calendar,
                    onClick = onMemberDay,
                )
                ZoomListRow("系统升级", "车机 OTA 版本与进度", ZoomIcons.Ota, onClick = onOta)
                ZoomListRow("驾驶指南", "用车手册，备查", ZoomIcons.Book, onClick = onManuals)
                ZoomListRow("提醒", "规则与历史", ZoomIcons.Bell, onClick = onNotify)
                ZoomListRow("桌面小组件", "电量 · 油电续航 · 自定义按钮", ZoomIcons.Grid, onClick = onWidget)
                if (updateTag.isNotBlank()) {
                    ZoomListRow(
                        title = "应用更新",
                        subtitle = "发现新版本 $updateTag · 点击查看更新内容并升级",
                        icon = ZoomIcons.Ota,
                        trailing = {
                            ZoomPill("新版本", PillKind.Accent)
                            Spacer(Modifier.width(6.dp))
                        },
                        onClick = onOpenUpdate,
                    )
                }
                ZoomListRow("设置", "外观 · 车漆", ZoomIcons.Gear, onClick = onSettings)
            }
        }
        item {
            CreditsFooter()
        }
    }
}

/** 昵称有就取首字，只有手机号时别拿「1」当头像。 */
private fun avatarInitial(session: Session?): String {
    val nick = session?.nickname?.trim().orEmpty()
    return if (nick.isNotEmpty()) nick.take(1) else "我"
}

/** 登录态已经由整页能不能用说明了，这个位置留给每天会变的签到。 */
private fun accountPill(session: Session?, sign: SignKind): Pair<String, PillKind> = when {
    session?.loggedIn != true -> "未登录" to PillKind.Neutral
    sign == SignKind.Signed -> "已签到" to PillKind.Accent
    sign == SignKind.Checking -> "签到中" to PillKind.Neutral
    sign == SignKind.Failed -> "签到失败" to PillKind.Attn
    else -> "已登录" to PillKind.Neutral
}

private fun accountSubtitle(session: Session?): String = when {
    session == null || !session.loggedIn -> "登录后可远程控车"
    session.nickname.isNotBlank() && session.maskedMobile.isNotBlank() -> session.maskedMobile
    session.vin.isNotBlank() -> "VIN 尾号 ${session.vin.takeLast(6)}"
    else -> "账号已绑定"
}

@Composable
private fun BoxIcon() {
    val c = ZoomTheme.colors
    Box(
        Modifier
            .size(46.dp)
            .zoomChip(c, 15.dp),
        contentAlignment = Alignment.Center,
    ) {
        ZoomIcon(ZoomIcons.Car, Modifier.size(25.dp), c.ink)
    }
}

/** 积分只给一个数，金色和签到胶囊区分开；不跟主题色走，积分在哪都是金色。 */
@Composable
private fun PointsPill(points: Long) {
    Row(
        Modifier
            .height(30.dp)
            .clip(CircleShape)
            .background(PointsGold.copy(alpha = 0.15f))
            .padding(start = 9.dp, end = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ZoomIcon(ZoomIcons.Coin, Modifier.size(15.dp), PointsGold)
        Spacer(Modifier.width(5.dp))
        BasicText(
            "%,d".format(Locale.ROOT, points),
            style = ZoomType.subhead.num().copy(color = PointsGold, fontWeight = FontWeight.SemiBold),
        )
    }
}

/** 车漆胶囊：点开就是首页长按车图那张「车漆主题」，选完即关。 */
@Composable
private fun PaintChip(paint: PaintId, onClick: () -> Unit) {
    val c = ZoomTheme.colors
    Row(
        Modifier
            .height(30.dp)
            .zoomClickable(scale = 0.95f, onClick = onClick)
            .clip(CircleShape)
            .background(c.accentSoft)
            .padding(start = 5.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PaintSwatch(paint, Modifier.size(20.dp))
        Spacer(Modifier.width(6.dp))
        BasicText(
            paint.displayName,
            maxLines = 1,
            style = ZoomType.subhead.copy(color = c.ink, fontWeight = FontWeight.Medium),
        )
    }
}

private val PointsGold = Color(0xFFE7A41F)
