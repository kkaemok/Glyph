package online.libang.glyph.shader.compose

import online.libang.glyph.api.shader.*
import online.libang.glyph.shader.compose.ShaderDiagnostic.Level

/** What differs between client shader generations, as far as composition is concerned. */
data class ShaderProfile(
    val client: ShaderClient,
    /** `#include` (26.3, ShaderC) or `#moj_import` (26.1/26.2, Mojang's preprocessor). */
    val includeDirective: String,
    /** 26.3 needs explicit interface locations; the GL-compiled overlays bind by name (see 00c532f). */
    val explicitLocations: Boolean,
    /** ShaderC accepts `#line N "name"`, which makes client errors name the contributing extension. */
    val lineDirectives: Boolean,
    /** The legacy vertex template already declares Globals and Sampler0 in every variant. */
    val builtInVertexGlobals: Boolean,
    val builtInVertexSampler0: Boolean,
    /** On 26.3 a declared but unbound Globals block fails the draw, so legacy snippets are analysed (Phase 0). */
    val analyseLegacyGlobals: Boolean,
    /**
     * Statement at `#GlyphFragmentFog` that ends the current fragment's colour computation without fog: 26.3 applies
     * fog inside `calculateFinalColor(color)` (after order-independent-transparency handling), 26.1/26.2 in `main`.
     */
    val skipFog: String,
) {
    val mainSourceName = "minecraft:core/text"

    companion object {
        fun of(client: ShaderClient) = when (client) {
            ShaderClient.V26_4, ShaderClient.V26_3 -> ShaderProfile(client, "#include", true, true, false, false, true, "return color;")
            else -> ShaderProfile(client, "#moj_import", false, false, true, true, false, "{ fragColor = color; return; }")
        }
    }
}

data class AllocatedVarying(val varying: ShaderVarying, val location: Int)

data class PlannedExtension(
    val extension: ShaderExtension,
    /** 1-based composition index; names the generated wrapper functions. */
    val index: Int,
    /** Value written to `glyphOwner` for vertices this extension claims, or null. */
    val owner: Int?,
    val varyings: List<AllocatedVarying>,
) {
    val guard: String = TextVariant.entries.filter { it in extension.variants() }.let { variants ->
        if (variants.size == TextVariant.entries.size) "1" else variants.joinToString(" || ") { it.condition() }
    }
}

data class ShaderPlan(
    val profile: ShaderProfile,
    val extensions: List<PlannedExtension>,
    val ownerLocation: Int?,
    val diagnostics: List<ShaderDiagnostic>,
) {
    val claimers get() = extensions.filter { it.owner != null }

    /** Claimers whose world fragments receive no fog ([FogPolicy.EXEMPT_CLAIMED]). */
    val fogExempt get() = claimers.filter { it.extension.fogPolicy() == FogPolicy.EXEMPT_CLAIMED && TextVariant.WORLD in it.extension.variants() }

    fun guardOf(predicate: (PlannedExtension) -> Boolean): String? {
        val variants = extensions.filter(predicate).flatMapTo(sortedSetOf()) { it.extension.variants() }
        if (variants.isEmpty()) return null
        return if (variants.size == TextVariant.entries.size) "1" else variants.joinToString(" || ") { it.condition() }
    }

    companion object {
        fun empty(profile: ShaderProfile, diagnostics: List<ShaderDiagnostic> = emptyList()) =
            ShaderPlan(profile, emptyList(), null, diagnostics)
    }
}

/** Inputs the planner needs about legacy snippets for one client generation. */
data class LegacyUsage(val locations: Set<Int>, val symbols: Set<String>, val unresolvedIncludes: Boolean) {
    companion object {
        val NONE = LegacyUsage(emptySet(), emptySet(), false)
        /** Spec ranges of the known legacy consumers, reserved while their includes cannot be inspected. */
        val SPEC_RESERVED = (4..8).toSet() + (10..13).toSet()
    }
}

object ShaderPlanner {
    private val RESERVED = (0..3).toSet()

