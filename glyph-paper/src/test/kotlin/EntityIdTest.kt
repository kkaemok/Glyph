package online.libang.glyph.bootstrap.bukkit.minimap.nms

import org.bukkit.World
import kotlin.test.*

class EntityIdTest {
    class Global { fun nextEntityId() = 71 }
    class Local {
        fun nextEntityId(): Int = error("must prefer the world signature")
        fun nextEntityId(world: World?) = if (world == null) 72 else 73
    }
    class Invalid { fun nextEntityId(): Long = 74 }

    @Test fun `both Paper generation handles take the same arguments`() {
        assertEquals(71, Nms.resolveEntityId(Global::class.java).invoke(Global(), null as World?) as Int)
        assertEquals(72, Nms.resolveEntityId(Local::class.java).invoke(Local(), null as World?) as Int)
        assertFailsWith<IllegalArgumentException> { Nms.resolveEntityId(Invalid::class.java) }
        assertFailsWith<NoSuchMethodException> { Nms.resolveEntityId(Any::class.java) }
    }
}
