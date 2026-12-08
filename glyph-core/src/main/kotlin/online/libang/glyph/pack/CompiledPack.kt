package online.libang.glyph.pack

import online.libang.glyph.api.pack.PackPolicy
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.Collections
import java.util.TreeMap

internal class PackConflictException(message: String) : IllegalArgumentException(message) {
    constructor(path: String, first: String, second: String) :
        this("Conflicting resource '$path' from $first and $second; select one owner or merge explicitly. Shader/post-effect composition is not automatic.")

    companion object {
        fun exclusive(path: String, owner: String, other: String) =
            PackConflictException("Resource '$path' is exclusive to $owner, but $other also writes it; remove one of them.")
    }
}

internal class CompiledPack private constructor(val files: Map<String, ByteArray>, val hash: String) {
    class Builder {
        private val files = TreeMap<String, ByteArray>()
        private val origins = HashMap<String, String>()
        private val exclusive = HashSet<String>()

        /**
         * Adds a file. Identical bytes from several origins coalesce unless either side is [PackPolicy.EXCLUSIVE],
         * which admits only repeats from the same origin. Differing bytes always conflict.
         */
        fun add(path: String, bytes: ByteArray, origin: String = "Glyph", policy: PackPolicy = PackPolicy.IDENTICAL_OK): Builder {
            validatePath(path)
            val previous = files[path]
            if (previous == null) {
                files[path] = bytes.copyOf()
                origins[path] = origin
                if (policy == PackPolicy.EXCLUSIVE) exclusive += path
                return this
            }
            val owner = origins.getValue(path)
            if ((policy == PackPolicy.EXCLUSIVE || path in exclusive) && owner != origin) {
                throw PackConflictException.exclusive(path, if (path in exclusive) owner else origin, if (path in exclusive) origin else owner)
            }
            if (!previous.contentEquals(bytes)) throw PackConflictException(path, owner, origin)
            return this
        }
        fun build(): CompiledPack {
            val digest = MessageDigest.getInstance("SHA-256")
            for ((path, bytes) in files) {
                val name = path.toByteArray(Charsets.UTF_8)
                digest.update(ByteBuffer.allocate(4).putInt(name.size).array())
                digest.update(name)
                digest.update(ByteBuffer.allocate(8).putLong(bytes.size.toLong()).array())
                digest.update(bytes)
            }
            return CompiledPack(Collections.unmodifiableMap(TreeMap(files)), java.util.HexFormat.of().formatHex(digest.digest()))
        }
    }
    companion object {
        private val assetPath = Regex("(?:[^/]+/)?assets/([^/]+)/(.*)")
        private val namespace = Regex("[a-z0-9_.-]+")
        private val identifier = Regex("[a-z0-9/._-]+")
        fun validatePath(path: String) {
            require(path.isNotEmpty() && !path.startsWith('/') && '\\' !in path && ':' !in path && '\u0000' !in path) { "Invalid pack path: $path" }
            require(path.split('/').none { it.isEmpty() || it == "." || it == ".." }) { "Invalid pack path: $path" }
            val asset = assetPath.matchEntire(path)
            if (asset != null) {
                require(asset.groupValues[1].matches(namespace)) { "Invalid resource namespace: $path" }
                require(asset.groupValues[2].matches(identifier)) { "Invalid resource identifier: $path" }
            }
        }
        fun of(files: Map<String, ByteArray>): CompiledPack = Builder().apply {
            files.forEach { (path, bytes) -> add(path, bytes) }
        }.build()
    }
}
