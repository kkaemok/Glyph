package online.libang.glyph.manager

import kr.toxicity.command.BetterCommandSource
import kr.toxicity.command.CommandListener
import kr.toxicity.command.SenderType
import kr.toxicity.command.impl.BetterCommand
import kr.toxicity.command.impl.ClassSerializer
import kr.toxicity.command.impl.CommandMessage
import kr.toxicity.command.impl.annotation.*
import kr.toxicity.hud.api.adapter.LocationWrapper
import kr.toxicity.hud.api.adapter.WorldWrapper
import kr.toxicity.hud.api.configuration.HudObjectType
import kr.toxicity.hud.api.player.HudPlayer
import kr.toxicity.hud.api.player.PointedLocation
import kr.toxicity.hud.api.player.PointedLocationSource
import kr.toxicity.hud.api.plugin.ReloadFlagType
import kr.toxicity.hud.api.plugin.ReloadInfo
import kr.toxicity.hud.api.plugin.ReloadState.*
import kr.toxicity.hud.api.update.UpdateEvent
import online.libang.glyph.command.*
import online.libang.glyph.placeholder.PlaceholderSource
import online.libang.glyph.resource.GlobalResource
import online.libang.glyph.util.*
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.minimessage.MiniMessage
import java.io.File

object CommandManager : GlyphManager {

    override val managerName: String = "Command"
    override val supportExternalPacks: Boolean = false

    val library = BetterCommand(DATA_FOLDER.subFolder("lang").apply {
        PLUGIN.loadAssets("lang") { name, stream ->
            val file = File(this, name)
            if (!file.exists()) file.outputStream().buffered().use {
                stream.copyTo(it)
            }
        }
    }, MiniMessage.miniMessage(), BOOTSTRAP.logger())
        .exceptionHandler {
            if (ConfigManagerImpl.debug()) {
                warn(
                    "Stack trace:",
                    it.stackTraceToString()
                )
            }
        }
        .addSerializer(HudPlayerStack::class.java, ClassSerializer.builder { _, s ->
            if (s == "all") HudPlayerStack(PlayerManagerImpl.allHudPlayer)
            else PlayerManagerImpl.getHudPlayer(s)?.let {
                HudPlayerStack(listOf(it))
            }
        }.name("player")
            .suggests { PlayerManagerImpl.allHudPlayer.map { it.name() } + "all" }
            .nullMessage(CommandMessage("glyph.null.player", Component.text("Unable to find this player: [value]")))
            .build()
        )
        .addSerializer(HudStack::class.java, ClassSerializer.builder { _, s ->
            when (s) {
                "all" -> HudStack(HudObjectType.HUD.all())
                "default" -> HudStack(HudObjectType.HUD.defaultObjects().toList())
                else -> HudManagerImpl.getHud(s)?.let {
                    HudStack(listOf(it))
                }
            }
        }.name("hud")
            .suggests { HudManagerImpl.allNames.toList() + "all" }
            .nullMessage(CommandMessage("glyph.null.hud", Component.text("Unable to find this hud: [value]")))
            .build()
        )
        .addSerializer(CompassStack::class.java, ClassSerializer.builder { _, s ->
            when (s) {
                "all" -> CompassStack(HudObjectType.COMPASS.all())
                "default" -> CompassStack(HudObjectType.COMPASS.defaultObjects().toList())
                else -> CompassManagerImpl.getCompass(s)?.let {
                    CompassStack(listOf(it))
                }
            }
        }.name("compass")
            .suggests { CompassManagerImpl.allNames.toList() + "all" }
            .nullMessage(CommandMessage("glyph.null.compass", Component.text("Unable to find this compass: [value]")))
            .build()
        )
        .addSerializer(PopupStack::class.java, ClassSerializer.builder { _, s ->
            when (s) {
                "all" -> PopupStack(HudObjectType.POPUP.all())
                "default" -> PopupStack(HudObjectType.POPUP.defaultObjects().toList())
                else -> PopupManagerImpl.getPopup(s)?.let {
                    PopupStack(listOf(it))
                }
            }
        }.name("popup")
            .suggests { PopupManagerImpl.allNames.toList() + "all" }
            .nullMessage(CommandMessage("glyph.null.popup", Component.text("Unable to find this popup: [value]")))
            .build()
        )
        .addSerializer(WorldWrapper::class.java, ClassSerializer.builder { _, s ->
            BOOTSTRAP.world(s)
        }.name("world")
            .suggests { BOOTSTRAP.worlds().map { it.name } }
            .nullMessage(CommandMessage("glyph.null.world", Component.text("Unable to find this world: [value]")))
            .build()
        )
        .addSerializer(Vec3::class.java, ClassSerializer.builder { _, s ->
            val split = s.split('_')
            if (split.size == 3) runCatching { Vec3(split[0].toDouble(), split[1].toDouble(), split[2].toDouble()) }.getOrNull() else null
        }.name("vector")
            .suggests { listOf("0_0_0") }
            .nullMessage(CommandMessage("glyph.null.vector", Component.text("Invalid vector: [value]")))
            .build()
        )
        .addSerializer(CompassIcon::class.java, ClassSerializer.builder { _, s -> CompassIcon(s) }
            .name("icon")
            .suggests { if (it is HudPlayer) it.pointers().map { s -> s.name } else emptyList() }
            .nullMessage(CommandMessage("glyph.null.icon", Component.text("Unable to find this icon: [icon]")))
            .build()
        )
        .addSerializer(MinimapName::class.java, ClassSerializer.builder { _, s ->
            if (s in MinimapManagerImpl.api.definitions()) MinimapName(s) else null
        }.name("minimap")
            .suggests { MinimapManagerImpl.api.definitions().toList() }
            .nullMessage(CommandMessage("glyph.null.minimap", Component.text("Unable to find this minimap: [value]")))
            .build()
        )
        .addSerializer(MinimapIcon::class.java, ClassSerializer.builder { _, s ->
            online.libang.glyph.api.minimap.MarkerIcon.entries.firstOrNull { it.name.equals(s.replace('-', '_'), true) }?.let(::MinimapIcon)
        }.name("marker")
            .suggests { online.libang.glyph.api.minimap.MarkerIcon.entries.map { it.name.lowercase().replace('_', '-') } }
            .nullMessage(CommandMessage("glyph.null.minimap_icon", Component.text("Unknown minimap icon: [value]")))
            .build()
        )
        .silentLog {
            !ConfigManagerImpl.debug()
        }

