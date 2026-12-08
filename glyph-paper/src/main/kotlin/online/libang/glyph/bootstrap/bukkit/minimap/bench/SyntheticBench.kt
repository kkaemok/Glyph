package online.libang.glyph.bootstrap.bukkit.minimap.bench

import org.bukkit.Bukkit
import org.bukkit.World
import org.bukkit.scheduler.BukkitTask
import online.libang.glyph.bootstrap.bukkit.minimap.MinimapRuntime
import online.libang.glyph.bootstrap.bukkit.minimap.session.MapView
import online.libang.glyph.bootstrap.bukkit.minimap.session.NmsPatchFactory
import online.libang.glyph.bootstrap.bukkit.minimap.session.PacketSink
import java.io.File
import java.util.concurrent.CompletableFuture
import java.util.concurrent.atomic.LongAdder
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

/** Where benchmark progress and results go (a command source). */
fun interface BenchOutput { fun sendMessage(message: String) }

/**
 * Multi-viewer benchmark: N virtual viewers random-walk at sprint speed inside a force-loaded
 * region and run the real map pipeline (window updates, shared terrain cache, composer pool,
 * packet construction). Packets are built but counted instead of sent, so no clients are needed.
 * Main-thread cost is measured around the viewers' per-tick work; terrain and composer costs come
 * from the shared counters. Results are appended to plugins/Glyph/minimap-bench.csv.
 */
class SyntheticBench(private val plugin: MinimapRuntime) {
    private class Walker(val view: MapView, var x: Double, var z: Double, var heading: Double)

    private class CountingSink : PacketSink {
        val bytes = LongAdder()
        val packets = LongAdder()
        override fun send(packet: Any, approxBytes: Int) { bytes.add(approxBytes.toLong()); packets.increment() }
    }

    private var task: BukkitTask? = null
    /** Chunk area holding plugin tickets (world, c0x, c1x, c0z, c1z) from start until release. */
    private var ticketed: Pair<World, IntArray>? = null
    val running get() = task != null || ticketed != null
    val views = ArrayList<MapView>()

    /** Plugin disable: stops a running benchmark and releases its chunk tickets. */
    fun stop() {
        task?.cancel(); task = null
        for (v in views) v.close()
        views.clear()
        ticketed?.let { (w, r) -> release(w, r[0], r[1], r[2], r[3]) }
    }

    fun start(sender: BenchOutput, n: Int, seconds: Int, radius: Int, zoom: Int, world: World) {
        if (running) { sender.sendMessage("A benchmark is already running"); return }
        val cx = world.spawnLocation.blockX
        val cz = world.spawnLocation.blockZ
        val margin = (64 shl zoom) + 32
        val c0x = (cx - radius - margin) shr 4
        val c1x = (cx + radius + margin) shr 4
        val c0z = (cz - radius - margin) shr 4
        val c1z = (cz + radius + margin) shr 4
        val futures = ArrayList<CompletableFuture<*>>()
        ticketed = world to intArrayOf(c0x, c1x, c0z, c1z)
        for (x in c0x..c1x) for (z in c0z..c1z) {
            world.addPluginChunkTicket(x, z, plugin.bukkit)
            futures += world.getChunkAtAsync(x, z)
        }
        sender.sendMessage("Bench: loading ${futures.size} chunks around spawn of ${world.name}...")
        CompletableFuture.allOf(*futures.toTypedArray()).whenComplete { _, err ->
            if (!plugin.isEnabled) return@whenComplete // tickets already released by stop()
            Bukkit.getScheduler().runTask(plugin.bukkit, Runnable {
                if (ticketed == null) return@Runnable
                if (err != null) { sender.sendMessage("Bench: chunk loading failed: $err"); release(world, c0x, c1x, c0z, c1z); return@Runnable }
                run(sender, n, seconds, radius, zoom, world, cx, cz) { release(world, c0x, c1x, c0z, c1z) }
            })
        }
    }

    private fun release(world: World, c0x: Int, c1x: Int, c0z: Int, c1z: Int) {
        ticketed = null
        for (x in c0x..c1x) for (z in c0z..c1z) world.removePluginChunkTicket(x, z, plugin.bukkit)
    }

