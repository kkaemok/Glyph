package online.libang.glyph.bootstrap.bukkit.minimap.session

import online.libang.glyph.bootstrap.bukkit.minimap.Stats
import online.libang.glyph.minimap.MapCodec
import online.libang.glyph.bootstrap.bukkit.minimap.terrain.Tile
import online.libang.glyph.bootstrap.bukkit.minimap.terrain.TerrainCache
import online.libang.glyph.bootstrap.bukkit.minimap.terrain.chunkKey
import java.util.UUID
import java.util.concurrent.Executor
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Drives MapView with a synchronous composer and applies every packet to a simulated client
 * texture, then checks the texture against what the shader would read for the current header.
 */
class MapViewTest {
    private class Patch(val x: Int, val y: Int, val w: Int, val h: Int, val data: ByteArray)
    private class Bundle(val parts: List<Any>)

    private val factory = object : PatchFactory {
        override fun patch(mapId: Int, x: Int, y: Int, w: Int, h: Int, data: ByteArray): Any = Patch(x, y, w, h, data)
        override fun bundle(packets: List<Any>): Any = if (packets.size == 1) packets[0] else Bundle(packets)
    }

    private class Client : PacketSink {
        val tex = Array(128) { IntArray(128) }
        var bundles = 0
        var bytes = 0L
        override fun send(packet: Any, approxBytes: Int) {
            bundles++
            bytes += approxBytes
            val parts = if (packet is Bundle) packet.parts else listOf(packet)
            for (p in parts) {
                p as Patch
                for (j in 0 until p.h) for (i in 0 until p.w) tex[p.y + j][p.x + i] = p.data[i + j * p.w].toInt() and 255
            }
        }
    }

    private val world = UUID.randomUUID()
    private val sync = Executor { it.run() }

    /** Synthetic terrain: flat land with a base colour per chunk, so shading is NORMAL everywhere. */
    private fun cache(): TerrainCache {
        val c = TerrainCache(Stats(), 1, 16, { 0 }, 12)
        return c
    }

    private fun base(cx: Int, cz: Int) = 1 + Math.floorMod(cx * 7 + cz * 13, 40) // never water (12) by construction below
        .let { if (it == 12) 13 else it }

    private fun fill(c: TerrainCache, cx: Int, cz: Int) {
        val b = base(cx, cz)
        c.tiles(world)[chunkKey(cx, cz)] = Tile(ByteArray(256) { (b * 4 + 1).toByte() }, ShortArray(256) { 64 }).also { it.buildLevels(12) }
    }

    private fun check(client: Client, view: MapView, c: TerrainCache) {
        val h = assertNotNull(MapCodec.decodeHeader(ByteArray(MapCodec.HEADER_LEN) { client.tex[0][it].toByte() }), "header")
        val (scale, _, cU, cV) = h.toList()
        assertEquals(view.cU, cU); assertEquals(view.cV, cV); assertEquals(view.scaleExp, scale)
        val s = 1 shl scale
        for (u in cU - 64..cU + 63) for (v in cV - 63..cV + 63) {
            val x = u * s; val z = v * s
            val expected = if (c.has(world, x shr 4, z shr 4)) base(x shr 4, z shr 4) * 4 + 1 else 0
            assertEquals(expected, client.tex[MapCodec.texelY(v)][MapCodec.texelX(u)], "cell $u,$v")
        }
    }

    @Test
    fun walkKeepsClientTextureConsistent() {
        val c = cache()
        for (cx in -40..40) for (cz in -40..40) fill(c, cx, cz)
        val client = Client()
        val view = MapView(1, c, Stats(), sync, factory, client)
        val rnd = Random(5)
        var x = 3.5; var z = -7.25
        var tick = 0L
        view.update(tick, world, x, z, 0.9, 0) { 1.0 }
        check(client, view, c)
        repeat(1500) {
            x += rnd.nextDouble(-1.2, 1.2); z += rnd.nextDouble(-1.2, 1.2)
            x = x.coerceIn(-500.0, 500.0); z = z.coerceIn(-500.0, 500.0)
            view.update(++tick, world, x, z, 0.9, 0) { 1.0 }
            check(client, view, c)
        }
        assertTrue(client.bytes / 1500.0 < 400, "average bytes per tick ${client.bytes / 1500.0}")
    }

    @Test
    fun lateTilesAreFilledIn() {
        val c = cache()
        val client = Client()
        val view = MapView(1, c, Stats(), sync, factory, client)
        view.update(0, world, 0.0, 0.0, 0.9, 0) { 0.0 } // deadline passed: full map with nothing cached
        check(client, view, c)
        for (cx in -5..4) for (cz in -5..4) { fill(c, cx, cz); view.onTile(world, cx, cz) }
        view.update(1, world, 0.0, 0.0, 0.9, 0) { 1.0 }
        check(client, view, c)
    }

    @Test
    fun firstMapWaitsForReadinessUntilDeadline() {
        val c = cache()
        val client = Client()
        val view = MapView(1, c, Stats(), sync, factory, client)
        view.update(0, world, 0.0, 0.0, 0.9, 10) { 0.5 }
        assertEquals(0, client.bundles)
        view.update(5, world, 0.0, 0.0, 0.9, 10) { 0.95 }
        assertEquals(1, client.bundles)
    }

