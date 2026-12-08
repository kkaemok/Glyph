package online.libang.glyph.bootstrap.bukkit.minimap.terrain

import online.libang.glyph.bootstrap.bukkit.minimap.Stats
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals

class TileLevelsTest {
    private val water = 12

    /** Grid lines every 8 blocks (like the in-game test pattern) must not dominate zoomed cells. */
    @Test
    fun majorityIgnoresThinLines() {
        val grass = 1; val red = 28
        val packed = ByteArray(256) { i -> val x = i and 15; val z = i shr 4; ((if (x % 8 == 0 || z % 8 == 0) red else grass) * 4 + 1).toByte() }
        val t = Tile(packed, ShortArray(256) { 64 }).also { it.buildLevels(water) }
        for (k in 2..3) for (v in t.levelPacked[k - 1]!!) assertEquals(grass * 4 + 1, v.toInt() and 255, "level $k")
    }

    @Test
    fun waterKeepsDepthBrightnessAndShadingUsesMeanHeights() {
        val packed = ByteArray(256) { i -> if ((i and 15) < 8) (water * 4 + 2).toByte() else (5 * 4 + 1).toByte() }
        val heights = ShortArray(256) { i -> ((i shr 4) * 2 + 60).toShort() } // rises southwards
        val t = Tile(packed, heights).also { it.buildLevels(water) }
        assertEquals(water * 4 + 2, t.levelPacked[2]!![0].toInt() and 255)
        val c = TerrainCache(Stats(), 1, 4, { 0 }, water)
        val w = UUID.randomUUID()
        c.tiles(w)[chunkKey(0, 0)] = t
        val s = c.sampler(w)
        assertEquals(5 * 4 + 2, s.color(8, 8, 8))  // higher than the cell to its north: bright
        assertEquals(5 * 4 + 1, s.color(8, 0, 8))  // north neighbour missing: normal
        assertEquals(water * 4 + 2, s.color(0, 0, 4))
    }

    @Test
    fun evictionDropsLeastRecentlySampledAndKeepsProtectedTiles() {
        val c = TerrainCache(Stats(), 1, 4, { 0 }, water)
        val w = UUID.randomUUID()
        fun tile(t: Long) = Tile(ByteArray(256) { 5 }, ShortArray(256) { 64 }).also { it.lastAccess = t }
        for (i in 0 until 100) c.store(w, i, 0, tile(i.toLong()))
        assertEquals(100, c.tileCount)
        // Tiles 0..9 are oldest but "visible": protect() touches them before the pass.
        c.tick(1000, false, 0, 0) { null }
        val removed = c.evict(50) { for (i in 0 until 10) c.touch(w, i, 0) }
        assertEquals(55, removed) // down to 90 % of the limit
        assertEquals(45, c.tileCount)
        for (i in 0 until 10) assertEquals(true, c.has(w, i, 0), "protected $i")
        for (i in 10 until 65) assertEquals(false, c.has(w, i, 0), "evicted $i")
        for (i in 65 until 100) assertEquals(true, c.has(w, i, 0), "recent $i")
        c.shutdown()
    }
}
