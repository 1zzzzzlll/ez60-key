package net.neet.zoom.ui.scene

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import net.neet.zoom.core.blekey.BleLinkState
import net.neet.zoom.core.blekey.nearCar
import net.neet.zoom.core.designsystem.component.PillKind
import net.neet.zoom.core.designsystem.component.ZoomButton
import net.neet.zoom.core.designsystem.component.ZoomButtonStyle
import net.neet.zoom.core.designsystem.component.ZoomCard
import net.neet.zoom.core.designsystem.component.ZoomIcon
import net.neet.zoom.core.designsystem.component.ZoomListRow
import net.neet.zoom.core.designsystem.component.ZoomPageHeader
import net.neet.zoom.core.designsystem.component.ZoomPill
import net.neet.zoom.core.designsystem.component.ZoomSection
import net.neet.zoom.core.designsystem.component.zoomChip
import net.neet.zoom.core.designsystem.component.zoomPanePadding
import net.neet.zoom.core.designsystem.icon.ZoomIcons
import net.neet.zoom.core.designsystem.theme.ZoomTheme
import net.neet.zoom.core.designsystem.theme.ZoomType
import net.neet.zoom.core.model.ConfirmLevel
import net.neet.zoom.core.model.CustomScene
import net.neet.zoom.core.model.Scene
import net.neet.zoom.core.model.SceneRun
import net.neet.zoom.core.model.Scenes

@Composable
fun SceneScreen(
    ble: BleLinkState,
    sentryOn: Boolean,
    sceneRun: SceneRun?,
    onGuard: () -> Unit,
    onRunScene: (Scene) -> Unit,
    onCancelScene: () -> Unit,
    onToast: (String) -> Unit,
    custom: List<CustomScene> = emptyList(),
    onNewScene: () -> Unit = {},
    onEditScene: (String) -> Unit = {},
) {
    val c = ZoomTheme.colors
    LazyColumn(Modifier.fillMaxSize(), contentPadding = zoomPanePadding()) {
        item { ZoomPageHeader("场景", "把多条指令编排成一条链，一键完成") }
        item {
            ZoomCard(padding = PaddingValues(12.dp)) {
                ZoomListRow(
                    "停车守卫",
                    (if (sentryOn) "哨兵守护中" else "哨兵已关闭") + " · 寻车与鸣笛",
                    ZoomIcons.Shield,
                    divider = false,
                    onClick = onGuard,
                )
            }
        }
        item { ZoomSection("一键场景") }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Scenes.all.forEach { scene ->
                    SceneCard(
                        scene = scene,
                        icon = if (scene.id == "leave") ZoomIcons.Shield else ZoomIcons.Ac,
                        run = sceneRun?.takeIf { it.sceneId == scene.id },
                        onRun = { onRunScene(scene) },
                        onCancel = onCancelScene,
                    )
                }
            }
        }
        if (custom.isNotEmpty()) {
            item { ZoomSection("我的场景") }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    custom.forEach { cs ->
                        val scene = cs.toScene()
                        SceneCard(
                            scene = scene,
                            icon = ZoomIcons.Scene,
                            run = sceneRun?.takeIf { it.sceneId == scene.id },
                            onRun = { onRunScene(scene) },
                            onCancel = onCancelScene,
                            onEdit = { onEditScene(cs.id) },
                        )
                    }
                }
            }
        }
        item { ZoomSection("更多") }
        item {
            ZoomCard(padding = PaddingValues(12.dp)) {
                ZoomListRow("新建场景", "自己编排指令与延时", ZoomIcons.Plus, divider = false, onClick = onNewScene)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SceneCard(
    scene: Scene,
    icon: ImageVector,
    run: SceneRun?,
    onRun: () -> Unit,
    onCancel: () -> Unit,
    onEdit: (() -> Unit)? = null,
) {
    val c = ZoomTheme.colors
    val running = run != null && !run.done && !run.failed
    // 场景本身是用户自己编的，但里面只要有一条会把车物理打开的指令，
    // 执行按钮就跟着升到长按——不然「开车窗」被包进场景就成了单击可达。
    //
    // 这里刻意用原始 `level`，不走 `confirmVia` 那套近场降级：一条链要连着下发好几秒，
    // 「安心离车」这种本来就是边走边跑的，按下的时候在车边不代表跑完还在。
    // 而且场景一天按不了几次，那 0.8 秒换的是一整串操作的确认，很划算。
    val opensCar = scene.steps.any { it.cmd?.level == ConfirmLevel.Hold }
    ZoomCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BoxIcon(icon)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                BasicText(scene.name, style = ZoomType.body.copy(color = c.text, fontWeight = FontWeight.SemiBold))
                Spacer(Modifier.height(3.dp))
                BasicText(
                    when {
                        run == null -> scene.sub
                        // 预检就拦住了，`blockedReason` 本身已经是一句完整的话。
                        run.blockedReason.isNotBlank() -> run.blockedReason
                        run.failed -> "第 ${run.index + 1} 步「${run.label}」失败"
                        // 完成态的 label 是执行链写好的：可能是「完成」「正在核对车况」
                        // 或者「已下发，但…的车况没跟上」。
                        run.done -> run.label.ifBlank { "已完成" }
                        else -> "第 ${run.index + 1}/${run.total} 步 · ${run.label}"
                    },
                    style = ZoomType.caption.copy(
                        color = when {
                            run == null -> c.text2
                            run.failed -> c.alert
                            run.unverified.isNotEmpty() -> c.attn
                            else -> c.text2
                        },
                    ),
                )
            }
            if (running) {
                ZoomButton("中止", onCancel, style = ZoomButtonStyle.Secondary, small = true)
            } else {
                if (onEdit != null) {
                    ZoomButton("编辑", onEdit, style = ZoomButtonStyle.Secondary, small = true)
                    Spacer(Modifier.width(8.dp))
                }
                ZoomButton(
                    if (opensCar) "长按执行" else "执行",
                    onRun,
                    style = ZoomButtonStyle.Primary,
                    small = true,
                    holdMillis = if (opensCar) 800 else 0,
                    holdText = "按住…",
                )
            }
        }
        FlowRow(
            Modifier.padding(top = 13.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            scene.steps.forEachIndexed { i, step ->
                if (i > 0) ZoomIcon(ZoomIcons.Chev, Modifier.size(10.dp), c.text3)
                val waitText = if (step.waitMs >= 10_000) "${step.label} → 等 ${step.waitMs / 1000} 秒" else step.label
                ZoomPill(
                    when {
                        run == null -> waitText
                        i in run.unverified -> "${step.label} · 未跟上"
                        i in run.skipped -> "${step.label} · 跳过"
                        else -> waitText
                    },
                    kind = when {
                        run == null -> PillKind.Neutral
                        i in run.unverified -> PillKind.Attn
                        i in run.skipped -> PillKind.Neutral
                        run.failed && i == run.index -> PillKind.Alert
                        i in run.risky -> PillKind.Attn
                        !run.done && i == run.index -> PillKind.Accent
                        else -> PillKind.Neutral
                    },
                )
            }
        }
    }
}

@Composable
private fun BoxIcon(icon: ImageVector) {
    val c = ZoomTheme.colors
    Box(
        Modifier
            .size(38.dp)
            .zoomChip(c, 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        ZoomIcon(icon, Modifier.size(18.dp), c.ink)
    }
}
