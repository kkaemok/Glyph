package online.libang.glyph.bootstrap.bukkit

import com.viaversion.viaversion.api.Via
import online.libang.glyph.api.shader.ShaderClient
import org.bukkit.entity.Player

/** Paper sees the translated handshake on a Via server. Resolve only at session boundaries. */
internal fun BukkitBootstrapImpl.javaClient(player: Player): ShaderClient? = try {
    val bedrock = bedrockAdapter().isBedrockPlayer(player.uniqueId)
    if (bedrock) null else {
        val protocol = if (server.pluginManager.isPluginEnabled("ViaVersion"))
            Via.getAPI().getPlayerProtocolVersion(player.uniqueId).version
        else player.protocolVersion
        shaderClient(protocol)
    }
} catch (e: Exception) {
    logger.warning("Cannot determine Java client for ${player.name}: $e")
    null
} catch (e: LinkageError) {
    logger.warning("Incompatible client detection provider: $e")
    null
}

internal fun shaderClient(protocol: Int): ShaderClient? = when (protocol) {
    775 -> ShaderClient.V26_1
    776 -> ShaderClient.V26_2
    777 -> ShaderClient.V26_3
    778, 779 -> ShaderClient.V26_4
    else -> null
}

// Shader build results use Set.copyOf, whose contains(null) throws on the JDK.
internal fun Set<ShaderClient>.supportsClient(client: ShaderClient?): Boolean =
    client != null && client in this
