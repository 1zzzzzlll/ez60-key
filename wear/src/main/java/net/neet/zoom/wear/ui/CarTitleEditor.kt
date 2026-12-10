package net.neet.zoom.wear.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text

@Composable
internal fun CarTitleEditor(
    initialTitle: String,
    defaultTitle: String,
    onSave: (String) -> Unit,
    onCancel: () -> Unit,
) {
    var draft by rememberSaveable { mutableStateOf(initialTitle) }
    BackHandler(onBack = onCancel)
    WatchScreen(modifier = Modifier.imePadding()) {
        item { WatchText("编辑车名", size = WatchTextSize.Title) }
        item {
            val focus = remember { FocusRequester() }
            val colors = MaterialTheme.colorScheme
            val style = MaterialTheme.typography.bodyMedium.copy(textAlign = TextAlign.Center)
            BasicTextField(
                value = draft,
                onValueChange = { draft = it },
                modifier = Modifier
                    .fillMaxWidth(0.82f)
                    .focusRequester(focus)
                    .semantics { contentDescription = "自定义车名" },
                textStyle = style.copy(color = colors.onSurface),
                cursorBrush = SolidColor(colors.primary),
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { onSave(draft) }),
                decorationBox = { field ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 46.dp)
                            .background(colors.surfaceContainerHigh, RoundedCornerShape(16.dp))
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (draft.isEmpty()) {
                            Text(
                                text = defaultTitle,
                                style = style,
                                color = colors.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        field()
                    }
                },
            )
            LaunchedEffect(focus) { focus.requestFocus() }
        }
        item {
            WatchText("留空恢复默认名称", size = WatchTextSize.Small, color = watchMutedColor())
        }
        item {
            Row(Modifier.fillMaxWidth(0.82f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                WatchButton("取消", onCancel, modifier = Modifier.weight(1f), primary = false)
                WatchButton("保存", { onSave(draft) }, modifier = Modifier.weight(1f))
            }
        }
    }
}
