package net.neet.zoom.wear.tile

import androidx.compose.ui.graphics.toArgb
import androidx.concurrent.futures.ResolvableFuture
import androidx.wear.protolayout.ColorBuilders.argb
import androidx.wear.protolayout.DimensionBuilders.dp
import androidx.wear.protolayout.DimensionBuilders.expand
import androidx.wear.protolayout.DimensionBuilders.sp
import androidx.wear.protolayout.LayoutElementBuilders.Box
import androidx.wear.protolayout.LayoutElementBuilders.ColorFilter
import androidx.wear.protolayout.LayoutElementBuilders.Column
import androidx.wear.protolayout.LayoutElementBuilders.FONT_WEIGHT_BOLD
import androidx.wear.protolayout.LayoutElementBuilders.FontStyle
import androidx.wear.protolayout.LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER
import androidx.wear.protolayout.LayoutElementBuilders.Image
import androidx.wear.protolayout.LayoutElementBuilders.Layout
import androidx.wear.protolayout.LayoutElementBuilders.Row
import androidx.wear.protolayout.LayoutElementBuilders.Spacer
import androidx.wear.protolayout.LayoutElementBuilders.Text
import androidx.wear.protolayout.LayoutElementBuilders.VERTICAL_ALIGN_CENTER
import androidx.wear.protolayout.ModifiersBuilders.Background
import androidx.wear.protolayout.ModifiersBuilders.Clickable
import androidx.wear.protolayout.ModifiersBuilders.Corner
import androidx.wear.protolayout.ModifiersBuilders.Modifiers
import androidx.wear.protolayout.ModifiersBuilders.Semantics
import androidx.wear.protolayout.ResourceBuilders.AndroidImageResourceByResId
import androidx.wear.protolayout.ResourceBuilders.ImageResource
import androidx.wear.protolayout.ResourceBuilders.Resources
import androidx.wear.protolayout.TimelineBuilders.Timeline
import androidx.wear.tiles.EventBuilders.TileEnterEvent
import androidx.wear.tiles.RequestBuilders.ResourcesRequest
import androidx.wear.tiles.RequestBuilders.TileRequest
import androidx.wear.tiles.TileBuilders.Tile
import androidx.wear.tiles.TileService
import com.google.common.util.concurrent.ListenableFuture
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import net.neet.zoom.core.model.VehicleSnapshot
import net.neet.zoom.core.model.resolvedAirTemp
import net.neet.zoom.wear.R
import net.neet.zoom.wear.data.FileStatusCache

@AndroidEntryPoint
class UnlockTileService : CarTileService() {
    override val kind = Kind.Lock
}

@AndroidEntryPoint
class ControlsTileService : CarTileService() {
    override val kind = Kind.Controls
}

@AndroidEntryPoint
class ClimateTileService : CarTileService() {
    override val kind = Kind.Climate
}

abstract class CarTileService : TileService() {
    protected enum class Kind { Lock, Controls, Climate }
    protected abstract val kind: Kind
    @Inject lateinit var appearance: CarTileTheme
    @Inject lateinit var links: CarTileLinks
    @Inject lateinit var status: FileStatusCache

    override fun onTileRequest(requestParams: TileRequest): ListenableFuture<Tile> {
        val config = resources.configuration
        val screen = requestParams.deviceConfiguration
        val edge = minOf(
            screen.screenWidthDp.takeIf { it > 0 } ?: config.screenWidthDp,
            screen.screenHeightDp.takeIf { it > 0 } ?: config.screenHeightDp,
        ).takeIf { it > 0 }?.toFloat() ?: 192f
        val palette = currentPalette()
        if (palettePrefs.getString(javaClass.name, null) != palette.toString()) {
            palettePrefs.edit().putString(javaClass.name, palette.toString()).apply()
        }

        val content = when (kind) {
            Kind.Lock -> {
                val action = when (status.read()?.first?.doorsLocked) {
                    true -> CarTileAction.Unlock
                    false -> CarTileAction.Lock
                    null -> CarTileAction.Door
                }
                button(action, (edge * .52f).coerceIn(80f, 120f), 76f, palette, prominent = true)
            }
            Kind.Controls -> {
                val width = ((edge * .70f - GAP) / 2f).coerceIn(48f, 92f)
                val height = (edge * .29f).coerceIn(48f, 66f)
                Column.Builder()
                    .addContent(row(CarTileAction.Climate, CarTileAction.Find, width, height, palette))
                    .addContent(Spacer.Builder().setHeight(dp(GAP)).build())
                    .addContent(row(CarTileAction.Trunk, CarTileAction.Sentry, width, height, palette))
                    .build()
            }
            Kind.Climate -> climate(edge, palette, status.read()?.first)
        }
        val layout = Box.Builder().setWidth(expand()).setHeight(expand())
            .setHorizontalAlignment(HORIZONTAL_ALIGN_CENTER).setVerticalAlignment(VERTICAL_ALIGN_CENTER)
            .setModifiers(Modifiers.Builder().setBackground(background(palette.background)).build())
            .addContent(content)
            .build()
        return ready(Tile.Builder()
            .setResourcesVersion(RESOURCES_VERSION)
            .setTileTimeline(Timeline.fromLayoutElement(layout))
            .build())
    }

    @Suppress("DEPRECATION") // 也接收 Wear OS 3 的进入事件；进程被回收后仍可检查系统主题是否变过。
    override fun onTileEnterEvent(requestParams: TileEnterEvent) {
        if (palettePrefs.getString(javaClass.name, null) != currentPalette().toString()) {
            getUpdater(this).requestUpdate(javaClass)
        }
    }

