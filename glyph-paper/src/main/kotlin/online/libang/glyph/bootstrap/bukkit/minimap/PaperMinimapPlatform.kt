package online.libang.glyph.bootstrap.bukkit.minimap

import kr.toxicity.hud.api.player.HudPlayer
import net.kyori.adventure.key.Key
import online.libang.glyph.api.minimap.Waypoint
import online.libang.glyph.bootstrap.bukkit.minimap.bench.BenchOutput
import online.libang.glyph.bootstrap.bukkit.minimap.nms.Nms
import online.libang.glyph.bootstrap.bukkit.minimap.session.PlayerSession
import online.libang.glyph.manager.MinimapManagerImpl
import online.libang.glyph.minimap.MapCodec
import online.libang.glyph.minimap.MinimapConfig
import online.libang.glyph.minimap.MinimapPlatform
import online.libang.glyph.minimap.MinimapPlayer
import org.bukkit.Bukkit
import org.bukkit.entity.Player
import online.libang.glyph.bootstrap.bukkit.BukkitBootstrapImpl
import kr.toxicity.hud.api.bukkit.nms.NMSVersion
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference

/**
 * The minimap on Paper and Leaf 26.x. Holds a [MinimapRuntime] only while a reload has enabled the minimap; every
 * change of it happens on the main thread.
 */
