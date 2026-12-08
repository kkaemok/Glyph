package online.libang.glyph.shader.compose

import net.kyori.adventure.key.Key
import online.libang.glyph.api.pack.PackContribution
import online.libang.glyph.api.pack.PackPolicy
import online.libang.glyph.api.shader.*
import online.libang.glyph.pack.PackContributionRegistry
import online.libang.glyph.shader.compose.Fixtures.extension
import kotlin.test.*

/** Includes supplied by pack contributions reach validation; handles report what a completed build did. */
class BuildVisibilityTest {
    private val v263 = ShaderProfile.of(ShaderClient.V26_3)
    private val v262 = ShaderProfile.of(ShaderClient.V26_2)

    private fun withInclude(key: String, prefix: String, id: String) = extension(key, prefix) {
        clients(ShaderClient.V26_3)
        stage(ShaderStage.VERTEX_DECLARATIONS, ShaderSource.include(id))
    }

    private fun contribution(namespace: String, vararg files: Pair<String, String>) =
        PackContribution.builder(Key.key(namespace, "pack")).namespaces(namespace).contributor { sink ->
            files.forEach { (path, text) -> sink.add(path, text.toByteArray(), PackPolicy.EXCLUSIVE) }
        }.build()

    @Test fun `includes from contributions are visible to the planner`() {
        val collected = PackContributionRegistry.collect(listOf(
            contribution("alpha", "assets/alpha/shaders/include/a.glsl" to "float aa_value(float x) { return x; }"),
            contribution("beta", "assets/beta/shaders/include/b.glsl" to "float aa_value(float x) { return x * 2.0; }"),
        ), "hud", emptyList())
        val includes = PackIncludeSource.ofFiles(collected.files.map { f -> f.path to { f.bytes } })

        val a = withInclude("alpha:ext", "aa", "alpha:a.glsl")
        val b = withInclude("beta:ext", "bb", "beta:b.glsl")
        val blind = ShaderPlanner.plan(ShaderExtensionRegistry.order(listOf(a, b)), v263)
        assertEquals(2, blind.extensions.size, "without the contribution includes the clash is invisible")
        assertTrue(blind.diagnostics.any { it.level == ShaderDiagnostic.Level.INFO && "not visible" in it.message })

        val seen = ShaderPlanner.plan(ShaderExtensionRegistry.order(listOf(a, b)), v263, includes = includes)
        assertEquals(listOf("alpha:ext"), seen.extensions.map { it.extension.key().asString() })
        assertTrue(seen.diagnostics.none { "not visible" in it.message })
        assertTrue(seen.diagnostics.any { it.extension == Key.key("beta:ext") && "aa_value" in it.message })
    }

    @Test fun `combined sources return every candidate and overlay paths resolve`() {
        val first = PackIncludeSource.ofFiles(listOf("assets/x/shaders/include/p.glsl" to { "one".toByteArray() }))
        val second = PackIncludeSource.ofFiles(listOf(
            "x_26_3/assets/x/shaders/include/p.glsl" to { "two".toByteArray() },
            "assets/x/textures/p.png" to { error("non-includes are never read") },
        ))
        val both = PackIncludeSource.combine(first, second, ShaderIncludeSource.NONE)
        assertEquals(listOf(listOf("one"), listOf("two")), both.read("x:p.glsl"))
        assertNull(both.read("x:q.glsl"))
    }

    @Test fun `extension results are published only after a completed build`() {
        val registry = ShaderExtensionRegistry()
        val ok = registry.register(extension("good:ext", "gd") { clients(ShaderClient.V26_2, ShaderClient.V26_3) })
        val clash = registry.register(extension("bad:ext", "bd") {
            clients(ShaderClient.V26_3); varying(ShaderVarying("bdA", GlslType.VEC4, Interpolation.SMOOTH, 10))
        })
        val ordered = registry.ordered()
        val legacy = LegacyUsage(setOf(10), emptySet(), false)
        val plans = listOf(ShaderPlanner.plan(ordered, v262), ShaderPlanner.plan(ordered, v263, legacy))
        registry.stage(plans, ordered)
        assertFalse(ok.lastBuild().isPresent, "staged results are not visible before the pack is written")

        registry.publish()
        val good = ok.lastBuild().orElseThrow()
        assertTrue(good.fullyIncluded())
        assertEquals(setOf(ShaderClient.V26_2, ShaderClient.V26_3), good.included())
        val bad = clash.lastBuild().orElseThrow()
        assertFalse(bad.fullyIncluded())
        assertEquals(setOf(ShaderClient.V26_3), bad.excluded())
        assertTrue(bad.messages().any { "location 10" in it }, bad.messages().toString())

        // A failed build keeps the previous results; closing forgets them.
        registry.stage(emptyList(), registry.ordered())
        registry.discard()
        assertTrue(ok.lastBuild().orElseThrow().fullyIncluded())
        clash.close()
        assertFalse(clash.lastBuild().isPresent)
    }

    @Test fun `contribution results report inclusion, file counts and skip reasons`() {
        val registry = PackContributionRegistry()
        val good = registry.register(contribution("gamma", "assets/gamma/a.json" to "{}", "assets/gamma/b.json" to "{}"))
        val outside = registry.register(PackContribution.builder(Key.key("delta:pack")).namespaces("delta")
            .contributor { it.add("assets/minecraft/x.json", byteArrayOf(1), PackPolicy.EXCLUSIVE) }.build())
        registry.stage(PackContributionRegistry.collect(registry.contributions(), "hud", emptyList()))
        assertFalse(good.lastBuild().isPresent)
        registry.publish()
        assertEquals(2, good.lastBuild().orElseThrow().files())
        assertTrue(good.lastBuild().orElseThrow().included())
        val skipped = outside.lastBuild().orElseThrow()
        assertFalse(skipped.included())
        assertEquals(0, skipped.files())
        assertTrue(skipped.messages().single().contains("not owned"))
    }
}