    @Test
    fun zoomLevelsStayConsistent() {
        val c = cache()
        for (cx in -70..70) for (cz in -70..70) fill(c, cx, cz)
        for (scale in 1..3) {
            val client = Client()
            val view = MapView(1, c, Stats(), sync, factory, client)
            view.configure(scale, true)
            var x = 0.0
            for (t in 0L..300L) {
                x += 0.9
                view.update(t, world, x, -x / 2, 0.9, 0) { 1.0 }
            }
            check(client, view, c)
            val h = MapCodec.decodeHeader(ByteArray(MapCodec.HEADER_LEN) { client.tex[0][it].toByte() })!!
            assertEquals(MapCodec.FLAG_ROTATE, h[1])
        }
    }

    @Test
    fun scatteredTileUpdatesAtZoomOutDoNotForceFullResends() {
        val c = cache()
        for (cx in -70..70) for (cz in -70..70) fill(c, cx, cz)
        val client = Client()
        val stats = Stats()
        val view = MapView(1, c, stats, sync, factory, client)
        view.configure(3, false)
        view.update(0, world, 0.0, 0.0, 0.9, 0) { 1.0 }
        assertEquals(1L, stats.fullMaps.sum())
        val before = client.bytes
        // 60 scattered chunk changes (each 2x2 cells at zoom 3), some repeated.
        val rnd = Random(9)
        repeat(60) {
            val cx = rnd.nextInt(-30, 30); val cz = rnd.nextInt(-30, 30)
            c.tiles(world)[chunkKey(cx, cz)] = Tile(ByteArray(256) { ((base(cx, cz) + 1) * 4 + 1).toByte() }, ShortArray(256) { 64 }).also { it.buildLevels(12) }
            view.onTile(world, cx, cz)
            view.onTile(world, cx, cz)
        }
        view.update(1, world, 0.0, 0.0, 0.9, 0) { 1.0 }
        assertEquals(1L, stats.fullMaps.sum(), "no second full map")
        assertTrue(client.bytes - before < 4096, "partial update ${client.bytes - before} bytes")
        // The client texture matches the changed tiles.
        for (cx in -30..29) for (cz in -30..29) {
            val t = c.tiles(world)[chunkKey(cx, cz)] ?: continue
            val u = cx * 2; val v = cz * 2
            if (v < -63 || v > 63 || u < -64 || u > 63) continue
            assertEquals(t.packed[0].toInt() and 255, client.tex[MapCodec.texelY(v)][MapCodec.texelX(u)], "chunk $cx,$cz")
        }
    }

    @Test
    fun tileUpdatesAreBatchedButScrollingIsNot() {
        val c = cache()
        for (cx in -40..40) for (cz in -40..40) fill(c, cx, cz)
        val client = Client()
        val view = MapView(1, c, Stats(), sync, factory, client)
        view.update(0, world, 0.0, 0.0, 0.9, 0) { 1.0 }
        fun change(cx: Int, cz: Int) {
            c.tiles(world)[chunkKey(cx, cz)] = Tile(ByteArray(256) { ((base(cx, cz) + 2) * 4 + 1).toByte() }, ShortArray(256) { 64 }).also { it.buildLevels(12) }
            view.onTile(world, cx, cz)
        }
        change(1, 1); view.update(10, world, 0.0, 0.0, 0.9, 0) { 1.0 }   // first batch goes out
        val afterFirst = client.bundles
        change(2, 2); view.update(11, world, 0.0, 0.0, 0.9, 0) { 1.0 }   // inside the batch window: held
        assertEquals(afterFirst, client.bundles)
        view.update(14, world, 0.0, 0.0, 0.9, 0) { 1.0 }                 // window elapsed: sent
        assertEquals(afterFirst + 1, client.bundles)
        assertEquals((base(2, 2) + 2) * 4 + 1, client.tex[MapCodec.texelY(32)][MapCodec.texelX(32)])
        change(3, 3); view.update(15, world, 1.0, 0.0, 0.9, 0) { 1.0 }   // scrolling: sent at once, with the tile
        assertEquals(afterFirst + 2, client.bundles)
        assertEquals((base(3, 3) + 2) * 4 + 1, client.tex[MapCodec.texelY(48)][MapCodec.texelX(48)])
    }

    @Test
    fun closedViewSendsNothingEvenForQueuedJobs() {
        val c = cache()
        for (cx in -10..10) for (cz in -10..10) fill(c, cx, cz)
        val client = Client()
        val held = ArrayList<Runnable>()
        val view = MapView(1, c, Stats(), Executor { held += it }, factory, client)
        view.update(0, world, 0.0, 0.0, 0.9, 0) { 1.0 }   // full map queued, not yet composed
        assertEquals(1, held.size)
        view.close()
        held.forEach { it.run() }
        assertEquals(0, client.bundles)
    }

    @Test
    fun definitionChangeResendsOnlyTheHeader() {
        val c = cache()
        for (cx in -10..10) for (cz in -10..10) fill(c, cx, cz)
        val client = Client()
        val view = MapView(1, c, Stats(), sync, factory, client)
        view.update(0, world, 0.5, 0.5, 0.0, 0) { 1.0 }
        val before = client.tex.map { it.clone() }
        val bundles = client.bundles
        view.configure(view.scaleExp, view.rotate, 7)
        view.update(1, world, 0.5, 0.5, 0.0, 0) { 1.0 }
        assertEquals(bundles + 1, client.bundles, "one header patch")
        val h = assertNotNull(MapCodec.decodeHeader(ByteArray(MapCodec.HEADER_LEN) { client.tex[0][it].toByte() }))
        assertEquals(7, h[5], "definition digit")
        for (y in 1 until 128) assertTrue(before[y].contentEquals(client.tex[y]), "terrain row $y unchanged")
        check(client, view, c)
    }
}
