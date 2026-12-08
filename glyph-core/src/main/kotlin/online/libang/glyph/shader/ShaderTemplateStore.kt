package online.libang.glyph.shader

import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest

/** Upgrade only recognized, unmodified stock templates; custom shaders remain user-owned. */
internal object ShaderTemplateStore {
    // Previously shipped Glyph legacy templates (d0e7ceb0/e05fdd0a/3909c168).
    internal val previousLegacyHashes = mapOf(
        "text.vsh" to setOf(
            "640aae0ee5abf8c95da008131d3e0e3b720421cd5cd7d86a02739082640a4eef",
            "4e3a57fae3aa8947132e20dfb9ecf556fc9848faf97b3666af237feeae246c92",
            "613837b5513c1688cf8541fb490e9f174ab84c135b74a905158af3ea037bfc3c",
            "1d37a05110dafdbb9baf0c6fa58c708d6cccf020207db23393f0f6de8ec41502" // 2.0 anchors, before dead-branch removal
        ),
        "text.fsh" to setOf(
            "89f68e7337d617aeb71a8a2ff6486fb5deb2dfe4f359f16bbb147767768c6b4d",
            "0341f30fe651ca08afdc8393c158d05cfbcea606fe161f320f5e1582fc30af48",
            "0d9e893614a573db434ca2922c6d22c361ea97893b3661f5f39b98ebd5c68538", // 2.0 anchors, before dead-branch removal
            "6eef58ce27b726daf5cb8fb5f20468347f0df3866b90a10779da5e6cb5899483" // 2.0, before #GlyphFragmentFog
        )
    )

    // Stock 26.3 vertex templates from e05fdd0a, 3909c168 and bc5ff67 (before the 2.0 anchors), normalized to LF.
    internal val previous263VertexHashes = setOf(
        "995d6480e754f71b7286523f52a88d9e51715285a0e150f90acd2c870f7066bc",
        "78b45e29afc8d8eeb7844f4499d7803ea7208346710c59e12284c05382157202",
        "7f908a27a0ac44f5748d52f33596d4dd2399b8cc6e519c597dd3a1fe8e87904d"
    )

    // Stock 26.3 fragment templates before the 2.0 anchors, and with them but before #GlyphFragmentFog.
    internal val previous263FragmentHashes = setOf(
        "1161631841583cc9987008f33ae6277598390d6995b07a9f308ae58ec698a9b7",
        "49321835f51352d1fbf62dab0fdacddf9b0ab5ba8b4c20362b7e17b94b226b3a"
    )

    fun read(path: Path, bundled: String, previousHashes: Set<String> = emptySet()): List<String> {
        val existing = if (Files.exists(path)) Files.readString(path) else null
        if (existing == null || fingerprint(existing) in previousHashes) {
            Files.createDirectories(path.parent)
            Files.writeString(path, bundled)
            return bundled.lines()
        }
        return existing.lines()
    }

    private fun fingerprint(source: String): String = MessageDigest.getInstance("SHA-256")
        .digest(source.replace("\r\n", "\n").toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }
}
