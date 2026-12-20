/**
 * Glyph's built-in minimap: per-player settings, waypoints and waypoint providers.
 *
 * <p>The minimap is configured by server operators ({@code minimap.yml} and the {@code minimaps} folder) and runs
 * only where the platform supports it (Paper 26.1 through 26.4.1). {@link online.libang.glyph.api.minimap.GlyphMinimaps#available()}
 * says whether it runs; while it does not, settings and waypoints of players can be neither read nor changed.
 * See {@code GLYPH_MINIMAP.md}.
 */
package online.libang.glyph.api.minimap;
