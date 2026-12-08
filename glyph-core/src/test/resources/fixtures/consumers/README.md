# Consumer shader fixtures

Verbatim copies of the legacy shader snippets two real consumers register through
`ShaderManager.addTagSupplier`. Glyph's tests compose them unchanged to guard backward compatibility.
Do not edit them here; refresh them from the source projects.

| Fixture | Source | Revision |
| --- | --- | --- |
| `tunacan/*.glsl` | TunaCan `src/main/resources/portrait-shader/` (registered by `RheaBetterHudPortraitBridge`) | `c6118de` |
| `dongwon_minimap/pack/` | DongwonMinimap `pack/` (include files and `pack.mcmeta`; registered lines are in `GlyphHook.kt`) | `da4e1f5` |
