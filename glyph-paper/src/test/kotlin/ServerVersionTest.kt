package online.libang.glyph.bootstrap.bukkit

import kr.toxicity.hud.api.bukkit.nms.NMSVersion
import kr.toxicity.hud.api.version.MinecraftVersion
import online.libang.glyph.api.shader.ShaderClient
import kotlin.test.*

class ServerVersionTest {
    @Test fun `Bedrock and unknown clients never reach null rejecting pack sets`() {
        val included = java.util.Set.copyOf(listOf(ShaderClient.V26_1, ShaderClient.V26_3, ShaderClient.V26_4))
        assertFalse(included.supportsClient(null))
        assertFalse(included.supportsClient(shaderClient(780)))
        assertFalse(included.supportsClient(shaderClient(776)))
        assertTrue(included.supportsClient(shaderClient(779)))
    }

    @Test fun `stable Java protocols select a shader generation independently of the server`() {
        assertEquals(listOf(null, "V26_1", "V26_2", "V26_3", "V26_4", "V26_4", null),
            (774..780).map { shaderClient(it)?.name })
        assertNull(shaderClient(-1))
    }

    @Test fun `stable server versions resolve exactly and do not guess future adapters`() {
        val versions = listOf("26.1", "26.1.1", "26.1.2", "26.2", "26.3", "26.4", "26.4.1")
        val formats = listOf(84, 84, 84, 88, 97, 104, 104)
        assertEquals(formats, versions.map { serverVersion(MinecraftVersion.of(it))?.metaVersion })
        assertEquals(MinecraftVersion.V26_4_1, MinecraftVersion.LATEST)
        assertEquals(NMSVersion.V26_R4, serverVersion(MinecraftVersion.of("26.4.1")))
        assertNull(serverVersion(MinecraftVersion.of("26.4.2")))
        assertNull(serverVersion(MinecraftVersion.of("26.5")))
    }
}
