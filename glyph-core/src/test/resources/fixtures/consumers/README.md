# Consumer shader fixtures

Verbatim copies of the shader code real consumers register: legacy snippets through
`ShaderManager.addTagSupplier`, and DongwonMinimap's structured extension. Glyph's tests compose them unchanged to
guard compatibility.
Do not edit them here; refresh them from the source projects.

| Fixture | Source | Revision |
| --- | --- | --- |
| `tunacan/*.glsl` | TunaCan `src/main/resources/portrait-shader/` (registered by `RheaBetterHudPortraitBridge`) | `c6118de` |
| `dongwon_minimap/pack/` | DongwonMinimap `pack/` (include files and `pack.mcmeta`; registered lines are in `GlyphHook.kt`) | `da4e1f5` |
| `dongwon_minimap_structured/pack/` | DongwonMinimap `pack/` include files of its Glyph 2.0 host; the extension itself is copied into `Fixtures.minimapExtension` from `GlyphStructuredHost.kt` | `5857eba` (includes), `d830289` (extension) |
