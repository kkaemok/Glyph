package online.libang.glyph.nms

import io.papermc.paper.event.server.ServerResourcesReloadedEvent
import kr.toxicity.command.BetterCommandSource
import kr.toxicity.command.SenderType
import kr.toxicity.command.impl.CommandModule
import online.libang.glyph.api.GlyphAPI
import kr.toxicity.hud.api.bukkit.nms.NMS
import kr.toxicity.hud.api.bukkit.nms.NMSVersion
import kr.toxicity.hud.api.player.HudPlayer
import net.kyori.adventure.audience.Audience
import net.kyori.adventure.bossbar.BossBar
import net.kyori.adventure.text.Component
import com.mojang.brigadier.CommandDispatcher
import com.mojang.brigadier.tree.ArgumentCommandNode
import com.mojang.brigadier.tree.CommandNode
import io.papermc.paper.command.brigadier.argument.SerializableArgumentMapper
import net.minecraft.commands.CommandSourceStack
import net.minecraft.commands.Commands
import org.bukkit.Bukkit
import org.bukkit.command.ConsoleCommandSender
import org.bukkit.command.RemoteConsoleCommandSender
import org.bukkit.craftbukkit.CraftServer
import org.bukkit.craftbukkit.entity.CraftPlayer
import org.bukkit.entity.Entity
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.plugin.Plugin
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** Paper/Leaf 26.x internals. One build against the 26.4.1 dev bundle serves every supported server version. */
class NMSImpl(private val targetVersion: NMSVersion) : NMS {
    companion object {
        private val bossBarMap = ConcurrentHashMap<UUID, online.libang.glyph.transport.paper.BossBarHudTransport>()
    }

    override fun inject(player: HudPlayer, color: BossBar.Color) {
        val h = player.handle() as CraftPlayer
        bossBarMap.computeIfAbsent(h.uniqueId) {
            online.libang.glyph.transport.paper.BossBarHudTransport(h, h.handle.connection, h.handle.connection.connection.channel, color)
        }
    }
    override fun showBossBar(player: HudPlayer, color: BossBar.Color, component: Component) {
        bossBarMap[player.uuid()]?.update(color, component)
    }

    override fun removeBossBar(player: HudPlayer) {
        bossBarMap.remove(player.uuid())?.close()
    }

    override fun getVersion(): NMSVersion {
        return targetVersion
    }

    override fun getTextureValue(player: HudPlayer): String {
        val value = (player.handle() as CraftPlayer).handle.gameProfile
            .properties["textures"]
        return if (value.isNotEmpty()) value.first().value else ""
    }

    override fun registerCommand(module: CommandModule<BetterCommandSource>) {
        // Paper 26.4 fans out registrations through UpstreamRootNode into separate parse
        // and suggestion trees. Resolve only when registering, and reacquire on data reload.
        val commands = (Bukkit.getServer() as CraftServer).server.commands
        @Suppress("UNCHECKED_CAST")
        val dispatcher = (if (targetVersion == NMSVersion.V26_R4)
            Commands::class.java.getField("upstreamDispatcher").get(commands)
        else Commands::class.java.getMethod("getDispatcher").invoke(commands))
            as CommandDispatcher<CommandSourceStack>
        val bootstrap = GlyphAPI.inst().bootstrap()
        module.build { s: CommandSourceStack ->
            when (val sender = s.bukkitSender) {
                is ConsoleCommandSender -> bootstrap.consoleSource()
                is Player -> GlyphAPI.inst().playerManager.getHudPlayer(sender.uniqueId)
                is RemoteConsoleCommandSender -> RemoteConsoleSource(sender)
                else -> null
            }
        }.forEach {
            if (targetVersion == NMSVersion.V26_R4) dispatcher.root.addChild(serializableTree(it.build()))
            else dispatcher.register(it)
        }
    }

    // 26.4 builds a separate suggestion tree. Every argument (including nested arguments)
    // must be a SerializableArgument wrapper before the root sees the new command.
    private fun serializableTree(node: CommandNode<CommandSourceStack>): CommandNode<CommandSourceStack> {
        val converted = if (node is ArgumentCommandNode<CommandSourceStack, *>)
            SerializableArgumentMapper.serializableOrThrow(node) else node
        val result = converted.createBuilder().build()
        node.children.forEach { result.addChild(serializableTree(it)) }
        return result
    }

    override fun handleReloadCommand(module: CommandModule<BetterCommandSource>) {
        val bootstrap = GlyphAPI.inst().bootstrap()
        Bukkit.getPluginManager().registerEvents(object : Listener {
            @EventHandler
            fun ServerResourcesReloadedEvent.reload() {
                registerCommand(module)
            }
        }, bootstrap as Plugin)
    }

    /** Folia is not supported; there is nothing to adapt. */
    @Deprecated("Folia is not supported", ReplaceWith("entity"))
    override fun getFoliaAdaptedEntity(entity: Entity): Entity = entity

    /** Folia is not supported; there is nothing to adapt. */
    @Deprecated("Folia is not supported", ReplaceWith("player"))
    override fun getFoliaAdaptedPlayer(player: Player): Player = player
}

/**
 * RCON runs commands as a console: replies go back to the RCON client, and permissions are those of RCON's sender
 * (which permission plugins may restrict), not the server console's unconditional grant.
 */
private class RemoteConsoleSource(private val sender: RemoteConsoleCommandSender) : BetterCommandSource {
    override fun audience(): Audience = sender
    override fun locale(): Locale = Locale.getDefault()
    override fun hasPermission(permission: String): Boolean = sender.hasPermission(permission)
    override fun type(): SenderType = SenderType.CONSOLE
}
