package online.libang.glyph.bootstrap.bukkit.minimap

import net.kyori.adventure.key.Key
import online.libang.glyph.bootstrap.bukkit.minimap.bench.SyntheticBench
import online.libang.glyph.bootstrap.bukkit.minimap.nms.Nms
import online.libang.glyph.bootstrap.bukkit.minimap.session.LifeState
import online.libang.glyph.bootstrap.bukkit.minimap.session.SessionManager
import online.libang.glyph.bootstrap.bukkit.minimap.terrain.TerrainCache
import online.libang.glyph.bootstrap.bukkit.minimap.terrain.TerrainListener
import online.libang.glyph.bootstrap.bukkit.minimap.terrain.TileKey
import online.libang.glyph.bootstrap.bukkit.minimap.terrain.chunkKey
import online.libang.glyph.minimap.MapCodec
import online.libang.glyph.minimap.MinimapApiImpl
import online.libang.glyph.minimap.MinimapConfig
import online.libang.glyph.minimap.MinimapDefinition
import online.libang.glyph.minimap.MinimapPack
import online.libang.glyph.minimap.MinimapSettings
import org.bukkit.Bukkit
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener
import online.libang.glyph.bootstrap.bukkit.BukkitBootstrapImpl
import org.bukkit.scheduler.BukkitTask
import java.util.UUID
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * The running minimap: shared terrain cache, composer pool, sessions and the per-tick loop. Created when a reload
 * enables the minimap and closed when one disables it or Glyph shuts down; nothing of it exists in between.
 * Main thread only, except what the cache and the composer pool document as thread-safe.
 */
class MinimapRuntime(val bukkit: BukkitBootstrapImpl, config: MinimapConfig, val api: MinimapApiImpl) {
    private companion object {
        /** Entries of the not-yet-loaded chunk set examined per tick while pruning. */
        const val PRUNE_PER_TICK = 4096
    }

    val logger = bukkit.logger
    val server = bukkit.server
    @Volatile var config: MinimapConfig = config
        private set
    @Volatile var cfg: MinimapSettings = config.settings
    val markerFont: Key get() = MinimapPack.fontKey(config.namespace)
    val stats = Stats()
    val cache: TerrainCache
    val composer: ExecutorService
    val sessions: SessionManager
    val settings: SettingsStore
    val bench: SyntheticBench
    var tick = 0L
        private set
    /** False once closed; queued work checks it before touching the server. */
    @Volatile var isEnabled = true
        private set
    private val listeners = ArrayList<Listener>()
    private var task: BukkitTask? = null

    init {
        verifyPalette()
        settings = SettingsStore(bukkit) { cfg }
        cache = TerrainCache(stats, cfg.workerThreads, cfg.workerQueue, { data ->
            Nms.baseIdByRgb[data.mapColor.asRGB()] ?: 0
        }, Nms.waterBaseId)
        val ids = AtomicInteger()
        composer = Executors.newFixedThreadPool(maxOf(1, minOf(4, Runtime.getRuntime().availableProcessors() / 2))) { r ->
            Thread(r, "Glyph-minimap-composer-${ids.incrementAndGet()}").apply { isDaemon = true }
        }
        sessions = SessionManager(this)
        bench = SyntheticBench(this)
        listeners += sessions
        listeners += TerrainListener(cache) { tick }
        try {
            for (l in listeners) server.pluginManager.registerEvents(l, bukkit)
            task = server.scheduler.runTaskTimer(bukkit, Runnable { onTick() }, 1L, 1L)
            for (p in server.onlinePlayers) sessions.open(p, "minimap enabled", assumePackLoaded = false)
        } catch (failure: Throwable) {
            close("initialization failed")
            throw failure
        }
        logger.info("Minimap started: ${config.definitions.size} definition(s); reflected entity data ids ${Nms.indices}")
    }

    /** The definition named [name], else the configured default. */
    fun definition(name: String?): MinimapDefinition = name?.let { config.byName[it] } ?: config.defaultDefinition

    /**
     * A reload with the minimap still enabled. Definitions are matched by name: sessions whose definition changed
     * index or disappeared switch over; the rebuilt pack Glyph sends makes them wait for the new shaders.
     */
    fun reconfigure(next: MinimapConfig) {
        config = next
        cfg = next.settings
        for (s in sessions.all) {
            sessions.reconcileWorld(s)
            val d = definition(s.definition.name)
            if (d != s.definition) sessions.setDefinition(s, d, save = false)
            s.markersDirty = true
            s.providersStale = true
        }
    }

