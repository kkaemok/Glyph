package online.libang.glyph.bootstrap.bukkit.minimap.session

import online.libang.glyph.bootstrap.bukkit.minimap.Stats
import online.libang.glyph.minimap.MapCodec
import online.libang.glyph.bootstrap.bukkit.minimap.terrain.TerrainCache
import java.util.UUID
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean

/** Where map packets go; real players use the connection, the benchmark counts bytes. Thread-safe. */
interface PacketSink {
    fun send(packet: Any, approxBytes: Int)
}

/** Builds packets for the sink; real players use [online.libang.glyph.bootstrap.bukkit.minimap.nms.Nms], tests may fake it. */
interface PatchFactory {
    fun patch(mapId: Int, x: Int, y: Int, w: Int, h: Int, data: ByteArray): Any
    fun bundle(packets: List<Any>): Any
}

/** Runs jobs one at a time, in submission order, on a shared pool. */
class SerialQueue(private val pool: Executor) {
    private val queue = ConcurrentLinkedQueue<Runnable>()
    private val running = AtomicBoolean()

    val idle get() = queue.isEmpty() && !running.get()

    fun submit(job: Runnable) {
        queue.add(job)
        schedule()
    }

    private fun schedule() {
        if (running.compareAndSet(false, true)) {
            try {
                pool.execute(::drain)
            } catch (t: Throwable) {
                running.set(false)
                throw t
            }
        }
    }

    private fun drain() {
        try {
            while (true) {
                val job = queue.poll() ?: break
                try { job.run() } catch (_: Throwable) { /* counted by the job itself */ }
            }
        } finally {
            running.set(false)
            if (queue.isNotEmpty()) schedule()
        }
    }
}

/**
 * One viewer's map texture (ring buffer). Window state is owned by the main thread; texel
 * content is composed on the composer pool from immutable job snapshots, one job at a time per
 * view, and sent as a single bundle so the header and the strips it refers to land together.
 * While a job is still running, new changes accumulate and are merged into the next job.
 */
