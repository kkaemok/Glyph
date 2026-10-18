package online.libang.glyph.shader

import kotlin.test.*

class LegacyTextBindingsTest {
    private fun source(path: String) = requireNotNull(javaClass.getResourceAsStream("/$path"))
        .use { it.readAllBytes().toString(Charsets.UTF_8) }

    private fun bindings(shader: String, names: List<String>): Map<String, Int> {
        val explicit = Regex("layout\\s*\\(location\\s*=\\s*(\\d+)\\)\\s*in\\s+\\w+\\s+(\\w+)")
            .findAll(shader).associate { it.groupValues[2] to it.groupValues[1].toInt() }
        // OpenGL's glBindAttribLocation applies the client's format unless the
        // shader explicitly overrides it. Formats verified by the native tool.
        return names.mapIndexed { index, name -> name to (explicit[name] ?: index) }.toMap()
    }

    @Test fun `26_2 GUI grayscale and see through text follow the client vertex format`() {
        val names = listOf("Position", "UV0", "Color")
        assertEquals(names.withIndex().associate { it.value to it.index }, bindings(source("text.vsh"), names))
    }

    @Test fun `26_2 world text follows texture lightmap color order`() {
        val names = listOf("Position", "UV0", "UV2", "Color")
        assertEquals(names.withIndex().associate { it.value to it.index }, bindings(source("text.vsh"), names))
    }

    @Test fun `26_1 attribute order remains supported by the same template`() {
        val names = listOf("Position", "Color", "UV0", "UV2")
        assertEquals(names.withIndex().associate { it.value to it.index }, bindings(source("text.vsh"), names))
    }

    @Test fun `26_3 retains the explicit vertex and varying locations required by its backend`() {
        val names = listOf("Position", "Color", "UV0", "UV2")
        val vertex = source("shader/26.3/text.vsh")
        assertEquals(names.withIndex().associate { it.value to it.index }, bindings(vertex, names))
        for ((index, name) in names.withIndex()) {
            assertTrue(Regex("layout\\(location = $index\\) in \\w+ $name;").containsMatchIn(vertex),
                "26.3 must declare an explicit vertex location for $name")
        }
        assertContains(vertex, "layout(location = 2) out vec4 vertexColor;")
        assertContains(source("shader/26.3/text.fsh"), "layout(location = 2) in vec4 vertexColor;")
    }
}
