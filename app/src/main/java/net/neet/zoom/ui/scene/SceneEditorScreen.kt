package net.neet.zoom.ui.scene

import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import net.neet.zoom.core.designsystem.component.ZoomButton
import net.neet.zoom.core.designsystem.component.ZoomButtonStyle
import net.neet.zoom.core.designsystem.component.ZoomCard
import net.neet.zoom.core.designsystem.component.ZoomDialog
import net.neet.zoom.core.designsystem.component.ZoomIcon
import net.neet.zoom.core.designsystem.component.ZoomInput
import net.neet.zoom.core.designsystem.component.ZoomListRow
import net.neet.zoom.core.designsystem.component.ZoomNavBar
import net.neet.zoom.core.designsystem.component.ZoomSection
import net.neet.zoom.core.designsystem.component.zoomChip
import net.neet.zoom.core.designsystem.component.zoomPanePadding
import net.neet.zoom.core.designsystem.icon.ZoomIcons
import net.neet.zoom.core.designsystem.theme.ZoomTheme
import net.neet.zoom.core.designsystem.theme.ZoomType
import net.neet.zoom.core.model.CarFeatures
import net.neet.zoom.core.model.CustomScene
import net.neet.zoom.core.model.CustomStep
import net.neet.zoom.core.model.SceneAction
import net.neet.zoom.core.model.SceneActions
import net.neet.zoom.core.model.SceneGuard
import net.neet.zoom.core.model.VehicleSnapshot
import net.neet.zoom.core.model.Verdict
import net.neet.zoom.core.model.toSceneStep

