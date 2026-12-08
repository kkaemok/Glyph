package online.libang.glyph.transport.paper

import io.papermc.paper.adventure.PaperAdventure
import net.kyori.adventure.bossbar.BossBar
import net.kyori.adventure.text.Component
import net.minecraft.world.BossEvent
import java.util.UUID

/**
 * Converts through Paper's direct Adventure bridge rather than BetterHud's JSON round trip. Output is equal in both
 * directions (BossBarCodecEquivalenceTest); see GLYPH_PERFORMANCE.md for the measurement. [native] converts eagerly
 * because the transport compares names every frame, which would force a lazy wrapper to convert anyway.
 */
internal object BossBarPacketCodec {
    fun native(component: Component): net.minecraft.network.chat.Component =
        PaperAdventure.WRAPPER_AWARE_SERIALIZER.serialize(component)
    fun adventure(component: net.minecraft.network.chat.Component): Component =
        PaperAdventure.asAdventure(component)
    fun color(color: BossBar.Color): BossEvent.BossBarColor = BossEvent.BossBarColor.valueOf(color.name)
    fun event(id: UUID, name: Component, color: BossBar.Color): BossEvent =
        object : BossEvent(id, native(name), color(color), BossEvent.BossBarOverlay.PROGRESS) {}.apply { progress = 0f }
    fun copy(id: UUID, source: BossEvent): BossEvent =
        object : BossEvent(id, source.name, source.color, source.overlay) {}.apply {
            progress = source.progress
            setDarkenScreen(source.shouldDarkenScreen())
            setPlayBossMusic(source.shouldPlayBossMusic())
            setCreateWorldFog(source.shouldCreateWorldFog())
        }
}
