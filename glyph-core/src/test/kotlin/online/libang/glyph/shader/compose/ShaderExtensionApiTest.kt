package online.libang.glyph.shader.compose

import net.kyori.adventure.key.Key
import online.libang.glyph.api.shader.*
import online.libang.glyph.shader.compose.Fixtures.extension
import kotlin.test.*

class ShaderExtensionApiTest {
    private fun invalid(message: String, block: () -> Unit) {
        val error = assertFailsWith<IllegalArgumentException>(block = block)
        assertContains(error.message.orEmpty(), message)
    }

    @Test fun `a complete extension builds with defaults for clients and variants`() {
        val e = extension()
        assertEquals(ShaderClient.entries.toSet(), e.clients())
        assertEquals(TextVariant.entries.toSet(), e.variants())
        assertTrue(e.claims())
        assertTrue(e.ownsSymbol("TX_VALUE") && e.ownsSymbol("txValue") && !e.ownsSymbol("mmValue"))
    }

    @Test fun `structural rules are enforced when building`() {
        invalid("symbol prefix") { ShaderExtension.builder(Key.key("a:b")).stage(ShaderStage.VERTEX_DECLARATIONS, ShaderSource.inline("float a;")).build() }
        invalid("need a VERTEX_CLAIM") {
            ShaderExtension.builder(Key.key("a:b")).symbolPrefixes("ab").stage(ShaderStage.FRAGMENT_SHADE, ShaderSource.inline("return color;")).build()
        }
        invalid("needs VERTEX_TRANSFORM") {
            ShaderExtension.builder(Key.key("a:b")).symbolPrefixes("ab").marker(MarkerClaim.textureSignature(1, 2, 3))
                .stage(ShaderStage.VERTEX_CLAIM, ShaderSource.inline("return false;")).build()
        }
        invalid("marker signature") {
            ShaderExtension.builder(Key.key("a:b")).symbolPrefixes("ab")
                .stage(ShaderStage.VERTEX_CLAIM, ShaderSource.inline("return false;")).fog(FogPolicy.EXEMPT_CLAIMED).build()
        }
        invalid("outside the extension namespace") { extension { stage(ShaderStage.VERTEX_DECLARATIONS, ShaderSource.include("other:a.glsl")) } }
        invalid("ShaderRequirement") { extension { stage(ShaderStage.VERTEX_DECLARATIONS, ShaderSource.inline("#include <minecraft:globals.glsl>")) } }
        invalid("#version") { extension { stage(ShaderStage.FRAGMENT_DECLARATIONS, ShaderSource.inline("#version 330")) } }
        invalid("does not start with") { extension { varying(ShaderVarying("mmA", GlslType.VEC4, Interpolation.SMOOTH, ShaderVarying.AUTO)) } }
        invalid("relative to itself") { extension { after(Key.key("test:ext")) } }
        invalid("already set") { extension { stage(ShaderStage.VERTEX_CLAIM, ShaderSource.inline("return true;")) } }
    }

    @Test fun `reserved names and namespaces are refused`() {
        assertFailsWith<IllegalArgumentException> { ShaderExtension.builder(Key.key("minecraft:text")) }
        assertFailsWith<IllegalArgumentException> { ShaderExtension.builder(Key.key("a:b")).symbolPrefixes("glyph") }
        assertFailsWith<IllegalArgumentException> { ShaderExtension.builder(Key.key("a:b")).symbolPrefixes("gl_x") }
        assertFailsWith<IllegalArgumentException> { ShaderExtension.builder(Key.key("a:b")).symbolPrefixes("a__b") }
    }

    @Test fun `varyings validate interpolation and location range`() {
        assertFailsWith<IllegalArgumentException> { ShaderVarying("txA", GlslType.IVEC4, Interpolation.SMOOTH, ShaderVarying.AUTO) }
        assertFailsWith<IllegalArgumentException> { ShaderVarying("txA", GlslType.VEC4, Interpolation.SMOOTH, 3) }
        assertFailsWith<IllegalArgumentException> { ShaderVarying("txA", GlslType.VEC4, Interpolation.SMOOTH, 16) }
        assertEquals(15, ShaderVarying("txA", GlslType.VEC4, Interpolation.SMOOTH, 15).location())
    }

    @Test fun `marker overlap is per channel and inclusive`() {
        val tunacan = MarkerClaim.vertexColor(15, 15, 160, 167, 0, 255)
        assertTrue(tunacan.overlaps(MarkerClaim.vertexColor(0, 15, 167, 200, 0, 0)))
        assertFalse(tunacan.overlaps(MarkerClaim.vertexColor(16, 16, 160, 167, 0, 255)))
        assertFalse(tunacan.overlaps(MarkerClaim.textureSignature(15, 160, 0)))
        assertTrue(MarkerClaim.textureSignature(233, 17, 201).overlaps(MarkerClaim.textureSignature(233, 17, 201)))
        assertFailsWith<IllegalArgumentException> { MarkerClaim.vertexColor(5, 4, 0, 0, 0, 0) }
    }

    @Test fun `inline sources reject embedded line breaks`() {
        assertFailsWith<IllegalArgumentException> { ShaderSource.inline("a;\nb;") }
        assertFailsWith<IllegalArgumentException> { ShaderSource.include("no-namespace.glsl") }
    }
}
