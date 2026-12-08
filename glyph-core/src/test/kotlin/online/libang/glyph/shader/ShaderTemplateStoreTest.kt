package online.libang.glyph.shader

import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.*

class ShaderTemplateStoreTest {
    @TempDir lateinit var directory: Path
    private fun resource(name: String) = requireNotNull(javaClass.getResourceAsStream("/$name"))
        .use { it.readAllBytes().toString(Charsets.UTF_8) }
    private val bundled get() = resource("shader/26.3/text.vsh")
    private val previous get() = resource("fixtures/shader/26.3/text-v4.vsh").replace("\r\n", "\n")
    private fun read(path: Path) = ShaderTemplateStore.read(path, bundled, ShaderTemplateStore.previous263VertexHashes)

    @Test fun `new installations receive the specialized shader`() {
        val path = directory.resolve("26.3/text.vsh")
        assertEquals(bundled.lines(), read(path))
        assertEquals(bundled, Files.readString(path))
        assertContains(bundled, "#if GLYPH_SHADER_PROPERTIES != 0 || GLYPH_STATIC_SCALE")
    }

    @Test fun `existing stock template upgrades on both LF and CRLF installations`() {
        for (source in listOf(previous, previous.replace("\n", "\r\n"))) {
            val path = directory.resolve("text.vsh")
            Files.writeString(path, source)
            assertEquals(bundled.lines(), read(path))
            assertEquals(bundled, Files.readString(path))
        }
    }

    @Test fun `custom shader content is never replaced even if only a comment changed`() {
        val path = directory.resolve("text.vsh")
        val custom = previous + "\n// User shader extension\n"
        Files.writeString(path, custom)
        assertEquals(custom.lines(), read(path))
        assertEquals(custom, Files.readString(path))
    }

    @Test fun `current stock template remains untouched on repeated reloads`() {
        val path = directory.resolve("text.vsh")
        read(path)
        val modified = Files.getLastModifiedTime(path)
        assertEquals(bundled.lines(), read(path))
        assertEquals(modified, Files.getLastModifiedTime(path))
    }

    @Test fun `stock legacy vertex and fragment shaders upgrade with either line ending`() {
        for (name in listOf("text.vsh", "text.fsh")) {
            val old = resource("fixtures/shader/legacy/$name").replace("\r\n", "\n")
            val current = resource(name)
            for (source in listOf(old, old.replace("\n", "\r\n"))) {
                val path = directory.resolve(name)
                Files.writeString(path, source)
                assertEquals(current.lines(), ShaderTemplateStore.read(path, current,
                    ShaderTemplateStore.previousLegacyHashes.getValue(name)))
                assertEquals(current, Files.readString(path))
            }
        }
    }

    @Test fun `custom legacy shaders are preserved byte for byte`() {
        for (name in listOf("text.vsh", "text.fsh")) {
            val custom = resource("fixtures/shader/legacy/$name") + "\n// user changes\n"
            val path = directory.resolve(name)
            Files.writeString(path, custom)
            assertEquals(custom.lines(), ShaderTemplateStore.read(path, resource(name),
                ShaderTemplateStore.previousLegacyHashes.getValue(name)))
            assertEquals(custom, Files.readString(path))
        }
    }

    @Test fun `earlier stock templates upgrade to the current templates on every client`() {
        val cases = listOf(
            Triple("fixtures/shader/26.3/text-v5.vsh", "shader/26.3/text.vsh", ShaderTemplateStore.previous263VertexHashes),
            Triple("fixtures/shader/26.3/text-v5.fsh", "shader/26.3/text.fsh", ShaderTemplateStore.previous263FragmentHashes),
            Triple("fixtures/shader/legacy-v2/text.vsh", "text.vsh", ShaderTemplateStore.previousLegacyHashes.getValue("text.vsh")),
            Triple("fixtures/shader/legacy-v2/text.fsh", "text.fsh", ShaderTemplateStore.previousLegacyHashes.getValue("text.fsh")),
            Triple("fixtures/shader/legacy-v3/text.vsh", "text.vsh", ShaderTemplateStore.previousLegacyHashes.getValue("text.vsh")),
            Triple("fixtures/shader/legacy-v3/text.fsh", "text.fsh", ShaderTemplateStore.previousLegacyHashes.getValue("text.fsh")),
            Triple("fixtures/shader/legacy-v4/text.fsh", "text.fsh", ShaderTemplateStore.previousLegacyHashes.getValue("text.fsh")),
            Triple("fixtures/shader/26.3/text-v6.fsh", "shader/26.3/text.fsh", ShaderTemplateStore.previous263FragmentHashes),
        )
        for ((old, current, hashes) in cases) {
            val bundled = resource(current)
            assertContains(bundled, "#GlyphDeclarations")
            val path = directory.resolve(current.substringAfterLast('/'))
            Files.writeString(path, resource(old).replace("\r\n", "\n").replace("\n", "\r\n"))
            assertEquals(bundled.lines(), ShaderTemplateStore.read(path, bundled, hashes), old)
            val custom = resource(old) + "// customised\n"
            Files.writeString(path, custom)
            assertEquals(custom.lines(), ShaderTemplateStore.read(path, bundled, hashes), "$old custom")
        }
    }

    @Test fun `stock legacy templates have no pre-26 compatibility branches`() {
        for (name in listOf("text.vsh", "text.fsh")) {
            val bundled = resource(name)
            for (gone in listOf("SHADER_VERSION", "checkElement", "fogDistance", "vertexDistance", "linear_fog"))
                assertFalse(gone in bundled, "$name still contains $gone")
        }
    }
}
