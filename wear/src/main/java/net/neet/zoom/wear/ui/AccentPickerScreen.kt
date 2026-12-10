package net.neet.zoom.wear.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import net.neet.zoom.wear.data.AccentChoice
import net.neet.zoom.wear.data.WatchAccentColour

@Composable
internal fun AccentPickerScreen(state: WatchUiState, vm: WatchViewModel) {
    val current = state.accentChoice
    val dark = watchIsDark(state.theme)
    WatchScreen {
        item { WatchText("主题色", size = WatchTextSize.Title) }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                WatchTile(
                    label = "跟随手机",
                    onClick = { vm.chooseAccent(AccentChoice.FollowPhone) },
                    icon = WatchIcons.Sync,
                    modifier = Modifier.weight(1f),
                    selected = current == AccentChoice.FollowPhone,
                )
                ColourTile(WatchAccentColour.Cyan, dark, current, vm, Modifier.weight(1f))
            }
        }
        item {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ColourTile(WatchAccentColour.Crimson, dark, current, vm, Modifier.weight(1f))
                ColourTile(WatchAccentColour.Nebula, dark, current, vm, Modifier.weight(1f))
            }
        }
        item {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                ColourTile(WatchAccentColour.Stealth, dark, current, vm, Modifier.fillMaxWidth())
            }
        }
        item {
            WatchButton(
                "返回",
                vm::closeAccentPicker,
                Modifier.padding(top = 8.dp),
                primary = false,
            )
        }
    }
}

@Composable
private fun ColourTile(
    colour: WatchAccentColour,
    dark: Boolean,
    current: AccentChoice,
    vm: WatchViewModel,
    modifier: Modifier = Modifier,
) {
    WatchTile(
        label = colour.label,
        onClick = { vm.chooseAccent(AccentChoice.Fixed(colour)) },
        swatch = accentColor(if (dark) colour.dark else colour.light),
        modifier = modifier,
        selected = current == AccentChoice.Fixed(colour),
    )
}
