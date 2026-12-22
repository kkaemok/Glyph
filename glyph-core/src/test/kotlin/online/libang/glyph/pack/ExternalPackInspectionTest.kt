package online.libang.glyph.pack

import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.*

class ExternalPackInspectionTest {
    @TempDir lateinit var directory: Path

    private val vsh = "glyph_26_3/assets/minecraft/shaders/core/rendertype_text.vsh"
    private val fsh = "glyph_26_3/assets/minecraft/shaders/core/rendertype_text.fsh"
    private val glyph = mapOf(vsh to "v".toByteArray(), fsh to "f".toByteArray(), "pack.mcmeta" to PackMeta.default.toByteArray(),
        "assets/glyph/font/hud.json" to "{}".toByteArray())
    private val expected = ExternalPackInspection.glyphShaders(glyph)
    private val overlays = ExternalPackInspection.glyphOverlays()

    private fun inspect(files: Map<String, ByteArray>) =
        ExternalPackInspection.inspect(files.keys, files::get, expected, overlays)

    private fun warnings(findings: List<ExternalPackInspection.Finding>) =
        findings.filter { it.level == ExternalPackInspection.Finding.Level.WARNING }.map { it.message }

    @Test fun `reference holds only Glyph's composed core shaders`() {
        assertEquals(setOf(vsh, fsh), expected.keys)
    }

    @Test fun `an intact merge reports no warnings`() {
        val findings = inspect(glyph + ("assets/craftengine/x.json" to byteArrayOf()))
        assertEquals(emptyList(), warnings(findings))
        assertEquals("2 of 2 composed shader file(s) intact.", findings.first().message)
    }

    @Test fun `CraftEngine server-only range excludes three clients despite intact overlays`() {
        val format = PackMeta.VersionFormat(97, 1)
        val meta = PackMeta.default.copy(pack = PackMeta.default.pack.copy(minFormat = format, maxFormat = format))
        val issues = warnings(inspect(glyph + ("pack.mcmeta" to meta.toByteArray())))
        assertEquals(3, issues.size)
        for (excluded in listOf("84.0", "88.0", "104.0"))
            assertTrue(issues.any { "pack.mcmeta excludes format $excluded " in it })
    }

    @Test fun `overlay capped at 97 point zero misses the stable 26 point three client`() {
        val meta = PackMeta.default.copy(overlays = PackMeta.Overlay(PackMeta.default.overlays!!.entries.map {
            if (it.directory == "glyph_26_3") it.copy(maxFormat = PackMeta.VersionFormat(97)) else it
        }))
        val issue = warnings(inspect(glyph + ("pack.mcmeta" to meta.toByteArray()))).single()
        assertTrue("glyph_26_3" in issue && "97.1" in issue)
    }

    @Test fun `replaced, missing and foreign shaders and dropped overlays are reported`() {
        val meta = PackMeta.default.copy(overlays = PackMeta.Overlay(PackMeta.default.overlays!!.entries.filter { it.directory != "glyph_26_3" }))
        val merged = glyph - fsh + mapOf(
            vsh to "other".toByteArray(),
            "pack.mcmeta" to meta.toByteArray(),
            "assets/minecraft/shaders/core/rendertype_text.vsh" to "cnp".toByteArray(),
            "foreign/assets/minecraft/shaders/core/rendertype_text.fsh" to "x".toByteArray(),
            "foreign/assets/minecraft/shaders/core/position_tex.vsh" to "x".toByteArray()
        )
        val findings = inspect(merged)
        val warnings = warnings(findings)
        assertTrue(warnings.any { "glyph_26_3' is not declared" in it }, warnings.toString())
        assertTrue(warnings.any { "'$vsh' was replaced" in it })
        assertTrue(warnings.any { "'$fsh' is missing" in it })
        assertTrue(warnings.any { "overlay 'foreign'" in it })
        assertTrue(warnings.none { "position_tex" in it })
        assertTrue(findings.any { it.level == ExternalPackInspection.Finding.Level.INFO && "pack root" in it.message })
        assertEquals("0 of 2 composed shader file(s) intact.", findings.first().message)
    }

    @Test fun `zip and folder packs are read without modification`() {
        val zip = directory.resolve("pack.zip").toFile()
        ZipOutputStream(zip.outputStream()).use { out ->
            glyph.forEach { (path, bytes) -> out.putNextEntry(ZipEntry(path)); out.write(bytes); out.closeEntry() }
        }
        val folder = directory.resolve("pack").toFile()
        glyph.forEach { (path, bytes) -> File(folder, path).apply { parentFile.mkdirs() }.writeBytes(bytes) }
        val zipBefore = zip.readBytes()
        val folderBefore = folder.walkTopDown().filter { it.isFile }.associate { it.path to it.readBytes().toList() }
        for (pack in listOf(zip, folder)) assertEquals(emptyList(), warnings(ExternalPackInspection.inspect(pack, expected, overlays)))
        assertContentEquals(zipBefore, zip.readBytes())
        assertEquals(folderBefore, folder.walkTopDown().filter { it.isFile }.associate { it.path to it.readBytes().toList() })
        assertTrue(warnings(ExternalPackInspection.inspect(File(folder, "missing.zip"), expected, overlays)).single().contains("does not exist"))
    }
}
