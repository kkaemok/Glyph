package online.libang.glyph.manager

import kr.toxicity.hud.api.manager.ShaderManager
import kr.toxicity.hud.api.manager.ShaderManager.*
import kr.toxicity.hud.api.plugin.ReloadInfo
import online.libang.glyph.configuration.PluginConfiguration
import online.libang.glyph.api.pack.PackPolicy
import online.libang.glyph.pack.PackGenerator
import online.libang.glyph.pack.PackOverlay
import online.libang.glyph.resource.GlobalResource
import online.libang.glyph.api.shader.ShaderClient
import online.libang.glyph.shader.HudShader
import online.libang.glyph.shader.Shader263Backend
import online.libang.glyph.shader.Shader264Backend
import online.libang.glyph.shader.Shader26LegacyBackend
import online.libang.glyph.shader.ShaderBackend
import online.libang.glyph.shader.ShaderFeatures
import online.libang.glyph.shader.compose.*
import com.google.gson.GsonBuilder
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import kr.toxicity.hud.api.manager.ConfigManager
import online.libang.glyph.util.*
import net.kyori.adventure.bossbar.BossBar
import java.awt.image.BufferedImage
import java.io.File
import java.util.*
import java.util.concurrent.ConcurrentHashMap

object ShaderManagerImpl : GlyphManager, ShaderManager {
    /** Owner of the composed core shaders in the pack; nothing else may write them. */
    const val SHADER_COMPOSITOR = "glyph:shader-compositor"

    override val managerName: String = "Shader"
    override val supportExternalPacks: Boolean = false

    var barColor = BossBar.Color.YELLOW
        private set

    /** Structured extensions (Glyph 2.0 API). */
    val shaders = ShaderExtensionRegistry()
    private val lastPlans = EnumMap<PackOverlay, ShaderPlan>(PackOverlay::class.java)
    private val lastComposed = LinkedHashMap<Pair<PackOverlay, ShaderType>, ComposedShader>()
    private var includeSource: ShaderIncludeSource = ShaderIncludeSource.NONE

    /** shader.yml `legacy-extension-environment`: `auto` (default) or `full` (pre-2.0 behaviour on 26.3). */
    enum class LegacyEnvironment { AUTO, FULL }
    private var legacyEnvironment = LegacyEnvironment.AUTO
    private val tagBuilders: MutableMap<String, () -> List<String>> = mutableMapOf(
        "CreateConstant" to {
            constants.map {
                "#define ${it.key} ${it.value}"
            }
        },
        "CreateLayout" to {
            compiledLayout
        },
    )

    private val hudShaders = TreeMap<HudShader, MutableList<(Int) -> Unit>>()
    private var compiledLayout = arrayListOf<String>()
    private var shaderFeatures = ShaderFeatures.NONE

    private val tagSupplierMap = ConcurrentHashMap<ShaderType, ShaderTagSupplier>()


    @Synchronized
    fun addHudShader(shader: HudShader, consumer: (Int) -> Unit) {
        synchronized(hudShaders) {
            hudShaders.computeIfAbsent(shader) {
                ArrayList()
            }.add(consumer)
        }
    }

    override fun addTagSupplier(type: ShaderType, supplier: ShaderTagSupplier) {
        tagSupplierMap[type] = tagSupplierMap[type]?.let {
            it + supplier
        } ?: supplier
    }

    private val constants = mutableMapOf<String, String>()
    private var replaceSet = mutableSetOf<String>()

    private val shaderConstants = mutableMapOf(
        "HEIGHT_BIT" to HUD_DEFAULT_BIT.toString(),
        "MAX_BIT" to HUD_MAX_BIT.toString(),
        "ADD_OFFSET" to HUD_ADD_HEIGHT.toString()
    )

    override fun addConstant(key: String, value: String) {
        shaderConstants[key] = value
    }

    override fun start() {
        ShaderType.entries.forEach {
            addTagSupplier(it, EMPTY_SUPPLIER)
        }
    }

