package online.libang.glyph.shader

import kr.toxicity.hud.api.manager.ShaderManager.ShaderType
import online.libang.glyph.util.BOOTSTRAP

private fun templateLines(type: ShaderType, dataDirectory: String, resourceDirectory: String,
                          previousHashes: Set<String>): List<String> {
    val path = BOOTSTRAP.dataFolder().toPath().resolve("$dataDirectory/${type.fileName}")
    val bundled = BOOTSTRAP.resource("$resourceDirectory${type.fileName}")?.use {
        it.readAllBytes().toString(Charsets.UTF_8)
    } ?: error("Missing Glyph shader template: $resourceDirectory${type.fileName}")
    return ShaderTemplateStore.read(path, bundled, previousHashes)
}

/** Version selection and template ownership stay outside the renderer/compiler. */
interface ShaderBackend {
    val shaderVersion: Int
    fun lines(type: ShaderType): List<String>
}

object Shader26LegacyBackend : ShaderBackend {
    override val shaderVersion = 3
    override fun lines(type: ShaderType): List<String> = templateLines(type, "shaders", "",
        ShaderTemplateStore.previousLegacyHashes.getValue(type.fileName))
}

object Shader263Backend : ShaderBackend {
    override val shaderVersion = 4
    override fun lines(type: ShaderType): List<String> = templateLines(type, "shaders/26.3", "shader/26.3/",
        if (type == ShaderType.TEXT_VERTEX) ShaderTemplateStore.previous263VertexHashes else ShaderTemplateStore.previous263FragmentHashes)
}

// Both generations have the same vertex inputs. Seed a separate user template from the bundled
// vertex source, never from the user's potentially customized 26.3 file.
object Shader264Backend : ShaderBackend {
    override val shaderVersion = 5
    override fun lines(type: ShaderType): List<String> = templateLines(type, "shaders/26.4",
        if (type == ShaderType.TEXT_VERTEX) "shader/26.3/" else "shader/26.4/", emptySet())
}
