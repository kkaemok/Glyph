package online.libang.glyph.minimap

import kr.toxicity.hud.api.player.HudPlayer
import net.kyori.adventure.key.Key
import online.libang.glyph.api.minimap.GlyphMinimaps
import online.libang.glyph.api.minimap.Waypoint
import online.libang.glyph.api.minimap.WaypointProvider
import java.util.Collections

/**
 * [GlyphMinimaps] over the current platform runtime. Global waypoints and providers live here, so they survive
 * reloads that stop and restart the runtime; personal waypoints belong to the player's session.
 */
class MinimapApiImpl(
    private val platform: () -> MinimapPlatform?,
    private val config: () -> MinimapConfig?,
    private val warn: (String) -> Unit,
) : GlyphMinimaps {
    private val globals = LinkedHashMap<Key, Waypoint>()
    private val providers = LinkedHashMap<Key, WaypointProvider>()
    /** Incremented on every change of [globals]; sessions compare it to re-send their markers. */
    @Volatile var globalVersion = 0
        private set

    /** Global waypoints in insertion order (a copy). Main thread. */
    fun globalWaypoints(): List<Waypoint> = synchronized(globals) { globals.values.toList() }

    /** Dynamic waypoints of every provider for [viewer]. A failing provider is reported and skipped. */
    fun collectProviders(viewer: HudPlayer): List<Waypoint> {
        val snapshot = synchronized(providers) { if (providers.isEmpty()) return emptyList() else providers.entries.toList() }
        val out = ArrayList<Waypoint>()
        for ((key, provider) in snapshot) {
            try {
                out += provider.waypoints(viewer)
            } catch (t: Throwable) {
                warn("Minimap waypoint provider ${key.asString()} failed for ${viewer.name()}: $t")
            }
        }
        return out
    }

    private fun runtime(): MinimapPlatform = platform()?.takeIf { it.running } ?: throw IllegalStateException("The minimap is not running")

    private fun session(player: HudPlayer): MinimapPlayer =
        runtime().player(player) ?: throw IllegalStateException("${player.name()} has no minimap session (not online?)")

    override fun available(): Boolean = platform()?.running == true

    override fun definitions(): Set<String> = config()?.byName?.keys?.let(Collections::unmodifiableSet) ?: emptySet()

    override fun isEnabled(player: HudPlayer) = session(player).enabled
    override fun setEnabled(player: HudPlayer, enabled: Boolean) { session(player).enabled = enabled }
    override fun zoom(player: HudPlayer) = session(player).zoom
    override fun setZoom(player: HudPlayer, zoom: Int) { session(player).zoom = zoom.coerceIn(0, MapCodec.MAX_SCALE_EXP) }
    override fun isRotating(player: HudPlayer) = session(player).rotating
    override fun setRotating(player: HudPlayer, rotating: Boolean) { session(player).rotating = rotating }
    override fun definition(player: HudPlayer) = session(player).definition
    override fun setDefinition(player: HudPlayer, definition: String) { session(player).definition = definition }

    override fun putWaypoint(player: HudPlayer, waypoint: Waypoint) = session(player).putWaypoint(waypoint)
    override fun removeWaypoint(player: HudPlayer, key: Key) = session(player).removeWaypoint(key)
    override fun clearWaypoints(player: HudPlayer, namespace: String) = session(player).clearWaypoints(namespace)

    override fun putGlobalWaypoint(waypoint: Waypoint) {
        synchronized(globals) { globals[waypoint.key()] = waypoint; globalVersion++ }
    }

    override fun removeGlobalWaypoint(key: Key): Boolean = synchronized(globals) {
        (globals.remove(key) != null).also { if (it) globalVersion++ }
    }

    override fun registerProvider(key: Key, provider: WaypointProvider) {
        synchronized(providers) { providers[key] = provider }
        refresh(null)
    }

    override fun unregisterProvider(key: Key): Boolean =
        (synchronized(providers) { providers.remove(key) } != null).also { if (it) refresh(null) }

    override fun refresh(player: HudPlayer?) {
        val p = platform()?.takeIf { it.running } ?: return
        if (player != null) p.player(player)?.refresh()
        else synchronized(globals) { globalVersion++ } // every session re-evaluates at its next tick
    }
}
