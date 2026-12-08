package online.libang.glyph.bootstrap.bukkit.minimap

import online.libang.glyph.minimap.MinimapSettings
import org.bukkit.NamespacedKey
import org.bukkit.entity.Player
import org.bukkit.persistence.PersistentDataType
import org.bukkit.plugin.Plugin

data class PlayerSettings(val enabled: Boolean, val zoom: Int, val rotate: Boolean, val definition: String?)

/**
 * Per-player minimap choices in the player's persistent data container (saved with player data, no extra files),
 * under Glyph's plugin namespace. Only explicit choices are stored; everything else follows `minimap.yml`.
 */
class SettingsStore(plugin: Plugin, private val cfg: () -> MinimapSettings) {
    private val enabledKey = NamespacedKey(plugin, "minimap_enabled")
    private val zoomKey = NamespacedKey(plugin, "minimap_zoom")
    private val rotateKey = NamespacedKey(plugin, "minimap_rotate")
    private val definitionKey = NamespacedKey(plugin, "minimap_definition")

    fun load(p: Player): PlayerSettings {
        val pdc = p.persistentDataContainer
        val c = cfg()
        return PlayerSettings(
            enabled = pdc.get(enabledKey, PersistentDataType.BYTE)?.let { it.toInt() != 0 } ?: c.defaultEnabled,
            zoom = (pdc.get(zoomKey, PersistentDataType.INTEGER) ?: c.defaultZoom).coerceIn(0, 3),
            rotate = pdc.get(rotateKey, PersistentDataType.BYTE)?.let { it.toInt() != 0 } ?: c.defaultRotate,
            definition = pdc.get(definitionKey, PersistentDataType.STRING),
        )
    }

    fun saveEnabled(p: Player, on: Boolean) = p.persistentDataContainer.set(enabledKey, PersistentDataType.BYTE, if (on) 1 else 0)

    fun saveView(p: Player, zoom: Int, rotate: Boolean) {
        p.persistentDataContainer.set(zoomKey, PersistentDataType.INTEGER, zoom)
        p.persistentDataContainer.set(rotateKey, PersistentDataType.BYTE, if (rotate) 1 else 0)
    }

    fun saveDefinition(p: Player, name: String) = p.persistentDataContainer.set(definitionKey, PersistentDataType.STRING, name)
}
