package online.libang.glyph.pack

import online.libang.glyph.api.shader.ShaderClient
import online.libang.glyph.util.PLUGIN

enum class PackOverlay(
    val overlayName: String,
    val minVersion: Int,
    val maxVersion: Int,
    val client: ShaderClient
) {
    V26_1("glyph_26_1", 84, 87, ShaderClient.V26_1),
    V26_2("glyph_26_2", 88, 96, ShaderClient.V26_2),
    V26_3("glyph_26_3", 97, 97, ShaderClient.V26_3),
    V26_4("glyph_26_4", 104, 104, ShaderClient.V26_4)
    ;
    fun loadAssets() {
        PLUGIN.loadAssets(overlayName) { n, i ->
            val read = i.readAllBytes()
            PackGenerator.addTask(buildList {
                add(overlayName)
                addAll(n.split('/'))
            }) {
                read
            }
        }
    }
}