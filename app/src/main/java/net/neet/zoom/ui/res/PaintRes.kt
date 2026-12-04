package net.neet.zoom.ui.res

import net.neet.zoom.R
import net.neet.zoom.core.model.PaintId

fun PaintId.carDrawable(): Int = when (this) {
    PaintId.Purple -> R.drawable.car_purple
    PaintId.Steel -> R.drawable.car_steel
    PaintId.Black -> R.drawable.car_black
    PaintId.White -> R.drawable.car_white
    PaintId.BlueBt -> R.drawable.car_blue_bt
    PaintId.MoonBt -> R.drawable.car_moon_bt
    PaintId.RedBt -> R.drawable.car_red_bt
    PaintId.WhiteBt -> R.drawable.car_white_bt
}
