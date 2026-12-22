package online.libang.glyph.minimap

import kr.toxicity.hud.api.player.HudPlayer
import net.kyori.adventure.key.Key
import online.libang.glyph.api.minimap.Waypoint
import online.libang.glyph.api.shader.ShaderClient

/**
 * The platform side of the minimap: terrain sampling, carriers and packets. Only the Paper bootstrap provides one,
 * through [online.libang.glyph.manager.MinimapManagerImpl.platform]. Glyph calls [apply] after every completed
 * reload while the minimap is enabled and [stop] when it is disabled or Glyph shuts down; a stopped platform holds
 * no tasks, listeners, threads or sessions.
 */
interface MinimapPlatform {
    /** @return null when the minimap can run on this server, otherwise the reason it cannot */
    fun unsupportedReason(): String?

    /** Starts the runtime, or reconfigures it in place. Any thread; the platform moves the work to its own. */
    fun apply(config: MinimapConfig)

    /** Stops the runtime and removes every carrier. Any thread; idempotent. */
    fun stop()

    val running: Boolean

    /** @return the player's session, or null while the runtime is stopped or the player is not online */
    fun player(player: HudPlayer): MinimapPlayer?

    /** @return the UUID of the loaded world with that name, or null */
    fun worldId(name: String): java.util.UUID?

    /**
     * Starts the synthetic multi-viewer benchmark (GLYPH_MINIMAP.md, "Verification"); progress and results go to
     * [output]. @return false while the runtime is stopped
     */
    fun bench(viewers: Int, seconds: Int, radius: Int, zoom: Int, world: String?, output: (String) -> Unit): Boolean

    /** Lines of `/glyph minimap stats`. */
    fun stats(): List<String>

    /** Lines of `/glyph minimap debug`: the session's state and the last [lines] lifecycle events. */
    fun debug(player: HudPlayer, lines: Int): List<String>
}

/** What one reload configured: runtime settings and the definitions the pack was built with, in index order. */
data class MinimapConfig(
    val settings: MinimapSettings,
    val definitions: List<MinimapDefinition>,
    val namespace: String,
    val clients: Set<ShaderClient> = emptySet(),
) {
    val byName: Map<String, MinimapDefinition> = definitions.associateBy { it.name }

    /** The definition named by `default-minimap`, else the first marked `default: true`, else the first by name. */
    val defaultDefinition: MinimapDefinition =
        byName[settings.defaultMinimap] ?: definitions.firstOrNull { it.default } ?: definitions.first()
}

/** One online player's minimap. Main thread. */
interface MinimapPlayer {
    var enabled: Boolean
    var zoom: Int
    var rotating: Boolean
    /** Name of the definition in use; setting an unknown name throws [IllegalArgumentException]. */
    var definition: String

    fun putWaypoint(waypoint: Waypoint)
    fun removeWaypoint(key: Key): Boolean
    fun clearWaypoints(namespace: String)

    /** Re-creates the carriers now; false when the minimap is not shown (the [status] says why). */
    fun repair(reason: String): Boolean

    /** Re-evaluates providers and re-sends markers. */
    fun refresh()

    /** State and reason, for `/glyph minimap status`. */
    fun status(): String
}
