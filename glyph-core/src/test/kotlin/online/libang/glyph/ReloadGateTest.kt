package online.libang.glyph

import kr.toxicity.hud.api.plugin.ReloadState
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.*

/**
 * An external pack merge (CraftEngine's cache event) that arrives while Glyph is reloading must get that reload's pack,
 * not ON_RELOAD, which made CraftEngine build without Glyph's files.
 */
class ReloadGateTest {
    private val pool = Executors.newCachedThreadPool()
    @AfterTest fun stop() { pool.shutdownNow() }

    private fun success(tag: String) = ReloadState.Success(mapOf(tag to ByteArray(0)), null, 0)

    @Test fun `a merge during a reload waits for it and gets its pack, while a plain reload still answers ON_RELOAD`() {
        val gate = ReloadGate()
        val started = CountDownLatch(1); val release = CountDownLatch(1)
        val runs = AtomicInteger()
        val first = pool.submit<ReloadState> { gate.run { runs.incrementAndGet(); started.countDown(); release.await(); success("first") } }
        assertTrue(started.await(5, TimeUnit.SECONDS))

        assertSame(ReloadState.ON_RELOAD, gate.run { fail("a second reload must not start") })
        val merge = pool.submit<ReloadState> { gate.runOrAwait { fail("the merge must reuse the running reload") } }
        Thread.sleep(100)
        assertFalse(merge.isDone, "the merge returned before the reload finished")

        release.countDown()
        val expected = first.get(5, TimeUnit.SECONDS)
        assertSame(expected, merge.get(5, TimeUnit.SECONDS))
        assertEquals(1, runs.get())
        assertFalse(gate.isRunning)
    }

    @Test fun `without a running reload the merge reloads itself`() {
        val gate = ReloadGate()
        val result = gate.runOrAwait { success("own") }
        assertEquals(setOf("own"), (result as ReloadState.Success).resourcePack().keys)
    }

    @Test fun `many overlapping merges and reloads run one reload at a time and never see ON_RELOAD`() {
        val gate = ReloadGate()
        val inside = AtomicInteger(); val overlap = AtomicInteger()
        val results = Collections.synchronizedList(ArrayList<ReloadState>())
        val tasks = (1..64).map { i ->
            pool.submit {
                results += gate.runOrAwait {
                    if (inside.incrementAndGet() > 1) overlap.incrementAndGet()
                    Thread.sleep(2)
                    inside.decrementAndGet()
                    success("r$i")
                }
            }
        }
        tasks.forEach { it.get(20, TimeUnit.SECONDS) }
        assertEquals(0, overlap.get())
        assertTrue(results.all { it is ReloadState.Success }, results.toString())
    }

    @Test fun `a merge triggered inside the reload on its own thread does not wait for itself`() {
        val gate = ReloadGate()
        var nested: ReloadState? = null
        gate.run { nested = gate.runOrAwait { fail("must not reload recursively") }; success("outer") }
        assertSame(ReloadState.ON_RELOAD, nested)
    }

    @Test fun `a reload that throws still releases waiters with the failure and frees the gate`() {
        val gate = ReloadGate()
        val started = CountDownLatch(1); val release = CountDownLatch(1)
        val first = pool.submit { gate.run { started.countDown(); release.await(); throw IllegalStateException("boom") } }
        assertTrue(started.await(5, TimeUnit.SECONDS))
        val merge = pool.submit<ReloadState> { gate.runOrAwait { fail("must wait") } }
        Thread.sleep(50)
        release.countDown()
        assertFails { first.get(5, TimeUnit.SECONDS) }
        val failure = assertIs<ReloadState.Failure>(merge.get(5, TimeUnit.SECONDS))
        assertEquals("boom", failure.throwable.message)
        assertFalse(gate.isRunning)
        assertIs<ReloadState.Success>(gate.run { success("again") })
    }
}