class MapView(
    val mapId: Int,
    private val cache: TerrainCache,
    private val stats: Stats,
    composer: Executor,
    private val factory: PatchFactory,
    private val sink: PacketSink,
) {
    var scaleExp = 0
        private set
    var rotate = false
        private set
    /** Index of the minimap definition whose layout the shader applies (header digit 7). */
    var definition = 0
        private set
    var world: UUID? = null
        private set
    var hasWindow = false
        private set
    var cU = 0
        private set
    var cV = 0
        private set
    private var seq = 0
    private val rects = ArrayList<IntArray>()
    /** Rectangles of changed tiles; batched (see [TILE_BATCH_TICKS]) unless a scroll job goes out anyway. */
    private val tileRects = ArrayList<IntArray>()
    private var lastTileFlush = -TILE_BATCH_TICKS
    private val seen = HashSet<Int>()
    private var fullPending = false
    private var headerPending = false
    private var fullDeadline = 0L
    private val queue = SerialQueue(composer)
    /** Set when the owning session closes; queued or running compose jobs then send nothing. */
    @Volatile private var closed = false

    var lastSentTick = -1L
        private set

    /** Cancels this view: jobs not yet started are skipped and a running job does not send. */
    fun close() {
        closed = true
    }

    /** Forces a full resend on the next update (new carriers, resource reload, world change). */
    fun invalidate() {
        hasWindow = false
    }

    fun configure(scaleExp: Int, rotate: Boolean, definition: Int = this.definition) {
        if (definition != this.definition) {
            this.definition = definition
            headerPending = true
        }
        val s = scaleExp.coerceIn(0, MapCodec.MAX_SCALE_EXP)
        if (s != this.scaleExp) {
            this.scaleExp = s
            hasWindow = false
        }
        if (rotate != this.rotate) {
            this.rotate = rotate
            headerPending = true
        }
    }

    /** Main thread, every tick while the viewer is active. */
    fun update(tick: Long, world: UUID, x: Double, z: Double, readyFraction: Double, firstMapTimeout: Int, readiness: (MapView) -> Double) {
        if (world != this.world) {
            this.world = world
            hasWindow = false
        }
        val s = 1 shl scaleExp
        val nu = Math.floorDiv(Math.floor(x).toInt(), s)
        val nv = Math.floorDiv(Math.floor(z).toInt(), s)
        if (!hasWindow) {
            cU = nu; cV = nv; hasWindow = true
            rects.clear()
            tileRects.clear()
            fullPending = true
            fullDeadline = tick + firstMapTimeout
        } else if (nu != cU || nv != cV) {
            val strips = MapCodec.shiftRects(cU, cV, nu, nv)
            cU = nu; cV = nv
            if (strips == null) {
                fullPending = true
                fullDeadline = tick // far jump inside the same view: no waiting, tiles fill in later
            } else {
                rects += strips
                seq = (seq + 1) and 15
                headerPending = true
            }
        }
        flush(tick, readyFraction, readiness)
    }

    private fun flush(tick: Long, readyFraction: Double, readiness: (MapView) -> Double) {
        if (!queue.idle) return
        val w = world ?: return
        if (fullPending) {
            if (tick < fullDeadline && readiness(this) < readyFraction) return
            fullPending = false
            headerPending = false
            rects.clear()
            tileRects.clear()
            submit(w, null, true, tick)
            return
        }
        val tilesDue = tileRects.isNotEmpty() && tick - lastTileFlush >= TILE_BATCH_TICKS
        if (rects.isEmpty() && !headerPending && !tilesDue) return
        if (tileRects.isNotEmpty()) {
            rects += tileRects
            tileRects.clear()
            lastTileFlush = tick
        }
        // Repeated changes of one tile produce identical rectangles.
        if (rects.size > 1) {
            seen.clear()
            // x, y < 128 and w, h <= 128: the rectangle packs into one int.
            rects.retainAll { seen.add((it[0] shl 24) or (it[1] shl 16) or (it[2] shl 8) or it[3]) }
        }
        // Cost in bytes: pixels plus per-patch overhead. A full map costs 16 KiB; many small
        // rectangles (a chunk is 2x2 cells at zoom 3) stay far cheaper than a full resend.
        var cost = 0
        for (r in rects) cost += r[2] * r[3] + PATCH_OVERHEAD
        if (cost > FULL_RESEND_COST || rects.size > MAX_RECTS) {
            rects.clear()
            headerPending = false
            submit(w, null, true, tick)
            return
        }
        val job = ArrayList(rects)
        rects.clear()
        val header = headerPending
        headerPending = false
        submit(w, job, header, tick)
    }

    private fun submit(world: UUID, strips: List<IntArray>?, header: Boolean, tick: Long) {
        val scale = scaleExp
        val u = cU
        val v = cV
        val head = MapCodec.header(scale, if (rotate) MapCodec.FLAG_ROTATE else 0, u, v, seq, definition)
        lastSentTick = tick
        queue.submit {
            if (closed) return@submit
            val t0 = System.nanoTime()
            try {
                val sampler = cache.sampler(world)
                val packets = ArrayList<Any>(4)
                var bytes = 0
                fun patch(x0: Int, y0: Int, w: Int, h: Int) {
                    val data = ByteArray(w * h)
                    val step = 1 shl scale
                    for (j in 0 until h) {
                        val ty = y0 + j
                        if (ty == 0) {
                            for (i in 0 until w) { val tx = x0 + i; if (tx < head.size) data[i + j * w] = head[tx] }
                            continue
                        }
                        val bz = MapCodec.cellV(ty, v) * step
                        for (i in 0 until w) {
                            val bx = MapCodec.cellU(x0 + i, u) * step
                            data[i + j * w] = sampler.color(bx, bz, step).toByte()
                        }
                    }
                    packets += factory.patch(mapId, x0, y0, w, h, data)
                    bytes += w * h + 12
                }
                if (strips == null) {
                    patch(0, 0, MapCodec.TW, MapCodec.TW)
                    stats.fullMaps.increment()
                } else {
                    for (r in strips) patch(r[0], r[1], r[2], r[3])
                    stats.strips.add(strips.size.toLong())
                    if (header) { patch(0, 0, MapCodec.HEADER_LEN, 1); stats.headers.increment() }
                }
                stats.sampleMisses.add(sampler.misses.toLong())
                if (packets.isNotEmpty() && !closed) {
                    sink.send(factory.bundle(packets), bytes + (if (packets.size > 1) 2 * packets.size else 0))
                    stats.packets.add(packets.size.toLong())
                    stats.bytes.add(bytes.toLong())
                }
            } catch (t: Throwable) {
                stats.lastError = "compose: $t"
            } finally {
                stats.composeNanos.add(System.nanoTime() - t0)
                stats.composeJobs.increment()
            }
        }
    }

    companion object {
        /** Approximate bytes per map patch beyond its pixels (packet id, map id, offsets, sizes). */
        const val PATCH_OVERHEAD = 16
        /** Above this many bytes of pending rectangles a single full map (16 KiB) is sent instead. */
        const val FULL_RESEND_COST = 8192
        /** Upper bound on patches in one bundle (the client accepts up to 4096). */
        const val MAX_RECTS = 256
        /**
         * Changed tiles are sent at most this often per viewer. Scrolling strips are never delayed
         * (they keep the map in step with the camera) and carry pending tile rectangles with them.
         */
        const val TILE_BATCH_TICKS = 4L
    }

    /** Main thread: a tile changed; re-send the cells it covers (plus the row south of it, whose shading uses it). */
    fun onTile(world: UUID, cx: Int, cz: Int) {
        if (!hasWindow || world != this.world || fullPending) return
        tileRects += MapCodec.blockRects(cx * 16, cz * 16, cx * 16 + 15, cz * 16 + 16, scaleExp, cU, cV)
    }

    /** Chunk range covered by the window (inclusive): minCx, minCz, maxCx, maxCz. */
    fun chunkRange(): IntArray {
        val s = 1 shl scaleExp
        return intArrayOf(
            Math.floorDiv((cU - 64) * s, 16), Math.floorDiv((cV - 63) * s, 16),
            Math.floorDiv((cU + 63) * s + s - 1, 16), Math.floorDiv((cV + 63) * s + s - 1, 16),
        )
    }
}
