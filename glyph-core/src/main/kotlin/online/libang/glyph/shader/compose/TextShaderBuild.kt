package online.libang.glyph.shader.compose

import kr.toxicity.hud.api.manager.ShaderManager.ShaderType

/**
 * The per-client decisions of one text shader build, kept free of server state so they can be tested:
 * legacy snippet analysis, the structured-extension plan and whether the legacy FULL environment is kept.
 */
data class TextShaderBuild(
    val plan: ShaderPlan,
    val legacy: Map<ShaderType, LegacyAnalysis>,
    /** Whether [online.libang.glyph.shader.ShaderFeatures.withExtensions] must keep the FULL environment. */
    val fullEnvironment: Map<ShaderType, Boolean>,
) {
    companion object {
        /**
         * @param templates text templates of this client generation
         * @param legacyTag legacy `addTagSupplier` lines per stage and tag
         * @param builtinTags tags Glyph fills itself (never legacy)
         * @param forceLegacyFull shader.yml `legacy-extension-environment: full`
         */
        fun prepare(
            profile: ShaderProfile,
            templates: Map<ShaderType, List<String>>,
            legacyTag: (ShaderType, String) -> List<String>?,
            builtinTags: Set<String>,
            ordered: OrderedExtensions,
            includes: ShaderIncludeSource,
            forceLegacyFull: Boolean = false,
            label: String = profile.client.name,
        ): TextShaderBuild {
            // Legacy lines exactly as the template will receive them (only tags the template contains).
            val legacy = ShaderType.entries.associateWith { type ->
                val lines = ShaderComposer.tags(templates.getValue(type)).filter { it !in builtinTags }.distinct()
                    .flatMap { legacyTag(type, it).orEmpty() }
                LegacyAnalysis.of(lines, includes)
            }
            val targeted = ordered.extensions.any { profile.client in it.clients() }
            val missing = ShaderType.entries.flatMap { ShaderComposer.missingAnchors(it, templates.getValue(it)) }
            val plan = if (targeted && missing.isNotEmpty()) {
                // Both stages must agree on varyings, so one template without anchors disables both.
                ShaderPlan.empty(profile, ordered.diagnostics + ShaderDiagnostic(ShaderDiagnostic.Level.ERROR, null,
                    "$label: customised shader templates lack ${missing.joinToString { "#$it" }}; structured shader " +
                        "extensions are skipped for ${profile.client} (legacy snippets still apply)"))
            } else {
                ShaderPlanner.plan(ordered, profile, LegacyUsage(
                    legacy.values.flatMapTo(HashSet()) { it.locations },
                    legacy.values.flatMapTo(HashSet()) { it.symbols },
                    legacy.values.any { it.unresolved.isNotEmpty() },
                ), includes).let { plan ->
                    // The fog anchor is optional so customised 2.0 templates keep working; fog then applies as before.
                    val exempt = plan.fogExempt
                    if (exempt.isEmpty() || ShaderComposer.FRAGMENT_FOG in ShaderComposer.tags(templates.getValue(ShaderType.TEXT_FRAGMENT))) plan
                    else plan.copy(diagnostics = plan.diagnostics + exempt.map {
                        ShaderDiagnostic(ShaderDiagnostic.Level.WARNING, it.extension.key(), "$label: the customised fragment " +
                            "template lacks #${ShaderComposer.FRAGMENT_FOG}; FogPolicy.EXEMPT_CLAIMED has no effect for ${profile.client}")
                    })
                }
            }
            // Legacy snippets may rely on Globals and effects without declaring them. 26.1/26.2 keep the old FULL
            // environment whenever a legacy snippet exists; 26.3 keeps it only when analysis cannot show that the
            // snippet brings its own Globals declaration (GLYPH_PHASE0_FINDINGS.md, section 1). Structured
            // extensions never select FULL: their requirements are emitted per variant instead.
            val full = legacy.mapValues { (_, analysis) ->
                if (!profile.analyseLegacyGlobals || forceLegacyFull) analysis.present else analysis.needsFullEnvironment
            }
            return TextShaderBuild(plan, legacy, full)
        }
    }
}
