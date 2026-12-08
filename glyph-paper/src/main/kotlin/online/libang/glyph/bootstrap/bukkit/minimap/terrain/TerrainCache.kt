package online.libang.glyph.bootstrap.bukkit.minimap.terrain

import org.bukkit.ChunkSnapshot
import org.bukkit.World
import org.bukkit.block.data.BlockData
import online.libang.glyph.bootstrap.bukkit.minimap.Stats
import java.util.UUID
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * One chunk column of map data, shared by every player. [packed] holds MapColor packed ids:
 * final values for water (brightness by depth) and NONE, and base*4+NORMAL for land, whose
 * brightness depends on the column to the north and is resolved when sampling.
 */
class Tile(@JvmField val packed: ByteArray, @JvmField val height: ShortArray) {
    @Volatile @JvmField var lastAccess: Long = 0

    /**
     * Zoom levels 1..3: cells of 2^k x 2^k blocks (all inside the chunk), holding the most frequent
     * colour of the cell (like vanilla maps) and the mean height used for shading. Index k-1.
     */
    @JvmField val levelPacked = arrayOfNulls<ByteArray>(3)
    @JvmField val levelHeight = arrayOfNulls<ShortArray>(3)

    fun sameAs(o: Tile) = packed.contentEquals(o.packed) && height.contentEquals(o.height)

    fun buildLevels(waterBase: Int) {
        val counts = IntArray(64)
        for (k in 1..3) {
            val n = 16 shr k
            val lp = ByteArray(n * n)
            val lh = ShortArray(n * n)
            for (cz in 0 until n) for (cx in 0 until n) {
                counts.fill(0)
                var hSum = 0
                var best = 0
                for (dz in 0 until (1 shl k)) for (dx in 0 until (1 shl k)) {
                    val i = (((cz shl k) + dz) shl 4) or ((cx shl k) + dx)
                    val base = (packed[i].toInt() and 255) shr 2
                    hSum += height[i]
                    if (base != 0 && ++counts[base] > counts[best]) best = base
                }
                val ci = cz * n + cx
                lh[ci] = (hSum shr (2 * k)).toShort()
                lp[ci] = if (best == 0) 0 else if (best == waterBase) {
                    // Water keeps the depth brightness of its first column in the cell.
                    var v = 0
                    for (dz in 0 until (1 shl k)) for (dx in 0 until (1 shl k)) {
                        val p = packed[(((cz shl k) + dz) shl 4) or ((cx shl k) + dx)].toInt() and 255
                        if (v == 0 && (p shr 2) == waterBase) v = p
                    }
                    v.toByte()
                } else (best * 4 + 1).toByte()
            }
            levelPacked[k - 1] = lp
            levelHeight[k - 1] = lh
        }
    }
}

data class TileKey(val world: UUID, val cx: Int, val cz: Int)

fun chunkKey(cx: Int, cz: Int): Long = (cx.toLong() shl 32) or (cz.toLong() and 0xFFFFFFFFL)

/**
 * Shared, bounded terrain cache. Thread rules:
 *  - [sampler]/[want] are safe from any thread (composer threads call them);
 *  - [tick], [onChunkLoad], [evict], [pruneMissing] run on the main thread; [markDirty] is also
 *    safe off the main thread (block events are expected on it, but forks may differ);
 *  - tile computation runs on a bounded worker pool from main-thread snapshots.
 * Finished tiles whose content changed are queued in [changed] for main-thread dispatch.
 *
 * Chunk loading: only chunks the server already has loaded are read ([World.isChunkLoaded] is
 * checked on the main thread right before the snapshot). The cache never loads or generates a
 * chunk and never adds a chunk ticket; unloaded chunks are remembered in [missing] (pruned to
 * active windows by [pruneMissing]) and sampled when a ChunkLoadEvent reports them.
 */