    private fun run(sender: BenchOutput, n: Int, seconds: Int, radius: Int, zoom: Int, world: World, cx: Int, cz: Int, done: () -> Unit) {
        val rnd = Random(42)
        val sink = CountingSink()
        val walkers = (0 until n).map {
            val a = rnd.nextDouble() * Math.PI * 2
            val r = rnd.nextDouble() * radius
            val view = MapView(2_100_000_000 + it, plugin.cache, plugin.stats, plugin.composer, NmsPatchFactory, sink)
            view.configure(zoom, false)
            Walker(view, cx + cos(a) * r, cz + sin(a) * r, rnd.nextDouble() * Math.PI * 2)
        }
        views.clear()
        views += walkers.map { it.view }
        plugin.stats.reset()
        val worldId = world.uid
        val ticks = seconds * 20
        val mainNanos = LongAdder()
        val mspt = ArrayList<Double>()
        val tileStart = plugin.cache.tileCount
        var t = 0
        val speed = 5.6 / 20.0 // sprinting, blocks per tick
        task = Bukkit.getScheduler().runTaskTimer(plugin.bukkit, Runnable {
            val t0 = System.nanoTime()
            for (w in walkers) {
                if (rnd.nextInt(40) == 0) w.heading += (rnd.nextDouble() - 0.5) * 2.0
                if (hypot(w.x - cx, w.z - cz) > radius) w.heading = Math.atan2(cz - w.z, cx - w.x)
                w.x += cos(w.heading) * speed
                w.z += sin(w.heading) * speed
                w.view.update(plugin.tick, worldId, w.x, w.z, plugin.cfg.firstMapReadyFraction, plugin.cfg.firstMapTimeoutTicks, plugin.sessions::readiness)
            }
            mainNanos.add(System.nanoTime() - t0)
            if (t % 20 == 0) mspt += Bukkit.getServer().averageTickTime
            if (++t >= ticks) {
                task?.cancel(); task = null
                // Views are closed after the report, once their last compose jobs have been counted.
                val finished = ArrayList(views)
                views.clear()
                // Let queued compose jobs finish before reading the counters.
                Bukkit.getScheduler().runTaskLater(plugin.bukkit, Runnable {
                    report(sender, n, seconds, radius, zoom, mainNanos.sum(), ticks, sink, mspt, plugin.cache.tileCount - tileStart)
                    finished.forEach { it.close() }
                    done()
                }, 20L)
            }
        }, 1L, 1L)
        sender.sendMessage("Bench: $n viewers, ${seconds}s, radius $radius, zoom $zoom started")
    }

    private fun report(sender: BenchOutput, n: Int, seconds: Int, radius: Int, zoom: Int, mainNanos: Long, ticks: Int,
                       sink: CountingSink, mspt: List<Double>, newTiles: Int) {
        val st = plugin.stats
        val mainPerTickUs = mainNanos / 1000.0 / ticks
        val terrainMainUs = st.snapshotNanos.sum() / 1000.0 / ticks
        val composeMs = st.composeNanos.sum() / 1e6
        val computeMs = st.computeNanos.sum() / 1e6
        val kibPerViewerSec = sink.bytes.sum() / 1024.0 / n / seconds
        val avgMspt = if (mspt.isEmpty()) 0.0 else mspt.average()
        val lines = listOf(
            "viewers=$n seconds=$seconds radius=$radius zoom=$zoom",
            "main: viewers %.1f us/tick (%.2f us/viewer), snapshots %.1f us/tick (%d snapshots)".format(mainPerTickUs, mainPerTickUs / n, terrainMainUs, st.snapshots.sum()),
            "async: compose %.1f ms total (%d jobs, %.3f ms/job), terrain compute %.1f ms (%d tiles, %d unchanged)".format(composeMs, st.composeJobs.sum(),
                if (st.composeJobs.sum() == 0L) 0.0 else composeMs / st.composeJobs.sum(), computeMs, st.tilesComputed.sum(), st.tilesUnchanged.sum()),
            "traffic: %.2f KiB/s per viewer, %d bundles, full maps %d, strips %d, headers %d".format(kibPerViewerSec, sink.packets.sum(), st.fullMaps.sum(), st.strips.sum(), st.headers.sum()),
            "cache: +%d tiles (total %d), sample misses %d, worker-full %d, evicted %d; server MSPT avg %.2f".format(newTiles, plugin.cache.tileCount,
                st.sampleMisses.sum(), st.workerFull.sum(), st.tilesEvicted.sum(), avgMspt),
        )
        for (l in lines) { sender.sendMessage("Bench: $l"); plugin.logger.info("Bench: $l") }
        val csv = File(plugin.bukkit.dataFolder, "minimap-bench.csv")
        if (!csv.exists()) csv.writeText("viewers,seconds,radius,zoom,main_us_tick,main_us_viewer,snapshot_us_tick,snapshots,compose_ms,compose_jobs,compute_ms,tiles,kib_s_viewer,full_maps,strips,mspt\n")
        csv.appendText("%d,%d,%d,%d,%.2f,%.3f,%.2f,%d,%.1f,%d,%.1f,%d,%.3f,%d,%d,%.2f\n".format(n, seconds, radius, zoom, mainPerTickUs, mainPerTickUs / n,
            terrainMainUs, st.snapshots.sum(), composeMs, st.composeJobs.sum(), computeMs, st.tilesComputed.sum(), kibPerViewerSec, st.fullMaps.sum(), st.strips.sum(), avgMspt))
    }
}
