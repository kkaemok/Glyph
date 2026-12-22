package online.libang.glyph.minimap

import kr.toxicity.command.BetterCommandSource
import kr.toxicity.hud.api.BetterHudAPI
import kr.toxicity.hud.api.player.HudPlayer
import kr.toxicity.hud.api.plugin.ReloadInfo
import kr.toxicity.hud.api.plugin.ReloadState
import online.libang.glyph.api.Glyph
import online.libang.glyph.api.shader.ShaderClient
import online.libang.glyph.shader.compose.ShaderPlan
import online.libang.glyph.shader.compose.ShaderPlanner
import online.libang.glyph.shader.compose.ShaderProfile
import online.libang.glyph.api.GlyphBootstrap
import online.libang.glyph.api.GlyphLogger
import online.libang.glyph.manager.MinimapManagerImpl
import online.libang.glyph.manager.ShaderManagerImpl
import online.libang.glyph.pack.PackGenerator
import java.io.File
import java.lang.reflect.Proxy
import java.nio.file.Files
import java.util.UUID
import java.util.function.Consumer
import kotlin.test.*

/**
 * The minimap manager inside a fake Glyph: disabled, it registers nothing, queues no pack file and stops the
 * platform; enabled, it adds its extension and files and hands the configuration to the platform only after the
 * pack build completed.
 */
class MinimapManagerTest {
    private val folder: File = Files.createTempDirectory("glyph-minimap").toFile()
    private val warnings = ArrayList<String>()
    private val endTasks = ArrayList<Consumer<ReloadState>>()
    private val platform = Platform()

    private class Platform : MinimapPlatform {
        var unsupported: String? = null
        val applied = ArrayList<MinimapConfig>()
        var stops = 0
        override val running get() = applied.isNotEmpty() && stops == 0
        override fun unsupportedReason() = unsupported
        override fun apply(config: MinimapConfig) { applied += config }
        override fun stop() { stops++ }
        override fun player(player: HudPlayer): MinimapPlayer? = null
        override fun worldId(name: String): UUID? = null
        override fun bench(viewers: Int, seconds: Int, radius: Int, zoom: Int, world: String?, output: (String) -> Unit) = false
        override fun stats() = emptyList<String>()
        override fun debug(player: HudPlayer, lines: Int) = emptyList<String>()
    }

    private inline fun <reified T> proxy(crossinline handler: (String, Array<Any?>) -> Any?): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { self, m, args ->
            when (m.name) {
                "hashCode" -> System.identityHashCode(self)
                "equals" -> self === args?.get(0)
                "toString" -> "fake ${T::class.simpleName}"
                else -> handler(m.name, args ?: emptyArray())
            }
        } as T

    private val logger = proxy<GlyphLogger> { name, args ->
        @Suppress("UNCHECKED_CAST") val lines = (args.firstOrNull() as? Array<String>)?.toList().orEmpty()
        if (name == "warn") warnings += lines
        null
    }
    private val volatileCode = proxy<kr.toxicity.hud.api.volatilecode.VolatileCodeHandler> { _, _ -> null }
    private val bootstrap = proxy<GlyphBootstrap> { name, args ->
        when (name) {
            "dataFolder" -> folder
            "resource" -> MinimapManagerTest::class.java.getResourceAsStream("/${args[0]}")
            "logger" -> logger
            "isVelocity" -> false
            "volatileCode" -> volatileCode
            else -> null
        }
    }
    private val glyph = proxy<Glyph> { name, args ->
        when (name) {
            "bootstrap" -> bootstrap
            "addReloadEndTask" -> { @Suppress("UNCHECKED_CAST") endTasks += args[0] as Consumer<ReloadState>; null }
            else -> null
        }
    }
    private val sender = proxy<BetterCommandSource> { name, _ -> if (name == "hasPermission") true else null }
    private val info = ReloadInfo(sender, emptySet())

    @BeforeTest fun install() {
        BetterHudAPI::class.java.getDeclaredField("main").apply { isAccessible = true }.set(null, glyph)
        MinimapManagerImpl.platform = platform
        MinimapManagerImpl.start()
    }

    @AfterTest fun uninstall() {
        MinimapManagerImpl.end()
        MinimapManagerImpl.platform = null
        BetterHudAPI::class.java.getDeclaredField("main").apply { isAccessible = true }.set(null, null)
        clearTasks()
        folder.deleteRecursively()
    }

    @Suppress("UNCHECKED_CAST")
    private fun tasks(): Map<String, List<Pair<String, Any>>> = PackGenerator::class.java.getDeclaredField("tasks")
        .apply { isAccessible = true }.get(PackGenerator) as Map<String, List<Pair<String, Any>>>

    private fun clearTasks() = (tasks() as MutableMap<*, *>).clear()

    private fun minimapTasks() = tasks().filterValues { list -> list.any { it.first == MinimapPack.ORIGIN } }.keys

    private fun reload(): Boolean {
        MinimapManagerImpl.preReload()
        MinimapManagerImpl.load(folder, info)
        endTasks.forEach { it.accept(ReloadState.Success(emptyMap(), null, 0)) }
        return MinimapManagerImpl.shaders()
    }

