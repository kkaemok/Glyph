package online.libang.glyph.bootstrap.bukkit.minimap.session

import com.destroystokyo.paper.event.player.PlayerPostRespawnEvent
import com.destroystokyo.paper.event.player.PlayerStartSpectatingEntityEvent
import com.destroystokyo.paper.event.player.PlayerStopSpectatingEntityEvent
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.TextColor
import org.bukkit.GameMode
import org.bukkit.Location
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.entity.EntityDismountEvent
import org.bukkit.event.entity.EntityMountEvent
import org.bukkit.event.entity.EntityToggleGlideEvent
import org.bukkit.event.entity.EntityToggleSwimEvent
import org.bukkit.event.entity.PlayerDeathEvent
import org.bukkit.event.player.PlayerChangedWorldEvent
import org.bukkit.event.player.PlayerGameModeChangeEvent
import org.bukkit.event.player.PlayerJoinEvent
import org.bukkit.event.player.PlayerQuitEvent
import org.bukkit.event.player.PlayerResourcePackStatusEvent
import org.bukkit.event.player.PlayerResourcePackStatusEvent.Status
import org.bukkit.event.player.PlayerTeleportEvent
import org.bukkit.event.player.PlayerToggleSneakEvent
import online.libang.glyph.bootstrap.bukkit.minimap.MinimapRuntime
import online.libang.glyph.bootstrap.bukkit.javaClient
import online.libang.glyph.bootstrap.bukkit.supportsClient
import online.libang.glyph.api.minimap.Waypoint
import online.libang.glyph.manager.ConfigManagerImpl
import online.libang.glyph.manager.PlayerManagerImpl
import online.libang.glyph.pack.PackType
import online.libang.glyph.minimap.MapCodec
import online.libang.glyph.minimap.MinimapDefinition
import online.libang.glyph.minimap.PackWait
import online.libang.glyph.pack.PackUUID
import online.libang.glyph.bootstrap.bukkit.minimap.nms.Nms
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.hypot

/**
 * Owns every player's minimap session and the carrier lifecycle (GLYPH_MINIMAP.md, "Lifecycle").
 * Everything here runs on the main thread except what is handed to the composer pool via [MapView]
 * and the passenger guard on netty threads, which only reads volatile session fields.
 */
class SessionManager(private val plugin: MinimapRuntime) : Listener {
    private val sessions = LinkedHashMap<UUID, PlayerSession>()
    private val mapIds = AtomicInteger(MAP_ID_BASE)
    private val cfg get() = plugin.cfg
    private val tick get() = plugin.tick

    val all: Collection<PlayerSession> get() = sessions.values
    fun get(player: Player): PlayerSession? = sessions[player.uniqueId]?.takeIf { it.player === player }

    // ------------------------------------------------------------------ creation

    fun open(player: Player, reason: String, assumePackLoaded: Boolean): PlayerSession? {
        sessions.remove(player.uniqueId)?.let { close(it, "replaced", sendPackets = false) }
        // Skip unsupported or excluded clients before allocating any IDs, views or Netty handlers.
        if (!plugin.config.clients.supportsClient(plugin.bukkit.javaClient(player))) return null
        val world = player.world
        val unsafe = plugin.server.unsafe
        val ids = CarrierIds(Nms.nextEntityId(unsafe, world), Nms.nextEntityId(unsafe, world), Nms.nextEntityId(unsafe, world), Nms.nextEntityId(unsafe, world))
        val view = MapView(mapIds.getAndIncrement(), plugin.cache, plugin.stats, plugin.composer, NmsPatchFactory, PlayerSink(player))
        val settings = plugin.settings.load(player)
        val definition = plugin.definition(settings.definition)
        val s = PlayerSession(player, ids, view, History(cfg.historySize), definition)
        s.enabled = settings.enabled
        view.configure(settings.zoom, settings.rotate, definition.index)
        sessions[player.uniqueId] = s
        s.log(tick, "open", "$reason ids=${ids.all.joinToString(",")} map=${view.mapId}")
        if (cfg.passengerGuard) PassengerGuard.install(plugin, s)
        when {
            !s.enabled -> setState(s, LifeState.OFF, "disabled by player setting")
            assumePackLoaded -> { s.packReady = true; toWaitSpawn(s, 1, "plugin enabled while online") }
            else -> beginPackWait(s, "join")
        }
        return s
    }

