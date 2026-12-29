package app.nestle.home.ui

import app.nestle.home.R
import app.nestle.home.data.PlugIcon

val PlugIcon.drawable: Int
    get() = when (this) {
        PlugIcon.Plug -> R.drawable.ic_plug
        PlugIcon.Lamp -> R.drawable.ic_lamp
        PlugIcon.Fan -> R.drawable.ic_fan
        PlugIcon.Tv -> R.drawable.ic_tv
        PlugIcon.Kettle -> R.drawable.ic_kettle
        PlugIcon.Heater -> R.drawable.ic_heater
        PlugIcon.WaterHeater -> R.drawable.ic_water_heater
        PlugIcon.Coffee -> R.drawable.ic_coffee
        PlugIcon.Computer -> R.drawable.ic_computer
    }