class PaperMinimapPlatform(
    private val plugin: BukkitBootstrapImpl,
    private val version: NMSVersion,
    private val folia: Boolean,
) : MinimapPlatform {
    private companion object {
        val supportedServers = setOf(NMSVersion.V26_R1, NMSVersion.V26_R2, NMSVersion.V26_R3, NMSVersion.V26_R4)
    }
    @Volatile private var runtime: MinimapRuntime? = null
    private val nmsError: Throwable? by lazy { runCatching { Nms.init() }.exceptionOrNull() }

    override fun unsupportedReason(): String? = when {
        folia -> "Folia is not supported"
        version !in supportedServers -> "unsupported minimap server: $version"
        Bukkit.getPluginManager().getPlugin("DongwonMinimap")?.isEnabled == true ->
            "the DongwonMinimap plugin is installed; remove it to use Glyph's built-in minimap"
        nmsError != null -> "this server build is not supported (Mojang-mapped Paper or Leaf 26.x expected): $nmsError"
        else -> null
    }

    // Reload completion can be asynchronous. A stop must also invalidate a queued first start.
    private val requested = AtomicReference<MinimapConfig?>()

    override fun apply(config: MinimapConfig) {
        if (config.clients.isEmpty()) {
            stop()
            plugin.logger.warning("No client overlay includes the minimap shader. Minimap stopped.")
        } else schedule(config)
    }

    override fun stop() = schedule(null)

    private fun schedule(next: MinimapConfig?) {
        val previous = requested.getAndSet(next)
        if (next == null && previous == null && runtime == null) return
        if (Bukkit.isPrimaryThread()) update()
        else if (plugin.isEnabled) Bukkit.getScheduler().runTask(plugin, Runnable {
            if (requested.get() === next) update()
        })
    }

    private fun update() {
        val current = runtime
        val config = requested.get()
        if (config == null) {
            runtime = null
            current?.close("disabled")
            return
        }
        // Worker pools and connection handlers are created once per runtime: changing them needs a fresh one.
        val restart = current != null && current.cfg.let {
            it.workerThreads != config.settings.workerThreads || it.workerQueue != config.settings.workerQueue ||
                it.passengerGuard != config.settings.passengerGuard || it.waitForPack != config.settings.waitForPack ||
                current.config.clients != config.clients
        }
        if (current != null && !restart) {
            current.reconfigure(config)
        } else {
            current?.close("restarting for new terrain or lifecycle settings")
            runtime = null
            runtime = try {
                MinimapRuntime(plugin, config, MinimapManagerImpl.api)
            } catch (t: Throwable) {
                plugin.logger.severe("The minimap could not start: $t")
                null
            }
        }
    }

    override val running: Boolean get() = runtime != null

    private fun session(player: HudPlayer): Pair<MinimapRuntime, PlayerSession>? {
        val r = runtime ?: return null
        val p = player.handle() as? Player ?: return null
        return r.sessions.get(p)?.let { r to it }
    }

    override fun player(player: HudPlayer): MinimapPlayer? = session(player)?.let { (r, s) -> Control(r, s) }

    override fun worldId(name: String): UUID? = Bukkit.getWorld(name)?.uid

    override fun stats(): List<String> {
        val r = runtime ?: return listOf("The minimap is not running.")
        val c = r.cache
        return listOfNotNull(
            "Sessions: ${r.sessions.all.groupingBy { it.state }.eachCount()}; tiles ${c.tileCount}, queued ${c.queued}, wanted ${c.wantedCount}, missing ${c.missingCount}",
            r.stats.snapshot().entries.joinToString(", ") { "${it.key}=${it.value}" },
            r.stats.lastError?.let { "last error: $it" },
        )
    }

    override fun debug(player: HudPlayer, lines: Int): List<String> {
        val (_, s) = session(player) ?: return listOf("${player.name()} has no minimap session.")
        val v = s.view
        return listOf("${s.player.name}: ${s.state} (${s.reason}) enabled=${s.enabled} minimap=${s.definition.name}(${s.definition.index}) " +
            "packReady=${s.packs.ready} pending=${s.packs.pendingCount} failed=${s.packs.failedCount} respawns=${s.respawns} map=${v.mapId} window=${v.cU},${v.cV} " +
            "zoom=${v.scaleExp} rotate=${v.rotate} guard=${s.guardRiders.size} vehicle=${s.vehicleId} ids=${s.ids.all.joinToString(",")}") +
            s.history.lines().takeLast(lines.coerceIn(1, 4096)).map { "  $it" }
    }

    override fun bench(viewers: Int, seconds: Int, radius: Int, zoom: Int, world: String?, output: (String) -> Unit): Boolean {
        val r = runtime ?: return false
        val w = world?.let { Bukkit.getWorld(it) } ?: Bukkit.getWorlds().first()
        r.bench.start(BenchOutput(output), viewers.coerceIn(1, 1000), seconds.coerceIn(5, 600), radius.coerceIn(16, 4096),
            zoom.coerceIn(0, MapCodec.MAX_SCALE_EXP), w)
        return true
    }

    private class Control(private val r: MinimapRuntime, private val s: PlayerSession) : MinimapPlayer {
        override var enabled: Boolean
            get() = s.enabled
            set(value) = r.sessions.setEnabled(s, value)
        override var zoom: Int
            get() = s.view.scaleExp
            set(value) = r.sessions.setView(s, value.coerceIn(0, MapCodec.MAX_SCALE_EXP), s.view.rotate)
        override var rotating: Boolean
            get() = s.view.rotate
            set(value) = r.sessions.setView(s, s.view.scaleExp, value)
        override var definition: String
            get() = s.definition.name
            set(value) {
                val d = r.config.byName[value] ?: throw IllegalArgumentException("No minimap named '$value'")
                r.sessions.setDefinition(s, d, save = true)
            }

        override fun putWaypoint(waypoint: Waypoint) {
            s.waypoints[waypoint.key()] = waypoint
            s.markersDirty = true
        }

        override fun removeWaypoint(key: Key): Boolean = (s.waypoints.remove(key) != null).also { if (it) s.markersDirty = true }

        override fun clearWaypoints(namespace: String) {
            if (s.waypoints.keys.removeIf { it.namespace() == namespace }) s.markersDirty = true
        }

        override fun repair(reason: String): Boolean = r.sessions.repair(s, reason)

        override fun refresh() { s.providersStale = true; s.markersDirty = true }

        override fun status(): String = s.state.name.lowercase().replace('_', ' ') +
            (if (s.reason.isEmpty()) "" else " (${s.reason})") +
            ", minimap ${s.definition.name}, zoom ${s.view.scaleExp}, ${if (s.view.rotate) "player-relative" else "north-up"}"
    }
}