    private fun beginPackWait(s: PlayerSession, why: String) {
        when (cfg.waitForPack) {
            PackWait.NONE -> { s.packReady = true; toWaitSpawn(s, cfg.startDelayTicks, "$why; no pack wait") }
            else -> {
                // A self-hosted ZIP is offered during play. Silence can mean an unanswered prompt.
                val hosted = ConfigManagerImpl.enableSelfHost && ConfigManagerImpl.packType == PackType.ZIP
                s.noPackUntil = if (cfg.waitForPack.allowsGrace(hosted)) tick + cfg.noPackGraceTicks else Long.MAX_VALUE
                s.packDeadline = tick + cfg.packTimeoutSeconds * 20L
                setState(s, LifeState.WAIT_PACK, why)
            }
        }
    }

    fun close(s: PlayerSession, why: String, sendPackets: Boolean) {
        if (sendPackets && s.state == LifeState.ACTIVE) {
            runCatching { despawn(s, why) }.onFailure {
                plugin.logger.warning("Could not remove minimap carriers for ${s.uuid}: $it")
            }
        }
        s.guardRiders = IntArray(0)
        s.view.close()
        PassengerGuard.uninstall(s)
        s.log(tick, "close", why)
        sessions.remove(s.uuid, s)
    }

    fun closeAll(why: String) {
        for (s in sessions.values.toList()) close(s, why, sendPackets = true)
    }

    private fun setState(s: PlayerSession, state: LifeState, reason: String) {
        if (s.state != state || s.reason != reason) {
            s.log(tick, "state", "${s.state} -> $state ($reason)")
            if (cfg.debugLog) plugin.logger.info("[${s.player.name}] ${s.state} -> $state ($reason)")
        }
        s.state = state
        s.reason = reason
    }

    private fun toWaitSpawn(s: PlayerSession, delay: Int, reason: String) {
        if (!s.enabled) { setState(s, LifeState.OFF, "disabled"); return }
        if (s.player.world.name in cfg.disabledWorlds) { setState(s, LifeState.SUSPENDED, "world ${s.player.world.name} disabled"); return }
        s.startAt = tick + delay
        setState(s, LifeState.WAIT_SPAWN, reason)
    }

    // ------------------------------------------------------------------ carriers

    private fun riders(s: PlayerSession): IntArray =
        s.player.passengers.map { it.entityId }.toIntArray() + s.ids.all

    /** Creates (or re-creates) the carriers at the player's current position, as one bundle. */
    fun spawn(s: PlayerSession, why: String, at: Location? = null) {
        val p = s.player
        val l = at ?: p.location
        val ids = s.ids
        val mapId = s.view.mapId
        val packets = ArrayList<Any>(10)
        if (s.state == LifeState.ACTIVE || s.respawns > 0) packets += Nms.remove(*ids.all)
        packets += Nms.addItemFrame(ids.frameDown, l.blockX.toDouble(), l.blockY.toDouble(), l.blockZ.toDouble(), down = true)
        packets += Nms.frameData(ids.frameDown, true, mapId)
        packets += Nms.addItemFrame(ids.frameUp, l.blockX.toDouble(), l.blockY.toDouble(), l.blockZ.toDouble(), down = false)
        packets += Nms.frameData(ids.frameUp, false, mapId)
        packets += Nms.addTextDisplay(ids.markers, l.x, l.y, l.z)
        packets += Nms.textDisplayData(ids.markers, 1f)
        packets += Nms.addTextDisplay(ids.self, l.x, l.y, l.z)
        packets += Nms.textDisplayData(ids.self, 0.0001f)
        s.vehicleId = p.entityId
        packets += Nms.passengers(p.entityId, riders(s))
        s.guardRiders = ids.all
        Nms.send(p, Nms.bundle(packets))
        plugin.stats.carrierSpawns.increment()
        s.respawns++
        s.lastRespawn = tick
        s.spawnedAtX = l.x
        s.spawnedAtZ = l.z
        s.respawnAt = -1
        s.view.invalidate()
        s.markersDirty = true
        s.lastMarkers = null // new text displays carry no text yet
        s.providersStale = true // documented in WaypointProvider: re-evaluated on re-creation
        s.log(tick, "spawn", "$why at ${l.world?.name} %.1f %.1f %.1f".format(l.x, l.y, l.z))
        setState(s, LifeState.ACTIVE, why)
        sendMarkers(s)
    }