    @Suppress("UNUSED")
    val module = library.module<BetterCommandSource>("glyph")
        .aliases(arrayOf("betterhud", "bh", "hud"))
        .permission("glyph")
        .executes(object : CommandListener {

            //Reload
            private val reload_tryReload = library.registerKey(CommandMessage("glyph.reload.message.try_reload", Component.text("Trying to reload. please wait...")))
            private val reload_onReload = library.registerKey(CommandMessage("glyph.reload.message.on_reload", Component.text("The plugin is still reloading!")))
            private val reload_success = library.registerKey(CommandMessage("glyph.reload.message.success", Component.text("Reload successful! ([time] ms)")))
            private val reload_failure1 = library.registerKey(CommandMessage("glyph.reload.message.failure.1", Component.text("Reload failed.")))
            private val reload_failure2 = library.registerKey(CommandMessage("glyph.reload.message.failure.2", Component.text("Cause: [cause]")))
            @Command
            @Description(key = "glyph.reload.description", defaultValue = "Reload Glyph.")
            @Aliases(aliases = ["re", "rl"])
            @Permission("glyph.reload")
            fun reload(@Source me: BetterCommandSource, @Option @CanBeNull args: String?) {
                reload_tryReload.send(me)
                asyncTask {
                    when (val reload = PLUGIN.reload(me, *args?.split(' ')?.let { ReloadFlagType.from(it).toTypedArray() } ?: emptyArray())) {
                        is OnReload -> reload_onReload.send(me)
                        is Success -> reload_success.send(me, mapOf("time" to reload.time.withDecimal()))
                        is Failure -> {
                            reload_failure1.send(me)
                            reload_failure2.send(me, mapOf("cause" to Component.text("${reload.throwable.javaClass.simpleName}: ${reload.throwable.message}")))
                        }
                    }
                }
            }
            //Reload

            //Parse
            private val parse_failure1 = library.registerKey(CommandMessage("glyph.parse.message.failure.1", Component.text("Parse failed.")))
            private val parse_failure2 = library.registerKey(CommandMessage("glyph.parse.message.failure.2", Component.text("Cause: [cause]")))
            @Command
            @Description(key = "glyph.reload.parse", defaultValue = "Tests Glyph's text placeholder.")
            @Aliases(aliases = ["p"])
            @Permission("glyph.parse")
            @Sender(type = [SenderType.PLAYER])
            fun parse(@Source me: HudPlayer, @Vararg argument: String) {
                runCatching {
                    me.audience().sendMessage(
                        MiniMessage
                            .miniMessage()
                            .deserialize(PlaceholderManagerImpl.parse(argument, PlaceholderSource.empty)(UpdateEvent.EMPTY)(me))
                    )
                }.onFailure { e ->
                    parse_failure1.send(me)
                    parse_failure2.send(me, mapOf("cause" to Component.text("${e.javaClass.simpleName}: ${e.message}")))
                }
            }
            //Parse

            //Generate
            private val generate_tryGenerate = library.registerKey(CommandMessage("glyph.generate.message.try_generate", Component.text("Trying to generate. please wait...")))
            private val generate_success = library.registerKey(CommandMessage("glyph.generate.message.success", Component.text("The lang file '[name]' is successfully generated.")))
            private val generate_failure = library.registerKey(CommandMessage("glyph.generate.message.failure", Component.text("Generate failure. Maybe [name] already exists.")))
            @Command
            @Description(key = "glyph.generate.description", defaultValue = "Generates default language file.")
            @Aliases(aliases = ["gen"])
            @Permission("glyph.generate")
            fun generate(@Source me: BetterCommandSource) {
                generate_tryGenerate.send(me)
                asyncTask {
                    val locale = me.locale()
                    val localeString = mapOf("name" to Component.text(locale.toString()))
                    if (library.generateDefaultLang(locale)) generate_success.send(me, localeString)
                    else generate_failure.send(me, localeString)
                }
            }
            //Generate
        }).children("hud") {
            it.permission("glyph.hud")
                .description(CommandMessage("glyph.hud.description", Component.text("Manages player's hud.")))
                .executes(object : CommandListener {
                    //Hud add
                    private val add_success = library.registerKey(CommandMessage("glyph.hud.add.message.success", Component.text("Successfully added.")))
                    private val add_failure = library.registerKey(CommandMessage("glyph.hud.add.message.failure", Component.text("Hud '[hud]' is already active for this player.")))
                    @Command
                    @Description(key = "glyph.hud.add.description", defaultValue = "Adds the hud for a player.")
                    @Aliases(aliases = ["a"])
                    @Permission("glyph.hud.add")
                    fun add(@Source me: BetterCommandSource, players: HudPlayerStack, huds: HudStack) {
                        var stack = 0
                        players.forEach { player ->
                            huds.forEach { hud ->
                                val success = hud.add(player)
                                if (++stack < 6) {
                                    val map = mapOf(
                                        "player" to Component.text(player.name()),
                                        "hud" to Component.text(hud.name)
                                    )
                                    if (success) add_success.send(me, map)
                                    else add_failure.send(me, map)
                                }
                            }
                        }
                    }
                    //Hud add

                    //Hud remove
                    private val remove_success = library.registerKey(CommandMessage("glyph.hud.remove.message.success", Component.text("Successfully removed.")))
                    private val remove_failure = library.registerKey(CommandMessage("glyph.hud.remove.message.failure", Component.text("Hud '[hud]' is not active for this player.")))
                    @Command
                    @Description(key = "glyph.hud.remove.description", defaultValue = "Removes the hud from a player.")
                    @Aliases(aliases = ["r"])
                    @Permission("glyph.hud.remove")
                    fun remove(@Source me: BetterCommandSource, players: HudPlayerStack, huds: HudStack) {
                        var stack = 0
                        players.forEach { player ->
                            huds.forEach { hud ->
                                val success = hud.remove(player)
                                if (++stack < 6) {
                                    val map = mapOf(
                                        "player" to Component.text(player.name()),
                                        "hud" to Component.text(hud.name)
                                    )
                                    if (success) remove_success.send(me, map)
                                    else remove_failure.send(me, map)
                                }
                            }
                        }
                    }
                    //Hud remove
                })
        }.children("compass") {
            it.aliases(arrayOf("com"))
                .description(CommandMessage("glyph.compass.description", Component.text("Manages player's compass.")))
                .permission("glyph.compass")
                .executes(object : CommandListener {
                    //Compass add
                    private val add_success = library.registerKey(CommandMessage("glyph.compass.add.message.success", Component.text("Successfully added.")))
                    private val add_failure = library.registerKey(CommandMessage("glyph.compass.add.message.failure", Component.text("Compass '[compass]' is already active for this player.")))
                    @Command
                    @Description(key = "glyph.compass.add.description", defaultValue = "Adds the compass for a player.")
                    @Aliases(aliases = ["a"])
                    @Permission("glyph.compass.add")
                    fun add(@Source me: BetterCommandSource, players: HudPlayerStack, compasses: CompassStack) {
                        var stack = 0
                        players.forEach { player ->
                            compasses.forEach { compass ->
                                val success = compass.add(player)
                                if (++stack < 6) {
                                    val map = mapOf(
                                        "player" to Component.text(player.name()),
                                        "compass" to Component.text(compass.name)
                                    )
                                    if (success) add_success.send(me, map)
                                    else add_failure.send(me, map)
                                }
                            }
                        }
                    }
                    //Compass add

                    //Compass remove
                    private val remove_success = library.registerKey(CommandMessage("glyph.compass.remove.message.success", Component.text("Successfully removed.")))
                    private val remove_failure = library.registerKey(CommandMessage("glyph.compass.remove.message.failure", Component.text("Compass '[compass]' is not active for this player.")))
                    @Command
                    @Description(key = "glyph.compass.remove.description", defaultValue = "Removes the compass from a player.")
                    @Aliases(aliases = ["r"])
                    @Permission("glyph.compass.remove")
                    fun remove(@Source me: BetterCommandSource, players: HudPlayerStack, compasses: CompassStack) {
                        var stack = 0
                        players.forEach { player ->
                            compasses.forEach { compass ->
                                val success = compass.remove(player)
                                if (++stack < 6) {
                                    val map = mapOf(
                                        "player" to Component.text(player.name()),
                                        "compass" to Component.text(compass.name)
                                    )
                                    if (success) remove_success.send(me, map)
                                    else remove_failure.send(me, map)
                                }
                            }
                        }
                    }
                    //Compass remove
                })
        }.children("popup") {
            it.aliases(arrayOf("pop"))
                .description(CommandMessage("glyph.popup.description", Component.text("Manages player's popup.")))
                .permission("glyph.popup")
                .executes(object : CommandListener {
                    //Popup add
                    private val add_success = library.registerKey(CommandMessage("glyph.popup.add.message.success", Component.text("Successfully added.")))
                    private val add_failure = library.registerKey(CommandMessage("glyph.popup.add.message.failure", Component.text("Popup '[popup]' is already active for this player.")))
                    @Command
                    @Description(key = "glyph.popup.add.description", defaultValue = "Adds the popup for a player.")
                    @Aliases(aliases = ["a"])
                    @Permission("glyph.popup.add")
                    fun add(@Source me: BetterCommandSource, players: HudPlayerStack, popups: PopupStack) {
                        var stack = 0
                        players.forEach { player ->
                            popups.forEach { popup ->
                                val success = popup.add(player)
                                if (++stack < 6) {
                                    val map = mapOf(
                                        "player" to Component.text(player.name()),
                                        "popup" to Component.text(popup.name)
                                    )
                                    if (success) add_success.send(me, map)
                                    else add_failure.send(me, map)
                                }
                            }
                        }
                    }
                    //Popup add

                    //Popup remove
                    private val remove_success = library.registerKey(CommandMessage("glyph.popup.remove.message.success", Component.text("Successfully removed.")))
                    private val remove_failure = library.registerKey(CommandMessage("glyph.popup.remove.message.failure", Component.text("Popup '[popup]' is not active for this player.")))
                    @Command
                    @Description(key = "glyph.popup.remove.description", defaultValue = "Removes the popup from a player.")
                    @Aliases(aliases = ["r"])
                    @Permission("glyph.popup.remove")
                    fun remove(@Source me: BetterCommandSource, players: HudPlayerStack, popups: PopupStack) {
                        var stack = 0
                        players.forEach { player ->
                            popups.forEach { popup ->
                                val success = popup.remove(player)
                                if (++stack < 6) {
                                    val map = mapOf(
                                        "player" to Component.text(player.name()),
                                        "popup" to Component.text(popup.name)
                                    )
                                    if (success) remove_success.send(me, map)
                                    else remove_failure.send(me, map)
                                }
                            }
                        }
                    }
                    //Popup remove

                    //Popup show
                    private val show_success = library.registerKey(CommandMessage("glyph.popup.show.message.success", Component.text("Popup was successfully displayed to [player].")))
                    private val show_failure = library.registerKey(CommandMessage("glyph.popup.show.message.failure", Component.text("Failed to show this popup to [player].")))
                    private val show_error1 = library.registerKey(CommandMessage("glyph.popup.show.message.error.1", Component.text("Unable to show this popup in command to [player].")))
                    private val show_error2 = library.registerKey(CommandMessage("glyph.popup.show.message.error.2", Component.text("Cause: [cause]")))
                    @Command
                    @Description(key = "glyph.popup.show.description", defaultValue = "Shows a popup for a player.")
                    @Aliases(aliases = ["s"])
                    @Permission("glyph.popup.show")
                    fun show(@Source me: BetterCommandSource, players: HudPlayerStack, popups: PopupStack) {
                        var stack = 0
                        players.forEach { player ->
                            popups.forEach { popup ->
                                runCatching {
                                    val success = popup.show(UpdateEvent.EMPTY, player) != null
                                    if (++stack < 6) {
                                        val map = mapOf(
                                            "player" to Component.text(player.name()),
                                            "popup" to Component.text(popup.name)
                                        )
                                        if (success) show_success.send(me, map)
                                        else show_failure.send(me, map)
                                    }
                                }.onFailure { e ->
                                    if (++stack < 6) {
                                        val map = mapOf(
                                            "player" to Component.text(player.name()),
                                            "popup" to Component.text(popup.name),
                                            "cause" to Component.text("${e.javaClass.simpleName}: ${e.message}")
                                        )
                                        show_error1.send(me, map)
                                        show_error2.send(me, map)
                                    }
                                }
                            }
                        }
                    }
                    //Popup show

                    //Popup hide
                    private val hide_success = library.registerKey(CommandMessage("glyph.popup.hide.message.success", Component.text("Popup was successfully remove to [player].")))
                    private val hide_failure = library.registerKey(CommandMessage("glyph.popup.hide.message.failure", Component.text("Failed to hide this popup to [player].")))
                    private val hide_error1 = library.registerKey(CommandMessage("glyph.popup.hide.message.error.1", Component.text("Unable to hide this popup in command to [player].")))
                    private val hide_error2 = library.registerKey(CommandMessage("glyph.popup.hide.message.error.2", Component.text("Cause: [cause]")))
                    @Command
                    @Description(key = "glyph.popup.hide.description", defaultValue = "Hides a popup for a player.")
                    @Aliases(aliases = ["h"])
                    @Permission("glyph.popup.hide")
                    fun hide(@Source me: BetterCommandSource, players: HudPlayerStack, popups: PopupStack) {
                        var stack = 0
                        players.forEach { player ->
                            popups.forEach { popup ->
                                runCatching {
                                    val success = popup.hide(player)
                                    if (++stack < 6) {
                                        val map = mapOf(
                                            "player" to Component.text(player.name()),
                                            "popup" to Component.text(popup.name)
                                        )
                                        if (success) hide_success.send(me, map)
                                        else hide_failure.send(me, map)
                                    }
                                }.onFailure { e ->
                                    if (++stack < 6) {
                                        val map = mapOf(
                                            "player" to Component.text(player.name()),
                                            "popup" to Component.text(popup.name),
                                            "cause" to Component.text("${e.javaClass.simpleName}: ${e.message}")
                                        )
                                        hide_error1.send(me, map)
                                        hide_error2.send(me, map)
                                    }
                                }
                            }
                        }
                    }
                    //Popup hide
                })
        }.children("turn") {
            it.aliases(arrayOf("t"))
                .description(CommandMessage("glyph.turn.description", Component.text("Turns on or off HUD.")))
                .permission("glyph.turn")
                .executes(object : CommandListener {
                    //Turn on
                    private val on_no_target = library.registerKey(CommandMessage("glyph.turn.on.message.no_target", Component.text("No target player provided.")))
                    private val on_success = library.registerKey(CommandMessage("glyph.turn.on.message.success", Component.text("Successfully turned the HUD on.")))
                    @Command
                    @Description(key = "glyph.turn.on.description", defaultValue = "Turns on your HUD.")
                    @Permission("glyph.turn.on")
                    fun on(@Source me: BetterCommandSource, @Option target: HudPlayerStack?) {
                        when {
                            target != null && me.hasPermission("glyph.turn.on.admin") -> target.forEach { p ->
                                p.isHudEnabled = true
                            }
                            me is HudPlayer -> me.isHudEnabled = true
                            else -> return on_no_target.send(me)
                        }
                        on_success.send(me)
                    }
                    //Turn on

                    //Turn off
                    private val off_no_target = library.registerKey(CommandMessage("glyph.turn.off.message.no_target", Component.text("No target player provided.")))
                    private val off_success = library.registerKey(CommandMessage("glyph.turn.off.message.success", Component.text("Successfully turned the HUD off.")))
                    @Command
                    @Description(key = "glyph.turn.off.description", defaultValue = "Turns off your HUD.")
                    @Permission("glyph.turn.off")
                    fun off(@Source me: BetterCommandSource, @Option target: HudPlayerStack?) {
                        when {
                            target != null && me.hasPermission("glyph.turn.off.admin") -> target.forEach { p ->
                                p.isHudEnabled = false
                            }
                            me is HudPlayer -> me.isHudEnabled = false
                            else -> return off_no_target.send(me)
                        }
                        off_success.send(me)
                    }
                    //Turn off
                })
        }.children("pointer") {
            it.aliases(arrayOf("point"))
                .description(CommandMessage("glyph.pointer.description", Component.text("Manages your compass pointer.")))
                .permission("glyph.pointer")
                .executes(object : CommandListener {
                    //Pointer set
                    private val set_success = library.registerKey(CommandMessage("glyph.pointer.set.message.success", Component.text("Successfully located.")))
                    @Command
                    @Description(key = "glyph.pointer.set.description", defaultValue = "Sets the compass pointer location of some player.")
                    @Permission("glyph.pointer.set")
                    fun set(@Source me: BetterCommandSource, players: HudPlayerStack, name: String, world: WorldWrapper, vector: Vec3, @Option icon: CompassIcon?) {
                        val loc = PointedLocation(
                            PointedLocationSource.INTERNAL,
                            name,
                            icon?.string,
                            LocationWrapper(
                                world,
                                vector.x,
                                vector.y,
                                vector.z,
                                0F,
                                0F
                            )
                        )
                        players.forEach { player ->
                            player.pointers().add(loc)
                        }
                        set_success.send(me)
                    }
                    //Pointer set

                    //Pointer clear
                    private val clear_success = library.registerKey(CommandMessage("glyph.pointer.clear.message.success", Component.text("Cleared successfully.")))
                    @Command
                    @Description(key = "glyph.pointer.clear.description", defaultValue = "Clears the compass pointer location of some player.")
                    @Permission("glyph.pointer.clear")
                    fun clear(@Source me: BetterCommandSource, players: HudPlayerStack) {
                        players.forEach { player ->
                            player.pointers().clear()
                        }
                        clear_success.send(me)
                    }
                    //Pointer clear

                    //Pointer remove
                    private val remove_success = library.registerKey(CommandMessage("glyph.pointer.remove.message.success", Component.text("Removed successfully in [player]")))
                    private val remove_failure = library.registerKey(CommandMessage("glyph.pointer.remove.message.failure", Component.text("This pointer doesn't exist: [pointer] in [player]")))
                    @Command
                    @Description(key = "glyph.pointer.remove.description", defaultValue = "Removes the compass pointer location of some player.")
                    @Permission("glyph.pointer.remove")
                    fun remove(@Source me: BetterCommandSource, players: HudPlayerStack, name: String) {
                        var stack = 0
                        players.forEach { player ->
                            val success = player.pointers().removeIf { p ->
                                p.name == name
                            }
                            if (++stack < 6) {
                                val map = mapOf(
                                    "pointer" to Component.text(name),
                                    "player" to Component.text(player.name())
                                )
                                if (success) remove_success.send(me, map)
                                else remove_failure.send(me, map)
                            }
                        }
                    }
                    //Pointer remove
                })
        }.children("minimap") {
            it.aliases(arrayOf("map"))
                .description(CommandMessage("glyph.minimap.description", Component.text("Manages the built-in minimap.")))
                .permission("glyph.minimap.command")
                .executes(object : CommandListener {
                    private val line = library.registerKey(CommandMessage("glyph.minimap.message.line", Component.text("[text]")))
                    private val not_running = library.registerKey(CommandMessage("glyph.minimap.message.not_running", Component.text("The minimap is not running (see minimap.yml and the startup log).")))
                    private val no_target = library.registerKey(CommandMessage("glyph.minimap.message.no_target", Component.text("No target player provided.")))
                    private val no_session = library.registerKey(CommandMessage("glyph.minimap.message.no_session", Component.text("[player] has no minimap session.")))
                    private val wait = library.registerKey(CommandMessage("glyph.minimap.message.wait", Component.text("Please wait a few seconds.")))
                    private val lastRepair = HashMap<java.util.UUID, Long>()

                    private fun send(me: BetterCommandSource, text: String) = line.send(me, mapOf("text" to Component.text(text)))

                    /** The command's targets: others with [admin] permission, else the sender; null after a reply. */
                    private fun targets(me: BetterCommandSource, target: HudPlayerStack?, admin: String): List<HudPlayer>? {
                        val platform = MinimapManagerImpl.platform
                        if (platform == null || !platform.running) return null.also { not_running.send(me) }
                        return when {
                            target != null && me.hasPermission(admin) -> target.toList()
                            me is HudPlayer -> listOf(me)
                            else -> null.also { no_target.send(me) }
                        }
                    }

                    private fun each(me: BetterCommandSource, target: HudPlayerStack?, admin: String, action: (HudPlayer, online.libang.glyph.minimap.MinimapPlayer) -> String) {
                        val players = targets(me, target, admin) ?: return
                        players.forEachIndexed { i, p ->
                            val session = MinimapManagerImpl.platform?.player(p)
                            if (i < 6) {
                                if (session == null) no_session.send(me, mapOf("player" to Component.text(p.name())))
                                else send(me, (if (players.size > 1 || p !== me) "${p.name()}: " else "") + action(p, session))
                            } else if (session != null) action(p, session)
                        }
                    }

                    //Minimap on
                    @Command
                    @Description(key = "glyph.minimap.on.description", defaultValue = "Shows the minimap.")
                    @Permission("glyph.minimap.toggle")
                    fun on(@Source me: BetterCommandSource, @Option target: HudPlayerStack?) =
                        each(me, target, "glyph.minimap.others") { _, s -> s.enabled = true; "minimap on" }

                    //Minimap off
                    @Command
                    @Description(key = "glyph.minimap.off.description", defaultValue = "Hides the minimap.")
                    @Permission("glyph.minimap.toggle")
                    fun off(@Source me: BetterCommandSource, @Option target: HudPlayerStack?) =
                        each(me, target, "glyph.minimap.others") { _, s -> s.enabled = false; "minimap off" }

                    //Minimap toggle
                    @Command
                    @Description(key = "glyph.minimap.toggle.description", defaultValue = "Shows or hides the minimap.")
                    @Permission("glyph.minimap.toggle")
                    fun toggle(@Source me: BetterCommandSource, @Option target: HudPlayerStack?) =
                        each(me, target, "glyph.minimap.others") { _, s -> s.enabled = !s.enabled; "minimap ${if (s.enabled) "on" else "off"}" }

                    //Minimap zoom
                    @Command
                    @Description(key = "glyph.minimap.zoom.description", defaultValue = "Sets the zoom: 0..3, in or out.")
                    @Permission("glyph.minimap.zoom")
                    fun zoom(@Source me: BetterCommandSource, level: String, @Option target: HudPlayerStack?) =
                        each(me, target, "glyph.minimap.others") { _, s ->
                            s.zoom = when (level.lowercase()) {
                                "out", "+" -> s.zoom + 1
                                "in", "-" -> s.zoom - 1
                                else -> level.toIntOrNull() ?: s.zoom
                            }.coerceIn(0, online.libang.glyph.minimap.MapCodec.MAX_SCALE_EXP)
                            "zoom ${s.zoom} (1 cell = ${1 shl s.zoom} blocks)"
                        }

                    //Minimap rotate
                    @Command
                    @Description(key = "glyph.minimap.rotate.description", defaultValue = "Sets the rotation: north-up, player-relative or toggle.")
                    @Permission("glyph.minimap.rotate")
                    fun rotate(@Source me: BetterCommandSource, mode: String, @Option target: HudPlayerStack?) =
                        each(me, target, "glyph.minimap.others") { _, s ->
                            s.rotating = when (mode.lowercase()) {
                                "north-up", "north", "off" -> false
                                "player-relative", "player", "on" -> true
                                else -> !s.rotating
                            }
                            if (s.rotating) "the minimap turns with the player" else "the minimap is north-up"
                        }

                    //Minimap use
                    @Command
                    @Description(key = "glyph.minimap.use.description", defaultValue = "Switches to another minimap definition.")
                    @Permission("glyph.minimap.use")
                    fun use(@Source me: BetterCommandSource, minimap: MinimapName, @Option target: HudPlayerStack?) =
                        each(me, target, "glyph.minimap.others") { _, s -> s.definition = minimap.name; "minimap ${minimap.name}" }

                    //Minimap status
                    @Command
                    @Description(key = "glyph.minimap.status.description", defaultValue = "Shows the minimap's state.")
                    @Permission("glyph.minimap.status")
                    fun status(@Source me: BetterCommandSource, @Option target: HudPlayerStack?) {
                        if (target == null && me !is HudPlayer) {
                            send(me, "Minimap: ${if (MinimapManagerImpl.api.available()) "running" else "not running"}, definitions " +
                                MinimapManagerImpl.api.definitions().joinToString().ifEmpty { "none" } + ", shader extension " + MinimapManagerImpl.shaderStatus())
                            return
                        }
                        each(me, target, "glyph.minimap.others") { _, s -> s.status() }
                    }

                    //Minimap repair
                    @Command
                    @Description(key = "glyph.minimap.repair.description", defaultValue = "Re-creates the minimap, for example after F3+T.")
                    @Permission("glyph.minimap.repair")
                    fun repair(@Source me: BetterCommandSource, @Option target: HudPlayerStack?) {
                        val admin = target != null && me.hasPermission("glyph.minimap.others")
                        if (!admin && me is HudPlayer) {
                            val now = System.currentTimeMillis()
                            if (now - (lastRepair[me.uuid()] ?: 0L) < 5000L) return wait.send(me)
                            lastRepair[me.uuid()] = now
                        }
                        each(me, target, "glyph.minimap.others") { p, s ->
                            if (s.repair(if (p === me) "player" else "command")) "minimap re-created" else "not shown: ${s.status()}"
                        }
                    }

                    //Minimap waypoint
                    @Command
                    @Description(key = "glyph.minimap.waypoint.description", defaultValue = "Adds a personal waypoint (key glyph:<name>).")
                    @Permission("glyph.minimap.waypoint")
                    fun waypoint(@Source me: BetterCommandSource, players: HudPlayerStack, name: String, world: WorldWrapper, vector: Vec3, @Option icon: MinimapIcon?) {
                        val platform = MinimapManagerImpl.platform?.takeIf { p -> p.running } ?: return not_running.send(me)
                        val worldId = platform.worldId(world.name) ?: return send(me, "World ${world.name} is not loaded")
                        val key = runCatching { net.kyori.adventure.key.Key.key("glyph", name.lowercase()) }.getOrNull() ?: return send(me, "Invalid waypoint name: $name")
                        val waypoint = online.libang.glyph.api.minimap.Waypoint(key, worldId, vector.x, vector.z, icon?.icon ?: online.libang.glyph.api.minimap.MarkerIcon.POINT)
                        var added = 0
                        players.forEach { p -> platform.player(p)?.let { s -> s.putWaypoint(waypoint); added++ } }
                        send(me, "Waypoint ${key.value()} added for $added player(s)")
                    }

                    //Minimap unwaypoint
                    @Command
                    @Description(key = "glyph.minimap.unwaypoint.description", defaultValue = "Removes a personal waypoint added by command, or all of them without a name.")
                    @Permission("glyph.minimap.waypoint")
                    fun unwaypoint(@Source me: BetterCommandSource, players: HudPlayerStack, @Option name: String?) {
                        // Command arguments are unquoted words, so "*" cannot be typed: no name means all.
                        val platform = MinimapManagerImpl.platform?.takeIf { p -> p.running } ?: return not_running.send(me)
                        var removed = 0
                        players.forEach { p ->
                            val s = platform.player(p) ?: return@forEach
                            if (name == null) { s.clearWaypoints("glyph"); removed++ }
                            else runCatching { net.kyori.adventure.key.Key.key("glyph", name.lowercase()) }.getOrNull()?.let { k -> if (s.removeWaypoint(k)) removed++ }
                        }
                        send(me, "Removed from $removed player(s)")
                    }

                    //Minimap stats
                    @Command
                    @Description(key = "glyph.minimap.stats.description", defaultValue = "Shows terrain cache and network counters.")
                    @Permission("glyph.minimap.admin")
                    fun stats(@Source me: BetterCommandSource) {
                        val platform = MinimapManagerImpl.platform ?: return not_running.send(me)
                        platform.stats().forEach { l -> send(me, l) }
                    }

                    //Minimap debug
                    @Command
                    @Description(key = "glyph.minimap.debug.description", defaultValue = "Shows a player's minimap lifecycle events.")
                    @Permission("glyph.minimap.admin")
                    fun debug(@Source me: BetterCommandSource, players: HudPlayerStack, @Option lines: String?) {
                        val platform = MinimapManagerImpl.platform ?: return not_running.send(me)
                        players.take(4).forEach { p -> platform.debug(p, lines?.toIntOrNull() ?: 20).forEach { l -> send(me, l) } }
                    }

                    //Minimap bench
                    @Command
                    @Description(key = "glyph.minimap.bench.description", defaultValue = "Runs the synthetic multi-viewer benchmark: viewers_seconds_radius_zoom (default 25_30_256_0).")
                    @Permission("glyph.minimap.admin")
                    fun bench(@Source me: BetterCommandSource, @Option settings: String?) {
                        // BetterCommand allows one optional parameter, and only last: the four values share one
                        // unquoted word, separated by '_' like vectors (commas cannot be typed in a word).
                        val platform = MinimapManagerImpl.platform ?: return not_running.send(me)
                        val world = (me as? HudPlayer)?.world()?.name
                        val v = settings.orEmpty().split('_').map { it.trim().toIntOrNull() }
                        fun at(i: Int, default: Int) = v.getOrNull(i) ?: default
                        if (!platform.bench(at(0, 25), at(1, 30), at(2, 256), at(3, 0), world) { l -> send(me, l) }) not_running.send(me)
                    }
                })
        }.children("shader") {
            it.description(CommandMessage("glyph.shader.description", Component.text("Inspects composed core text shaders.")))
                .permission("glyph.shader")
                .executes(object : CommandListener {
                    private val line = library.registerKey(CommandMessage("glyph.shader.message.line", Component.text("[text]")))
                    private val invalid = library.registerKey(CommandMessage("glyph.shader.message.invalid", Component.text("Usage: /glyph shader explain <26.1|26.2|26.3|26.4> <vertex|fragment> <line>")))

                    //Shader status
                    @Command
                    @Description(key = "glyph.shader.status.description", defaultValue = "Lists shader extensions and the last build's diagnostics.")
                    @Permission("glyph.shader.status")
                    fun status(@Source me: BetterCommandSource) {
                        val extensions = ShaderManagerImpl.shaders.extensions()
                        line.send(me, mapOf("text" to Component.text("Structured extensions: " +
                            extensions.joinToString { e -> e.key().asString() }.ifEmpty { "none" })))
                        ShaderManagerImpl.lastDiagnostics().forEach { d -> line.send(me, mapOf("text" to Component.text(d.toString()))) }
                        line.send(me, mapOf("text" to Component.text("Composed shaders and shader-map.json: plugins/Glyph/.cache/shaders")))
                    }
                    //Shader status

                    //Shader explain
                    @Command
                    @Description(key = "glyph.shader.explain.description", defaultValue = "Maps a client shader error line to its contributor.")
                    @Permission("glyph.shader.explain")
                    fun explain(@Source me: BetterCommandSource, client: String, stage: String, number: String) {
                        val target = online.libang.glyph.api.shader.ShaderClient.entries.firstOrNull { c -> c.name == "V" + client.replace('.', '_') }
                        val type = when (stage.lowercase()) {
                            "vertex", "vsh" -> kr.toxicity.hud.api.manager.ShaderManager.ShaderType.TEXT_VERTEX
                            "fragment", "fsh" -> kr.toxicity.hud.api.manager.ShaderManager.ShaderType.TEXT_FRAGMENT
                            else -> null
                        }
                        val n = number.toIntOrNull()
                        if (target == null || type == null || n == null) return invalid.send(me)
                        val origin = ShaderManagerImpl.explain(target, type, n)
                        line.send(me, mapOf("text" to Component.text(origin?.let { o ->
                            "Line $n: ${o.origin}" + if (o.line > 0) " line ${o.line}" else " (generated or include)"
                        } ?: "Line $n is not in the last build of $client ${type.fileName}")))
                    }
                    //Shader explain
                })
        }


    override fun start() {
    }

    override fun reload(workingDirectory: File, info: ReloadInfo, resource: GlobalResource) {
        library.reload()
    }

    override fun end() {
    }
}