    override fun reload(workingDirectory: File, info: ReloadInfo, resource: GlobalResource) {
        constants.clear()
        replaceSet = mutableSetOf()
        constants += shaderConstants
        constants["DEFAULT_OFFSET"] = "${10 + 17 * (ConfigManagerImpl.bossbarResourcePackLine - 1)}"
        runCatching {
            val yaml = PluginConfiguration.SHADER.create()
            barColor = yaml["bar-color"]?.asString()?.let {
                runCatching {
                    BossBar.Color.valueOf(it.uppercase())
                }.getOrNull()
            } ?: BossBar.Color.RED
            fun copy(suffix: String) {
                BOOTSTRAP.resource("background.png")?.buffered()?.use { input ->
                    val byte = input.readAllBytes()
                    PackGenerator.addTask(resource.bossBar + listOf("sprites", "boss_bar", "${barColor.name.lowercase()}_$suffix.png")) {
                        byte
                    }
                }
            }
            copy("background")
            copy("progress")
            BOOTSTRAP.resource("bars.png")?.buffered()?.use { target ->
                val oldImage = target.toImage()
                val yAxis = 10 * barColor.ordinal
                PackGenerator.addTask(resource.bossBar + "bars.png") {
                    BufferedImage(oldImage.width, oldImage.height, BufferedImage.TYPE_INT_ARGB).apply {
                        createGraphics().run {
                            if (barColor.ordinal > 0) drawImage(
                                oldImage.getSubimage(
                                    0,
                                    0,
                                    oldImage.width,
                                    yAxis
                                ), 0, 0, null
                            )
                            drawImage(
                                oldImage.getSubimage(
                                    0,
                                    yAxis + 10,
                                    oldImage.width,
                                    oldImage.height - yAxis - 10
                                ), 0, yAxis + 10, null
                            )
                            dispose()
                        }
                    }.toByteArray()
                }
            }
            if (yaml.getAsBoolean("disable-level-text", false)) replaceSet += "HideExp"
            legacyEnvironment = yaml["legacy-extension-environment"]?.asString()?.let {
                runCatching { LegacyEnvironment.valueOf(it.uppercase()) }.getOrNull()
                    ?: LegacyEnvironment.AUTO.also { _ -> warn("Unknown shader.yml legacy-extension-environment '$it'; using auto") }
            } ?: LegacyEnvironment.AUTO
            compileShader(resource)
        }.handleFailure(info) {
            "Unable to load shader.yml"
        }
    }

    private fun compileShader(resource: GlobalResource) {
        shaderFeatures = ShaderFeatures.from(hudShaders.keys)
        compiledLayout = hudShaders.entries.foldIndexed(arrayListOf()) { index, arr, entry ->
            val shader = entry.key
            val id = index + 1
            arr.add("case ${id}:")
            if (shader.property > 0) arr.add("    property = ${shader.property};")
            if (shader.opacity < 1.0) arr.add("    opacity = ${shader.opacity.toFloat()};")
            val static = shader.renderScale.scale.staticScale
            fun applyScale(offset: Int, scale: Double, pos: String) {
                if (scale != 1.0 || static) {
                    val scaleFloat = scale.toFloat()
                    arr.add("    pos.$pos = (pos.$pos - (${offset})) * ${if (static) "$scaleFloat * uiScreen.$pos" else scaleFloat} + (${offset});")
                }
            }
            applyScale(shader.renderScale.relativeOffset.x, shader.renderScale.scale.x, "x")
            applyScale(shader.renderScale.relativeOffset.y, shader.renderScale.scale.y, "y")
            if (shader.gui.x != 0.0) arr.add("    xGui = ui.x * ${shader.gui.x.toFloat()} / 100.0;")
            if (shader.gui.y != 0.0) arr.add("    yGui = ui.y * ${shader.gui.y.toFloat()} / 100.0;")
            if (shader.layer != 0) arr.add("    layer = ${shader.layer};")
            if (shader.outline != 0) arr.add("    outline = true;")
            arr.add("    break;")
            entry.value.forEach {
                it(id)
            }
            arr
        }
        constants["LAYOUT_COUNT"] = hudShaders.size.toString()
        lastPlans.clear()
        lastComposed.clear()
        // Merged folders, plugin contributions and Glyph's own includes queued by earlier managers.
        includeSource = PackGenerator.includeSource()
        val ordered = shaders.ordered() // one snapshot, so every overlay sees the same registrations
        for (overlay in PackOverlay.entries) {
            loadShaders(overlay, ordered).forEach { (key, byte) ->
                val path = resource.core + key
                PackGenerator.addTask(listOf(overlay.overlayName) + path, SHADER_COMPOSITOR, PackPolicy.EXCLUSIVE) {
                    byte
                }
            }
        }
        compiledLayout = arrayListOf()
        hudShaders.clear()
        includeSource = ShaderIncludeSource.NONE
        shaders.stage(lastPlans.values, ordered)
        reportBuild()
    }

