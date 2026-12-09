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

enum class TechTheme(val id: String, val label: String, val tag: String) {
    Cyber("cyber", "极光座舱", "默认"),
    Crimson("crimson", "魂动赤曜", "性能红"),
    Nebula("nebula", "暗夜紫晶", "深邃紫"),
    Stealth("stealth", "钛影极黑", "OLED"),
    Paint("paint", "车漆共生", "随车漆"),
    ;

    companion object {
        fun fromId(raw: String?): TechTheme =
            entries.firstOrNull { it.id.equals(raw?.trim(), ignoreCase = true) || it.name.equals(raw?.trim(), ignoreCase = true) }
                ?: Cyber
    }
}

enum class CornerStyle(val id: String, val label: String, val cardDp: Float, val ctlDp: Float) {
    Sharp("sharp", "锐角 10dp", 10f, 8f),
    Tech("tech", "标准 16dp", 16f, 11f),
    Fluid("fluid", "圆润 22dp", 22f, 15f),
    ;

    companion object {
        fun fromId(raw: String?): CornerStyle =
            entries.firstOrNull { it.id.equals(raw?.trim(), ignoreCase = true) || it.name.equals(raw?.trim(), ignoreCase = true) }
                ?: Tech
    }
}

enum class LauncherIcon(val id: String, val label: String, val desc: String, val aliasClass: String) {
    Cyan("cyan", "极光钛青", "默认 · 极光青刃", "net.neet.zoom.LauncherCyan"),
    Crimson("crimson", "魂动赤曜", "致敬魂动红", "net.neet.zoom.LauncherCrimson"),
    Nebula("nebula", "暗夜紫晶", "深邃紫晶切面", "net.neet.zoom.LauncherNebula"),
    Titanium("titanium", "液态水银", "极简钛银扁平", "net.neet.zoom.LauncherTitanium"),
    ;

    companion object {
        fun fromId(raw: String?): LauncherIcon =
            entries.firstOrNull { it.id.equals(raw?.trim(), ignoreCase = true) || it.name.equals(raw?.trim(), ignoreCase = true) }
                ?: Cyan
    }
}

enum class HomeModule(val key: String, val title: String) {
    Quick("quick", "快捷控车"),
    Climate("climate", "空调"),
    Energy("energy", "充电"),
    Guard("guard", "哨兵"),
    Control("control", "控制"),
    Location("location", "位置"),
    Health("health", "车况"),
    ;

    companion object {
        val Default: List<HomeModule> = entries.toList()

        fun fromKey(raw: String?): HomeModule? {
            val clean = raw?.trim().orEmpty()
            if (clean.isEmpty()) return null
            return entries.firstOrNull {
                it.key.equals(clean, ignoreCase = true) || it.name.equals(clean, ignoreCase = true)
            }
        }

        fun normalize(list: List<HomeModule>): List<HomeModule> {
            val distinct = list.distinct().toMutableList()
            for (m in Default) {
                if (m !in distinct) distinct.add(m)
            }
            return distinct
        }

        fun parseList(raw: String?): List<HomeModule> {
            if (raw.isNullOrBlank()) return Default
            val parsed = raw.split(',').mapNotNull { fromKey(it) }
            return if (parsed.isEmpty()) Default else normalize(parsed)
        }

        fun serializeList(list: List<HomeModule>): String =
            normalize(list).joinToString(",") { it.key }
    }
}

object QuickButtons {
    const val MIN_COUNT = 2
    const val MAX_COUNT = 8

    val Default: List<WidgetButton> = listOf(
        WidgetButton.LockToggle,
        WidgetButton.AirToggle,
        WidgetButton.WindowToggle,
        WidgetButton.TrunkToggle,
        WidgetButton.FindCar,
    )

    fun normalize(list: List<WidgetButton>): List<WidgetButton> {
        val distinct = list.distinct().take(MAX_COUNT)
        if (distinct.isEmpty()) return Default
        if (distinct.size >= MIN_COUNT) return distinct
        val filled = distinct.toMutableList()
        for (fallback in Default) {
            if (filled.size >= MIN_COUNT) break
            if (fallback !in filled) filled.add(fallback)
        }
        return filled
    }

    fun parseList(raw: String?): List<WidgetButton> {
        if (raw.isNullOrBlank()) return Default
        val parsed = raw.split(',').mapNotNull { WidgetButton.fromKey(it) }
        return if (parsed.isEmpty()) Default else normalize(parsed)
    }

    fun serializeList(list: List<WidgetButton>): String =
        normalize(list).joinToString(",") { it.key }
}

data class Appearance(
    val themeMode: ThemeMode = ThemeMode.Dark,
    val techTheme: TechTheme = TechTheme.Cyber,
    val techIntensity: Int = 2,
    val uiScale: Float = 1.0f,
    val fontScale: Float = 1.0f,
    val iconScale: Float = 1.15f,
    val cornerStyle: CornerStyle = CornerStyle.Tech,
    val paint: PaintId = PaintId.RedBt,
    val launcherIcon: LauncherIcon = LauncherIcon.Cyan,
    val homeModules: List<HomeModule> = HomeModule.Default,
    val quickButtons: List<WidgetButton> = QuickButtons.Default,
    val widgetButtons: List<WidgetButton> = WidgetButton.Default,
)
