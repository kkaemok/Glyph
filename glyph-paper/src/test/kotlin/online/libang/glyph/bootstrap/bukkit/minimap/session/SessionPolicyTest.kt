package online.libang.glyph.bootstrap.bukkit.minimap.session

import online.libang.glyph.minimap.PackWait
import online.libang.glyph.pack.PackUUID
import org.bukkit.event.player.PlayerResourcePackStatusEvent.Status
import org.bukkit.event.player.PlayerResourcePackStatusEvent.Status.*
import java.util.UUID
import kotlin.test.*

class SessionPolicyTest {
    private val a = PackUUID.requestIdentity
    private val b = UUID(0, 2)
    private val c = UUID(0, 3)
    private val failures = listOf(DECLINED, INVALID_URL, FAILED_DOWNLOAD, FAILED_RELOAD)

    private fun PackTracker.event(id: UUID, status: Status) = record(PackWait.ANY, false, id, status)

    @Test fun `only an external pack in glyph mode may be assumed loaded during configuration`() {
        assertTrue(PackWait.GLYPH.allowsGrace(false))
        assertFalse(PackWait.GLYPH.allowsGrace(true))
        assertFalse(PackWait.ANY.allowsGrace(false))
        assertFalse(PackWait.ANY.allowsGrace(true))
    }

    @Test fun `terminal failure without acceptance suspends live and scheduled carriers`() {
        for (failure in failures) with(PackTracker()) {
            assumeLoaded()
            event(a, failure)
            assertFalse(ready)
            assertNull(transition(LifeState.OFF))
            for (state in listOf(LifeState.ACTIVE, LifeState.WAIT_PACK, LifeState.WAIT_SPAWN))
                assertEquals(LifeState.SUSPENDED, transition(state))
            assumeLoaded()
            assertFalse(ready)
        }
    }

    @Test fun `one failed pack blocks either completion order even after unrelated successes`() {
        for (failure in failures + DISCARDED) for (failureFirst in listOf(false, true)) with(PackTracker()) {
            event(a, ACCEPTED)
            event(b, DOWNLOADED)
            if (failureFirst) event(a, failure) else event(b, SUCCESSFULLY_LOADED)
            assertFalse(ready)
            assertNull(transition(LifeState.WAIT_PACK))
            if (failureFirst) event(b, SUCCESSFULLY_LOADED) else event(a, failure)
            assertEquals(0, pendingCount)
            assertEquals(1, failedCount)
            assertEquals(LifeState.SUSPENDED, transition(LifeState.WAIT_PACK))
            assertFalse(event(a, SUCCESSFULLY_LOADED))
            assertFalse(event(c, SUCCESSFULLY_LOADED))
            event(c, ACCEPTED)
            event(c, SUCCESSFULLY_LOADED)
            assertFalse(ready)
            event(a, ACCEPTED)
            event(a, DOWNLOADED)
            assertEquals(1, pendingCount)
            event(a, SUCCESSFULLY_LOADED)
            assertTrue(ready)
            assertEquals(LifeState.WAIT_SPAWN, transition(LifeState.SUSPENDED))
            assertNull(transition(LifeState.OFF))
        }
    }

    @Test fun `each failed UUID needs its own retry even when Glyph subsequently succeeds`() {
        with(PackTracker()) {
            event(b, DECLINED)
            event(c, FAILED_DOWNLOAD)
            for (id in listOf(a, b, c)) {
                event(id, DOWNLOADED)
                assertFalse(ready)
                event(id, SUCCESSFULLY_LOADED)
                assertEquals(id == c, ready)
            }
        }
    }

    @Test fun `discard preserves a previous pack but cannot erase a failed retry`() {
        with(PackTracker()) {
            event(a, SUCCESSFULLY_LOADED)
            event(a, ACCEPTED)
            assertEquals(LifeState.WAIT_PACK, transition(LifeState.ACTIVE))
            assertEquals(LifeState.WAIT_PACK, transition(LifeState.WAIT_SPAWN))
            event(a, DISCARDED)
            assertTrue(ready)
            event(a, FAILED_RELOAD)
            event(a, ACCEPTED)
            event(a, DISCARDED)
            assertFalse(ready)
        }
    }

    @Test fun `only the last pending success can release a wait including after timeout`() {
        with(PackTracker()) {
            assertFalse(event(b, SUCCESSFULLY_LOADED))
            assertFalse(ready)
            event(a, ACCEPTED)
            event(b, ACCEPTED)
            event(a, SUCCESSFULLY_LOADED)
            assertFalse(ready)
            assertNull(transition(LifeState.SUSPENDED))
            event(b, SUCCESSFULLY_LOADED)
            assertEquals(LifeState.WAIT_SPAWN, transition(LifeState.WAIT_PACK))
            assertEquals(LifeState.WAIT_SPAWN, transition(LifeState.SUSPENDED))
            assertNull(transition(LifeState.ACTIVE))
        }
    }

    @Test fun `self hosted any waits for Glyph even after another pack loads`() {
        with(PackTracker()) {
            record(PackWait.ANY, true, b, ACCEPTED)
            record(PackWait.ANY, true, b, SUCCESSFULLY_LOADED)
            assertFalse(ready)
            record(PackWait.ANY, true, a, SUCCESSFULLY_LOADED)
            assertTrue(ready)
        }
    }

    @Test fun `foreign events cannot change glyph mode or none mode`() {
        for (mode in listOf(PackWait.GLYPH, PackWait.NONE)) with(PackTracker()) {
            for (status in Status.entries) assertFalse(record(mode, false, b, status))
            assertFalse(sawStatus)
            assertEquals(mode == PackWait.GLYPH, record(mode, true, a, SUCCESSFULLY_LOADED))
            assertEquals(mode == PackWait.GLYPH, ready)
        }
    }

    @Test fun `excess unresolved client ids fail closed without evicting failures`() {
        with(PackTracker()) {
            repeat(256) { event(UUID(1, it.toLong()), ACCEPTED) }
            assertEquals(128, pendingCount)
            assertEquals(LifeState.SUSPENDED, transition(LifeState.WAIT_PACK))
            repeat(256) { event(UUID(1, it.toLong()), SUCCESSFULLY_LOADED) }
            assertFalse(ready)
        }
    }
}