    private fun MinimapManagerImpl.shaders() = ShaderManagerImpl.shaders.extension(MinimapPack.EXTENSION_KEY).isPresent

    private fun enable() = File(folder, "minimap.yml").writeText(
        File(folder, "minimap.yml").readText().replace("enabled: false", "enabled: true"))

    @Test fun `disabled by default the minimap registers and queues nothing`() {
        assertFalse(reload())
        assertTrue(File(folder, "minimap.yml").isFile, "minimap.yml is created for the operator")
        assertEquals(emptySet(), minimapTasks())
        assertEquals(emptyList(), platform.applied)
        assertEquals(1, platform.stops)
        assertFalse(File(folder, "minimaps").exists(), "no definitions folder while disabled")
        assertNull(MinimapManagerImpl.config)
        assertEquals(emptyList(), warnings)
    }

    @Test fun `enabled it adds the extension and files and starts the platform after the build`() {
        reload()
        enable()
        clearTasks()
        MinimapManagerImpl.preReload()
        MinimapManagerImpl.load(folder, info)
        assertTrue(MinimapManagerImpl.shaders())
        assertTrue(File(folder, "minimaps/default_minimap.yml").isFile, "the default definition is written for editing")
        assertContains(minimapTasks(), "glyph_26_3/assets/glyph/shaders/include/minimap/vsh_core.glsl")
        assertContains(minimapTasks(), "assets/glyph/font/minimap_markers.json")
        assertEquals(emptyList(), platform.applied, "nothing starts before the pack is built")
        endTasks.forEach { it.accept(ReloadState.Failure(IllegalStateException("build failed"))) }
        assertEquals(emptyList(), platform.applied, "a failed build starts nothing")
        MinimapManagerImpl.preReload()
        MinimapManagerImpl.load(folder, info)
        endTasks.forEach { it.accept(ReloadState.Success(emptyMap(), null, 0)) }
        val config = platform.applied.single()
        assertEquals(listOf("default_minimap"), config.definitions.map { it.name })
        assertEquals(MinimapLayout(), config.definitions.single().layout)
        assertEquals(config, MinimapManagerImpl.config)

        // Disabling again removes the extension and stops the runtime.
        File(folder, "minimap.yml").writeText(File(folder, "minimap.yml").readText().replace("enabled: true", "enabled: false"))
        clearTasks()
        assertFalse(reload())
        assertEquals(emptySet(), minimapTasks())
        assertTrue(platform.stops > 0)
    }

    @Test fun `a mixed server opens sessions only for overlays that included the minimap`() {
        reload()
        enable()
        MinimapManagerImpl.preReload()
        MinimapManagerImpl.load(folder, info)
        val registry = ShaderManagerImpl.shaders
        val ordered = registry.ordered()
        val clients = setOf(ShaderClient.V26_1, ShaderClient.V26_4)
        registry.stage(ShaderClient.entries.map {
            val profile = ShaderProfile.of(it)
            if (it in clients) ShaderPlanner.plan(ordered, profile) else ShaderPlan.empty(profile)
        }, ordered)
        registry.publish()
        endTasks.forEach { it.accept(ReloadState.Success(emptyMap(), null, 0)) }
        assertEquals(clients, platform.applied.single().clients)
        MinimapManagerImpl.preReload()
        MinimapManagerImpl.load(folder, info)
        registry.stage(emptyList(), ordered)
        registry.discard()
        endTasks.forEach { it.accept(ReloadState.Failure(IllegalStateException("interrupted build"))) }
        assertEquals(clients, platform.applied.single().clients)
        assertEquals(clients, MinimapManagerImpl.config?.clients)
    }

    @Test fun `an unsupported platform or the standalone plugin keeps it off with a warning`() {
        reload()
        enable()
        platform.unsupported = "it requires Paper or Leaf 26.3"
        clearTasks()
        assertFalse(reload())
        assertEquals(emptySet(), minimapTasks())
        assertTrue(warnings.any { "requires Paper or Leaf 26.3" in it }, warnings.joinToString())

        platform.unsupported = null
        val standalone = ShaderManagerImpl.shaders.register(online.libang.glyph.shader.compose.Fixtures.minimapExtension)
        try {
            assertFalse(reload())
            assertEquals(emptySet(), minimapTasks())
            assertTrue(warnings.any { "DongwonMinimap" in it }, warnings.joinToString())
        } finally {
            standalone.close()
        }
    }

    @Test fun `definitions are indexed by name and limited to sixteen`() {
        reload()
        enable()
        val dir = File(folder, "minimaps").apply { mkdirs() }
        File(dir, "many.yml").writeText((0 until 18).joinToString("\n") { "m${'a' + it}: { size: 0.2 }" })
        clearTasks()
        reload()
        val config = platform.applied.last()
        assertEquals(MapCodec.MAX_DEFINITIONS, config.definitions.size)
        assertEquals(config.definitions.map { it.name }.sorted(), config.definitions.map { it.name })
        assertEquals((0 until 16).toList(), config.definitions.map { it.index })
        assertTrue(warnings.any { "At most 16" in it }, warnings.joinToString())
    }
}
