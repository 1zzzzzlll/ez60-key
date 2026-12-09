package net.neet.zoom.core.model

enum class PaintId(val asset: String, val label: String, val blackTop: Boolean, val swatch: Long) {
    Purple("purple", "星云紫", false, 0xFF4B3F6E),
    Steel("steel", "铂钢灰", false, 0xFF4C545E),
    Black("black", "极夜黑", false, 0xFF15171C),
    White("white", "珠光白", false, 0xFFE4E6EA),
    BlueBt("blue-bt", "水天蓝", true, 0xFF8FBDD1),
    MoonBt("moon-bt", "朗月灰", true, 0xFF9AA0AC),
    RedBt("red-bt", "水晶魂动红", true, 0xFFA8121F),
    WhiteBt("white-bt", "珠光白", true, 0xFFE4E6EA),
    ;

    val displayName: String get() = if (blackTop) "$label（黑顶）" else label

    companion object {
        fun fromId(raw: String?): PaintId =
            entries.firstOrNull { it.asset == raw } ?: Purple
    }
}

enum class ThemeMode { Light, Dark, System }

data class Appearance(
    val themeMode: ThemeMode = ThemeMode.Dark,
    val paint: PaintId = PaintId.RedBt,
    val widgetButtons: List<WidgetButton> = WidgetButton.Default,
)
