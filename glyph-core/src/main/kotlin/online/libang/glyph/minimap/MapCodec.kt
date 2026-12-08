package online.libang.glyph.minimap

/**
 * Wire format shared by the minimap runtime and its shader extension (GLYPH_MINIMAP.md, "Shader contract").
 *
 * The 128x128 map texture is a ring buffer. Row 0 is the header; rows 1..127 hold terrain.
 * World cell (u, v) lives at texel (floorMod(u, 128), 1 + floorMod(v, 127)), and the visible
 * window is u in [cU-64, cU+63], v in [cV-63, cV+63]. A cell covers 2^scaleExp blocks.
 * Header digit 7 names the minimap definition (0..15) whose layout the shader applies.
 * Pure functions only: no server types, so everything here is unit-tested without Minecraft.
 */
object MapCodec {
    const val TW = 128
    const val TH = 127
    const val HEADER_VERSION = 2
    const val HEADER_LEN = 25
    const val MAX_SCALE_EXP = 3
    /** Definitions one pack can carry: a header digit, and the marker font's code point range. */
    const val MAX_DEFINITIONS = 16

    /** Header flag bits (digit 6). */
    const val FLAG_ROTATE = 1

    /**
     * Sixteen map palette entries used as hexadecimal digits in the header row, chosen from the
     * 26.3 MapColor table for maximal RGB distance (see Phase 0 Palette selection). The shader
     * decodes digits by exact RGB match against [DIGIT_RGB], which must equal the client's colours.
     */
    val DIGIT_IDS = intArrayOf(34, 207, 50, 18, 78, 81, 126, 127, 122, 149, 134, 30, 64, 22, 62, 246)
    val DIGIT_RGB = intArrayOf(
        0xFFFFFF, 0x130B08, 0x4040FF, 0xFF0000, 0x7FCC19, 0xD06D8E, 0x5CDBD5, 0x307370,
        0xFAEE4D, 0x89461F, 0x00D93A, 0x007C00, 0x7D3598, 0xA0A0FF, 0xD87F33, 0x7FA796,
    )

    fun header(scaleExp: Int, flags: Int, cU: Int, cV: Int, seq: Int, definition: Int = 0): ByteArray {
        val d = IntArray(HEADER_LEN)
        d[0] = 10; d[1] = 5; d[2] = 12; d[3] = 3 // magic "A5C3"
        d[4] = HEADER_VERSION
        d[5] = scaleExp and 15
        d[6] = flags and 15
        d[7] = definition and 15
        for (i in 0 until 8) d[8 + i] = (cU ushr (28 - 4 * i)) and 15
        for (i in 0 until 8) d[16 + i] = (cV ushr (28 - 4 * i)) and 15
        d[24] = seq and 15
        return ByteArray(HEADER_LEN) { DIGIT_IDS[d[it]].toByte() }
    }

    /** Inverse of [header] over packed ids: scaleExp, flags, cU, cV, seq, definition; null when the magic or version does not match. */
    fun decodeHeader(bytes: ByteArray): IntArray? {
        if (bytes.size < HEADER_LEN) return null
        val d = IntArray(HEADER_LEN)
        for (i in 0 until HEADER_LEN) {
            val idx = DIGIT_IDS.indexOf(bytes[i].toInt() and 255)
            if (idx < 0) return null
            d[i] = idx
        }
        if (d[0] != 10 || d[1] != 5 || d[2] != 12 || d[3] != 3 || d[4] != HEADER_VERSION) return null
        var u = 0
        var v = 0
        for (i in 0 until 8) {
            u = (u shl 4) or d[8 + i]
            v = (v shl 4) or d[16 + i]
        }
        return intArrayOf(d[5], d[6], u, v, d[24], d[7])
    }

    fun texelX(u: Int) = Math.floorMod(u, TW)
    fun texelY(v: Int) = 1 + Math.floorMod(v, TH)

    /** World cell shown at texel (tx, ty>=1) for a window centred on (cU, cV). */
    fun cellU(tx: Int, cU: Int) = cU - 64 + Math.floorMod(tx - (cU - 64), TW)
    fun cellV(ty: Int, cV: Int) = cV - 63 + Math.floorMod((ty - 1) - (cV - 63), TH)

    /** Splits [first, first+count) modulo [size] into at most two runs {start, length}. */
    fun runs(first: Int, count: Int, size: Int): List<IntArray> {
        if (count <= 0) return emptyList()
        val c = minOf(count, size)
        val start = Math.floorMod(first, size)
        val len1 = minOf(c, size - start)
        return if (c > len1) listOf(intArrayOf(start, len1), intArrayOf(0, c - len1)) else listOf(intArrayOf(start, len1))
    }

