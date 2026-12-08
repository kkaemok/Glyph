/**
 * Resource pack contributions to Glyph's generated pack.
 *
 * <p>A plugin describes what it owns in a {@link online.libang.glyph.api.pack.PackContribution}: resource namespaces,
 * overlay directories and explicitly claimed shared paths. It registers that description with
 * {@link online.libang.glyph.api.pack.GlyphPacks#register}. During every pack build Glyph calls the contribution's
 * {@link online.libang.glyph.api.pack.PackContributor}, checks each file against the declared ownership and merges
 * the files and overlays deterministically. Glyph keeps ownership of {@code pack.mcmeta}, {@code pack.png} and the
 * core shaders. Registrations and removals take effect at the next reload.
 *
 * <p>The {@code merge-other-folders} setting remains the way for server operators to merge folders and zips.
 * See {@code GLYPH_PACK_CONTRIBUTIONS.md} for the contract.
 */
package online.libang.glyph.api.pack;
