package net.neet.zoom.wear.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
internal fun Keypad(onDigit: (Char) -> Unit, onDelete: () -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        listOf("123", "456", "789").forEach { row ->
            KeypadRow {
                row.forEach { digit ->
                    WatchButton(digit.toString(), { onDigit(digit) }, Modifier.weight(1f).padding(2.dp), primary = false)
                }
            }
        }
        KeypadRow {
            Spacer(Modifier.weight(1f))
            WatchButton("0", { onDigit('0') }, Modifier.weight(1f).padding(2.dp), primary = false)
            WatchButton("删除", onDelete, Modifier.weight(1f).padding(2.dp), primary = false)
        }
    }
}

@Composable
internal fun CodeEntry(submitLabel: String, onDone: (String) -> Unit, resetKey: String, enabled: Boolean = true) {
    var code by remember(resetKey) { mutableStateOf("") }
    Column(Modifier.fillMaxWidth()) {
        WatchText(if (code.isEmpty()) "请输入 6 位数字" else "•".repeat(code.length))
        Keypad(
            onDigit = { if (code.length < 6) code += it },
            onDelete = { code = code.dropLast(1) },
        )
        WatchButton(submitLabel, { onDone(code) }, enabled = enabled && code.length == 6)
    }
}

@Composable
private fun KeypadRow(content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) { content() }
}
