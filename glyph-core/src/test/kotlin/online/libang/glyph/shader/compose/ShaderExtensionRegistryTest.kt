package online.libang.glyph.shader.compose

import net.kyori.adventure.key.Key
import online.libang.glyph.api.shader.*
import online.libang.glyph.shader.compose.Fixtures.extension
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.*

class ShaderExtensionRegistryTest {
    private val registry = ShaderExtensionRegistry()

    @Test fun `register and close are idempotent and visible`() {
        val handle = registry.register(extension())
        assertTrue(handle.active())
        assertEquals(listOf(Key.key("test:ext")), registry.extensions().map { it.key() })
        assertTrue(registry.extension(Key.key("test:ext")).isPresent)
        handle.close(); handle.close()
        assertFalse(handle.active())
        assertTrue(registry.extensions().isEmpty())
    }

    @Test fun `duplicate keys are refused until the first registration is closed`() {
        val handle = registry.register(extension())
        assertFailsWith<IllegalStateException> { registry.register(extension()) }
        handle.close()
        val again = registry.register(extension())
        handle.close() // a stale handle must not remove the new registration
        assertTrue(again.active())
    }

    @Test fun `overlapping prefixes conflict across namespaces only`() {
        registry.register(extension("a:one", "mm"))
        assertContains(assertFailsWith<IllegalStateException> { registry.register(extension("b:two", "mmx")) }
            .message.orEmpty(), "symbol prefixes")
        registry.register(extension("a:two", "mm"))
    }

    @Test fun `marker reservations conflict only where clients and variants intersect`() {
        val shared = MarkerClaim.textureSignature(233, 17, 201)
        registry.register(extension("a:map", "mm") { marker(shared); variants(TextVariant.WORLD); clients(ShaderClient.V26_3) })
        assertContains(assertFailsWith<IllegalStateException> {
            registry.register(extension("b:map", "nn") { marker(shared); variants(TextVariant.WORLD, TextVariant.GUI) })
        }.message.orEmpty(), "overlapping markers")
        registry.register(ShaderExtension.builder(Key.key("c:gui")).symbolPrefixes("cg").marker(shared)
            .stage(ShaderStage.VERTEX_CLAIM, ShaderSource.inline("return false;")).fog(FogPolicy.EXEMPT_CLAIMED)
            .variants(TextVariant.GUI).build())
        registry.register(ShaderExtension.builder(Key.key("d:old")).symbolPrefixes("dd").marker(shared)
            .stage(ShaderStage.VERTEX_CLAIM, ShaderSource.inline("return false;")).fog(FogPolicy.EXEMPT_CLAIMED)
            .clients(ShaderClient.V26_1).variants(TextVariant.WORLD).build())
    }

    @Test fun `pinned varying locations and names conflict per client`() {
        registry.register(extension("a:x", "ax") {
            clients(ShaderClient.V26_3); varying(ShaderVarying("axA", GlslType.VEC4, Interpolation.SMOOTH, 9))
        })
        assertContains(assertFailsWith<IllegalStateException> {
            registry.register(ShaderExtension.builder(Key.key("b:y")).symbolPrefixes("by")
                .varying(ShaderVarying("byA", GlslType.VEC4, Interpolation.SMOOTH, 9)).build())
        }.message.orEmpty(), "location 9")
        registry.register(ShaderExtension.builder(Key.key("c:z")).symbolPrefixes("cz").clients(ShaderClient.V26_2)
            .varying(ShaderVarying("czA", GlslType.VEC4, Interpolation.SMOOTH, 9)).build())
    }

    @Test fun `order is topological with key tie breaks and ignores unknown keys`() {
        fun plain(key: String, prefix: String, block: ShaderExtension.Builder.() -> Unit = {}) =
            ShaderExtension.builder(Key.key(key)).symbolPrefixes(prefix)
                .stage(ShaderStage.VERTEX_DECLARATIONS, ShaderSource.inline("const float ${prefix}V = 1.0;")).apply(block).build()
        registry.register(plain("z:last", "zl"))
        registry.register(plain("b:mid", "bm") { after(Key.key("z:last")); after(Key.key("missing:any")) })
        registry.register(plain("a:first", "af"))
        registry.register(plain("c:early", "ce") { before(Key.key("a:first")) })
        assertEquals(listOf("c:early", "a:first", "z:last", "b:mid"), registry.extensions().map { it.key().asString() })
    }

    @Test fun `cycles exclude only their members with a diagnostic`() {
        fun plain(key: String, prefix: String, after: String?) = ShaderExtension.builder(Key.key(key)).symbolPrefixes(prefix)
            .stage(ShaderStage.VERTEX_DECLARATIONS, ShaderSource.inline("const float ${prefix}V = 1.0;"))
            .apply { after?.let { after(Key.key(it)) } }.build()
        registry.register(plain("a:a", "aa", "b:b"))
        registry.register(plain("b:b", "bb", "a:a"))
        registry.register(plain("c:c", "cc", null))
        val ordered = registry.ordered()
        assertEquals(listOf("c:c"), ordered.extensions.map { it.key().asString() })
        assertEquals(2, ordered.diagnostics.size)
        assertTrue(ordered.diagnostics.all { it.level == ShaderDiagnostic.Level.ERROR && "cycle" in it.message })
    }

    @Test fun `concurrent registration and removal stay consistent`() {
        val pool = Executors.newFixedThreadPool(8)
        repeat(200) { i ->
            pool.execute {
                val handle = registry.register(ShaderExtension.builder(Key.key("n$i:e")).symbolPrefixes("p${i}x")
                    .stage(ShaderStage.VERTEX_DECLARATIONS, ShaderSource.inline("const float p${i}xV = 1.0;")).build())
                registry.ordered()
                if (i % 2 == 0) handle.close()
            }
        }
        pool.shutdown()
        assertTrue(pool.awaitTermination(30, TimeUnit.SECONDS))
        assertEquals(100, registry.extensions().size)
    }
}