    private fun loadShaders(overlay: PackOverlay, ordered: OrderedExtensions): List<Pair<String, ByteArray>> {
        val backend: ShaderBackend = when (overlay) {
            PackOverlay.V26_4 -> Shader264Backend
            PackOverlay.V26_3 -> Shader263Backend
            else -> Shader26LegacyBackend
        }
        val profile = ShaderProfile.of(overlay.client)
        constants["SHADER_VERSION"] = backend.shaderVersion.toString()
        val templates = ShaderType.entries.associateWith { backend.lines(it) }
        val tags = ShaderType.entries.associateWith { (tagSupplierMap[it] ?: EMPTY_SUPPLIER).get() }
        val build = TextShaderBuild.prepare(profile, templates, { type, name -> tags.getValue(type)[name] },
            tagBuilders.keys, ordered, includeSource, legacyEnvironment == LegacyEnvironment.FULL, overlay.overlayName)
        val plan = build.plan
        lastPlans[overlay] = plan

        return ShaderType.entries.flatMap { type ->
            val full = build.fullEnvironment.getValue(type)
            constants += shaderFeatures.withExtensions(full).constants()
            val composed = ShaderComposer.compose(templates.getValue(type), type, plan, tagBuilders,
                { name -> tags.getValue(type)[name] }, replaceSet)
            lastComposed[overlay to type] = composed
            val bytes = composed.text.toByteArray()
            type.shadersCoreNames.map { it to bytes }
        }
    }

    /** Logs the plan and writes every composed shader plus a source map to `.cache/shaders` for diagnosis. */
    private fun reportBuild() {
        val distinct = lastPlans.values.flatMap { it.diagnostics }.distinct()
        distinct.forEach {
            when (it.level) {
                ShaderDiagnostic.Level.ERROR, ShaderDiagnostic.Level.WARNING -> warn("Shader extension $it")
                ShaderDiagnostic.Level.INFO -> debug(ConfigManager.DebugLevel.MANAGER, "Shader extension $it")
            }
        }
        lastPlans.forEach { (overlay, plan) ->
            if (plan.extensions.isNotEmpty()) info("Shader extensions for ${overlay.client}: " +
                plan.extensions.joinToString { it.extension.key().asString() + (it.owner?.let { o -> " (owner $o)" } ?: "") })
        }
        runCatching {
            val root = DATA_FOLDER.subFolder(".cache").subFolder("shaders")
            val map = JsonObject()
            lastComposed.forEach { (key, composed) ->
                val (overlay, type) = key
                File(root.subFolder(overlay.overlayName), type.fileName).writeText(composed.text)
                map.add("${overlay.overlayName}/${type.fileName}", JsonArray().apply {
                    composed.ranges.forEach { range ->
                        add(JsonObject().apply {
                            addProperty("from", range.from)
                            addProperty("to", range.to)
                            addProperty("origin", range.origin)
                            if (range.sourceLine > 0) addProperty("sourceLine", range.sourceLine)
                        })
                    }
                })
            }
            File(root, "shader-map.json").writeText(GsonBuilder().setPrettyPrinting().create().toJson(map))
        }.onFailure {
            warn("Unable to write shader diagnostics: ${it.message}")
        }
    }

    /**
     * @param client client generation
     * @param type shader stage
     * @param line 1-based line number from a client compile error
     * @return the generated line's origin from the last build
     */
    fun explain(client: ShaderClient, type: ShaderType, line: Int): LineOrigin? =
        lastComposed[PackOverlay.entries.first { it.client == client } to type]?.explain(line)

    fun lastDiagnostics(): List<ShaderDiagnostic> = lastPlans.values.flatMap { it.diagnostics }.distinct()

    override fun end() {
    }
}