    fun despawn(s: PlayerSession, why: String) {
        s.guardRiders = IntArray(0)
        s.lastMarkers = null
        val p = s.player
        if (p.isOnline) {
            Nms.send(p, Nms.bundle(listOf(Nms.remove(*s.ids.all), Nms.passengers(p.entityId, p.passengers.map { it.entityId }.toIntArray()))))
        }
        s.log(tick, "despawn", why)
    }

    /** Re-sends only the passenger link (a few bytes). */
    fun remount(s: PlayerSession, why: String) {
        if (s.state != LifeState.ACTIVE) return
        s.vehicleId = s.player.entityId
        Nms.send(s.player, Nms.passengers(s.player.entityId, riders(s)))
        s.log(tick, "remount", why)
    }

    /** Coalesced, rate-limited carrier re-creation (never more than once per cooldown). */
    fun scheduleRespawn(s: PlayerSession, why: String) {
        if (s.state != LifeState.ACTIVE) return
        val at = maxOf(tick + 1, s.lastRespawn + cfg.respawnCooldownTicks)
        s.respawnReason = if (s.respawnAt > 0) "${s.respawnReason}+$why" else why
        s.respawnAt = if (s.respawnAt > 0) minOf(s.respawnAt, at).coerceAtLeast(tick + 1) else at
        s.log(tick, "respawn-scheduled", "$why at t${s.respawnAt}")
    }

    /** Operator/player recovery: re-create carriers now and resend everything. */
    fun repair(s: PlayerSession, why: String): Boolean {
        return when (s.state) {
            LifeState.ACTIVE -> { spawn(s, "repair: $why"); true }
            LifeState.WAIT_SPAWN -> { s.startAt = tick; true }
            else -> false
        }
    }

    // ------------------------------------------------------------------ settings

    fun setEnabled(s: PlayerSession, on: Boolean) {
        s.enabled = on
        plugin.settings.saveEnabled(s.player, on)
        if (!on) {
            if (s.state == LifeState.ACTIVE) despawn(s, "disabled")
            setState(s, LifeState.OFF, "disabled")
        } else if (s.state == LifeState.OFF || s.state == LifeState.SUSPENDED) {
            if (s.packReady && s.packsPending.isEmpty()) toWaitSpawn(s, 1, "enabled") else beginPackWait(s, "enabled")
        }
    }

    fun setView(s: PlayerSession, zoom: Int, rotate: Boolean) {
        s.view.configure(zoom, rotate)
        plugin.settings.saveView(s.player, s.view.scaleExp, s.view.rotate)
        s.markersDirty = true
        s.log(tick, "settings", "zoom=${s.view.scaleExp} rotate=${s.view.rotate}")
    }

    /** Switches the player to another definition: a new header index and marker sprites, the same carriers. */
    fun setDefinition(s: PlayerSession, definition: MinimapDefinition, save: Boolean) {
        s.definition = definition
        s.view.configure(s.view.scaleExp, s.view.rotate, definition.index)
        if (save) plugin.settings.saveDefinition(s.player, definition.name)
        s.markersDirty = true
        s.log(tick, "settings", "minimap=${definition.name} (${definition.index})")
    }

    // ------------------------------------------------------------------ tick

    fun tick() {
        for (s in sessions.values) {
            val p = s.player
            if (!p.isOnline) continue
            when (s.state) {
                LifeState.WAIT_PACK -> {
                    if (s.packsPending.isEmpty() && !s.sawPackStatus && tick >= s.noPackUntil) {
                        s.packReady = true
                        toWaitSpawn(s, 0, "no resource pack offered during play; assuming it was applied at configuration")
                    } else if (tick >= s.packDeadline) {
                        setState(s, LifeState.SUSPENDED, "resource pack not confirmed within ${cfg.packTimeoutSeconds}s")
                    }
                }
                LifeState.WAIT_SPAWN -> if (tick >= s.startAt) spawn(s, s.reason)
                LifeState.ACTIVE -> {
                    if (s.respawnAt in 1..tick) spawn(s, "auto: ${s.respawnReason}")
                    if (s.globalsSeen != plugin.api.globalVersion) { s.markersDirty = true; s.providersStale = true }
                    val l = p.location
                    s.view.update(tick, p.world.uid, l.x, l.z, cfg.firstMapReadyFraction, cfg.firstMapTimeoutTicks, ::readiness)
                    if (!s.markersDirty && s.hasFarMarker && hypot(l.x - s.markerSentX, l.z - s.markerSentZ) >= cfg.farRefreshBlocks) s.markersDirty = true
                    if (s.markersDirty) sendMarkers(s)
                }
                else -> {}
            }
        }
    }

