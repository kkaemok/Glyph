package online.libang.glyph.minimap

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MapCodecTest {
    @Test
    fun headerRoundTrip() {
        val rnd = Random(1)
        repeat(1000) {
            val s = rnd.nextInt(4); val f = rnd.nextInt(16); val u = rnd.nextInt(); val v = rnd.nextInt(); val q = rnd.nextInt(16)
            val d = rnd.nextInt(MapCodec.MAX_DEFINITIONS)
            val h = MapCodec.header(s, f, u, v, q, d)
            assertEquals(MapCodec.HEADER_LEN, h.size)
            assertContentEquals(intArrayOf(s, f, u, v, q, d), MapCodec.decodeHeader(h))
        }
    }

    @Test
    fun headerUsesOnlyPaletteDigits() {
        val ids = MapCodec.DIGIT_IDS.toSet()
        for (b in MapCodec.header(3, 1, -123456, 987654, 9)) assertTrue((b.toInt() and 255) in ids)
        assertEquals(16, MapCodec.DIGIT_RGB.toSet().size)
        assertEquals(16, ids.size)
    }

    @Test
    fun headerRejectsOtherVersions() {
        val h = MapCodec.header(0, 0, 1, 2, 3)
        h[4] = MapCodec.DIGIT_IDS[1].toByte()
        assertNull(MapCodec.decodeHeader(h))
    }

    @Test
    fun runsWrap() {
        assertEquals(listOf(listOf(120, 8), listOf(0, 4)), MapCodec.runs(120, 12, 128).map { it.toList() })
        assertEquals(listOf(listOf(5, 3)), MapCodec.runs(-123, 3, 128).map { it.toList() })
        assertEquals(listOf(listOf(126, 1), listOf(0, 126)), MapCodec.runs(126, 300, 127).map { it.toList() }) // capped at size
    }

    @Test
    fun texelCellInverse() {
        val rnd = Random(2)
        repeat(200) {
            val cU = rnd.nextInt(-1_000_000, 1_000_000); val cV = rnd.nextInt(-1_000_000, 1_000_000)
            for (u in cU - 64..cU + 63) assertEquals(u, MapCodec.cellU(MapCodec.texelX(u), cU))
            for (v in cV - 63..cV + 63) assertEquals(v, MapCodec.cellV(MapCodec.texelY(v), cV))
        }
    }

    /** Simulates the client texture: after any sequence of shifts, every texel holds its window cell. */
    @Test
    fun shiftStripsKeepRingConsistent() {
        val rnd = Random(3)
        val tex = Array(128) { LongArray(128) }
        var cU = 10; var cV = -20
        fun cell(u: Int, v: Int) = (u.toLong() shl 32) xor (v.toLong() and 0xFFFFFFFFL)
        fun write(r: IntArray) {
            for (ty in r[1] until r[1] + r[3]) for (tx in r[0] until r[0] + r[2]) tex[ty][tx] = cell(MapCodec.cellU(tx, cU), MapCodec.cellV(ty, cV))
        }
        write(intArrayOf(0, 1, 128, 127))
        repeat(3000) {
            val nu = cU + rnd.nextInt(-3, 4); val nv = cV + rnd.nextInt(-3, 4)
            val strips = assertNotNull(MapCodec.shiftRects(cU, cV, nu, nv))
            cU = nu; cV = nv
            strips.forEach(::write)
            for (u in cU - 64..cU + 63) for (v in cV - 63..cV + 63)
                assertEquals(cell(u, v), tex[MapCodec.texelY(v)][MapCodec.texelX(u)], "cell $u,$v after shift to $cU,$cV")
        }
        assertNull(MapCodec.shiftRects(0, 0, 64, 0))
        assertNull(MapCodec.shiftRects(0, 0, 0, -64))
    }

    @Test
    fun blockRectsCoverChunkInsideWindow() {
        val cU = 5; val cV = 7
        for (scale in 0..3) {
            val rects = MapCodec.blockRects(0, 0, 15, 16, scale, cU, cV)
            val covered = HashSet<Pair<Int, Int>>()
            for (r in rects) for (ty in r[1] until r[1] + r[3]) for (tx in r[0] until r[0] + r[2]) covered += MapCodec.cellU(tx, cU) to MapCodec.cellV(ty, cV)
            for (x in 0..15) for (z in 0..16) assertTrue((Math.floorDiv(x, 1 shl scale) to Math.floorDiv(z, 1 shl scale)) in covered)
        }
        assertTrue(MapCodec.blockRects(10_000, 10_000, 10_015, 10_015, 0, 0, 0).isEmpty())
    }

    @Test
    fun markerColourDecodesWithinRange() {
        val rnd = Random(4)
        for (scale in 0..3) {
            val s = 1 shl scale
            repeat(2000) {
                val camX = rnd.nextDouble(-3e7, 3e7); val camZ = rnd.nextDouble(-3e7, 3e7)
                val dx = rnd.nextDouble(-120.0 * s, 120.0 * s); val dz = rnd.nextDouble(-120.0 * s, 120.0 * s)
                val c = MapCodec.markerColor(camX + dx, camZ + dz, scale)
                assertTrue(c in 0..0xFFFFFF)
                val d = MapCodec.decodeMarkerOffset(c, camX, camZ, scale)
                val tol = s / 16.0 + 1e-6 // half a unit from rounding, plus float noise
                assertTrue(Math.abs(d[0] - dx) <= tol && Math.abs(d[1] - dz) <= tol, "scale $scale: $dx,$dz decoded ${d.toList()}")
            }
        }
    }

    @Test
    fun markerGlyphsAreDistinct() {
        val chars = HashSet<Char>()
        for (icon in 0..7) for (s in 0..3) for (r in listOf(false, true)) chars += MapCodec.markerChar(icon, s, r)
        assertEquals(64, chars.size)
        assertEquals('', chars.min())
        assertEquals('', chars.max())
        assertEquals('', MapCodec.markerChar(MapCodec.SELF_ICON, 0, false))
    }

    @Test
    fun markerCharsOfDefinitionsDoNotOverlap() {
        val all = HashSet<Char>()
        for (d in 0 until MapCodec.MAX_DEFINITIONS) for (icon in 0 until 8) for (s in 0..3) for (r in listOf(false, true))
            assertTrue(all.add(MapCodec.markerChar(icon, s, r, d)))
        assertEquals(MapCodec.MAX_DEFINITIONS * MapCodec.MARKERS_PER_DEFINITION, all.size)
        assertEquals('\uE000', all.min())
        assertEquals('\uE3FF', all.max())
    }
}
