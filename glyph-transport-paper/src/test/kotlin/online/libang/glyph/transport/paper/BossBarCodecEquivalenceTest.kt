package online.libang.glyph.transport.paper

import io.papermc.paper.adventure.PaperAdventure
import net.kyori.adventure.key.Key
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.event.ClickEvent
import net.kyori.adventure.text.event.HoverEvent
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.ShadowColor
import net.kyori.adventure.text.format.TextColor
import net.kyori.adventure.text.format.TextDecoration
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer
import org.bukkit.craftbukkit.util.CraftChatMessage
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.BeforeAll
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The bossbar codec must produce the same components as BetterHud's JSON round trip (the 1.x baseline), in both
 * directions. Bootstraps Minecraft's built-in registries, which conversion needs; no server is started.
 */
class BossBarCodecEquivalenceTest {
    companion object {
        @JvmStatic @BeforeAll fun bootstrap() {
            net.minecraft.SharedConstants.tryDetectVersion()
            net.minecraft.server.Bootstrap.bootStrap()
            org.bukkit.craftbukkit.CraftRegistry.setMinecraftRegistry(
                net.minecraft.core.RegistryAccess.fromRegistryOfRegistries(net.minecraft.core.registries.BuiltInRegistries.REGISTRY))
        }

        /** BetterHud's original conversion, kept as the reference. */
        fun jsonNative(component: Component): net.minecraft.network.chat.Component =
            CraftChatMessage.fromJSON(GsonComponentSerializer.gson().serialize(component))
        fun jsonAdventure(component: net.minecraft.network.chat.Component): Component =
            GsonComponentSerializer.gson().deserialize(CraftChatMessage.toJSON(component))

        /** A HUD frame shaped like Glyph's output: glyph runs in per-element fonts, spacing, shadow-free text. */
        fun hud(children: Int): Component {
            val builder = Component.text()
            for (i in 0 until children) {
                builder.append(Component.text("".repeat(1 + i % 6) + "").font(Key.key("glyph", "hud_${i % 17}"))
                    .color(TextColor.color(0x10 * (i % 16), 0x80, 0xFF)).shadowColor(ShadowColor.none()))
                if (i % 5 == 0) builder.append(Component.text("12:3$i").font(Key.key("glyph", "text_default")).color(NamedTextColor.WHITE))
            }
            return builder.build()
        }

        val corpus: List<Component> = listOf(
            Component.empty(),
            Component.text(""),
            Component.text("plain"),
            Component.text("😀 surrogate 󰀀"),
            Component.text("styled").color(TextColor.color(0x123456)).decorate(TextDecoration.BOLD, TextDecoration.ITALIC)
                .decoration(TextDecoration.UNDERLINED, false).decoration(TextDecoration.OBFUSCATED, true)
                .decoration(TextDecoration.STRIKETHROUGH, TextDecoration.State.NOT_SET)
                .shadowColor(ShadowColor.shadowColor(0x80FF0000.toInt())).font(Key.key("customnameplates", "shift_1"))
                .insertion("insert"),
            Component.text("click").clickEvent(ClickEvent.openUrl("https://example.com/a?b=c"))
                .hoverEvent(HoverEvent.showText(Component.text("hover").color(NamedTextColor.GOLD))),
            Component.text("run").clickEvent(ClickEvent.runCommand("/spawn")),
            Component.text("copy").clickEvent(ClickEvent.copyToClipboard("value")),
            Component.translatable("example.weather", Component.text("rain").color(NamedTextColor.AQUA), Component.text(3)),
            Component.translatable("missing.key").fallback("Fallback %s").arguments(Component.text("x")),
            Component.keybind("key.jump"),
            Component.selector("@p"),
            Component.score("@s", "objective"),
            Component.text().append(Component.text("a").color(NamedTextColor.RED))
                .append(Component.text("b").append(Component.text("c").decorate(TextDecoration.BOLD))).build(),
            hud(10), hud(50),
        )
    }

    @Test fun `direct bridge equals the JSON round trip from Adventure to native`() {
        for (component in corpus) assertEquals(jsonNative(component), BossBarPacketCodec.native(component), component.toString())
    }

    @Test fun `direct bridge equals the JSON round trip from native to Adventure`() {
        for (component in corpus) {
            val native = jsonNative(component)
            assertEquals(jsonAdventure(native), BossBarPacketCodec.adventure(native), component.toString())
        }
    }

    /** Opt-in: `-Dglyph.codecBench=true`. Numbers in GLYPH_PERFORMANCE.md. */
    @Test fun `conversion benchmark`() {
        assumeTrue(System.getProperty("glyph.codecBench") == "true")
        fun time(block: () -> Any): Long {
            repeat(20_000) { block() }
            val start = System.nanoTime()
            repeat(20_000) { block() }
            return (System.nanoTime() - start) / 20_000
        }
        println("children | json->native | direct->native | json->adventure | direct->adventure (ns/op)")
        for (n in listOf(10, 50, 200)) {
            val c = hud(n)
            val native = jsonNative(c)
            println("$n | ${time { jsonNative(c) }} | ${time { PaperAdventure.WRAPPER_AWARE_SERIALIZER.serialize(c) }} | " +
                "${time { jsonAdventure(native) }} | ${time { PaperAdventure.asAdventure(native) }}")
        }
    }
}