    /** Fraction of loaded chunks near the viewer whose tile is cached; requests the missing ones. */
    fun readiness(view: MapView): Double {
        val w = view.world ?: return 1.0
        val world = plugin.server.getWorld(w) ?: return 1.0
        val r = view.chunkRange()
        val cx = (r[0] + r[2]) / 2
        val cz = (r[1] + r[3]) / 2
        val rad = minOf((r[2] - r[0]) / 2, 8)
        var loaded = 0
        var ready = 0
        for (x in cx - rad..cx + rad) for (z in cz - rad..cz + rad) {
            if (!world.isChunkLoaded(x, z)) continue
            loaded++
            if (plugin.cache.has(w, x, z)) ready++ else plugin.cache.want(w, x, z)
        }
        return if (loaded == 0) 1.0 else ready.toDouble() / loaded
    }

    fun dispatchTile(world: UUID, cx: Int, cz: Int) {
        for (s in sessions.values) if (s.state == LifeState.ACTIVE) s.view.onTile(world, cx, cz)
    }

    /** Touches tiles inside every active window so eviction keeps them. */
    fun protectVisibleTiles() {
        for (s in sessions.values) {
            if (s.state != LifeState.ACTIVE) continue
            val w = s.view.world ?: continue
            val r = s.view.chunkRange()
            for (x in r[0]..r[2]) for (z in r[1]..r[3]) plugin.cache.touch(w, x, z)
        }
    }

    // ------------------------------------------------------------------ markers

    fun sendMarkers(s: PlayerSession) {
        s.markersDirty = false
        if (s.state != LifeState.ACTIVE) return
        val p = s.player
        val l = p.location
        val worldId = p.world.uid
        s.globalsSeen = plugin.api.globalVersion
        if (s.providersStale) {
            s.providerWaypoints = PlayerManagerImpl.getHudPlayer(p.uniqueId)?.let { plugin.api.collectProviders(it) } ?: emptyList()
            s.providersStale = false
        }
        val scale = s.view.scaleExp
        val rotate = s.view.rotate
        val def = s.definition.index
        val markerFont = plugin.markerFont
        val candidates = ArrayList<Waypoint>()
        for (w in s.waypoints.values) if (w.world() == worldId) candidates += w
        for (w in plugin.api.globalWaypoints()) if (w.world() == worldId) candidates += w
        for (w in s.providerWaypoints) if (w.world() == worldId) candidates += w
        candidates.sortWith(compareByDescending<Waypoint> { it.priority() }.thenBy { hypot(it.x() - l.x, it.z() - l.z) })
        val proxy = MapCodec.proxyDistance(scale)
        var far = false
        var text = Component.text()
        var n = 0
        for (w in candidates) {
            if (n >= cfg.maxWaypoints) break
            var x = w.x()
            var z = w.z()
            val dx = x - l.x
            val dz = z - l.z
            val d = hypot(dx, dz)
            if (d > proxy) { // proxy on the same bearing; the shader clamps it to the border
                far = true
                x = l.x + dx / d * proxy
                z = l.z + dz / d * proxy
            }
            text = text.append(Component.text(MapCodec.markerChar(w.icon().id(), scale, rotate, def).toString())
                .font(markerFont).color(TextColor.color(MapCodec.markerColor(x, z, scale))))
            n++
        }
        val markers: Component = if (n == 0) Component.text(" ") else text.asComponent()
        val self = Component.text(MapCodec.markerChar(MapCodec.SELF_ICON, scale, rotate, def).toString()).font(markerFont).color(TextColor.color(0xFFFFFF))
        s.hasFarMarker = far
        // Integrations may call refresh() often (moving party members): identical text is not re-sent.
        val key = markers to self
        if (key == s.lastMarkers) return
        Nms.send(p, Nms.bundle(listOf(Nms.textData(s.ids.markers, markers), Nms.textData(s.ids.self, self))))
        s.lastMarkers = key
        plugin.stats.markerUpdates.increment()
        s.markerSentX = l.x
        s.markerSentZ = l.z
    }

