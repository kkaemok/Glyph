package online.libang.glyph.command

import online.libang.glyph.api.minimap.MarkerIcon

/** A minimap definition name of the last reload, for `/glyph minimap use`. */
data class MinimapName(val name: String)

/** A waypoint icon, for `/glyph minimap waypoint`. */
data class MinimapIcon(val icon: MarkerIcon)
