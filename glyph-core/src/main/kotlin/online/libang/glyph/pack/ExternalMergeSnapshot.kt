package online.libang.glyph.pack

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.attribute.FileTime

/**
 * Immutable copies of finished Glyph packs for an external pack merge.
 *
 * CraftEngine is given a path in its cache event and reads it later, while it builds. Glyph's own output can be
 * rewritten by the next reload meanwhile; a folder output is even rewritten file by file. A snapshot is named after its
 * content and written atomically, and is never rewritten, so a merge only ever reads one complete build. The newest
 * [KEEP] snapshots are kept, so a merge still reading an older one is not disturbed by the next build.
 */
object ExternalMergeSnapshot {
    private const val PREFIX = "glyph-"
    private const val SUFFIX = ".zip"
    const val KEEP = 3

    @Synchronized
    fun write(files: Map<String, ByteArray>, folder: Path): Path {
        val pack = CompiledPack.of(files)
        val target = folder.resolve(PREFIX + pack.hash.take(32) + SUFFIX)
        if (Files.isRegularFile(target, NOFOLLOW_LINKS)) {
            Files.setLastModifiedTime(target, FileTime.fromMillis(System.currentTimeMillis()))
        } else {
            atomicWrite(target, ZipPackOutput.bytes(pack))
        }
        prune(folder, target)
        return target
    }

    private fun prune(folder: Path, current: Path) {
        val snapshots = Files.list(folder).use { paths ->
            paths.filter {
                val name = it.fileName.toString()
                name.startsWith(PREFIX) && name.endsWith(SUFFIX) && Files.isRegularFile(it, NOFOLLOW_LINKS)
            }.toList()
        }.sortedByDescending { Files.getLastModifiedTime(it, NOFOLLOW_LINKS) }
        for (old in snapshots.filter { it != current }.drop(KEEP - 1)) {
            // A merge that still has it open may keep it from being deleted (Windows): try again after the next build.
            runCatching { Files.deleteIfExists(old) }
        }
    }
}
