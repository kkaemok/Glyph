# Glyph architecture

Glyph is an incremental downstream fork of BetterHud dev. Its renderer,
configuration loaders, popup/compass behavior, animation semantics and external
bossbar interception remain the foundation. MIT attribution stays intact.

## Boundaries

- `glyph-api`: platform-neutral public contracts, typed state and dependencies.
- `glyph-core`: configuration compilation, render snapshots, placeholder frame
  sampling, dependency-aware segments, fonts/images, packs and persistence.
- `glyph-paper`: authoritative gameplay HUD and modern Paper integration.
- `glyph-paper-api`: Paper-facing integration contracts; no NMS in public API.
- `glyph-velocity`: network/proxy transport and existing transition behavior.
- `glyph-velocity-api`: proxy integration contracts.
- `glyph-nms`: one server adapter built with paperweight-userdev against 26.4.1 and
  Mojang names. It serves 26.1–26.4.1; `tools/nms/check_member_refs.py` checks its
  member references against another version's mapped server jar. Folia is not
  supported; the deprecated `NMS.getFoliaAdapted*` methods return their argument.
- `scheduler:paper`: global/async/location scheduling, with entity operations
  scheduled on the owning player's EntityScheduler in Paper code.
- `bedrock`: optional existing Geyser/Floodgate adapters.

Fabric is deferred. A future `glyph-fabric` can implement the neutral contracts
without introducing Fabric dependencies into Paper or making the Paper adapter
use a lowest-common-denominator scheduler.

## Rendering ownership

Legacy placeholders remain polling-compatible. Each render pass samples each
source once for the same player/event context. Native typed values use immutable
snapshots and dependency revisions. Explicit dependency declarations let native
HUD definitions reuse rendered output until an input changes. Animated or
legacy polling definitions continue ticking. Never infer that an arbitrary
third-party placeholder is static.

Final immutable component/color equality is checked before compacting and
transport conversion. Cache state advances when the transport accepts an update; synchronous enqueue
failures invalidate it, as do reload/removal. Connection failures are asynchronous
and require reconnect validation. Force-update remains an escape hatch.
External bossbar changes still drive additionalComponent updates.

Keep per-player ticking initially; batch only after profiling demonstrates a
benefit and entity ownership remains correct. Stagger autosaves by UUID to
avoid synchronized disk/database bursts.

Player task holders stay stopped during construction. Platform player fields,
default HUD objects and bossbar injection must be ready before ticking,
autosave and location tasks start. Reload rebuilds objects before restarting
tasks; restart cancels the prior task before asking the scheduler for a new one.

## Packs and shaders

Compile a sorted, validated map once for ZIP/directory outputs. Paths and bytes
both contribute to the hash. Identical collisions can coalesce; conflicting
font/shader/post-effect assets require an actionable diagnostic. Output caches
must verify the actual output and only commit after a successful write.

Plugins add files through `online.libang.glyph.api.pack`: a contribution declares
namespaces, overlays and claimed paths, and the registry rejects overlaps at
registration. During the build, contributors run after `merge-other-folders`, in
key order. Each file is checked against its owner's declaration and carries a
policy (`EXCLUSIVE` or `IDENTICAL_OK`) that the compiler enforces. Glyph keeps
`pack.mcmeta`, its description and the core shaders. See GLYPH_PACK_CONTRIBUTIONS.md.

Dynamic assets must be precompiled into fonts. Bounded selectors prevent an
untrusted or changing identifier from causing runtime pack generation. Names
and fallbacks are resolved against the compiled candidate set.

Core text shaders are composed by `shader/compose`: a registry of structured
extensions (public API `online.libang.glyph.api.shader`), a planner (client
targeting, symbol/varying/budget checks, deterministic owners) and a composer
that fills the templates line by line. Legacy `addTagSupplier` lines are copied
verbatim; requirements such as Globals are emitted per variant. The planner and
composer are pure and tested against the real templates and consumer snippets.
See GLYPH_SHADER_EXTENSIONS.md.

Version-specific shader transformations belong to a backend. Compare against
the matching vanilla shader; preserve ordinary text rendering. Core shader
coexistence and `minecraft:end_of_frame` cannot be composed blindly. Post-effects
use the public Paper API on 26.3 and 26.4.x; unsupported versions must report capability
absence explicitly. OpenGL/Vulkan validation needs real clients.

## Integrations and public API

CraftEngine's cache event remains the pack handoff boundary. Optional APIs stay
compileOnly. CustomNameplates and TAB stay independent plugins; pack diagnostics
and scoped glyph/shader behavior support coexistence. External gameplay plugins
own their state and integrations; Glyph contains no RPG-specific behavior.

Implementation packages remain under `online.libang.glyph`. The inherited public
contracts retain `kr.toxicity.hud.api` so existing BetterHud consumers link to the
same live managers, players, callbacks, and Bukkit events. `Glyph` extends
`BetterHud`; both singleton entrypoints share one instance. This avoids copying
state or adding adapters to render and packet paths. Paper provides the BetterHud
plugin dependency identity. New typed-state and effect capabilities retain Glyph's
namespace; no NMS types enter the typed-state API. Gson is shared with the platform
and BetterCommand retains its original names because they appear in inherited
public method descriptors; private libraries remain relocated. API compatibility
is checked against `UPSTREAM_BASE` in CI.

## Modern extensions

`LayoutGroup` compiles ordered children once. Absolute positioning remains the
default. Rows use measured pixel widths, gaps, padding and justification; column
Y positions and stack padding are baked into font ascents at pack build time.
Columns retain reserved cell heights when children hide. Runtime vertical text
reflow beyond these compiled bounds would require another glyph/font variant.

Dynamic image patterns compile a fixed candidate table into HUD and popup fonts.
Directory declarations load a library with one configuration entry. Missing
identifiers use a configured fallback with bounded diagnostics. Nine-slice assets
are resized at pack time, with up to 128 named size variants per declaration;
selecting a variant changes the measured width used by rows.

`glyph-transport-paper` owns the named NMS boss-event codec, Netty interceptor and
per-field sent state. The server adapter only obtains the connection and provide
unrelated version-specific services. Velocity has its own named packet adapter
and immutable partial-update state. Both track complete external bars in insertion
order, promote them between reserved/overflow slots, acknowledge consumed writes,
restore originals when removed, and resize reserved lines after configuration
reload. Paper/Velocity connection lifecycle and restoration still need live tests.

Paper resource requests retain other packs and use a stable Glyph pack identity,
so changing a hash updates Glyph's entry rather than accumulating it. Keep shared
shaders/fonts in one compiler: pack stacking alone cannot resolve those collisions.
CraftEngine handoff follows BetterHud's original async cache event: reload Glyph
and register the returned build ZIP or directory directly. CraftEngine controls
external resource merging; Glyph's own pack compiler validates its own inputs.

The optional minimap (`GLYPH_MINIMAP.md`) is split the same way. `glyph-core` owns its definitions, settings, pack
files, `glyph:minimap` shader extension, commands and API; it registers through the public extension registry and
Glyph's own pack tasks, like an external consumer. `glyph-paper` supplies the runtime behind `MinimapPlatform`:
terrain sampling, the shared tile cache, packet-only carriers and per-player sessions. The manager hands a
configuration to the runtime only after a successful pack build; while disabled nothing is registered or started.

The existing glyph/font renderer remains the current backend. Future official
3D/depth rendering can use a separate backend behind the transport boundary;
there is no speculative 3D NMS implementation.
