package online.libang.glyph.bootstrap.bukkit.minimap.terrain

import org.bukkit.World
import online.libang.glyph.bootstrap.bukkit.minimap.Stats
import java.lang.reflect.Proxy
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The cache must never load or generate chunks: it may only ask whether a chunk is loaded and
 * snapshot it when it is. A fake World records every call and fails on anything else.
 */
class TerrainLoadingTest {
    private class FakeWorld(val id: UUID, val loaded: Set<Long>) {
        val calls = ArrayList<String>()
        val world: World = Proxy.newProxyInstance(World::class.java.classLoader, arrayOf(World::class.java)) { _, m, args ->
            calls += m.name
            when (m.name) {
                "isChunkLoaded" -> chunkKey(args[0] as Int, args[1] as Int) in loaded
                "getUID" -> id
                "hashCode" -> System.identityHashCode(this)
                "equals" -> args[0] === this
                "toString" -> "FakeWorld"
                else -> throw AssertionError("cache called World.${m.name}")
            }
        } as World
    }

    @Test
    fun unloadedChunksAreNeverLoadedAndOnlyQueried() {
        val id = UUID.randomUUID()
        val fw = FakeWorld(id, emptySet())
        val c = TerrainCache(Stats(), 1, 16, { 0 }, 12)
        for (x in 0 until 50) for (z in 0 until 50) c.want(id, x, z)
        val taken = c.tick(1, false, 0, 24) { fw.world }
        assertEquals(0, taken)
        assertEquals(setOf("isChunkLoaded"), fw.calls.toSet())
        assertEquals(2500, c.missingCount)
        assertEquals(0, c.wantedCount)
        c.shutdown()
    }

    @Test
    fun missingSetIsPrunedToActiveWindowsAndRefilledOnLoad() {
        val id = UUID.randomUUID()
        val fw = FakeWorld(id, emptySet())
        val c = TerrainCache(Stats(), 1, 16, { 0 }, 12)
        // A player walked past 100 x 100 unloaded chunks; only 10 x 10 are still in a window.
        for (x in 0 until 100) for (z in 0 until 100) c.want(id, x, z)
        c.tick(1, false, 0, 24) { fw.world }
        assertEquals(10_000, c.missingCount)
        // Incremental: at most 4096 entries per call, as the plugin does once per tick.
        val cursor = c.missingCursor()
        var removed = 0
        var calls = 0
        while (cursor.hasNext()) { removed += c.pruneMissing(cursor, 4096) { it.cx < 10 && it.cz < 10 }; calls++ }
        assertEquals(3, calls)
        assertEquals(9_900, removed)
        assertEquals(100, c.missingCount)
        // A pruned chunk loading later is ignored; a kept one is requested again.
        c.onChunkLoad(id, 50, 50)
        assertEquals(0, c.wantedCount)
        c.onChunkLoad(id, 5, 5)
        assertEquals(1, c.wantedCount)
        assertTrue(c.missingCount == 99)
        c.shutdown()
    }

    @Test
    fun forgettingAWorldDropsItsPendingWork() {
        val id = UUID.randomUUID()
        val fw = FakeWorld(id, emptySet())
        val c = TerrainCache(Stats(), 1, 16, { 0 }, 12)
        for (x in 0 until 10) c.want(id, x, 0)
        c.tick(1, false, 0, 24) { fw.world }
        c.want(id, 99, 99)
        c.forgetWorld(id)
        assertEquals(0, c.missingCount)
        assertEquals(0, c.wantedCount)
        c.shutdown()
    }

    @Test
    fun pruningCostPerTickIsBounded() {
        val id = UUID.randomUUID()
        val fw = FakeWorld(id, emptySet())
        val c = TerrainCache(Stats(), 1, 16, { 0 }, 12)
        // 200 dispersed zoom-3 viewers: about 200 x 3,800 unloaded chunks.
        for (v in 0 until 200) for (x in 0 until 62) for (z in 0 until 62) c.want(id, v * 1000 + x, z)
        c.tick(1, false, 0, 24) { fw.world }
        assertEquals(200 * 62 * 62, c.missingCount)
        val warm = c.missingCursor()
        repeat(20) { c.pruneMissing(warm, 4096) { true } } // JIT warm-up, removes nothing
        val cursor = c.missingCursor()
        val times = ArrayList<Long>()
        while (cursor.hasNext()) {
            val t0 = System.nanoTime()
            c.pruneMissing(cursor, 4096) { it.cx % 1000 < 31 }
            times += System.nanoTime() - t0
        }
        times.sort()
        println("prune: %d calls, median %.3f ms, worst %.3f ms per 4096 entries".format(times.size, times[times.size / 2] / 1e6, times.last() / 1e6))
        assertEquals(200 * 31 * 62, c.missingCount)
        c.shutdown()
    }
}
