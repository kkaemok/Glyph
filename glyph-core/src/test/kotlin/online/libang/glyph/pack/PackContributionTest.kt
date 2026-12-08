package online.libang.glyph.pack

import net.kyori.adventure.key.Key
import online.libang.glyph.api.pack.*
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.*

class PackContributionTest {
    private val overlay263 = PackOverlayEntry("dongwon_minimap_26_3", PackFormat.of(97), PackFormat.through(97))

    private fun contribution(
        key: String,
        vararg namespaces: String,
        claims: List<String> = emptyList(),
        overlays: List<PackOverlayEntry> = emptyList(),
        contributor: PackContributor = PackContributor { }
    ) = PackContribution.builder(Key.key(key)).apply {
        if (namespaces.isNotEmpty()) namespaces(*namespaces)
        if (claims.isNotEmpty()) claim(*claims.toTypedArray())
        overlays.forEach(::overlay)
    }.contributor(contributor).build()

    // --- API validation -------------------------------------------------------------------------------------------

    @Test fun `builder rejects reserved namespaces, paths, overlays and empty ownership`() {
        val builder = { PackContribution.builder(Key.key("example:pack")) }
        assertFailsWith<IllegalArgumentException> { builder().namespaces("minecraft") }
        assertFailsWith<IllegalArgumentException> { builder().namespaces("glyph") }
        assertFailsWith<IllegalArgumentException> { builder().namespaces("Bad") }
        for (path in listOf("pack.mcmeta", "pack.png", "assets/minecraft/shaders/core/rendertype_text.vsh",
            "glyph_26_3/assets/minecraft/shaders/core/rendertype_text.fsh", "assets/glyph/font/x.json"))
            assertFailsWith<IllegalArgumentException>(path) { builder().claim(path) }
        for (path in listOf("../x", "/x", "a//b", "C:/x", "a\\b"))
            assertFailsWith<IllegalArgumentException>(path) { builder().claim(path) }
        for (directory in listOf("assets", "glyph_26_3", "glyphs", "Upper", ".."))
            assertFailsWith<IllegalArgumentException>(directory) { PackOverlayEntry(directory, PackFormat.of(97), PackFormat.of(97)) }
        assertFailsWith<IllegalArgumentException> { PackOverlayEntry("x", PackFormat.of(98), PackFormat.of(97)) }
        assertFailsWith<IllegalStateException> { builder().contributor { }.build() }
        assertFailsWith<IllegalStateException> { builder().namespaces("example").build() }
        assertFailsWith<IllegalStateException> { PackContribution.builder(Key.key("glyph:x")).namespaces("x").contributor { }.build() }
        assertFailsWith<IllegalArgumentException> { builder().overlay(overlay263).overlay(overlay263) }
    }

    @Test fun `ownership covers namespaces, own and Glyph overlays and exact claims only`() {
        val c = contribution("dongwon_minimap:pack", "dongwon_minimap",
            claims = listOf("assets/minecraft/textures/gui/sprites/hud/map.png"), overlays = listOf(overlay263))
        assertTrue(c.owns("assets/dongwon_minimap/font/marker.json"))
        assertTrue(c.owns("dongwon_minimap_26_3/assets/dongwon_minimap/shaders/include/vsh_defs.glsl"))
        assertTrue(c.owns("glyph_26_3/assets/dongwon_minimap/shaders/include/vsh_defs.glsl"))
        assertTrue(c.owns("assets/minecraft/textures/gui/sprites/hud/map.png"))
        assertFalse(c.owns("other_overlay/assets/dongwon_minimap/x.json"))
        assertFalse(c.owns("assets/minecraft/textures/gui/sprites/hud/other.png"))
        assertFalse(c.owns("dongwon_minimap_26_3/assets/minecraft/shaders/core/rendertype_text.vsh"))
        assertFalse(c.owns("assets/tunacan/font/x.json"))
        assertFalse(c.owns("assets/dongwon_minimap"))
        assertFalse(c.owns("pack.mcmeta"))
    }

    // --- Registry ---------------------------------------------------------------------------------------------------

    @Test fun `registry rejects duplicate keys and overlapping ownership`() {
        val registry = PackContributionRegistry()
        registry.register(contribution("a:pack", "alpha", claims = listOf("assets/minecraft/font/a.json"), overlays = listOf(overlay263)))
        assertFailsWith<IllegalStateException> { registry.register(contribution("a:pack", "other")) }
        assertFailsWith<IllegalStateException> { registry.register(contribution("b:pack", "alpha")) }
        assertFailsWith<IllegalStateException> { registry.register(contribution("b:pack", "beta", overlays = listOf(overlay263))) }
        assertFailsWith<IllegalStateException> { registry.register(contribution("b:pack", "beta", claims = listOf("assets/minecraft/font/a.json"))) }
        assertFailsWith<IllegalStateException> { registry.register(contribution("b:pack", claims = listOf("assets/alpha/font/x.json"))) }
        registry.register(contribution("b:pack", "beta", claims = listOf("assets/minecraft/font/b.json")))
        assertEquals(listOf("a:pack", "b:pack"), registry.contributions().map { it.key().asString() })
    }