class TerrainCache(
    private val stats: Stats,
    workerThreads: Int,
    workerQueue: Int,
    private val colorOf: (BlockData) -> Int,
    private val waterBase: Int,
) {
    private val worlds = ConcurrentHashMap<UUID, ConcurrentHashMap<Long, Tile>>()
    private val wanted: MutableSet<TileKey> = ConcurrentHashMap.newKeySet()
    private val inflight: MutableSet<TileKey> = ConcurrentHashMap.newKeySet()
    private val missing: MutableSet<TileKey> = ConcurrentHashMap.newKeySet()
    private val dirty = ConcurrentHashMap<TileKey, Long>()
    val changed = ConcurrentLinkedQueue<TileKey>()
    private val clock = AtomicLong()
    private val size = AtomicInteger()
    private val colorCache = ConcurrentHashMap<BlockData, Int>()
    private val threadIds = AtomicInteger()
    private val executor = ThreadPoolExecutor(
        workerThreads, workerThreads, 30, TimeUnit.SECONDS, ArrayBlockingQueue(workerQueue),
    ) { r -> Thread(r, "DongwonMinimap-terrain-${threadIds.incrementAndGet()}").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1 } }

    val tileCount get() = size.get()
    val queued get() = executor.queue.size
    val wantedCount get() = wanted.size
    val missingCount get() = missing.size

    fun tiles(world: UUID): ConcurrentHashMap<Long, Tile> = worlds.computeIfAbsent(world) { ConcurrentHashMap() }

    fun has(world: UUID, cx: Int, cz: Int) = worlds[world]?.containsKey(chunkKey(cx, cz)) == true

    fun want(world: UUID, cx: Int, cz: Int) {
        val k = TileKey(world, cx, cz)
        if (!inflight.contains(k)) wanted.add(k)
    }

    /** Sampler bound to one world; not thread-safe, create one per compose job. */
    fun sampler(world: UUID) = Sampler(world, tiles(world))

    inner class Sampler(private val world: UUID, private val map: ConcurrentHashMap<Long, Tile>) {
        private var lastKey = Long.MIN_VALUE
        private var last: Tile? = null
        private val now = clock.get()
        var misses = 0
            private set

        private fun tile(cx: Int, cz: Int, request: Boolean): Tile? {
            val k = chunkKey(cx, cz)
            if (k == lastKey) return last
            val t = map[k]
            lastKey = k
            last = t
            if (t == null) {
                misses++
                if (request) want(world, cx, cz)
            } else {
                t.lastAccess = now
            }
            return t
        }

        /**
         * Packed map colour of the cell whose north-west block is (x, z); [step] is the cell size in
         * blocks (1, 2, 4 or 8, cells aligned to multiples of step). 0 = not ready.
         */
        fun color(x: Int, z: Int, step: Int): Int {
            if (step > 1) return levelColor(x, z, step)
            val t = tile(x shr 4, z shr 4, true) ?: return 0
            val i = ((z and 15) shl 4) or (x and 15)
            val p = t.packed[i].toInt() and 255
            val base = p shr 2
            if (base == 0 || base == waterBase) return p
            val h = t.height[i].toInt()
            val nz = z - step
            val n = if ((nz shr 4) == (z shr 4)) t else tile(x shr 4, nz shr 4, false)
            val b = if (n == null) 1 else {
                val nh = n.height[((nz and 15) shl 4) or (x and 15)].toInt()
                if (h > nh) 2 else if (h < nh) 0 else 1
            }
            return base * 4 + b
        }

        private fun levelColor(x: Int, z: Int, step: Int): Int {
            val k = Integer.numberOfTrailingZeros(step)
            val t = tile(x shr 4, z shr 4, true) ?: return 0
            val lp = t.levelPacked[k - 1] ?: return 0
            val n = 16 shr k
            val i = ((z and 15) shr k) * n + ((x and 15) shr k)
            val p = lp[i].toInt() and 255
            val base = p shr 2
            if (base == 0 || base == waterBase) return p
            val h = t.levelHeight[k - 1]!![i].toInt()
            val nz = z - step
            val nt = if ((nz shr 4) == (z shr 4)) t else tile(x shr 4, nz shr 4, false)
            val b = nt?.levelHeight?.get(k - 1)?.let { nh ->
                val v = nh[((nz and 15) shr k) * n + ((x and 15) shr k)].toInt()
                if (h > v) 2 else if (h < v) 0 else 1
            } ?: 1
            return base * 4 + b
        }
    }

    // ------------------------------------------------------------------ main thread

    fun markDirty(world: UUID, cx: Int, cz: Int, tick: Long) {
        val k = TileKey(world, cx, cz)
        if (worlds[world]?.containsKey(chunkKey(cx, cz)) == true || wanted.contains(k)) dirty[k] = tick
    }

    fun onChunkLoad(world: UUID, cx: Int, cz: Int) {
        val k = TileKey(world, cx, cz)
        if (missing.remove(k)) wanted.add(k)
    }

    fun forgetWorld(world: UUID) {
        worlds.remove(world)?.let { size.addAndGet(-it.size) }
        wanted.removeIf { it.world == world }
        missing.removeIf { it.world == world }
        dirty.keys.removeIf { it.world == world }
    }

    /**
     * Per-tick work: promote debounced dirty chunks, then snapshot up to [budget] wanted chunks
     * and hand them to the workers. Returns the number of snapshots taken.
     */
    fun tick(tick: Long, refreshDue: Boolean, debounce: Int, budget: Int, worldById: (UUID) -> World?): Int {
        clock.set(tick)
        if (refreshDue && dirty.isNotEmpty()) {
            val it = dirty.entries.iterator()
            while (it.hasNext()) {
                val e = it.next()
                if (tick - e.value >= debounce) { wanted.add(e.key); it.remove() }
            }
        }
        if (wanted.isEmpty()) return 0
        var taken = 0
        var busy: ArrayList<TileKey>? = null
        val iter = wanted.iterator()
        while (iter.hasNext() && taken < budget) {
            if (executor.queue.remainingCapacity() == 0) { stats.workerFull.increment(); break }
            val k = iter.next()
            iter.remove()
            if (!inflight.add(k)) { (busy ?: ArrayList<TileKey>().also { busy = it }).add(k); continue }
            val world = worldById(k.world)
            if (world == null || !world.isChunkLoaded(k.cx, k.cz)) {
                inflight.remove(k)
                if (world != null) missing.add(k)
                continue
            }
            val t0 = System.nanoTime()
            val snap = world.getChunkAt(k.cx, k.cz).getChunkSnapshot(true, false, false)
            stats.snapshotNanos.add(System.nanoTime() - t0)
            stats.snapshots.increment()
            taken++
            val minY = world.minHeight
            try {
                executor.execute { computeAndStore(k, snap, minY) }
            } catch (_: RejectedExecutionException) {
                inflight.remove(k)
                wanted.add(k)
                stats.workerFull.increment()
                break
            }
        }
        busy?.let { wanted.addAll(it) } // changed again while being computed: sample once more later
        return taken
    }

    /** Puts a tile, keeping the size count used by [evict]; returns the previous tile. */
    internal fun store(world: UUID, cx: Int, cz: Int, tile: Tile): Tile? =
        tiles(world).put(chunkKey(cx, cz), tile).also { if (it == null) size.incrementAndGet() }

    private fun computeAndStore(k: TileKey, snap: ChunkSnapshot, minY: Int) {
        try {
            val t0 = System.nanoTime()
            val tile = compute(snap, minY)
            stats.computeNanos.add(System.nanoTime() - t0)
            stats.tilesComputed.increment()
            tile.lastAccess = clock.get()
            val prev = store(k.world, k.cx, k.cz, tile)
            if (prev == null || !prev.sameAs(tile)) changed.add(k) else stats.tilesUnchanged.increment()
        } catch (t: Throwable) {
            stats.computeErrors.increment()
            stats.lastError = t.toString()
        } finally {
            inflight.remove(k)
        }
    }

    private fun color(data: BlockData): Int = colorCache.computeIfAbsent(data, colorOf)

    private fun surfaceY(s: ChunkSnapshot, x: Int, z: Int, minY: Int): Int {
        var y = s.getHighestBlockYAt(x, z)
        var i = 0
        while (i < 8 && y > minY) {
            if (color(s.getBlockData(x, y, z)) != 0) return y
            i++; y--
        }
        return y
    }

    fun compute(s: ChunkSnapshot, minY: Int): Tile {
        val packed = ByteArray(256)
        val height = ShortArray(256)
        for (z in 0 until 16) for (x in 0 until 16) {
            val i = (z shl 4) or x
            val y = surfaceY(s, x, z, minY)
            height[i] = y.toShort()
            val base = if (y < minY) 0 else color(s.getBlockData(x, y, z))
            packed[i] = when (base) {
                0 -> 0
                waterBase -> {
                    var depth = 0
                    while (depth < 12 && y - depth - 1 > minY && color(s.getBlockData(x, y - depth - 1, z)) == waterBase) depth++
                    (base * 4 + if (depth < 2) 2 else if (depth < 5) 1 else 0).toByte()
                }
                else -> (base * 4 + 1).toByte()
            }
        }
        return Tile(packed, height).also { it.buildLevels(waterBase) }
    }

    /**
     * Drops least-recently sampled tiles when above [max]. [protect] marks tiles still visible to
     * someone (touches lastAccess) before the pass so they survive.
     */
    fun evict(max: Int, protect: () -> Unit): Int {
        if (size.get() <= max) return 0
        protect()
        val all = ArrayList<Triple<UUID, Long, Long>>(size.get())
        for ((w, m) in worlds) for ((k, t) in m) all += Triple(w, k, t.lastAccess)
        all.sortBy { it.third }
        val target = (max * 0.9).toInt()
        var removed = 0
        for ((w, k, _) in all) {
            if (size.get() <= target) break
            if (worlds[w]?.remove(k) != null) { size.decrementAndGet(); removed++ }
        }
        stats.tilesEvicted.add(removed.toLong())
        return removed
    }

    /** Weakly consistent cursor over [missing] for incremental pruning across ticks. */
    fun missingCursor(): MutableIterator<TileKey> = missing.iterator()

    /**
     * Forgets unloaded chunks that no active window covers any more, so [missing] stays bounded by
     * the viewers' windows instead of growing with every chunk a player has ever looked past. A
     * dropped chunk is requested again by the composer if a window reaches it later. Examines at
     * most [limit] entries from [cursor]; returns the number removed.
     */
    fun pruneMissing(cursor: MutableIterator<TileKey>, limit: Int, keep: (TileKey) -> Boolean): Int {
        var removed = 0
        var seen = 0
        while (seen < limit && cursor.hasNext()) {
            seen++
            if (!keep(cursor.next())) { cursor.remove(); removed++ }
        }
        return removed
    }

    fun touch(world: UUID, cx: Int, cz: Int) {
        worlds[world]?.get(chunkKey(cx, cz))?.lastAccess = clock.get()
    }

    fun shutdown() {
        executor.shutdownNow()
    }

    fun clear() {
        worlds.clear(); wanted.clear(); missing.clear(); dirty.clear(); changed.clear(); size.set(0)
    }
}
