package online.libang.glyph.bootstrap.bukkit.minimap.session

import online.libang.glyph.minimap.PackWait
import kotlin.test.*

class SessionPolicyTest {
    @Test fun `only an external pack in glyph mode may be assumed loaded during configuration`() {
        assertTrue(PackWait.GLYPH.allowsGrace(false))
        assertFalse(PackWait.GLYPH.allowsGrace(true))
        assertFalse(PackWait.ANY.allowsGrace(false))
        assertFalse(PackWait.ANY.allowsGrace(true))
    }

    @Test fun `terminal failure without acceptance suspends live and scheduled carriers`() {
        for (state in LifeState.entries) {
            assertEquals(state in setOf(LifeState.WAIT_PACK, LifeState.WAIT_SPAWN, LifeState.ACTIVE),
                state.shouldSuspendAfterFailure(ready = false, pending = false))
            assertFalse(state.shouldSuspendAfterFailure(ready = true, pending = false))
            assertFalse(state.shouldSuspendAfterFailure(ready = false, pending = true))
        }
    }
}
