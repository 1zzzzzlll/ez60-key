package net.neet.zoom.core.model

import kotlin.test.Test
import kotlin.test.assertEquals

class AppearanceTest {

    @Test
    fun `HomeModule parseList normalizes partial lists and removes duplicates`() {
        assertEquals(HomeModule.Default, HomeModule.parseList(null))
        assertEquals(HomeModule.Default, HomeModule.parseList(""))
        assertEquals(HomeModule.Default, HomeModule.parseList("unknown"))

        val parsed = HomeModule.parseList("health,climate,climate,energy")
        assertEquals(
            listOf(
                HomeModule.Health,
                HomeModule.Climate,
                HomeModule.Energy,
                HomeModule.Quick,
                HomeModule.Guard,
                HomeModule.Control,
                HomeModule.Location,
            ),
            parsed,
        )
        assertEquals(
            "health,climate,energy,quick,guard,control,location",
            HomeModule.serializeList(parsed),
        )
    }

    @Test
    fun `QuickButtons enforces min 2 and max 8 with dedup and fallback`() {
        assertEquals(QuickButtons.Default, QuickButtons.parseList(null))
        assertEquals(QuickButtons.Default, QuickButtons.parseList("bad_key"))

        val single = QuickButtons.parseList("trunk")
        assertEquals(listOf(WidgetButton.TrunkToggle, WidgetButton.LockToggle), single)

        val tooMany = QuickButtons.parseList(
            "lock,air,find,flash,whistle,window,slit,trunk,sunroof,sentry",
        )
        assertEquals(QuickButtons.MAX_COUNT, tooMany.size)
        assertEquals("lock,air,find,flash,whistle,window,slit,trunk", QuickButtons.serializeList(tooMany))
    }

    @Test
    fun `TechTheme CornerStyle and LauncherIcon resolve safely`() {
        assertEquals(TechTheme.Cyber, TechTheme.fromId(null))
        assertEquals(TechTheme.Crimson, TechTheme.fromId("crimson"))
        assertEquals(TechTheme.Paint, TechTheme.fromId("Paint"))

        assertEquals(CornerStyle.Tech, CornerStyle.fromId(null))
        assertEquals(CornerStyle.Sharp, CornerStyle.fromId("sharp"))
        assertEquals(CornerStyle.Fluid, CornerStyle.fromId("fluid"))

        assertEquals(LauncherIcon.Cyan, LauncherIcon.fromId(null))
        assertEquals(LauncherIcon.Titanium, LauncherIcon.fromId("titanium"))
    }
}