/**
 * 步骤只能从模板库里挑，等待时间可调。
 * 这些指令的参数坑（温度整度、座椅关发 0、方向盘 0 是开）都封在模板里了，
 * 用户改不到，也就踩不到。
 *
 * 参数封住了，**组合**还是能编出不可能的链。所以这里对着当前车况实时跑一遍
 * [SceneGuard.simulate]：每一步标出它的处境，候选动作里本车没有的直接置灰。
 * 判定和执行链共用同一份规则，编辑器上说得通的，执行时就不会自相矛盾。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SceneEditorScreen(
    initial: CustomScene?,
    features: CarFeatures,
    vehicle: VehicleSnapshot,
    onBack: () -> Unit,
    onSave: (CustomScene) -> Unit,
    onDelete: ((String) -> Unit)? = null,
    onToast: (String) -> Unit = {},
) {
    val c = ZoomTheme.colors
    var name by remember { mutableStateOf(initial?.name.orEmpty()) }
    val steps = remember { (initial?.steps ?: emptyList()).toMutableStateList() }
    var picker by remember { mutableStateOf(false) }
    var editingAt by remember { mutableStateOf(-1) }
    val actions = remember(features) { SceneActions.available(features) }

    val sceneSteps = steps.map { it.toSceneStep() }
    val verdicts = SceneGuard.simulate(sceneSteps, vehicle, features)

    Column(Modifier.fillMaxSize()) {
        ZoomNavBar(if (initial == null) "新建场景" else "编辑场景", onBack)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = zoomPanePadding(tabs = false)) {
            item {
                ZoomCard {
                    ZoomInput(name, { name = it }, "场景名称", modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(10.dp))
                    BasicText(
                        "场景按顺序一步一步下发，每步等回执再走下一步。任一步失败就停在那里，不会继续。\n" +
                            "下面的提示是拿当前车况推的，车况最多滞后十几秒，只做参考。",
                        style = ZoomType.caption.copy(color = c.text3),
                    )
                }
            }
            item { ZoomSection("步骤", "添加", { picker = true }) }
            if (steps.isEmpty()) {
                item {
                    ZoomCard {
                        BasicText("还没有步骤，点右上「添加」开始编排", style = ZoomType.subhead.copy(color = c.text2))
                    }
                }
            } else {
                itemsIndexed(steps) { i, step ->
                    val action = SceneActions.byKey(step.actionKey)
                    StepRow(
                        index = i,
                        label = action?.label ?: step.actionKey,
                        waitSec = step.waitSec,
                        isLast = i == steps.lastIndex,
                        verdict = verdicts.getOrNull(i),
                        onUp = { if (i > 0) steps.add(i - 1, steps.removeAt(i)) },
                        onDown = { if (i < steps.lastIndex) steps.add(i + 1, steps.removeAt(i)) },
                        onRemove = { steps.removeAt(i) },
                        onWait = { editingAt = i },
                    )
                    Spacer(Modifier.height(8.dp))
                }
            }
            item {
                Spacer(Modifier.height(10.dp))
                ZoomButton(
                    "保存场景",
                    onClick = {
                        val blocked = SceneGuard.firstBlocked(verdicts)
                        when {
                            name.isBlank() -> onToast("给场景起个名字")
                            steps.isEmpty() -> onToast("至少加一步")
                            // 硬拦只有一种来源：本车没这个功能。存下来也永远跑不过。
                            blocked >= 0 -> onToast(
                                "第 ${blocked + 1} 步${verdicts[blocked].reason}，删掉再存",
                            )
                            else -> onSave(
                                CustomScene(
                                    id = initial?.id ?: "",
                                    name = name.trim(),
                                    steps = steps.toList(),
                                ),
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (initial != null && onDelete != null) {
                    Spacer(Modifier.height(10.dp))
                    ZoomButton(
                        "删除场景",
                        onClick = { onDelete(initial.id) },
                        modifier = Modifier.fillMaxWidth(),
                        style = ZoomButtonStyle.Secondary,
                    )
                }
            }
        }
    }

    if (picker) {
        ActionPicker(
            actions = actions,
            // 候选动作要在「已编排的这些步骤都跑完之后」的车况上判，
            // 不是在当前车况上判。这样「锁车」后面接「开哨兵」才不会被说成没锁车。
            verdictOf = { action ->
                SceneGuard.simulate(sceneSteps + action.toStep(action.defaultWaitSec), vehicle, features)
                    .lastOrNull()
                    ?: Verdict.Ok
            },
            onDismiss = { picker = false },
            onPick = { a ->
                picker = false
                steps += CustomStep(a.key, a.defaultWaitSec)
            },
        )
    }
    if (editingAt in steps.indices) {
        val at = editingAt
        WaitDialog(
            current = steps[at].waitSec,
            onDismiss = { editingAt = -1 },
            onPick = { sec ->
                steps[at] = steps[at].copy(waitSec = sec)
                editingAt = -1
            },
        )
    }
}

@Composable
private fun StepRow(
    index: Int,
    label: String,
    waitSec: Int,
    isLast: Boolean,
    verdict: Verdict?,
    onUp: () -> Unit,
    onDown: () -> Unit,
    onRemove: () -> Unit,
    onWait: () -> Unit,
) {
    val c = ZoomTheme.colors
    ZoomCard(padding = PaddingValues(14.dp, 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(26.dp).zoomChip(c, 9.dp), contentAlignment = Alignment.Center) {
                BasicText("${index + 1}", style = ZoomType.subhead.copy(color = c.text2))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                BasicText(
                    label,
                    style = ZoomType.body.copy(
                        color = if (verdict?.hardStop == true) c.text3 else c.text,
                        fontWeight = FontWeight.Medium,
                    ),
                )
                Spacer(Modifier.height(2.dp))
                Box(Modifier.clickable(onClick = onWait)) {
                    BasicText(
                        if (isLast) "这一步之后结束" else "之后等 $waitSec 秒",
                        style = ZoomType.caption.copy(color = c.ink),
                    )
                }
                verdict?.takeIf { it.reason.isNotBlank() }?.let { v ->
                    Spacer(Modifier.height(3.dp))
                    BasicText(
                        v.reason,
                        style = ZoomType.caption.copy(color = verdictColor(v)),
                    )
                }
            }
            // 项目图标集里没有上下箭头，直接用字符，比塞两个新矢量图省事。
            TextBtn("↑", onUp)
            Spacer(Modifier.width(6.dp))
            TextBtn("↓", onDown)
            Spacer(Modifier.width(6.dp))
            IconBtn(ZoomIcons.Close, onRemove)
        }
    }
}

@Composable
private fun verdictColor(v: Verdict) = ZoomTheme.colors.let { c ->
    when {
        v.hardStop -> c.alert
        v.warn -> c.attn
        else -> c.text3
    }
}

@Composable
private fun TextBtn(text: String, onClick: () -> Unit) {
    val c = ZoomTheme.colors
    Box(
        Modifier
            .size(30.dp)
            .zoomChip(c, 10.dp)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(text, style = ZoomType.body.copy(color = c.text2))
    }
}

@Composable
private fun IconBtn(icon: ImageVector, onClick: () -> Unit) {
    val c = ZoomTheme.colors
    Box(
        Modifier
            .size(30.dp)
            .zoomChip(c, 10.dp)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        ZoomIcon(icon, Modifier.size(14.dp), c.text2)
    }
}

/**
 * 候选动作的判定是「加在末尾之后」的结果，所以「已经锁了车还想再锁一次」这种
 * 会被标成多余，而「前面锁了车再开哨兵」是正常的。
 * 硬拦（本车没这个功能）不可点；多余和可疑照旧能加，只是先把话说在前面。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ActionPicker(
    actions: List<SceneAction>,
    verdictOf: (SceneAction) -> Verdict,
    onDismiss: () -> Unit,
    onPick: (SceneAction) -> Unit,
) {
    val c = ZoomTheme.colors
    ZoomDialog(onDismiss = onDismiss) {
        BasicText("添加一步", style = ZoomType.headline.copy(color = c.text))
        Spacer(Modifier.height(6.dp))
        BasicText(
            "灰掉的本车用不了。带说明的仍然可以加，只是按现在的车况多半没作用。",
            style = ZoomType.caption.copy(color = c.text3),
        )
        Spacer(Modifier.height(14.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            actions.forEach { a ->
                val v = verdictOf(a)
                Column {
                    Box(
                        Modifier
                            .zoomChip(c)
                            .then(if (v.hardStop) Modifier else Modifier.clickable { onPick(a) })
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        BasicText(
                            a.label,
                            style = ZoomType.subhead.copy(
                                color = if (v.hardStop) c.text3 else c.text,
                            ),
                        )
                    }
                    if (v.reason.isNotBlank()) {
                        Spacer(Modifier.height(2.dp))
                        BasicText(
                            v.reason,
                            style = ZoomType.caption.copy(color = verdictColor(v)),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WaitDialog(current: Int, onDismiss: () -> Unit, onPick: (Int) -> Unit) {
    val c = ZoomTheme.colors
    val options = listOf(0, 3, 5, 10, 20, 30, 60, 120)
    ZoomDialog(onDismiss = onDismiss) {
        BasicText("这一步之后等多久", style = ZoomType.headline.copy(color = c.text))
        Spacer(Modifier.height(6.dp))
        BasicText(
            "车端执行需要时间。开窗排热这类动作要留够，否则下一步会在动作没做完时就下发。",
            style = ZoomType.caption.copy(color = c.text3),
        )
        Spacer(Modifier.height(10.dp))
        options.forEach { sec ->
            ZoomListRow(
                if (sec == 0) "不等待" else "$sec 秒",
                divider = sec != options.first(),
                trailing = {
                    if (sec == current) {
                        BasicText("当前", style = ZoomType.caption.copy(color = c.ink))
                    }
                },
                onClick = { onPick(sec) },
            )
        }
    }
}