    fun plan(
        ordered: OrderedExtensions,
        profile: ShaderProfile,
        legacy: LegacyUsage = LegacyUsage.NONE,
        includes: ShaderIncludeSource = ShaderIncludeSource.NONE,
    ): ShaderPlan {
        val diagnostics = ordered.diagnostics.toMutableList()
        fun error(e: ShaderExtension, message: String) { diagnostics += ShaderDiagnostic(Level.ERROR, e.key(), "excluded for ${profile.client}: $message") }
        fun warn(e: ShaderExtension, message: String) { diagnostics += ShaderDiagnostic(Level.WARNING, e.key(), message) }

        // 1. Client targeting.
        val targeted = ordered.extensions.filter { profile.client in it.clients() }

        // 2. Symbols: a duplicate file-scope symbol is a certain compile failure; a foreign prefix is a convention breach.
        val owned = HashMap<String, ShaderExtension?>()
        legacy.symbols.forEach { owned[it] = null }
        val survivors = ArrayList<ShaderExtension>()
        for (extension in targeted) {
            val symbols = HashSet<String>()
            var unresolved = false
            for ((stage, source) in extension.stages()) {
                if (stage != ShaderStage.VERTEX_DECLARATIONS && stage != ShaderStage.FRAGMENT_DECLARATIONS) continue
                val texts = when (source) {
                    is ShaderSource.Inline -> listOf(source.lines())
                    is ShaderSource.Include -> includes.read(source.id()) ?: run { unresolved = true; emptyList() }
                }
                texts.forEach { symbols += Glsl.fileScopeSymbols(it) }
                if (source is ShaderSource.Include) texts.forEach { text ->
                    if (Glsl.includes(text).any { it == "minecraft:globals.glsl" || it == "globals.glsl" })
                        warn(extension, "${source.id()} includes globals.glsl itself; declare ShaderRequirement instead so other variants stay minimal")
                }
            }
            if (unresolved) diagnostics += ShaderDiagnostic(Level.INFO, extension.key(), "declarations are not visible to Glyph; symbol checks skipped")
            val clash = symbols.firstOrNull { it in owned && owned[it]?.key()?.namespace() != extension.key().namespace() }
            if (clash != null) {
                error(extension, "symbol '$clash' is already declared by ${owned[clash]?.key()?.asString() ?: "a legacy addTagSupplier snippet"}")
                continue
            }
            symbols.filterNot(extension::ownsSymbol).sorted().takeIf { it.isNotEmpty() }?.let {
                warn(extension, "file-scope symbols without the extension prefix ${extension.symbolPrefixes()}: ${it.joinToString()}")
            }
            symbols.forEach { owned[it] = extension }
            survivors += extension
        }

        // 3. Varying locations. Pins first, then automatic ones from the top of the range so low spec ranges stay free.
        val used = HashSet(RESERVED)
        used += legacy.locations
        if (profile.explicitLocations && legacy.unresolvedIncludes) used += LegacyUsage.SPEC_RESERVED
        fun highestFree(): Int? = (ShaderVarying.LAST_LOCATION downTo ShaderVarying.FIRST_EXTENSION_LOCATION).firstOrNull { it !in used }
        val ownerLocation = if (survivors.any { it.claims() }) highestFree()?.also { used += it } else null
        val planned = ArrayList<PlannedExtension>()
        for (extension in survivors) {
            if (extension.claims() && ownerLocation == null) { error(extension, "no varying location is left for glyphOwner"); continue }
            val taken = HashSet<Int>()
            var failure: String? = null
            for (varying in extension.varyings().filterNot { it.automatic() }) {
                if (varying.location() in used) { failure = "pinned location ${varying.location()} of ${varying.name()} is already in use"; break }
                taken += varying.location()
            }
            val allocated = ArrayList<AllocatedVarying>()
            if (failure == null) for (varying in extension.varyings()) {
                val location = if (varying.automatic()) {
                    (ShaderVarying.LAST_LOCATION downTo ShaderVarying.FIRST_EXTENSION_LOCATION)
                        .firstOrNull { it !in used && it !in taken }
                        ?: run { failure = "the 16-location varying budget is exhausted (${varying.name()})"; null }
                } else varying.location()
                if (location == null) break
                taken += location
                allocated += AllocatedVarying(varying, location)
            }
            if (failure != null) { error(extension, failure!!); continue }
            used += taken
            planned += PlannedExtension(extension, planned.size + 1, null, allocated)
        }

        // 4. Owner ids, in composition order.
        var nextOwner = 1
        val result = planned.map { if (it.extension.claims()) it.copy(owner = nextOwner++) else it }
        return ShaderPlan(profile, result, ownerLocation.takeIf { result.any { it.owner != null } }, diagnostics)
    }
}