    /**
     * Texel rectangles {x, y, w, h} that must be rewritten when the window centre moves from
     * (oldU, oldV) to (newU, newV). Returns null when the move is too large for strips (full resend).
     */
    fun shiftRects(oldU: Int, oldV: Int, newU: Int, newV: Int): List<IntArray>? {
        val du = newU - oldU
        val dv = newV - oldV
        if (Math.abs(du) >= TW / 2 || Math.abs(dv) >= TH / 2) return null
        val out = ArrayList<IntArray>(4)
        if (du != 0) {
            val first = if (du > 0) oldU + 64 else newU - 64
            for (r in runs(first, Math.abs(du), TW)) out += intArrayOf(r[0], 1, r[1], TH)
        }
        if (dv != 0) {
            val first = if (dv > 0) oldV + 64 else newV - 63
            for (r in runs(first, Math.abs(dv), TH)) out += intArrayOf(0, 1 + r[0], TW, r[1])
        }
        return out
    }

    /** Texel rectangles covering world block range [x0..x1] x [z0..z1] inside the window, or empty. */
    fun blockRects(x0: Int, z0: Int, x1: Int, z1: Int, scaleExp: Int, cU: Int, cV: Int): List<IntArray> {
        val u0 = maxOf(Math.floorDiv(x0, 1 shl scaleExp), cU - 64)
        val u1 = minOf(Math.floorDiv(x1, 1 shl scaleExp), cU + 63)
        val v0 = maxOf(Math.floorDiv(z0, 1 shl scaleExp), cV - 63)
        val v1 = minOf(Math.floorDiv(z1, 1 shl scaleExp), cV + 63)
        if (u0 > u1 || v0 > v1) return emptyList()
        val out = ArrayList<IntArray>(4)
        for (ru in runs(u0, u1 - u0 + 1, TW)) for (rv in runs(v0, v1 - v0 + 1, TH)) out += intArrayOf(ru[0], 1 + rv[0], ru[1], rv[1])
        return out
    }

    // ------------------------------------------------------------------ markers

    const val MARKER_BASE = 0xE000
    const val SELF_ICON = 4

    /** Sprites per definition in the marker font: 8 icons x 4 zoom levels x 2 rotation modes. */
    const val MARKERS_PER_DEFINITION = 64

    /** Private-use glyph of the marker font: one sprite per (definition, icon, scaleExp, rotate) combination. */
    fun markerChar(icon: Int, scaleExp: Int, rotate: Boolean, definition: Int = 0): Char =
        (MARKER_BASE + definition * MARKERS_PER_DEFINITION + icon * 8 + scaleExp * 2 + (if (rotate) 1 else 0)).toChar()

    /**
     * Marker world position packed into a 24-bit text colour: x and z in units of 2^scaleExp/16
     * blocks, 12 bits each (wrapping every 256 * 2^scaleExp blocks). The shader recovers the offset
     * from the camera within +-128 * 2^scaleExp blocks; farther markers are sent as proxies.
     */
    fun markerColor(x: Double, z: Double, scaleExp: Int): Int {
        val unit = 16.0 / (1 shl scaleExp)
        val xu = Math.round(x * unit).toInt() and 0xFFF
        val zu = Math.round(z * unit).toInt() and 0xFFF
        return (xu shl 12) or zu
    }

    /** Distance (blocks) beyond which a marker is replaced by a proxy on the same bearing. */
    fun proxyDistance(scaleExp: Int) = 120.0 * (1 shl scaleExp)

    /** Reference decoder mirroring the shader: marker offset from the camera, in blocks. */
    fun decodeMarkerOffset(color: Int, camX: Double, camZ: Double, scaleExp: Int): DoubleArray {
        val s = 1 shl scaleExp
        val mx = ((color shr 12) and 0xFFF).toDouble()
        val mz = (color and 0xFFF).toDouble()
        val cx = Math.floorMod(Math.floor(camX).toInt(), 256 * s) * 16.0 / s + (camX - Math.floor(camX)) * 16.0 / s
        val cz = Math.floorMod(Math.floor(camZ).toInt(), 256 * s) * 16.0 / s + (camZ - Math.floor(camZ)) * 16.0 / s
        fun wrap(d: Double) = ((d + 2048.0) % 4096.0 + 4096.0) % 4096.0 - 2048.0
        return doubleArrayOf(wrap(mx - cx) * s / 16.0, wrap(mz - cz) * s / 16.0)
    }
}
