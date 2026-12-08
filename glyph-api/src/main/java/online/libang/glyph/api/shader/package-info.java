/**
 * Structured extensions to Glyph's shared {@code minecraft:core/text} shaders.
 *
 * <p>Glyph owns the core text shaders. Other plugins contribute declarations, a per-vertex claim, a transform
 * for the vertices they claimed and a fragment shade for those vertices. They do so through a
 * {@link online.libang.glyph.api.shader.ShaderExtension}, registered with
 * {@link online.libang.glyph.api.shader.GlyphShaders#register}. The compositor orders extensions deterministically,
 * allocates varyings, reserves marker signatures and includes uniform blocks only in the variants that need them.
 * Composition happens during Glyph's pack build. Registrations and removals take effect at the next reload.
 *
 * <p>{@link kr.toxicity.hud.api.manager.ShaderManager#addTagSupplier} remains supported unchanged as the legacy
 * path. See {@code GLYPH_SHADER_EXTENSIONS.md} for the contract.
 */
package online.libang.glyph.api.shader;