    // ------------------------------------------------------------------ events

    @EventHandler(priority = EventPriority.MONITOR)
    fun onJoin(e: PlayerJoinEvent) {
        open(e.player, "join", assumePackLoaded = false)
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onQuit(e: PlayerQuitEvent) {
        get(e.player)?.let { close(it, "quit", sendPackets = false) }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onPack(e: PlayerResourcePackStatusEvent) {
        val s = get(e.player) ?: return
        val glyph = e.id == PackUUID.requestIdentity
        s.log(tick, "pack", "${e.status} ${e.id}${if (glyph) " (Glyph)" else ""}")
        if (cfg.waitForPack == PackWait.GLYPH && !glyph) return
        if (cfg.waitForPack == PackWait.NONE) return
        s.sawPackStatus = true
        when (e.status) {
            Status.ACCEPTED, Status.DOWNLOADED -> {
                s.packsPending += e.id
                if (s.state == LifeState.ACTIVE || s.state == LifeState.WAIT_SPAWN) {
                    // The client is about to reload resources; the new pack may not carry the shaders,
                    // and a carrier without them shows a plain map. Remove until it reports back.
                    if (s.state == LifeState.ACTIVE) despawn(s, "resource pack reload")
                    s.packDeadline = tick + cfg.packTimeoutSeconds * 20L
                    setState(s, LifeState.WAIT_PACK, "resource pack ${e.status.name.lowercase()}")
                }
            }
            Status.SUCCESSFULLY_LOADED -> {
                s.packsPending -= e.id
                if (s.packsPending.isEmpty()) {
                    s.packReady = true
                    if (s.state == LifeState.WAIT_PACK || s.state == LifeState.SUSPENDED)
                        toWaitSpawn(s, cfg.startDelayTicks, "resource pack loaded")
                }
            }
            else -> { // DECLINED, FAILED_DOWNLOAD, INVALID_URL, FAILED_RELOAD, DISCARDED
                s.packsPending -= e.id
                if (e.status != Status.DISCARDED) s.packReady = false
                // DECLINED and INVALID_URL can arrive without a preceding ACCEPTED.
                if (s.state.shouldSuspendAfterFailure(s.packReady, s.packsPending.isNotEmpty())) {
                    if (s.state == LifeState.ACTIVE) despawn(s, "resource pack failed")
                    setState(s, LifeState.SUSPENDED, "resource pack ${e.status.name.lowercase()}")
                } else if (s.state == LifeState.WAIT_PACK && s.packReady && s.packsPending.isEmpty()) {
                    toWaitSpawn(s, cfg.startDelayTicks, "pack discarded, previous pack still applied")
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onDeath(e: PlayerDeathEvent) {
        get(e.player)?.log(tick, "death")
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onRespawn(e: PlayerPostRespawnEvent) {
        val s = get(e.player) ?: return
        s.log(tick, "respawn", "${e.respawnedLocation.world?.name}")
        // The client replaces its player entity on respawn; the old passengers stay attached to the
        // removed entity and never move again, so the carriers are re-created.
        scheduleRespawn(s, "respawn")
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onWorld(e: PlayerChangedWorldEvent) {
        val s = get(e.player) ?: return
        s.log(tick, "world", "${e.from.name} -> ${e.player.world.name}")
        s.providersStale = true
        if (reconcileWorld(s)) return
        // A dimension change gives the client a new level without our entities.
        scheduleRespawn(s, "world change")
    }

    /** Re-evaluate the same world restriction on a configuration reload and on a dimension change. */
    fun reconcileWorld(s: PlayerSession): Boolean {
        if (s.player.world.name in cfg.disabledWorlds) {
            if (s.state == LifeState.ACTIVE) despawn(s, "disabled world")
            if (s.state != LifeState.OFF) setState(s, LifeState.SUSPENDED, "world ${s.player.world.name} disabled")
            return true
        }
        if (s.state == LifeState.SUSPENDED && s.reason.startsWith("world ")) {
            if (s.packReady && s.packsPending.isEmpty()) toWaitSpawn(s, cfg.startDelayTicks, "left disabled world")
            else beginPackWait(s, "left disabled world")
            return true
        }
        return false
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onTeleport(e: PlayerTeleportEvent) {
        val s = get(e.player) ?: return
        val from = e.from
        val to = e.to
        val sameWorld = from.world == to.world
        val d = if (sameWorld) hypot(to.x - from.x, to.z - from.z) else Double.POSITIVE_INFINITY
        s.log(tick, "teleport", "${e.cause} ${if (sameWorld) "%.1f blocks".format(d) else "to ${to.world?.name}"}")
        // Far teleports: the client may unload the chunk the carriers were in before they follow the
        // player, leaving them in a non-ticking section forever (GLYPH_MINIMAP.md, "Lifecycle").
        if (!sameWorld || d >= cfg.teleportRespawnDistance) scheduleRespawn(s, "teleport")
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onSpectateStart(e: PlayerStartSpectatingEntityEvent) {
        val s = get(e.player) ?: return
        s.log(tick, "spectate", "start ${e.newSpectatorTarget.type}")
        scheduleRespawn(s, "spectate start")
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onSpectateStop(e: PlayerStopSpectatingEntityEvent) {
        val s = get(e.player) ?: return
        s.log(tick, "spectate", "stop")
        scheduleRespawn(s, "spectate stop")
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onGameMode(e: PlayerGameModeChangeEvent) {
        val s = get(e.player) ?: return
        s.log(tick, "gamemode", "${e.player.gameMode} -> ${e.newGameMode}")
        if (e.newGameMode == GameMode.SPECTATOR || e.player.gameMode == GameMode.SPECTATOR) {
            plugin.server.scheduler.runTask(plugin.bukkit, Runnable { if (s.player.isOnline && get(s.player) === s) remount(s, "gamemode ${e.newGameMode}") })
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onSneak(e: PlayerToggleSneakEvent) {
        get(e.player)?.log(tick, "sneak", "${e.isSneaking}")
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onSwim(e: EntityToggleSwimEvent) {
        val p = e.entity as? Player ?: return
        get(p)?.log(tick, "swim", "${e.isSwimming}")
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onGlide(e: EntityToggleGlideEvent) {
        val p = e.entity as? Player ?: return
        get(p)?.log(tick, "glide", "${e.isGliding}")
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onMount(e: EntityMountEvent) {
        (e.mount as? Player)?.let { get(it)?.log(tick, "mounted-by", "${e.entity.type} ${e.entity.entityId}") }
        (e.entity as? Player)?.let { get(it)?.log(tick, "mount", "${e.mount.type}") }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onDismount(e: EntityDismountEvent) {
        (e.dismounted as? Player)?.let { get(it)?.log(tick, "dismounted-by", "${e.entity.type} ${e.entity.entityId}") }
        (e.entity as? Player)?.let { get(it)?.log(tick, "dismount", "${e.dismounted.type}") }
    }

    companion object {
        /** Client-only map ids, far above ids the server hands out for real maps. */
        const val MAP_ID_BASE = 1_900_000_000
    }
}

internal fun PackWait.allowsGrace(selfHosted: Boolean) = this == PackWait.GLYPH && !selfHosted

internal fun LifeState.shouldSuspendAfterFailure(ready: Boolean, pending: Boolean) =
    !ready && !pending && (this == LifeState.WAIT_PACK || this == LifeState.WAIT_SPAWN || this == LifeState.ACTIVE)

object NmsPatchFactory : PatchFactory {
    override fun patch(mapId: Int, x: Int, y: Int, w: Int, h: Int, data: ByteArray): Any = Nms.mapPatch(mapId, x, y, w, h, data)
    override fun bundle(packets: List<Any>): Any = Nms.bundle(packets)
}

class PlayerSink(private val player: Player) : PacketSink {
    override fun send(packet: Any, approxBytes: Int) {
        if (player.isOnline) Nms.send(player, packet)
    }
}