    @Test fun `handles remove only their own registration and order is by key`() {
        val registry = PackContributionRegistry()
        val z = registry.register(contribution("z:pack", "zeta"))
        val first = registry.register(contribution("a:pack", "alpha"))
        assertEquals(listOf("a:pack", "z:pack"), registry.contributions().map { it.key().asString() })
        first.close()
        assertFalse(first.active())
        val second = registry.register(contribution("a:pack", "alpha"))
        first.close()
        assertTrue(second.active())
        assertTrue(registry.contribution(Key.key("a:pack")).isPresent)
        z.close(); z.close()
        assertEquals(listOf("a:pack"), registry.contributions().map { it.key().asString() })
    }

    @Test fun `concurrent registration and removal keep the registry consistent`() {
        val registry = PackContributionRegistry()
        val pool = Executors.newFixedThreadPool(8)
        val start = CountDownLatch(1)
        repeat(64) { i ->
            pool.execute {
                start.await()
                val handle = registry.register(contribution("p$i:pack", "ns$i"))
                registry.contributions()
                if (i % 2 == 0) handle.close()
            }
        }
        start.countDown()
        pool.shutdown()
        assertTrue(pool.awaitTermination(30, TimeUnit.SECONDS))
        assertEquals((0 until 64).filter { it % 2 == 1 }.map { "p$it:pack" }.sorted(),
            registry.contributions().map { it.key().asString() })
    }

    // --- Build-time collection -------------------------------------------------------------------------------------

    @Test fun `contributions are collected in key order and invalid ones are skipped whole`() {
        val good = contribution("b:pack", "beta") { it.add("assets/beta/a.json", byteArrayOf(1)) }
        val outside = contribution("a:pack", "alpha") {
            it.add("assets/alpha/a.json", byteArrayOf(1))
            it.add("assets/minecraft/font/default.json", byteArrayOf(2))
        }
        val throws = contribution("c:pack", "gamma") {
            it.add("assets/gamma/a.json", byteArrayOf(1))
            error("boom")
        }
        val twice = contribution("d:pack", "delta") {
            it.add("assets/delta/a.json", byteArrayOf(1))
            it.add("assets/delta/a.json", byteArrayOf(1))
        }
        val configured = contribution("e:pack", "hud")
        val collected = PackContributionRegistry.collect(listOf(twice, throws, good, configured, outside), "hud", emptyList())
        assertEquals(listOf("assets/beta/a.json"), collected.files.map { it.path })
        assertEquals("contribution b:pack", collected.files.single().origin)
        assertEquals(PackPolicy.EXCLUSIVE, collected.files.single().policy)
        val errors = collected.diagnostics.filter { it.level == PackDiagnostic.Level.ERROR }
        assertEquals(listOf("a:pack", "c:pack", "d:pack", "e:pack"), errors.map { it.owner!!.asString() })
        assertTrue(errors[0].message.contains("not owned"))
        assertTrue(errors[1].message.contains("boom"))
        assertTrue(errors[2].message.contains("twice"))
        assertTrue(errors[3].message.contains("configured namespace"))
    }

    @Test fun `contributor byte arrays are copied`() {
        val bytes = byteArrayOf(1, 2, 3)
        val collected = PackContributionRegistry.collect(listOf(contribution("a:pack", "alpha") { it.add("assets/alpha/x.bin", bytes) }),
            "glyph", emptyList())
        bytes[0] = 9
        assertContentEquals(byteArrayOf(1, 2, 3), collected.files.single().bytes)
    }

    @Test fun `overlays merge into Glyph metadata and clashing ranges skip the contribution`() {
        val existing = PackMeta.default.overlays!!.entries
        val minimap = contribution("dongwon_minimap:pack", "dongwon_minimap", overlays = listOf(overlay263))
        val collected = PackContributionRegistry.collect(listOf(minimap), "glyph", existing)
        val meta = PackMeta.default.copy(overlays = PackMeta.default.overlays!! + PackMeta.Overlay(collected.overlays))
        val parsed = PackMeta.from(meta.toByteArray())
        assertEquals(PackMeta.default.pack.description, parsed.pack.description)
        val entry = parsed.overlays!!.entries.single { it.directory == "dongwon_minimap_26_3" }
        assertTrue(entry.appliesTo(PackMeta.VersionFormat(97, 1)))
        assertFalse(entry.appliesTo(PackMeta.VersionFormat(96, 0)))

        // The same directory merged from an operator folder with the same range is accepted once.
        val sameRange = PackContributionRegistry.collect(listOf(minimap), "glyph", existing + collected.overlays)
        assertTrue(sameRange.overlays.isEmpty())
        assertTrue(sameRange.diagnostics.none { it.level == PackDiagnostic.Level.ERROR })

        val narrower = PackMeta.OverlayEntry(PackMeta.VersionRange(97, 97), "dongwon_minimap_26_3",
            PackMeta.VersionFormat(97, 0), PackMeta.VersionFormat(97, 0))
        val clash = PackContributionRegistry.collect(listOf(minimap), "glyph", existing + narrower)
        assertTrue(clash.diagnostics.single().message.contains("different format range"))
    }

