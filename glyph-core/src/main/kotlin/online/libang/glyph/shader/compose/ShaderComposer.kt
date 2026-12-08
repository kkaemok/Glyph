package online.libang.glyph.shader.compose

import kr.toxicity.hud.api.manager.ShaderManager.ShaderType
import online.libang.glyph.api.shader.ShaderRequirement
import online.libang.glyph.api.shader.ShaderSource
import online.libang.glyph.api.shader.ShaderStage
import online.libang.glyph.api.shader.TextVariant
import java.util.regex.Pattern

/** Where a generated line came from. [line] is 1-based within [origin], or 0 for generated/include lines. */
data class LineOrigin(val origin: String, val line: Int)

/** A contiguous range of generated lines (1-based, inclusive) with one origin. */
data class SourceRange(val from: Int, val to: Int, val origin: String, val sourceLine: Int)

data class ComposedShader(val text: String, val ranges: List<SourceRange>) {
    /** @return the origin of a 1-based generated line, e.g. for a client log line number */
    fun explain(line: Int): LineOrigin? = ranges.firstOrNull { line in it.from..it.to }?.let {
        LineOrigin(it.origin, if (it.sourceLine == 0) 0 else it.sourceLine + (line - it.from))
    }
}

/**
 * Fills a Glyph text template. Template lines are kept verbatim (whitespace, comments and preprocessor lines
 * included); `//Name` prefixes in [uncomment] are removed as before. Tag lines are replaced by built-in generators,
 * structured-extension blocks or legacy `addTagSupplier` lines, which are inserted verbatim.
 */
object ShaderComposer {
    const val DECLARATIONS = "GlyphDeclarations"
    const val VERTEX_BEGIN = "GlyphVertexBegin"
    const val VERTEX_END = "GlyphVertexEnd"
    const val FRAGMENT_SHADE = "GlyphFragmentShade"
    /** Optional: immediately before world fog is applied; claimed fragments of fog-exempt extensions skip fog there. */
    const val FRAGMENT_FOG = "GlyphFragmentFog"

    /** BetterHud's tag syntax: the first `#Word` on a line names the tag. */
    private val tagPattern: Pattern = Pattern.compile("#(?<name>[a-zA-Z]+)")

    fun requiredAnchors(type: ShaderType) = when (type) {
        ShaderType.TEXT_VERTEX -> setOf(DECLARATIONS, VERTEX_BEGIN, VERTEX_END)
        ShaderType.TEXT_FRAGMENT -> setOf(DECLARATIONS, FRAGMENT_SHADE)
    }

    fun tags(template: List<String>): List<String> = template.mapNotNull { line ->
        tagPattern.matcher(line).takeIf { it.find() }?.group("name")
    }

    fun missingAnchors(type: ShaderType, template: List<String>): Set<String> = requiredAnchors(type) - tags(template).toSet()

    fun compose(
        template: List<String>,
        type: ShaderType,
        plan: ShaderPlan,
        builtins: Map<String, () -> List<String>> = emptyMap(),
        legacy: (String) -> List<String>? = { null },
        uncomment: Set<String> = emptySet(),
    ): ComposedShader {
        val writer = Writer(plan.profile)
        template.forEachIndexed { index, raw ->
            var line = raw
            if (line.startsWith("//")) {
                val marker = line.substringBefore(' ')
                if (marker.substring(2) in uncomment) line = line.substring(marker.length)
            }
            val matcher = tagPattern.matcher(line)
            val tag = if (matcher.find()) matcher.group("name") else null
            when {
                tag == DECLARATIONS -> if (type == ShaderType.TEXT_VERTEX) writer.vertexDeclarations(plan) else writer.fragmentDeclarations(plan)
                tag == VERTEX_BEGIN -> writer.vertexBegin(plan)
                tag == VERTEX_END -> writer.vertexEnd(plan)
                tag == FRAGMENT_SHADE -> writer.fragmentShade(plan)
                tag == FRAGMENT_FOG -> writer.fragmentFog(plan)
                tag != null && tag in builtins -> builtins.getValue(tag)().forEachIndexed { i, it -> writer.line(it, "glyph:$tag", i + 1) }
                tag != null && legacy(tag) != null -> writer.legacy(tag, legacy(tag)!!)
                else -> writer.line(line, "template:${type.fileName}", index + 1)
            }
        }
        return writer.result()
    }

    private class Writer(private val profile: ShaderProfile) {
        private val lines = ArrayList<String>()
        private val origins = ArrayList<LineOrigin>()
        private val generated = "glyph:compositor"

        fun line(text: String, origin: String, sourceLine: Int) {
            lines += text
            origins += LineOrigin(origin, sourceLine)
        }

        private fun gen(vararg text: String) = text.forEach { line(it, generated, 0) }

        /** `#line` so ShaderC errors name [name]; restored to generated numbering afterwards (Phase 0, section 2). */
        private fun named(name: String, block: () -> Unit) {
            if (!profile.lineDirectives) return block()
            gen("#line 1 \"$name\"")
            block()
            gen("#line ${lines.size + 2} \"${profile.mainSourceName}\"")
        }

        fun legacy(tag: String, source: List<String>) {
            if (source.isEmpty()) return
            named("legacy:$tag") { source.forEachIndexed { i, it -> line(it, "legacy:$tag", i + 1) } }
        }

        private fun source(planned: PlannedExtension, stage: ShaderStage) {
            val origin = "${planned.extension.key().asString()}/${stage.name.lowercase()}"
            when (val source = planned.extension.stages()[stage] ?: return) {
                is ShaderSource.Include -> line("${profile.includeDirective} <${source.id()}>", origin, 0)
                is ShaderSource.Inline -> named(origin) { source.lines().forEachIndexed { i, it -> line(it, origin, i + 1) } }
            }
        }

