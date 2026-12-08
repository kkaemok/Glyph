package online.libang.glyph.shader.compose

import net.kyori.adventure.key.Key
import online.libang.glyph.api.shader.*
import online.libang.glyph.shader.compose.Fixtures.extension
import kotlin.test.*

class ShaderPlannerTest {
    private val v263 = ShaderProfile.of(ShaderClient.V26_3)
    private fun plan(vararg extensions: ShaderExtension, legacy: LegacyUsage = LegacyUsage.NONE,
                     includes: ShaderIncludeSource = ShaderIncludeSource.NONE, profile: ShaderProfile = v263) =
        ShaderPlanner.plan(ShaderExtensionRegistry.order(extensions.toList()), profile, legacy, includes)

    private fun varying(name: String, location: Int = ShaderVarying.AUTO) =
        ShaderVarying(name, GlslType.VEC4, Interpolation.SMOOTH, location)

    @Test fun `no extensions means no owner varying and no diagnostics`() {
        val p = plan()
        assertNull(p.ownerLocation)
        assertTrue(p.extensions.isEmpty() && p.diagnostics.isEmpty())
    }

    @Test fun `extensions are filtered by client`() {
        val p = plan(extension { clients(ShaderClient.V26_1, ShaderClient.V26_2) })
        assertTrue(p.extensions.isEmpty())
        assertEquals(1, plan(extension { clients(ShaderClient.V26_1) }, profile = ShaderProfile.of(ShaderClient.V26_1)).extensions.size)
    }

    @Test fun `owner then automatic varyings are allocated from the top, avoiding legacy and pinned locations`() {
        val a = extension("a:a", "aa") { varying(varying("aaOne")); varying(varying("aaPin", 6)) }
        val b = extension("b:b", "bb") { varying(varying("bbOne")) }
        val p = plan(a, b, legacy = LegacyUsage(setOf(14, 10), emptySet(), false))
        assertEquals(15, p.ownerLocation)
        assertEquals(listOf("aaOne" to 13, "aaPin" to 6), p.extensions[0].varyings.map { it.varying.name() to it.location })
        assertEquals(listOf("bbOne" to 12), p.extensions[1].varyings.map { it.varying.name() to it.location })
        assertEquals(listOf(1, 2), p.extensions.map { it.owner })
    }

    @Test fun `unresolvable legacy includes reserve the spec ranges of known consumers`() {
        val p = plan(extension { varying(varying("txA")); varying(varying("txB")) }, legacy = LegacyUsage(emptySet(), emptySet(), true))
        val used = p.extensions.single().varyings.map { it.location }.toSet() + p.ownerLocation!!
        assertEquals(setOf(15, 14, 9), used)
        assertTrue(used.none { it in LegacyUsage.SPEC_RESERVED })
    }

    @Test fun `pin collisions with legacy snippets and budget exhaustion exclude only the offender`() {
        val pinned = extension("a:a", "aa") { varying(varying("aaA", 10)) }
        val greedy = extension("b:b", "bb") { (0 until 12).forEach { varying(varying("bbV$it")) } }
        val fine = extension("c:c", "cc")
        val p = plan(pinned, greedy, fine, legacy = LegacyUsage(setOf(10), emptySet(), false))
        assertEquals(listOf("c:c"), p.extensions.map { it.extension.key().asString() })
        val errors = p.diagnostics.filter { it.level == ShaderDiagnostic.Level.ERROR }.map { it.message }
        assertTrue(errors.any { "pinned location 10" in it })
        assertTrue(errors.any { "budget is exhausted" in it })
        assertEquals(1, p.extensions.single().owner)
    }

    @Test fun `duplicate file scope symbols exclude the later extension, foreign prefixes only warn`() {
        val first = extension("a:a", "aa") { stage(ShaderStage.VERTEX_DECLARATIONS, ShaderSource.inline("float aaShared(float x) {", "    return x;", "}")) }
        val second = extension("b:b", "bb") { stage(ShaderStage.VERTEX_DECLARATIONS, ShaderSource.inline("float aaShared(float x) { return x; }")) }
        val third = extension("c:c", "cc") { stage(ShaderStage.VERTEX_DECLARATIONS, ShaderSource.inline("const float helper = 1.0;")) }
        val p = plan(first, second, third)
        assertEquals(listOf("a:a", "c:c"), p.extensions.map { it.extension.key().asString() })
        assertTrue(p.diagnostics.any { it.level == ShaderDiagnostic.Level.ERROR && "aaShared" in it.message })
        assertTrue(p.diagnostics.any { it.level == ShaderDiagnostic.Level.WARNING && "helper" in it.message })
    }

    @Test fun `symbols already declared by legacy snippets are reported against the legacy path`() {
        val p = plan(extension { stage(ShaderStage.VERTEX_DECLARATIONS, ShaderSource.inline("float tcPortrait;")) },
            legacy = LegacyUsage(emptySet(), setOf("tcPortrait"), false))
        assertTrue(p.extensions.isEmpty())
        assertContains(p.diagnostics.single().message, "legacy addTagSupplier")
    }

    @Test fun `include declarations are scanned when Glyph can see them`() {
        val includes = ShaderIncludeSource { id -> if (id == "test:defs.glsl") listOf(listOf("#include <minecraft:globals.glsl>", "float txA;")) else null }
        val p = plan(extension { stage(ShaderStage.VERTEX_DECLARATIONS, ShaderSource.include("test:defs.glsl")) }, includes = includes)
        assertEquals(1, p.extensions.size)
        assertTrue(p.diagnostics.any { it.level == ShaderDiagnostic.Level.WARNING && "globals.glsl" in it.message })
    }

    @Test fun `guards cover exactly the targeted variants`() {
        val world = extension("a:a", "aa") { variants(TextVariant.WORLD) }
        val gui = extension("b:b", "bb") { variants(TextVariant.GUI) }
        val p = plan(world, gui)
        assertEquals(TextVariant.WORLD.condition(), p.extensions[0].guard)
        assertEquals("${TextVariant.GUI.condition()} || ${TextVariant.WORLD.condition()}", p.guardOf { it.owner != null })
        assertEquals("1", plan(extension()).extensions.single().guard)
        assertNull(p.guardOf { ShaderRequirement.VERTEX_GLOBALS in it.extension.requirements() })
    }

    @Test fun `ordering cycles surface as plan diagnostics`() {
        val a = extension("a:a", "aa") { after(Key.key("b:b")) }
        val b = extension("b:b", "bb") { after(Key.key("a:a")) }
        assertEquals(2, plan(a, b).diagnostics.size)
    }
}
