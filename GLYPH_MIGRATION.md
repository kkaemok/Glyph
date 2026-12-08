# Migrating from BetterHud

Stop the server and retain your existing BetterHud files. Install Glyph in place of BetterHud; running both HUD interceptors together is unsupported. Copy HUD, layout, text, image, popup, compass, background and player-data configuration to `plugins/Glyph`.

- New default namespace: `glyph`; an existing `namespace: betterhud` remains valid. New output defaults to `Glyph/build`. Review the old `build-folder-location`.
- Plugin ID is Glyph / `glyph`. Permissions use `glyph.*`; update grants. Commands retain their HUD semantics.
- The inherited public API retains `kr.toxicity.hud.api` on Paper and Velocity. `BetterHudAPI.inst()` and `BetterHud.getInstance()` return the same live core as `GlyphAPI.inst()`. Managers, players, popups, callbacks, value types, and Bukkit events use the original contracts directly. Paper declares `provides: [BetterHud]` for plugin dependency resolution.
- Glyph's implementation, entrypoints, typed state, and post-effects remain under `online.libang.glyph`. Early integrations compiled against the initial snapshot's renamed `online.libang.glyph.api.player`, manager, popup, or event types must recompile with the restored `kr.toxicity.hud.api` contracts; Glyph has no stable published API release yet.
- Java 25 and Paper 26.x are required. Spigot, Fabric and 1.21.x adapters are removed initially.
- Glyph 2.0 targets Paper and Leaf 26.3.x. 26.1.x and 26.2 servers still start, with a warning, but are not tested. Folia is no longer declared as supported, so Folia servers will not load Glyph.
- Regenerate/reapply the pack. The 26.3 shader templates live in `Glyph/shaders/26.3`; old custom shaders are not automatically converted to ShaderC/OIT. Older 26.x templates remain under `Glyph/shaders`.
- Glyph 2.0 adds four anchors (`#GlyphDeclarations`, `#GlyphVertexBegin`, `#GlyphVertexEnd`, `#GlyphFragmentShade`) and the optional fragment anchor `#GlyphFragmentFog` to the stock templates; unmodified templates upgrade automatically. Customised templates keep working but skip structured shader extensions until the anchors are added (GLYPH_SHADER_EXTENSIONS.md).
- The stock 26.1/26.2 templates (`Glyph/shaders/text.vsh`, `text.fsh`) drop branches for `SHADER_VERSION < 2` and the uncalled `checkElement`/`fogDistance` helpers; they were dead because those overlays always compile with version 3. Unmodified copies upgrade automatically and customised ones are left untouched. A legacy shader snippet that called either helper must define its own copy.
- Glyph 2.0 keeps its own `pack.mcmeta` description when `merge-other-folders` merges a pack that has one (1.x used the merged pack's description). Format ranges and overlays merge as before. Plugins can register files through the pack contribution API instead (GLYPH_PACK_CONTRIBUTIONS.md).
- Different files at the same pack path now fail with both origins. Identical files coalesce. Resolve fonts/shaders/post-effects explicitly.
- `enable-protection: true` is rejected: invalid ZIP metadata conflicts with deterministic output. Disable it before reload.
- ZIP/folder outputs repair missing/changed files. `clear-build-folder: true` removes files absent from the compiled pack in the configured folder. Use a dedicated generated-pack directory.
- Private libraries are bundled. Gson uses the platform's shared classes; bundled BetterCommand retains its original names. Both appear in upstream public method descriptors. Old `.libraries` files are unused; classloader injection and JVM add-opens are unnecessary.
- Upstream update checks and upstream telemetry IDs are disabled.
- Native dependency caching is opt-in. Legacy placeholders keep polling; identical sources now agree within one frame. Providers relying on repeated calls in one frame must adapt.

CraftEngine remains an independent integration using its async cache event. CustomNameplates and TAB remain independent; use the live validation matrix in GLYPH_PERFORMANCE.md.

Compatibility is verified against the complete neutral and platform API at
`UPSTREAM_BASE`, including nested classes and public member descriptors. It does
not cover BetterHud implementation internals, the removed Fabric API, or every
historical/future BetterHud release. Plugins that explicitly require a particular
BetterHud implementation/version or inspect the plugin's literal name may need
their own update. Velocity retains plugin ID `glyph`; plugins declaring a hard
Velocity dependency on ID `betterhud` must update that dependency. The original
Java API classes remain available on Velocity.

Glyph resource requests use a stable pack ID and retain unrelated packs. On the
first migration, remove the old BetterHud pack or reconnect/reapply the server's
complete pack set. Shared core shaders and `end_of_frame` need one explicit owner.
CraftEngine's integration follows BetterHud's direct build-output registration;
CraftEngine handles external resource merging. See GLYPH_CONFIGURATION.md for the new
flow, directory-image and nine-slice syntax.

The primary command is `/glyph`; `/betterhud`, `/bh` and `/hud` use the same
command tree. Its root permission is now `glyph`, matching the existing
`glyph.*` subcommand permissions. Non-OP roles that previously granted `hud`
root access should grant `glyph` instead. Paper root access includes `glyph.help`;
each subcommand retains its own permission check.
