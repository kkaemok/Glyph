package online.libang.glyph.layout

import net.kyori.adventure.key.Key
import online.libang.glyph.location.GuiLocation
import online.libang.glyph.location.PixelLocation
import online.libang.glyph.shader.HudShader
import online.libang.glyph.shader.RenderScale
import online.libang.glyph.shader.ShaderGroup
import kotlin.test.*

class HeadIdentifierTest {
    @Test fun `identical head pixels may share a character only within one font`() {
        val scale = RenderScale(PixelLocation.zero, RenderScale.Scale(1.0, 1.0, false))
        val group = ShaderGroup(HudShader(GuiLocation(0.0, 0.0), scale, 0, 0, 1.0, 0), "glyph:pixel.png", 3)
        fun key(font: String) = HeadLayout.HeadIdentifier(group, Key.key("glyph", font))
        val cache = mapOf(key("hud") to "x", key("popup") to "y")
        assertEquals("x", cache[key("hud")])
        assertEquals("y", cache[key("popup")])
    }
}
