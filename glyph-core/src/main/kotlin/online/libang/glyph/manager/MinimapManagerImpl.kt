package online.libang.glyph.manager

import kr.toxicity.hud.api.plugin.ReloadInfo
import kr.toxicity.hud.api.plugin.ReloadState
import online.libang.glyph.api.pack.PackPolicy
import online.libang.glyph.api.shader.ShaderExtensionHandle
import online.libang.glyph.configuration.PluginConfiguration
import online.libang.glyph.minimap.MapCodec
import online.libang.glyph.minimap.MinimapApiImpl
import online.libang.glyph.minimap.MinimapConfig
import online.libang.glyph.minimap.MinimapDefinition
import online.libang.glyph.minimap.MinimapPack
import online.libang.glyph.minimap.MinimapPlatform
import online.libang.glyph.minimap.MinimapSettings
import online.libang.glyph.pack.PackGenerator
import online.libang.glyph.resource.GlobalResource
import online.libang.glyph.util.*
import java.io.File

/**
 * The built-in minimap (GLYPH_MINIMAP.md). Loads `minimap.yml` and the definitions of the `minimaps` folder, adds the
 * minimap's shader extension and pack files to the build and hands the configuration to the [platform] once the
 * pack is built. Runs before [ShaderManagerImpl], so the extension and its includes are part of the composition.
 * Disabled (the default), it registers nothing and the platform holds no tasks, listeners or threads.
 */
object MinimapManagerImpl : GlyphManager {
    override val managerName: String = "Minimap"
    override val supportExternalPacks: Boolean = false

    /** Set by the platform bootstrap before Glyph starts; null where the minimap cannot run (Velocity). */
    @Volatile var platform: MinimapPlatform? = null

    /** Configuration of the last reload that enabled the minimap, or null. */
    @Volatile var config: MinimapConfig? = null
        private set
    /** Configuration of the reload in progress; becomes [config] when the pack build completes. */
    @Volatile private var pending: MinimapConfig? = null
    private var extension: ShaderExtensionHandle? = null
    private var extensionNamespace: String? = null

    val api = MinimapApiImpl({ platform }, { config }) { warn(it) }

    override fun start() {
        PLUGIN.addReloadEndTask { state ->
            if (state !is ReloadState.Success) return@addReloadEndTask
            val next = pending?.copy(clients = extension?.lastBuild()?.orElse(null)?.included().orEmpty())
            pending = null
            config = next
            val p = platform ?: return@addReloadEndTask
            if (next == null) p.stop() else p.apply(next)
        }
    }

    override fun preReload() {
        pending = null
    }

    override fun reload(workingDirectory: File, info: ReloadInfo, resource: GlobalResource) = load(workingDirectory, info)

    /** [reload] without the shared resource builder, which the minimap does not use. */
    internal fun load(workingDirectory: File, info: ReloadInfo) {
        runCatching {
            val settings = MinimapSettings.parse(PluginConfiguration.MINIMAP.create()) { warn("minimap.yml: $it") }
            if (!settings.enabled) return closeExtension()
            val reason = platform?.unsupportedReason() ?: if (platform == null) "this platform has no minimap runtime" else null
            if (reason != null) {
                warn("The minimap is enabled in minimap.yml but cannot run: $reason")
                return closeExtension()
            }
            if (ShaderManagerImpl.shaders.extension(MinimapPack.STANDALONE_KEY).isPresent) {
                warn("The DongwonMinimap plugin is installed; Glyph's built-in minimap stays off. Remove DongwonMinimap to use it.")
                return closeExtension()
            }
            val definitions = loadDefinitions(workingDirectory, info)
            val namespace = NAME_SPACE_ENCODED
            registerExtension(namespace)
            val files = MinimapPack.files(namespace, definitions, { BOOTSTRAP.resource(it)?.use { s -> s.readAllBytes() } })
            for ((path, bytes) in files) PackGenerator.addTask(path, MinimapPack.ORIGIN, PackPolicy.EXCLUSIVE) { bytes }
            pending = MinimapConfig(settings, definitions, namespace)
            info("Minimap: ${definitions.size} definition(s) (${definitions.joinToString { it.name }}), default ${pending!!.defaultDefinition.name}")
        }.handleFailure(info) {
            closeExtension()
            "Unable to load the minimap"
        }
    }

    /** Definitions sorted by name, indexed 0 until [MapCodec.MAX_DEFINITIONS]. The built-in default when none exist. */
    private fun loadDefinitions(workingDirectory: File, info: ReloadInfo): List<MinimapDefinition> {
        val assets = workingDirectory.subFolder("assets")
        val folder = workingDirectory.subFolder("minimaps")
        if (folder.walkTopDown().none { it.isFile && it.extension == "yml" }) {
            // Installations from before the minimap: give them the default definition to edit.
            BOOTSTRAP.resource("default/minimaps/default_minimap.yml")?.use { s -> File(folder, "default_minimap.yml").writeBytes(s.readAllBytes()) }
        }
        val sections = sortedMapOf<String, kr.toxicity.hud.api.yaml.YamlObject>()
        folder.forEachAllYaml(info.sender) { f, name, section ->
            if (sections.put(name, section) != null) warn("Minimap '$name' in ${f.name} is defined twice; the last one is used")
        }
        if (sections.size > MapCodec.MAX_DEFINITIONS) {
            warn("At most ${MapCodec.MAX_DEFINITIONS} minimaps are supported; ignoring ${sections.keys.drop(MapCodec.MAX_DEFINITIONS)}")
        }
        val out = ArrayList<MinimapDefinition>()
        for ((name, section) in sections) {
            if (out.size >= MapCodec.MAX_DEFINITIONS) break
            runCatching {
                out += MinimapDefinition.parse(name, out.size, section, assets) { warn("minimaps: $it") }
            }.handleFailure(info) { "Unable to load this minimap: $name" }
        }
        if (out.isEmpty()) {
            warn("No usable minimap definition in ${folder.path}; using the built-in default")
            out += MinimapDefinition("default_minimap", 0, online.libang.glyph.minimap.MinimapLayout(), null, true)
        }
        return out
    }

    private fun registerExtension(namespace: String) {
        if (extension?.active() == true && extensionNamespace == namespace) return
        closeExtension()
        extension = ShaderManagerImpl.shaders.register(MinimapPack.extension(namespace))
        extensionNamespace = namespace
    }

    private fun closeExtension() {
        extension?.close()
        extension = null
        extensionNamespace = null
    }

    /** Shader build status of the minimap's extension, for `/glyph minimap status`. */
    fun shaderStatus(): String = extension?.lastBuild()?.map {
        if (it.fullyIncluded()) "included" else "not included: ${it.messages().joinToString("; ")}"
    }?.orElse("not built yet") ?: "not registered"

    override fun end() {
        closeExtension()
        platform?.stop()
        config = null
    }
}