        private fun layout(location: Int) = if (profile.explicitLocations) "layout(location = $location) " else ""

        private fun varyings(planned: PlannedExtension, direction: String) = planned.varyings.forEach { (varying, location) ->
            val qualifier = varying.interpolation().qualifier().let { if (it.isEmpty()) "" else "$it " }
            gen("${layout(location)}$qualifier$direction ${varying.type().glsl()} ${varying.name()};")
        }

        private fun guarded(guard: String, vararg body: String) = gen("#if $guard", *body, "#endif")

        private fun header(plan: ShaderPlan) =
            gen("// Glyph shader extensions: ${plan.extensions.joinToString { it.extension.key().asString() }}")

        fun vertexDeclarations(plan: ShaderPlan) {
            if (plan.extensions.isEmpty()) return
            header(plan)
            plan.guardOf { ShaderRequirement.VERTEX_GLOBALS in it.extension.requirements() }?.let {
                if (!profile.builtInVertexGlobals) guarded(it, "${profile.includeDirective} <minecraft:globals.glsl>")
            }
            plan.guardOf { ShaderRequirement.VERTEX_SAMPLER0 in it.extension.requirements() }?.let {
                if (profile.builtInVertexSampler0) gen("#ifndef DW_SAMPLER0_DECLARED", "#define DW_SAMPLER0_DECLARED", "#endif")
                else guarded(it, "#ifndef DW_SAMPLER0_DECLARED", "#define DW_SAMPLER0_DECLARED", "uniform sampler2D Sampler0;", "#endif")
            }
            plan.ownerLocation?.let { guarded(plan.guardOf { it.owner != null }!!, "${layout(it)}flat out int glyphOwner;") }
            for (planned in plan.extensions) {
                gen("#if ${planned.guard} // ${planned.extension.key().asString()}")
                varyings(planned, "out")
                source(planned, ShaderStage.VERTEX_DECLARATIONS)
                if (ShaderStage.VERTEX_CLAIM in planned.extension.stages()) {
                    gen("bool glyph_claim_${planned.index}() {")
                    source(planned, ShaderStage.VERTEX_CLAIM)
                    gen("}")
                }
                if (ShaderStage.VERTEX_TRANSFORM in planned.extension.stages()) {
                    gen("void glyph_transform_${planned.index}(vec3 pos) {")
                    source(planned, ShaderStage.VERTEX_TRANSFORM)
                    gen("}")
                }
                gen("#endif")
            }
        }

        fun fragmentDeclarations(plan: ShaderPlan) {
            if (plan.extensions.isEmpty()) return
            header(plan)
            plan.guardOf { ShaderRequirement.FRAGMENT_GLOBALS in it.extension.requirements() }?.let {
                guarded(it, "${profile.includeDirective} <minecraft:globals.glsl>")
            }
            plan.ownerLocation?.let { guarded(plan.guardOf { it.owner != null }!!, "${layout(it)}flat in int glyphOwner;") }
            for (planned in plan.extensions) {
                gen("#if ${planned.guard} // ${planned.extension.key().asString()}")
                varyings(planned, "in")
                source(planned, ShaderStage.FRAGMENT_DECLARATIONS)
                if (ShaderStage.FRAGMENT_SHADE in planned.extension.stages()) {
                    gen("vec4 glyph_shade_${planned.index}(vec4 color) {")
                    source(planned, ShaderStage.FRAGMENT_SHADE)
                    gen("}")
                }
                gen("#endif")
            }
        }

        fun vertexBegin(plan: ShaderPlan) {
            if (plan.ownerLocation == null) return
            guarded(plan.guardOf { it.owner != null }!!, "    glyphOwner = 0;")
        }

        fun vertexEnd(plan: ShaderPlan) {
            val claimers = plan.claimers
            for (planned in claimers) guarded(planned.guard,
                "    if (glyphOwner == 0 && glyph_claim_${planned.index}()) glyphOwner = ${planned.owner};")
            for (planned in claimers) if (ShaderStage.VERTEX_TRANSFORM in planned.extension.stages())
                guarded(planned.guard, "    if (glyphOwner == ${planned.owner}) glyph_transform_${planned.index}(pos);")
        }

        /** Fog-exempt owners leave before fog is applied; the template places the anchor in the world fog branch. */
        fun fragmentFog(plan: ShaderPlan) {
            for (planned in plan.fogExempt)
                guarded(TextVariant.WORLD.condition(), "    if (glyphOwner == ${planned.owner}) ${plan.profile.skipFog}")
        }

        fun fragmentShade(plan: ShaderPlan) {
            for (planned in plan.claimers) if (ShaderStage.FRAGMENT_SHADE in planned.extension.stages())
                guarded(planned.guard, "    if (glyphOwner == ${planned.owner}) color = glyph_shade_${planned.index}(color);")
        }

        fun result(): ComposedShader {
            val ranges = ArrayList<SourceRange>()
            origins.forEachIndexed { index, origin ->
                val line = index + 1
                val last = ranges.lastOrNull()
                val continues = last != null && last.origin == origin.origin && last.to == line - 1 &&
                    (origin.line == 0 && last.sourceLine == 0 || origin.line != 0 && last.sourceLine != 0 && last.sourceLine + (line - last.from) == origin.line)
                if (continues) ranges[ranges.lastIndex] = last!!.copy(to = line)
                else ranges += SourceRange(line, line, origin.origin, origin.line)
            }
            return ComposedShader(lines.joinToString("\n", postfix = "\n"), ranges)
        }
    }
}
