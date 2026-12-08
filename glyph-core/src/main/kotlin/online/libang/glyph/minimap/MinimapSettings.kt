package online.libang.glyph.minimap

import kr.toxicity.hud.api.yaml.YamlObject

/**
 * When carriers may be created after a player joins or receives a pack (GLYPH_MINIMAP.md, "Lifecycle").
 *  - GLYPH: wait until the client loaded Glyph's own pack; with no pack offered during play, assume it was applied
 *    at configuration.
 *  - ANY: wait for any pack sent during play.
 *  - NONE: start after `start-delay-ticks`.
 */
enum class PackWait { GLYPH, ANY, NONE }

/** Runtime settings from `minimap.yml`; appearance lives in the definitions of the `minimaps` folder. */
data class MinimapSettings(
    val enabled: Boolean,
    val defaultMinimap: String,
    val defaultEnabled: Boolean,
    val defaultZoom: Int,
    val defaultRotate: Boolean,
    val maxWaypoints: Int,
    val farRefreshBlocks: Double,
    val refreshIntervalTicks: Int,
    val debounceTicks: Int,
    val snapshotsPerTick: Int,
    val workerThreads: Int,
    val workerQueue: Int,
    val maxTiles: Int,
    val revalidateSeconds: Int,
    val firstMapReadyFraction: Double,
    val firstMapTimeoutTicks: Int,
    val disabledWorlds: Set<String>,
    val waitForPack: PackWait,
    val noPackGraceTicks: Int,
    val packTimeoutSeconds: Int,
    val startDelayTicks: Int,
    val teleportRespawnDistance: Double,
    val respawnCooldownTicks: Int,
    val passengerGuard: Boolean,
    val historySize: Int,
    val debugLog: Boolean,
) {
    companion object {
        val DISABLED = parse(null) {}.copy(enabled = false)

        /** Clamps out-of-range numbers and replaces unknown values, reporting each correction through [warn]. */
        fun parse(c: YamlObject?, warn: (String) -> Unit): MinimapSettings {
            fun d(path: String, def: Double, min: Double, max: Double): Double {
                val v = c?.at(path)?.asDouble() ?: return def
                if (v < min || v > max) { warn("$path=$v outside [$min, $max]; clamped"); return v.coerceIn(min, max) }
                return v
            }
            fun i(path: String, def: Int, min: Int, max: Int): Int {
                val v = c?.at(path)?.asInt() ?: return def
                if (v < min || v > max) { warn("$path=$v outside [$min, $max]; clamped"); return v.coerceIn(min, max) }
                return v
            }
            fun b(path: String, def: Boolean) = c?.at(path)?.asBoolean() ?: def
            fun s(path: String, def: String) = c?.at(path)?.asString() ?: def
            val rotation = s("defaults.rotation", "north-up")
            val rotate = when (rotation.lowercase()) {
                "north-up" -> false
                "player-relative" -> true
                else -> { warn("defaults.rotation=$rotation unknown; using north-up"); false }
            }
            val wait = s("lifecycle.wait-for-pack", "glyph").let { raw ->
                PackWait.entries.firstOrNull { it.name.equals(raw, true) } ?: run { warn("lifecycle.wait-for-pack=$raw unknown; using glyph"); PackWait.GLYPH }
            }
            return MinimapSettings(
                enabled = b("enabled", false),
                defaultMinimap = s("default-minimap", "default_minimap"),
                defaultEnabled = b("defaults.enabled", true),
                defaultZoom = i("defaults.zoom", 0, 0, MapCodec.MAX_SCALE_EXP),
                defaultRotate = rotate,
                maxWaypoints = i("waypoints.max-per-player", 32, 0, 256),
                farRefreshBlocks = d("waypoints.far-refresh-blocks", 4.0, 1.0, 64.0),
                refreshIntervalTicks = i("terrain.refresh-interval-ticks", 20, 1, 1200),
                debounceTicks = i("terrain.debounce-ticks", 10, 0, 1200),
                snapshotsPerTick = i("terrain.snapshots-per-tick", 24, 1, 512),
                workerThreads = i("terrain.worker-threads", 2, 1, 16),
                workerQueue = i("terrain.worker-queue", 512, 16, 65536),
                maxTiles = i("terrain.max-tiles", 16384, 256, 1_000_000),
                revalidateSeconds = i("terrain.revalidate-seconds", 30, 0, 86400),
                firstMapReadyFraction = d("terrain.first-map-ready-fraction", 0.9, 0.0, 1.0),
                firstMapTimeoutTicks = i("terrain.first-map-timeout-ticks", 20, 0, 400),
                disabledWorlds = c?.at("terrain.disabled-worlds")?.asArray()?.map { it.asString() }?.toSet() ?: emptySet(),
                waitForPack = wait,
                noPackGraceTicks = i("lifecycle.no-pack-grace-ticks", 60, 0, 6000),
                packTimeoutSeconds = i("lifecycle.pack-timeout-seconds", 120, 5, 3600),
                startDelayTicks = i("lifecycle.start-delay-ticks", 10, 0, 1200),
                teleportRespawnDistance = d("lifecycle.teleport-respawn-distance", 48.0, 8.0, 100_000.0),
                respawnCooldownTicks = i("lifecycle.respawn-cooldown-ticks", 10, 1, 1200),
                passengerGuard = b("lifecycle.passenger-guard", true),
                historySize = i("lifecycle.history-size", 64, 8, 4096),
                debugLog = b("lifecycle.debug-log", false),
            )
        }
    }
}
