package online.libang.glyph.bootstrap.bukkit.minimap.session

import io.netty.channel.ChannelHandlerContext
import io.netty.channel.ChannelOutboundHandlerAdapter
import io.netty.channel.ChannelPromise
import online.libang.glyph.bootstrap.bukkit.minimap.MinimapRuntime
import online.libang.glyph.bootstrap.bukkit.minimap.nms.Nms
import online.libang.glyph.bootstrap.bukkit.minimap.session.PlayerSession

/**
 * Keeps the carriers mounted when the server itself changes the player's passengers.
 *
 * A vanilla SetPassengers packet for the player's own entity (something rides the player, e.g.
 * `/ride <entity> mount <player>`) replaces the client's passenger list and would silently dismount
 * the carriers. This outbound handler sees each packet before encoding and, only for that packet
 * type and that vehicle, writes a merged list instead. Every other packet passes through untouched.
 */
class PassengerGuard(private val plugin: MinimapRuntime, private val session: PlayerSession) : ChannelOutboundHandlerAdapter() {
    @Volatile private var sawBytes = false

    override fun write(ctx: ChannelHandlerContext, msg: Any, promise: ChannelPromise) {
        val out = try { rewrite(msg) } catch (_: Throwable) { msg }
        super.write(ctx, out, promise)
    }

    private fun rewrite(msg: Any): Any {
        if (msg is io.netty.buffer.ByteBuf) {
            if (!sawBytes) { sawBytes = true; plugin.logger.warning("Passenger guard sees encoded bytes; it is placed after the encoder and has no effect") }
            return msg
        }
        if (Nms.isBundle(msg)) {
            val parts = Nms.bundleParts(msg)
            var changed = false
            val out = parts.map { p -> rewriteSingle(p).also { if (it !== p) changed = true } }
            return if (changed) Nms.bundle(out) else msg
        }
        return rewriteSingle(msg)
    }

    private fun rewriteSingle(msg: Any): Any {
        if (!Nms.isPassengers(msg)) return msg
        val ours = session.guardRiders
        if (ours.isEmpty() || Nms.passengersVehicle(msg) != session.vehicleId) return msg
        val riders = Nms.passengersRiders(msg)
        if (ours.all { it in riders }) return msg
        val merged = riders + ours.filter { it !in riders }
        plugin.stats.guardRewrites.increment()
        val detail = "server riders=${riders.joinToString(",")} -> merged=${merged.joinToString(",")}"
        session.log(plugin.tick, "guard", detail)
        if (plugin.cfg.debugLog) plugin.logger.info("[${session.player.name}] passenger guard: $detail")
        return Nms.passengers(session.vehicleId, merged)
    }

    companion object {
        const val NAME = "glyph_minimap_guard"

        fun install(plugin: MinimapRuntime, s: PlayerSession) {
            val ch = Nms.channel(s.player) ?: return
            val pipeline = ch.pipeline()
            try {
                if (pipeline.get(NAME) != null) pipeline.remove(NAME)
                // Outbound events travel tail -> head. Placed directly after the encoder (towards the
                // tail), the guard sees packet objects after the unbundler has split bundles.
                pipeline.addAfter(Nms.encoderName, NAME, PassengerGuard(plugin, s))
                s.log(plugin.tick, "guard-installed", pipeline.names().joinToString(","))
            } catch (t: Throwable) {
                s.log(plugin.tick, "guard-failed", t.toString())
                plugin.logger.warning("Could not install passenger guard for ${s.player.name}: $t")
            }
        }

        fun uninstall(s: PlayerSession) {
            val ch = runCatching { Nms.channel(s.player) }.getOrNull() ?: return
            runCatching { if (ch.pipeline().get(NAME) != null) ch.pipeline().remove(NAME) }
        }
    }
}
