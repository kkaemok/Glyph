package online.libang.glyph.bootstrap.bukkit.minimap

import java.util.concurrent.atomic.LongAdder

/** Process-wide counters; read by /minimap stats and the benchmark. */
class Stats {
    val snapshots = LongAdder()
    val snapshotNanos = LongAdder()
    val tilesComputed = LongAdder()
    val tilesUnchanged = LongAdder()
    val computeNanos = LongAdder()
    val computeErrors = LongAdder()
    val tilesEvicted = LongAdder()
    val workerFull = LongAdder()
    val mainTickNanos = LongAdder()
    val mainTicks = LongAdder()
    val composeNanos = LongAdder()
    val composeJobs = LongAdder()
    val packets = LongAdder()
    val bytes = LongAdder()
    val fullMaps = LongAdder()
    val strips = LongAdder()
    val headers = LongAdder()
    val markerUpdates = LongAdder()
    val carrierSpawns = LongAdder()
    val guardRewrites = LongAdder()
    val sampleMisses = LongAdder()
    val missingPruned = LongAdder()
    @Volatile var lastError: String? = null

    fun snapshot(): Map<String, Long> = linkedMapOf(
        "snapshots" to snapshots.sum(), "snapshotNanos" to snapshotNanos.sum(),
        "tilesComputed" to tilesComputed.sum(), "tilesUnchanged" to tilesUnchanged.sum(),
        "computeNanos" to computeNanos.sum(), "computeErrors" to computeErrors.sum(),
        "tilesEvicted" to tilesEvicted.sum(), "workerFull" to workerFull.sum(),
        "mainTickNanos" to mainTickNanos.sum(), "mainTicks" to mainTicks.sum(),
        "composeNanos" to composeNanos.sum(), "composeJobs" to composeJobs.sum(),
        "packets" to packets.sum(), "bytes" to bytes.sum(), "fullMaps" to fullMaps.sum(),
        "strips" to strips.sum(), "headers" to headers.sum(), "markerUpdates" to markerUpdates.sum(),
        "carrierSpawns" to carrierSpawns.sum(), "guardRewrites" to guardRewrites.sum(),
        "sampleMisses" to sampleMisses.sum(), "missingPruned" to missingPruned.sum(),
    )

    fun reset() {
        listOf(snapshots, snapshotNanos, tilesComputed, tilesUnchanged, computeNanos, computeErrors, tilesEvicted, workerFull,
            mainTickNanos, mainTicks, composeNanos, composeJobs, packets, bytes, fullMaps, strips, headers, markerUpdates,
            carrierSpawns, guardRewrites, sampleMisses, missingPruned).forEach { it.reset() }
    }
}
