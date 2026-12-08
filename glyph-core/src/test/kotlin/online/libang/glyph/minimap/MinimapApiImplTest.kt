package online.libang.glyph.minimap

import kr.toxicity.hud.api.player.HudPlayer
import net.kyori.adventure.key.Key
import online.libang.glyph.api.minimap.MarkerIcon
import online.libang.glyph.api.minimap.Waypoint
import online.libang.glyph.shader.compose.ShaderExtensionRegistry
import java.lang.reflect.Proxy
import java.util.UUID
import kotlin.test.*

/** The public minimap facade over a fake platform: unavailable behaviour, global state across restarts, providers. */
class MinimapApiImplTest {
    private fun player(name: String): HudPlayer = Proxy.newProxyInstance(HudPlayer::class.java.classLoader, arrayOf(HudPlayer::class.java)) { _, m, _ ->
        when (m.name) { "name" -> name; "hashCode" -> name.hashCode(); "toString" -> name; else -> null }
    } as HudPlayer

    private class FakePlayer : MinimapPlayer {
        override var enabled = true
        override var zoom = 0
        override var rotating = false
        override var definition = "default_minimap"
        val waypoints = LinkedHashMap<Key, Waypoint>()
        var refreshed = 0
        override fun putWaypoint(waypoint: Waypoint) { waypoints[waypoint.key()] = waypoint }
        override fun removeWaypoint(key: Key) = waypoints.remove(key) != null
        override fun clearWaypoints(namespace: String) { waypoints.keys.removeIf { it.namespace() == namespace } }
        override fun repair(reason: String) = true
        override fun refresh() { refreshed++ }
        override fun status() = "active"
    }

    private class FakePlatform : MinimapPlatform {
        override var running = false
        val sessions = HashMap<String, FakePlayer>()
        override fun unsupportedReason(): String? = null
        override fun apply(config: MinimapConfig) { running = true }
        override fun stop() { running = false }
        override fun player(player: HudPlayer) = if (running) sessions[player.name()] else null
        override fun worldId(name: String): UUID? = null
        override fun bench(viewers: Int, seconds: Int, radius: Int, zoom: Int, world: String?, output: (String) -> Unit) = running
        override fun stats() = emptyList<String>()
        override fun debug(player: HudPlayer, lines: Int) = emptyList<String>()
    }

    private val world = UUID.randomUUID()
    private val alex = player("alex")

    @Test fun `without a running platform per-player calls fail and global state is kept`() {
        val platform = FakePlatform()
        val warnings = ArrayList<String>()
        for (api in listOf(MinimapApiImpl({ null }, { null }) { warnings += it }, MinimapApiImpl({ platform }, { null }) { warnings += it })) {
            assertFalse(api.available())
            assertEquals(emptySet(), api.definitions())
            assertFailsWith<IllegalStateException> { api.isEnabled(alex) }
            assertFailsWith<IllegalStateException> { api.setZoom(alex, 2) }
            api.refresh(null) // no-op
            api.putGlobalWaypoint(Waypoint(Key.key("test", "spawn"), world, 0.0, 0.0, MarkerIcon.DESTINATION))
            assertEquals(1, api.globalWaypoints().size)
        }
        assertEquals(emptyList(), warnings)
    }

    @Test fun `per-player calls reach the session once the platform runs`() {
        val platform = FakePlatform()
        val api = MinimapApiImpl({ platform }, { null }) { fail(it) }
        platform.apply(MinimapConfig(MinimapSettings.DISABLED, listOf(MinimapDefinition("default_minimap", 0, MinimapLayout(), null, true)), "glyph"))
        assertTrue(api.available())
        assertFailsWith<IllegalStateException> { api.isEnabled(alex) } // not online
        val session = FakePlayer().also { platform.sessions["alex"] = it }
        api.setZoom(alex, 9)
        assertEquals(3, session.zoom, "zoom is clamped")
        api.setRotating(alex, true)
        assertTrue(api.isRotating(alex))
        api.putWaypoint(alex, Waypoint(Key.key("quests", "a"), world, 1.0, 2.0, MarkerIcon.QUEST))
        api.putWaypoint(alex, Waypoint(Key.key("party", "b"), world, 1.0, 2.0, MarkerIcon.PARTY))
        api.clearWaypoints(alex, "quests")
        assertEquals(setOf(Key.key("party", "b")), session.waypoints.keys)
        api.refresh(alex)
        assertEquals(1, session.refreshed)
        platform.stop()
        assertFalse(api.available())
    }

    @Test fun `global changes bump the version sessions compare and providers fail in isolation`() {
        val warnings = ArrayList<String>()
        val api = MinimapApiImpl({ null }, { null }) { warnings += it }
        val v0 = api.globalVersion
        api.putGlobalWaypoint(Waypoint(Key.key("test", "a"), world, 0.0, 0.0, MarkerIcon.POINT))
        assertTrue(api.globalVersion > v0)
        val v1 = api.globalVersion
        assertFalse(api.removeGlobalWaypoint(Key.key("test", "missing")))
        assertEquals(v1, api.globalVersion, "nothing changed")
        assertTrue(api.removeGlobalWaypoint(Key.key("test", "a")))
        assertTrue(api.globalVersion > v1)

        api.registerProvider(Key.key("test", "broken")) { error("boom") }
        api.registerProvider(Key.key("test", "party")) { listOf(Waypoint(Key.key("party", it.name()), world, 5.0, 5.0, MarkerIcon.PARTY)) }
        assertEquals(listOf(Key.key("party", "alex")), api.collectProviders(alex).map { it.key() })
        assertEquals(1, warnings.size)
        assertContains(warnings.single(), "test:broken")
        assertTrue(api.unregisterProvider(Key.key("test", "broken")))
        assertFalse(api.unregisterProvider(Key.key("test", "broken")))
    }

    @Test fun `the built-in extension cannot be registered next to the standalone DongwonMinimap`() {
        val registry = ShaderExtensionRegistry()
        val standalone = online.libang.glyph.shader.compose.Fixtures.minimapExtension
        assertEquals(MinimapPack.STANDALONE_KEY, standalone.key())
        assertNotNull(ShaderExtensionRegistry.conflict(MinimapPack.extension("glyph"), standalone))
        registry.register(standalone)
        assertFailsWith<IllegalStateException> { registry.register(MinimapPack.extension("glyph")) }
    }

    @Test fun `the default definition is chosen by name, then by flag, then first`() {
        fun def(name: String, i: Int, default: Boolean = false) = MinimapDefinition(name, i, MinimapLayout(), null, default)
        val settings = MinimapSettings.DISABLED
        assertEquals("b", MinimapConfig(settings.copy(defaultMinimap = "b"), listOf(def("a", 0), def("b", 1)), "glyph").defaultDefinition.name)
        assertEquals("b", MinimapConfig(settings.copy(defaultMinimap = "x"), listOf(def("a", 0), def("b", 1, true)), "glyph").defaultDefinition.name)
        assertEquals("a", MinimapConfig(settings.copy(defaultMinimap = "x"), listOf(def("a", 0), def("b", 1)), "glyph").defaultDefinition.name)
    }
}
