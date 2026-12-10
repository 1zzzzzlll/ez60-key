package net.neet.zoom.wear.data

import net.neet.zoom.core.wearsync.SyncedAccent

enum class WatchAccentColour(val id: String, val label: String, val dark: Long, val light: Long) {
    Cyan("cyan", "极光青", 0xFF38E8FF, 0xFF0284C7),
    Crimson("crimson", "魂动红", 0xFFFF6B7B, 0xFFBE1226),
    Nebula("nebula", "星云紫", 0xFFC4B5FD, 0xFF7E22CE),
    Stealth("stealth", "钛影绿", 0xFF34D399, 0xFF059669),
    ;

    fun accent(): SyncedAccent = SyncedAccent(dark = dark, light = light)

    companion object {
        val Default = Cyan
    }
}

sealed interface AccentChoice {
    data object FollowPhone : AccentChoice
    data class Fixed(val colour: WatchAccentColour) : AccentChoice
}

internal fun resolveWatchAccent(choice: AccentChoice, synced: SyncedAccent?): SyncedAccent =
    when (choice) {
        is AccentChoice.Fixed -> choice.colour.accent()
        AccentChoice.FollowPhone -> synced ?: WatchAccentColour.Default.accent()
    }
