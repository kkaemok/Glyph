package online.libang.glyph.pack

import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipFile
import kotlin.io.path.listDirectoryEntries
import kotlin.test.*

/** CraftEngine reads the snapshot it was given while a newer Glyph build may already be written. */
class ExternalMergeSnapshotTest {
    private fun pack(text: String) = mapOf(
        "pack.mcmeta" to """{"pack":{"description":"$text","min_format":[97,0],"max_format":[97,0]}}""".toByteArray(),
        "assets/glyph/font/default.json" to text.toByteArray(),
    )

    @Test fun `a snapshot holds exactly one build and is never rewritten by a later build`() {
        val dir = Files.createTempDirectory("glyph-snapshot")
        val first = ExternalMergeSnapshot.write(pack("one"), dir)
        val firstBytes = Files.readAllBytes(first)
        val second = ExternalMergeSnapshot.write(pack("two"), dir)
        assertNotEquals(first, second)
        assertContentEquals(firstBytes, Files.readAllBytes(first), "an earlier snapshot changed")
        ZipFile(second.toFile()).use { zip ->
            assertEquals(pack("two").keys, zip.entries().asSequence().map { it.name }.toSet())
            assertEquals("two", zip.getInputStream(zip.getEntry("assets/glyph/font/default.json")).readAllBytes().decodeToString())
        }
    }

    @Test fun `the same build reuses its snapshot`() {
        val dir = Files.createTempDirectory("glyph-snapshot")
        assertEquals(ExternalMergeSnapshot.write(pack("same"), dir), ExternalMergeSnapshot.write(pack("same"), dir))
        assertEquals(1, dir.listDirectoryEntries().size)
    }

    @Test fun `only the newest snapshots are kept and other files are left alone`() {
        val dir = Files.createTempDirectory("glyph-snapshot")
        val other = Files.writeString(dir.resolve("unrelated.zip"), "x")
        val written = ArrayList<Path>()
        for (i in 1..6) {
            written.add(ExternalMergeSnapshot.write(pack("build$i"), dir))
            Files.setLastModifiedTime(written.last(), java.nio.file.attribute.FileTime.fromMillis(1_000L * i))
        }
        val left = dir.listDirectoryEntries().toSet()
        assertTrue(other in left)
        assertEquals(written.takeLast(ExternalMergeSnapshot.KEEP).toSet() + setOf(other), left)
    }
}
