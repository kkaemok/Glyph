package online.libang.glyph.pack

import online.libang.glyph.api.pack.PackPolicy

class PackFile(
    val path: String,
    val array: () -> ByteArray,
    val policy: PackPolicy = PackPolicy.IDENTICAL_OK
) : () -> ByteArray by array