    override fun onTileResourcesRequest(requestParams: ResourcesRequest): ListenableFuture<Resources> {
        val actions = when (kind) {
            Kind.Lock -> listOf(CarTileAction.Door, CarTileAction.Unlock, CarTileAction.Lock)
            Kind.Controls -> listOf(CarTileAction.Climate, CarTileAction.Find, CarTileAction.Trunk, CarTileAction.Sentry)
            Kind.Climate -> listOf(CarTileAction.Climate, CarTileAction.Cooler, CarTileAction.Warmer)
        }
        return ready(Resources.Builder().setVersion(RESOURCES_VERSION).apply {
            for (action in actions) {
                addIdToImageMapping(action.id, ImageResource.Builder()
                    .setAndroidResourceByResId(AndroidImageResourceByResId.Builder().setResourceId(action.icon).build())
                    .build())
            }
        }.build())
    }

    private fun row(first: CarTileAction, second: CarTileAction, width: Float, height: Float, palette: TilePalette) =
        Row.Builder()
            .addContent(button(first, width, height, palette))
            .addContent(Spacer.Builder().setWidth(dp(GAP)).build())
            .addContent(button(second, width, height, palette))
            .build()

    private fun climate(edge: Float, palette: TilePalette, vehicle: VehicleSnapshot?): Column {
        val indicator = getString(when (vehicle?.airOn) {
            true -> R.string.tile_climate_on
            false -> R.string.tile_climate_off
            null -> R.string.tile_action_climate
        })
        val temperature = vehicle?.let { getString(R.string.tile_temperature, it.resolvedAirTemp()) }
            ?: getString(R.string.tile_temperature_unknown)
        val rowWidth = (edge * .77f).coerceIn(132f, 172f)
        val stepSize = (rowWidth * .32f).coerceAtLeast(44f)
        return Column.Builder().setHorizontalAlignment(HORIZONTAL_ALIGN_CENTER)
            .addContent(button(CarTileAction.Climate, rowWidth * .90f, 54f, palette, label = indicator))
            .addContent(Spacer.Builder().setHeight(dp(GAP)).build())
            .addContent(Row.Builder().setVerticalAlignment(VERTICAL_ALIGN_CENTER)
                .addContent(button(CarTileAction.Cooler, stepSize, 48f, palette, iconOnly = true))
                .addContent(Box.Builder().setWidth(dp(rowWidth - stepSize * 2))
                    .setHorizontalAlignment(HORIZONTAL_ALIGN_CENTER)
                    .addContent(text(temperature, 17f, palette.foreground)).build())
                .addContent(button(CarTileAction.Warmer, stepSize, 48f, palette, iconOnly = true))
                .build())
            .build()
    }

    private fun button(
        action: CarTileAction,
        width: Float,
        height: Float,
        palette: TilePalette,
        prominent: Boolean = false,
        label: String = getString(action.label),
        iconOnly: Boolean = false,
    ): Box {
        val glyph = dp(if (prominent) 25f else if (iconOnly) 22f else 18f)
        val foreground = argb(palette.onButton)
        val content = Column.Builder()
            .setHorizontalAlignment(HORIZONTAL_ALIGN_CENTER)
            .addContent(Image.Builder().setResourceId(action.id).setWidth(glyph).setHeight(glyph)
                .setColorFilter(ColorFilter.Builder().setTint(foreground).build())
                .build())
            .apply {
                if (!iconOnly) {
                    addContent(Spacer.Builder().setHeight(dp(if (prominent) 5f else 2f)).build())
                    addContent(text(label, if (prominent) 17f else 14f, palette.onButton))
                }
            }.build()
        return Box.Builder().setWidth(dp(width)).setHeight(dp(height))
            .setHorizontalAlignment(HORIZONTAL_ALIGN_CENTER).setVerticalAlignment(VERTICAL_ALIGN_CENTER)
            .setModifiers(Modifiers.Builder()
                .setBackground(background(palette.button, if (prominent) 25f else 16f))
                .setClickable(Clickable.Builder().setId(action.id).setOnClick(links.launchAction(action)).build())
                .setSemantics(Semantics.Builder()
                    .setContentDescription(if (action == CarTileAction.Climate && label != getString(action.label)) {
                        "${getString(action.label)}，$label"
                    } else label).build())
                .build())
            .addContent(content)
            .build()
    }

    private fun text(label: String, size: Float, color: Int) =
        Text.Builder().setText(label).setMaxLines(1)
            .setFontStyle(FontStyle.Builder().setSize(sp(size)).setWeight(FONT_WEIGHT_BOLD).setColor(argb(color)).build())
            .build()

    private fun background(color: Int, radius: Float = 0f) =
        Background.Builder().setColor(argb(color)).setCorner(Corner.Builder().setRadius(dp(radius)).build()).build()

    private fun currentPalette(): TilePalette {
        val scheme = appearance.colorScheme(resources.configuration)
        return TilePalette(
            scheme.background.toArgb(), scheme.onBackground.toArgb(), scheme.primary.toArgb(), scheme.onPrimary.toArgb(),
        )
    }

    private val palettePrefs get() = getSharedPreferences("car_tile_palette", MODE_PRIVATE)

    private data class TilePalette(val background: Int, val foreground: Int, val button: Int, val onButton: Int)

    private companion object {
        const val RESOURCES_VERSION = "2"
        const val GAP = 8f

        fun <T> ready(value: T): ListenableFuture<T> = ResolvableFuture.create<T>().apply { set(value) }
    }
}
