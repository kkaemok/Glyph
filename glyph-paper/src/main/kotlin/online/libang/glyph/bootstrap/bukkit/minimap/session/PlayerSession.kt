package online.libang.glyph.bootstrap.bukkit.minimap.session

import net.kyori.adventure.key.Key
import online.libang.glyph.api.minimap.Waypoint
import online.libang.glyph.minimap.MinimapDefinition
import org.bukkit.entity.Player
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.ArrayDeque
import java.util.UUID

enum class LifeState {
    /** Disabled by the player or an operator; no carriers. */
    OFF,
    /** Waiting until the client has applied a resource pack with the shaders. */
    WAIT_PACK,
    /** Pack is ready; carriers are created at [PlayerSession.startAt]. */
    WAIT_SPAWN,
    /** Carriers exist on the client and the map is updated. */
    ACTIVE,
    /** Could not start (pack declined/failed/timed out, disabled world); see [PlayerSession.reason]. */
    SUSPENDED,
}

/** Client-only entity ids of one player's carriers (never used by the server's entity tracker). */
class CarrierIds(val frameDown: Int, val frameUp: Int, val markers: Int, val self: Int) {
    val all get() = intArrayOf(frameDown, frameUp, markers, self)
}

/** Bounded per-player event log for /glyph minimap debug. */
class History(private val capacity: Int) {
    private val lines = ArrayDeque<String>()
    private val fmt = DateTimeFormatter.ofPattern("HH:mm:ss.SSS")

    @Synchronized
    fun add(tick: Long, event: String, detail: String) {
        if (lines.size >= capacity) lines.removeFirst()
        lines.addLast("${LocalTime.now().format(fmt)} t$tick $event${if (detail.isEmpty()) "" else " $detail"}")
    }

    @Synchronized
    fun lines(): List<String> = lines.toList()
}

class PlayerSession(
    val player: Player,
    val ids: CarrierIds,
    val view: MapView,
    val history: History,
    /** The definition this player's minimap uses; replaced on reload when its index changes. */
    var definition: MinimapDefinition,
) {
    val uuid: UUID = player.uniqueId
    var state = LifeState.OFF
    var reason = ""
    var enabled = true
    var startAt = 0L
    var noPackUntil = 0L
    var packDeadline = 0L
    var packReady = false
    var sawPackStatus = false
    val packsPending = HashSet<UUID>()

    var respawnAt = -1L
    var respawnReason = ""
    var lastRespawn = Long.MIN_VALUE / 2
    var respawns = 0
    var spawnedAtX = 0.0
    var spawnedAtZ = 0.0

    /** Read by the netty passenger guard. Empty while no carriers exist on the client. */
    @Volatile var guardRiders: IntArray = IntArray(0)
    @Volatile var vehicleId: Int = player.entityId

    val waypoints = LinkedHashMap<Key, Waypoint>()
    /** [online.libang.glyph.minimap.MinimapApiImpl.globalVersion] the markers were last built for. */
    var globalsSeen = -1
    var providerWaypoints: List<Waypoint> = emptyList()
    var providersStale = true
    var markersDirty = true
    /** Last marker text sent to the current carriers; null after (re-)creation forces a send. */
    var lastMarkers: Any? = null
    var markerSentX = Double.NaN
    var markerSentZ = Double.NaN
    var hasFarMarker = false

    fun log(tick: Long, event: String, detail: String = "") = history.add(tick, event, detail)
}