    fun close(why: String) {
        if (!isEnabled) return
        isEnabled = false
        task?.cancel()
        bench.stop()
        // Only the benchmark adds chunk tickets; this makes their release explicit.
        for (w in server.worlds) w.removePluginChunkTickets(bukkit)
        sessions.closeAll(why)
        for (l in listeners) HandlerList.unregisterAll(l)
        composer.shutdown()
        runCatching { composer.awaitTermination(2, TimeUnit.SECONDS) }
        cache.shutdown()
        logger.info("Minimap stopped ($why)")
    }

    private fun verifyPalette() {
        for (i in 0 until 16) {
            val rgb = Nms.packedRgb(MapCodec.DIGIT_IDS[i])
            check(rgb == MapCodec.DIGIT_RGB[i]) { "Map palette mismatch for minimap digit $i" }
        }
    }

    private fun onTick() {
        val t0 = System.nanoTime()
        tick++
        while (true) {
            val k = cache.changed.poll() ?: break
            sessions.dispatchTile(k.world, k.cx, k.cz)
            for (v in bench.views) v.onTile(k.world, k.cx, k.cz)
        }
        sessions.tick()
        cache.tick(tick, tick % cfg.refreshIntervalTicks == 0L, cfg.debounceTicks, cfg.snapshotsPerTick) { Bukkit.getWorld(it) }
        if (tick % 200 == 0L) cache.evict(cfg.maxTiles) { sessions.protectVisibleTiles() }
        pruneMissing()
        if (cfg.revalidateSeconds > 0) revalidate(cfg.revalidateSeconds * 20L)
        stats.mainTickNanos.add(System.nanoTime() - t0)
        stats.mainTicks.increment()
    }

    private var pruneCursor: MutableIterator<TileKey>? = null

    /**
     * Keeps the cache's set of not-yet-loaded chunks limited to chunks some active window covers.
     * A pass starts every 200 ticks and examines at most [PRUNE_PER_TICK] entries per tick, so a
     * large set (many dispersed viewers at zoom 3) never costs one long tick. Windows are read
     * fresh each tick, so a chunk that has just entered a moving window is never dropped.
     */
    private fun pruneMissing() {
        val cursor = pruneCursor ?: run {
            if (tick % 200 != 100L || cache.missingCount == 0) return
            cache.missingCursor().also { pruneCursor = it }
        }
        // Windows span at most 64 chunks per axis, so bucketing them by 64-chunk regions keeps the
        // test per chunk to the few windows that can contain it.
        val buckets = HashMap<UUID, HashMap<Long, ArrayList<IntArray>>>()
        fun add(world: UUID?, r: IntArray) {
            world ?: return
            val m = buckets.getOrPut(world) { HashMap() }
            for (bx in (r[0] shr 6)..(r[2] shr 6)) for (bz in (r[1] shr 6)..(r[3] shr 6)) m.getOrPut(chunkKey(bx, bz)) { ArrayList() } += r
        }
        for (s in sessions.all) if (s.state == LifeState.ACTIVE) add(s.view.world, s.view.chunkRange())
        for (v in bench.views) add(v.world, v.chunkRange())
        val removed = cache.pruneMissing(cursor, PRUNE_PER_TICK) { k ->
            buckets[k.world]?.get(chunkKey(k.cx shr 6, k.cz shr 6))?.any { r -> k.cx in r[0]..r[2] && k.cz in r[1]..r[3] } == true
        }
        stats.missingPruned.add(removed.toLong())
        if (!cursor.hasNext()) pruneCursor = null
    }

    /**
     * Re-samples each active viewer's window once per period to catch changes made without block
     * events (/fill, WorldEdit, plugins). Viewers are staggered by a phase derived from their UUID
     * so the work is spread over the period instead of arriving in one burst; overlapping windows
     * coalesce in the dirty set, and tiles that come back unchanged send nothing.
     */
    private fun revalidate(period: Long) {
        for (s in sessions.all) {
            if (s.state != LifeState.ACTIVE) continue
            if (Math.floorMod(tick + s.uuid.hashCode(), period) != 0L) continue
            val w = s.view.world ?: continue
            val r = s.view.chunkRange()
            for (x in r[0]..r[2]) for (z in r[1]..r[3]) cache.markDirty(w, x, z, tick - cfg.debounceTicks)
        }
    }
}