    // --- Compiler policies ------------------------------------------------------------------------------------------

    @Test fun `exclusive files admit no second origin, identical_ok files coalesce`() {
        val path = "assets/minecraft/font/default.json"
        val exclusive = CompiledPack.Builder().add(path, byteArrayOf(1), "contribution a:pack", PackPolicy.EXCLUSIVE)
        val error = assertFailsWith<PackConflictException> { exclusive.add(path, byteArrayOf(1), "/srv/plugins/Other") }
        assertTrue(error.message!!.contains("exclusive to contribution a:pack"))
        assertTrue(error.message!!.contains("/srv/plugins/Other"))
        exclusive.add(path, byteArrayOf(1), "contribution a:pack", PackPolicy.EXCLUSIVE)

        val later = CompiledPack.Builder().add(path, byteArrayOf(1), "Glyph")
        val laterError = assertFailsWith<PackConflictException> { later.add(path, byteArrayOf(1), "contribution a:pack", PackPolicy.EXCLUSIVE) }
        assertTrue(laterError.message!!.contains("exclusive to contribution a:pack, but Glyph"))

        val shared = CompiledPack.Builder().add(path, byteArrayOf(1), "Glyph").add(path, byteArrayOf(1), "contribution a:pack", PackPolicy.IDENTICAL_OK)
        assertEquals(1, shared.build().files.size)
        assertFailsWith<PackConflictException> { shared.add(path, byteArrayOf(2), "contribution b:pack", PackPolicy.IDENTICAL_OK) }
    }

    @Test fun `composed core shaders cannot be overwritten even with identical bytes`() {
        val path = "glyph_26_3/assets/minecraft/shaders/core/rendertype_text.vsh"
        val builder = CompiledPack.Builder().add(path, "shader".toByteArray(), "glyph:shader-compositor", PackPolicy.EXCLUSIVE)
        assertFailsWith<PackConflictException> { builder.add(path, "shader".toByteArray(), "/srv/plugins/Operator") }
    }

    // --- End to end with the DongwonMinimap fixture ----------------------------------------------------------------

    @Test fun `minimap fixture as a contribution produces the same files as merge-other-folders`() {
        val root = File(javaClass.getResource("/fixtures/consumers/dongwon_minimap/pack")!!.toURI())
        val files = root.walkTopDown().filter { it.isFile && it.name != "pack.mcmeta" }
            .associate { it.relativeTo(root).invariantSeparatorsPath to it.readBytes() }.toSortedMap()
        val minimap = contribution("dongwon_minimap:pack", "dongwon_minimap", overlays = listOf(overlay263)) { sink ->
            files.forEach { (path, bytes) -> sink.add(path, bytes) }
        }
        val collected = PackContributionRegistry.collect(listOf(minimap), "glyph", PackMeta.default.overlays!!.entries)
        assertTrue(collected.diagnostics.none { it.level == PackDiagnostic.Level.ERROR }, collected.diagnostics.toString())

        val viaContribution = CompiledPack.Builder().apply {
            collected.files.forEach { add(it.path, it.bytes, it.origin, it.policy) }
        }.build()
        val viaFolder = CompiledPack.Builder().apply { files.forEach { (path, bytes) -> add(path, bytes, root.path) } }.build()
        assertEquals(viaFolder.hash, viaContribution.hash)

        val operatorFolderToo = CompiledPack.Builder().apply {
            collected.files.forEach { add(it.path, it.bytes, it.origin, it.policy) }
        }
        val (path, bytes) = files.entries.first()
        val error = assertFailsWith<PackConflictException> { operatorFolderToo.add(path, bytes, root.path) }
        assertTrue(error.message!!.contains("dongwon_minimap:pack"))

        val folderMeta = PackMeta.default + PackMeta.from(File(root, "pack.mcmeta"))
        val contributionMeta = PackMeta.default.copy(overlays = PackMeta.default.overlays!! + PackMeta.Overlay(collected.overlays))
        assertEquals(folderMeta.overlays!!.entries.map { it.directory }.sorted(), contributionMeta.overlays!!.entries.map { it.directory }.sorted())
    }
}
