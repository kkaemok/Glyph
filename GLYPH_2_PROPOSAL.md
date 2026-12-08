# Glyph 2.0: architecture audit and proposal

Status: **approved 2026-12-08**, with the decisions recorded in section 13. Implementation proceeds in phases on
`claude/modest-franklin-1sno79`. Phase 0 results are in `GLYPH_PHASE0_FINDINGS.md`; where they refine this proposal,
the findings take precedence.

## 0. Scope and evidence

| Source | Revision | Access |
| --- | --- | --- |
| Glyph | `00c532f` (this branch) | Full source, history, existing `GLYPH_*.md` investigations |
| BetterHud upstream `dev` | `3ec73fba` (2026-10-22); Glyph base `e6e835ec` | Source and history; issues and PRs #518–#545 read from the web |
| DongwonMinimap | `da4e1f5` (0.1.0) | Source, docs, Phase 0/1 reports, benchmark CSV, shared spec draft 0.1 |
| Shared shader spec | `DongwonMinimap/docs/research/phase0-shader-compat-spec.md` (draft 0.1) and `docs/SHADER-CONTRACT.md` | Read |
| TunaCan (incl. player/equipment portrait, Rhea UI) | `c6118de` | Source and docs |
| Rhea | Pinned in TunaCan `vendor/rhea` (`358281ed`) | Read via TunaCan |
| **Folio** | `kkaemok/Folio` contains only a one-line README | **Not inspectable.** No Folio claim in this document is source-backed |
| CustomNameplates, CraftEngine | Not cloned. Prior Glyph audits (`GLYPH_EXTERNAL_BOSSBARS.md`, `GLYPH_PACK_COMPATIBILITY.md`) reused, not repeated | Partial |

Evidence labels used below: **source** (read in code), **measured** (a recorded measurement, with who measured it),
**doc** (a project document's claim that was not re-verified), **inferred** (reasoning, not verified).
Prior investigations were reused rather than repeated: the API compatibility verifier, the 26.2 binding fix, the
26.3 `Globals` specialisation, the 97.1 overlay fix, the popup lifecycle fix and the CraftEngine rollback.

## 1. Summary

1. **Do not rewrite.** BetterHud's renderer (layout id encoded in glyph Y position, compiled per-layout `switch`,
   bossbar carrier, external bar interception) is proven and Glyph's fork work on it is mostly sound. Most of the
   accumulated awkwardness is concentrated in three places: the **shader extension mechanism**, the **pack
   contribution model**, and **dead platform compatibility code**.
2. **The shader extension mechanism is the root cause of most cross-project workarounds.** TunaCan and
   DongwonMinimap each reimplemented, by convention and documentation, what the composer should provide:
   version gating, varying allocation, marker reservation, ordering, fog exemption, uniform requirements and
   unregistration (§3.1). Replace text-tag insertion with a structured compositor, keeping the old API as an adapter.
3. **Platform:** target **Paper and Leaf 26.3.x servers only**, one NMS module, Java 25 and Kotlin. Keep Velocity.
   Remove about 500 lines of dead Folia and Spigot compatibility code (≈250 per NMS module). The 26.1/26.2 *client* shader backends are
   a separate decision (§4).
4. **Minimap:** keep DongwonMinimap a **standalone plugin**. Glyph provides a typed extension and pack-contribution
   API, so the minimap stops depending on `merge-other-folders`, reflection proxies, stub includes and contract
   conventions (§7). Its verified pipeline is untouched.
5. **Performance:** no measured Glyph bottleneck exists yet. Two source-identified candidates must be measured before
   anything changes: the JSON component round trip in the Paper codec, and the fact that the full HUD render runs on the
   player's tick thread (§8).

## 2. Current weaknesses and their causes

| # | Weakness | Underlying cause | Evidence |
| --- | --- | --- | --- |
| W1 | Extensions are spliced into GLSL as raw lines at two tags (`GenerateOtherDefinedMethod`, `GenerateOtherMainMethod`) | BetterHud's tag preprocessor was designed for Glyph's own constants, not third-party code | `ShaderManagerImpl.kt:28,177-231`; templates `shader/26.3/text.vsh:43,133`, `text.fsh:26,56` |
| W2 | The line preprocessor mutates extension code | It strips everything after the last `//` on each template line, and deletes every double space in extension lines (so `int  x` becomes `intx`) | `ShaderManagerImpl.kt:213,225` (source) |
| W3 | Any non-empty extension forces the full `Globals` environment into every variant | Extensions cannot declare requirements, so Glyph assumes the worst | `ShaderFeatures.kt:12`, `ShaderManagerImpl.kt:188-196`. This re-exposes the Essential/Vulkan failure fixed in `bc5ff67` whenever TunaCan or the minimap is installed (minimap Phase 0 report, item 6) |
| W4 | Extensions are emitted into all overlays (26.1, 26.2, 26.3) and cannot see the target version | Suppliers receive no context | TunaCan gates its whole snippet on `#ifdef VULKAN` as a 26.3 proxy (`dialog-player-preview.md`). The minimap ships empty stub includes in the base pack so older overlays compile nothing (`SHADER-CONTRACT.md`) |
| W5 | Varying locations and marker colours are allocated by hand in a document | No allocator or registry | Spec §3 and §5. Locations used: 0–3 Glyph, 4–8 minimap, 10–13 TunaCan, out of a 16-location budget |
| W6 | Emission order equals registration order, and an early `return` starves later snippets | Concatenation into one `main` | Spec §4 rule 3. The minimap rewrote its snippet to modify `pos` instead of returning (Phase 1) |
| W7 | Fog is applied after the main hook. World overlays inherit underwater fog | No post-fog stage | Minimap sets both fog distances to −10⁶ for its vertices (`DESIGN.md` "Fog") |
| W8 | Suppliers cannot be removed. Consumers keep inert suppliers behind atomic flags | API has `addTagSupplier` only | `GlyphHook.kt`, `RheaBetterHudPortraitBridge.kt` |
| W9 | Both consumers register through identical reflection and `java.lang.reflect.Proxy` code | No stable, compile-time API artifact for extensions | `GlyphHook.kt:26-70`, `RheaBetterHudPortraitBridge.kt:36-71`. Both create the proxy in Glyph's class loader (`MinimapPlugin.kt:247`, `RheaBetterHudPortraitBridge.kt:19,54`), so Glyph cannot tell which plugin registered a supplier |
| W10 | Plugins contribute assets only through the operator-configured `merge-other-folders` | Pack generation is a global mutable task map filled as a side effect of manager reloads | `PackGenerator.kt:13,105`. The minimap writes its pack in `onLoad` to win the race against Glyph's asynchronous build (`MinimapPlugin.kt:73-80`) |
| W11 | A merged sub-pack's `pack.mcmeta` description replaces Glyph's | `Pack.plus` keeps `other.description` | `PackMeta.kt:140`. Observed by the minimap (`LIMITATIONS.md`); cosmetic |
| W12 | Two NMS modules with identical source | Version split predates verification that 26.1–26.3 share these internals | `diff nms/v26_R1/... nms/v26_R2/...` differs only in package and version constant. `v26_R2` already serves 26.2 and 26.3 (`BukkitBootstrapImpl.kt:168-171`) |
| W13 | Dead compatibility code | Inherited from BetterHud's Spigot/Folia support | `getFoliaAdaptedPlayer/Entity` (≈105 lines in each `NMSImpl`, plus ≈150 lines of `entity/*` views per module) has **no caller** (the `.adapt` extension in `Entities.kt` is unused). `createAdaptedFieldGetter`'s Spigot reflection branch is unreachable (`isPaper()` is constant `true`, `BukkitBootstrapImpl.kt:158`). The legacy template keeps `SHADER_VERSION < 1/2` paths and `checkElement` for ≤1.20.4/Forge, although the legacy backend always sets version 3 (`text.vsh:13-22,52-58,100-104`; `ShaderBackend.kt`) |
| W14 | Commands are injected into the server Brigadier dispatcher directly and re-registered on every data-pack reload | Inherited | `NMSImpl.kt:89`, `handleReloadCommand` |

What is **not** a weakness, despite appearing complex. Each has a documented, verified purpose:
the stock-template hash upgrade (`ShaderTemplateStore`), explicit minor format bounds (CraftEngine normalisation),
removal of legacy fixed attribute locations (26.2 binding corruption), per-key popup publication (async races), deferred
player task start (construction NPE), the frame sampling identity key (#266 and the popup iterator), and Velocity ownership
scoping. These are retained.

## 3. Shader and rendering findings across projects

### 3.1 What each external renderer had to build itself

| Concern | TunaCan portrait/equipment | DongwonMinimap | Glyph-provided today |
| --- | --- | --- | --- |
| Version targeting | `#ifdef VULKAN` | Stub includes in base pack | None |
| Varyings | Hard-coded 10–13 | Hard-coded 4–8 | None |
| Claiming vertices | Vertex colour (R 13/14/15, G pattern) + 64×64 texture, and catalog texel magic `84,67,69`/`84,67,80` in ≥2048 textures | Map-palette header magic in row 0, sprite magic `233,17,201`; vertex colour carries marker position | Glyph claims by Y-bit encoding (`pos.y >= ui.y`, `HEIGHT_BIT`/`MAX_BIT`) and `HideExp` by colour |
| `Sampler0` in vertex | Unguarded, under `IS_GUI` | Guarded `DW_SAMPLER0_DECLARED`, under `!IS_GUI` | Not declared in vertex |
| `Globals` | Redeclares the block inside an include guard | `#include <minecraft:globals.glsl>` in world variants only | Forced on for all variants once any extension exists (W3) |
| Output | Writes `fragColor` and re-implements `OIT_ALPHA_ONLY`, then `return`s | Replaces `color` and leaves discard, fog and OIT to the template | — |
| Fog | GUI only, not affected | Overrides fog distances | None |
| Unregister | Atomic flag, empty tag | Atomic flag, empty tag | None |

Pipeline split (source): TunaCan's portrait is **GUI text** (`IS_GUI`, dialog body); the minimap is **world text**
(`!IS_GUI`, packet-only item-frame map carriers and text displays repositioned to screen space); Glyph's HUD is **GUI text**
(bossbar title). Rhea itself has no shader; it relies on bitmap fonts in a private PUA range in its own font namespace,
so it does not collide with Glyph's fonts.

### 3.2 Conclusions

* A **centralised compositor is justified by existing practice**, not speculation: two production consumers already
  depend on the conventions it would enforce, and the shared spec itself proposes "a pack build should fail when two
  contributors claim the same location, signature or namespace" (spec §9).
* BetterHud's own rendering path (Y-bit layout ids, `#CreateLayout` switch, `ShaderFeatures` specialisation) does **not**
  need to change. The compositor wraps it.
* Composition only works for files whose **single owner is Glyph**. It cannot fix a second plugin that ships its own
  `minecraft:shaders/core/text.*` through CraftEngine (last pack wins, spec §1). Whether current CustomNameplates 26.3
  ships core text shaders was **not verified**: investigate before claiming CNP compatibility (§11).

## 4. Platform modernisation

### 4.1 Recommended support matrix

| Axis | Recommendation | Reason |
| --- | --- | --- |
| Server | **Paper 26.3.x and Leaf 26.3.x** | Production runs Leaf 26.3. The 26.3 Paper post-effect API exists. One paperweight bundle and one NMS module. Dropping 26.1/26.2 servers removes only version dispatch, because the NMS code is already identical (W12) |
| Server, future | 26.4 when released, via the same module if internals are unchanged; split only on demonstrated divergence | Upstream sync policy already says so |
| Client: full support | Resource format **97.x (26.3)**: HUD and structured extensions | All extension consumers are 26.3-only (spec header; TunaCan protocol 777) |
| Client: 26.1/26.2 overlays | **Decision needed (D1).** Recommended: keep frozen for 2.0 (HUD only, no structured extensions, legacy tag suppliers still emitted as today); remove in 2.1 unless ViaVersion traffic from older clients is confirmed | They carry real fixes (`00c532f` binding fix) and cost little while frozen. Extension support there would double compositor testing for no known consumer |
| Java / Kotlin | Java 25 toolchain, Kotlin 2.4.x; public API stays Java | Already in place (`standard-conventions.gradle.kts:10`). The ABI verifier compiles Java API sources |
| Fabric / NeoForge | Stay removed | Already removed. Reintroduction would be a separate platform module |
| Folia | **Decision needed (D2).** Recommended: stop declaring `foliaSupported: true` (`glyph-paper/build.gradle.kts:61`) unless Folia is a real target | Leaf is not Folia. The minimap explicitly does not support Folia. Entity-scheduler code stays correct regardless |
| Velocity | **Keep** `glyph-velocity` unchanged in 2.0 | It provides real behaviour: opt-in proxy HUD ownership per backend and proxy bossbar transport |
| Bedrock adapters | Keep (20 lines) | No cost |

### 4.2 Platform changes

* Merge `nms/v26_R1` and `nms/v26_R2` into one `glyph-nms` module built against 26.3. Fold `glyph-transport-paper`
  into it only if it simplifies the build. It currently exists so the two NMS modules can share the transport.
* Delete the Folia `CraftPlayer`/`CraftEntity` views and the `.adapt` extension. Keep `NMS.getFoliaAdapted*` in the
  public API (ABI) as deprecated identity functions.
* Delete `createAdaptedFieldGetter`/`unsafeHandle`/`IS_PAPER`. Read `gameProfile` and `connection` directly
  (paperweight, Mojang names).
* Delete dead legacy-template branches (W13). This changes stock template bytes, so add the current stock hashes to
  `ShaderTemplateStore` so unmodified installs upgrade and customised ones stay untouched.
* **Investigate** (not committed): registering through Paper's `LifecycleEvents.COMMANDS` instead of the raw dispatcher
  (W14). BetterCommand builds nodes for Minecraft's `CommandSourceStack`, while Paper's registrar uses Paper's own
  source type. The adapter cost must be checked before replacing a working mechanism.
* Classloader complexity is already gone (no URL injection). Nothing further is needed there.

## 5. Unified rendering architecture

### 5.1 Layers

```
                 configuration (BetterHud YAML, unchanged)
                               │
  layout compiler ── fonts/images/glyph tables ──┐        external plugins
       │                                         │   (minimap, TunaCan, …)
  HudShader set (#CreateLayout cases)            │            │ ShaderExtension / PackContribution
       └──────────────┐                          │            │
                ShaderCompositor  ◀── ShaderBackend(26.1 | 26.2 | 26.3)
                      │  per overlay × variant: core text.vsh/.fsh, source map, diagnostics
                      ▼
                PackBuild (owned contributions) ──▶ CompiledPack ──▶ ZIP / folder / CraftEngine handoff
runtime: render loop ─▶ HudRenderCache ─▶ BossBar transport (Paper/Velocity)   PostEffects (Paper 26.3 API)
```

Unchanged: the render loop, layouts, popups and compasses, typed state, transports and the post-effect wrapper.
New: `ShaderCompositor`, `PackBuild` contributions and a typed extension API. The compositor and backends live in a new
pure-JVM module `glyph-shader` (no Bukkit, no NMS). It is unit-tested with golden files and exercised by the existing
ShaderC and native-link tools. This is the only new module with a demonstrated testing benefit.

### 5.2 Model / player renderers

The two existing external renderers (TunaCan portrait and equipment, the minimap) are exactly "external model and player
renderers": they encode data in glyph, sprite or map textures and vertex colour, then reconstruct geometry in shaders.
Glyph should not own their geometry or data protocols. It should own **composition**: stages, ownership, budgets and
diagnostics. A server-side "model renderer API" with geometry types would be a speculative abstraction with no consumer
today, so it is **not proposed**.

## 6. Shader extension architecture

### 6.1 API (sketch, `online.libang.glyph.api.shader`, Java)

```java
ShaderExtensionHandle handle = GlyphAPI.inst().shaders().register(
    ShaderExtension.builder(Key.key("dongwon_minimap", "map"))
        .backends(ShaderBackends.from(MinecraftClient.V26_3))     // emitted only into matching overlays
        .variants(TextVariant.WORLD)                              // compositor emits the #if guards
        .requires(UniformBlock.GLOBALS)                           // per variant; no global FULL fallback
        .requiresVertexSampler0()                                 // declared once by the compositor
        .varying("mmA", GlslType.IVEC4, Interpolation.FLAT)       // allocated, or pinned during migration
        .marker(Marker.textureTexel(rgb(233,17,201), Texel.SPRITE_ORIGIN, Texel.at(15,0)))
        .fog(FogPolicy.EXEMPT_CLAIMED)                            // replaces the −10⁶ distance trick
        .stage(Stage.VERTEX_DECLARATIONS, include("dongwon_minimap:vsh_defs.glsl"))
        .stage(Stage.VERTEX_CLAIM,        include("dongwon_minimap:vsh_claim.glsl"))   // returns bool
        .stage(Stage.VERTEX_TRANSFORM,    include("dongwon_minimap:vsh_main.glsl"))    // claimed vertices only
        .stage(Stage.FRAGMENT_DECLARATIONS, include("dongwon_minimap:fsh_defs.glsl"))
        .stage(Stage.FRAGMENT_SHADE,      include("dongwon_minimap:fsh_main.glsl"))    // claimed fragments only
        .order(ExtensionOrder.after(Key.key("tunacan", "portrait")))
        .build());
handle.close();   // removal; next pack build omits it (answers W8)
```

The API ships in `glyph-api`, so consumers can depend on it with `compileOnly` and stop using reflection proxies (W9).

### 6.2 Generated structure (per backend and variant)

```glsl
// vertex main, generated
int glyphOwner = 0;                            // flat varying, allocated by the compositor
#if <ext A variant guard>                      // claim pass: deterministic order
if (glyphOwner == 0 && dwmm_map_claim()) glyphOwner = 1;
#endif
... BetterHud/Glyph HUD transform (unchanged; Glyph's own Y-bit HUD claim is evaluated before extension claims) ...
switch (glyphOwner) { case 1: dwmm_map_transform(pos, vertexColor); break; ... }
fog distances  (skipped for owners with FogPolicy.EXEMPT_CLAIMED)
texCoord0 = UV0; gl_Position = ProjMat * ModelViewMat * vec4(pos, 1.0);

// fragment main, generated
vec4 color = texColor * vertexColor * ColorModulator;
switch (glyphOwner) { case 1: color = dwmm_map_shade(color); break; ... }
discard / OIT / fog: once, by the template, according to each owner's declared policy
```

| Requirement | Mechanism | Replaces |
| --- | --- | --- |
| Explicit stages | `VERTEX_DECLARATIONS`, `VERTEX_CLAIM`, `VERTEX_TRANSFORM`, `FRAGMENT_DECLARATIONS`, `FRAGMENT_SHADE`, plus the `LEGACY_DEFINED`/`LEGACY_MAIN` positions | Two raw tags; "defaults first" and "never return" conventions (spec §4 rules 1, 3) |
| Deterministic order | Topological sort on declared `after`/`before`, then by extension key. Legacy suppliers keep registration order (they cannot be attributed, W9) | Registration-order dependence |
| Resource ownership | Each extension's includes must be in its own namespace and present in the composed pack. Only the compositor may produce `minecraft:shaders/core/*`; any other contribution there is a conflict | Spec §1–2 by convention |
| Varying allocation | Allocated after the backend's reserved locations. Same declaration emitted in both stages. Explicit `layout(location)` only on backends that need it (26.3); name-bound on 26.1/26.2, consistent with `00c532f`. The 16-location budget is enforced. `pin(n)` keeps 4–8 and 10–13 stable while consumers migrate | Hand-maintained table (W5) |
| Marker reservation | Declared claims by channel (vertex colour range with a texture constraint, texture texel signature, Y-bit range), checked pairwise for overlap at registration. Glyph's own claims are registered too | Spec §5 by convention |
| Conflict detection | Registration-time validation. A failing extension is **excluded with a diagnostic**; the HUD and other extensions still build | Silent breakage or late client errors |
| Requirements | Per-extension, per-variant `Globals`/`Sampler0`/fog include needs feed `ShaderFeatures` | W3 FULL fallback |
| Diagnostics | (1) Structural checks on server: stage names, prefix rule for file-scope symbols (token scan), budget, markers, backend match. (2) A source map `build/glyph-shader-map.json` (generated line → extension and snippet line) and `/glyph shader explain <stage> <line>` for client logs. (3) `/glyph shader export` writes every composed variant for the existing offline ShaderC and native-link tools. Shipping ShaderC natives in the server jar is **not** proposed | None today |

**Unverified premise to check in Phase 0:** how the 26.3 client's GLSL preprocessor reports line numbers after include
expansion. That determines whether `#line` directives or an offset table is needed for (2).

### 6.3 Preserving BetterHud's pipeline

* `#CreateConstant`, `#CreateLayout`, `HideExp` and `ShaderFeatures` stay as they are. The compositor fills the existing
  templates through new anchors (`#GlyphClaim`, `#GlyphTransform`, `#GlyphShade`) added next to the existing tags.
* `ShaderManager.addTagSupplier` remains, as a **legacy adapter**. Its lines are emitted exactly where they are today,
  into all backends, with the current FULL-environment behaviour. **Today's TunaCan and minimap builds therefore keep working
  unmodified.** The adapter also stops W2's mutation of extension lines: extension text is copied verbatim; only
  template lines are preprocessed.
* User-customised templates (preserved by `ShaderTemplateStore`) that lack the new anchors fall back to legacy-only
  composition for that backend, with a warning that names the missing anchors. No silent break.
* Version-specific adapters are `ShaderBackend` implementations. Each owns its template, attribute binding mode,
  available includes and uniform blocks, OIT handling and the reserved varying range. The existing
  `Shader26LegacyBackend`/`Shader263Backend` split already follows this shape.

### 6.4 Post effects

Keep the current Paper 26.3 `postEffects(player)` wrapper. Add only ownership: post-effect ids must be namespaced
by their contributor, and `minecraft:end_of_frame` and vanilla chains are never contributed (spec §7). Glyph does not
compose post chains. There is no consumer and no evidence that composition is feasible.

## 7. Resource pack generation

### 7.1 Proposed model

| Step | Change | Keeps |
| --- | --- | --- |
| Collection | `PackBuild` object passed through reload; managers and plugins add `Contribution(owner, path, bytes, policy)` | Origin-labelled conflicts (`CompiledPack.Builder`) |
| Plugin contributions | `PackContributor` API: a plugin registers a supplier called during each build. This replaces `merge-other-folders` for plugins and removes the minimap's `onLoad` race (W10). `merge-other-folders` stays for operator folders | Operator merging |
| Policies | `EXCLUSIVE` (default; differing bytes fail), `IDENTICAL_OK`. JSON merge kinds only where an existing consumer needs them (candidate: `atlases/*.json` source lists; verify before adding) | No speculative merge engine |
| Shaders | Compositor output is a contribution owned by `glyph:shader-compositor`, exclusive on core shader paths | Template store and stock upgrades |
| Metadata | Glyph owns `pack.mcmeta`. Overlays merge as today; Glyph's description wins (W11) | 97.1 minor-format logic |
| Output | Unchanged: deterministic ZIP/folder, path+bytes hash, verified output cache | `PackOutput`, `CompiledPack` |
| CraftEngine | Unchanged: original BetterHud async cache-event handoff (user decision, `GLYPH_PACK_COMPATIBILITY.md`) | Prior decision |

### 7.2 Compatibility notes per ecosystem

* **CraftEngine:** CraftEngine still merges external packs. Glyph's guarantee covers only what passes through Glyph.
  An optional *read-only* check of CraftEngine's final pack for a foreign `minecraft:shaders/core/text.*` is listed as
  decision D4. It must not reintroduce the filtering and texture-owner layer that was removed at your request.
* **CustomNameplates:** no CNP-specific code (current policy). Shader coexistence depends on the CNP 26.3 investigation (§11).
* **TunaCan / Rhea:** Rhea assets are namespaced (`tunacan_rhea`) and go through CraftEngine, not Glyph. Only the portrait
  shader touches Glyph. TunaCan should look up Glyph by API class rather than the plugin name `BetterHud`
  (`provides` resolves it today, but that path was never exercised with TunaCan running; minimap Phase 0, item 8).
* **OpenGL and Vulkan:** according to TunaCan's research doc, 26.3 compiles through ShaderC with a Vulkan target on both backends, which is why `VULKAN` is defined on OpenGL too (doc; its tooling verified ShaderC's builtin, not the client path). The compositor
  must keep exact per-variant uniform contracts (W3), because Vulkan exposes incomplete third-party GUI passes
  (Essential). OpenGL with hardware drivers is **untested** for both external renderers.

## 8. Performance

### 8.1 Existing measurements (not Glyph production benchmarks)

* Glyph primitive harness (`GLYPH_PERFORMANCE.md`): static state path 23–75 ns per instance frame and zero allocation;
  changing values 324–852 ns and about 0.8–1 KB. State and cache objects only, not players.
* DongwonMinimap synthetic bench (`docs/bench`, 4 vCPU, Paper 26.3): 200 viewers, cold zoom 3, about 1 ms main-thread time
  per tick and 4.6 KiB/s per viewer; warm, about 0.4 ms and 1 KiB/s. This belongs to the minimap and is **not** affected
  by Glyph 2.0.
* Upstream PR #545 (open, third-party measurement, 40 simulated players, Paper 26.3): removing the JSON round trip
  and double encoding reduced `HudPlayerImpl.update` from 35.6 s to 5.9 s in their profile. This is not a Glyph
  measurement, and Glyph already skips unchanged frames (`HudRenderCache`), which #545 also adds.

### 8.2 Source-identified candidates (measure first)

| Candidate | Evidence | Proposed measurement |
| --- | --- | --- |
| Adventure→NMS conversion through Gson JSON for every changed HUD frame, and NMS→Adventure for external bar names during reconciliation | `BossBarPacketCodec.kt:13,15`; `BossBarHudTransport.kt:168` | Extend `profileCore` with a codec case (JSON vs Paper's direct bridge), checking component equality round-trips. Adopt only with equal output |
| The whole render (placeholders, layout, component building, compaction) runs on the player's entity scheduler, which is the tick thread | `HudPlayerBukkit.kt:45`; upstream ran it async with the Folia views | spark/JFR on Leaf 26.3 at 1/50/100 players with a representative HUD. Split "sample on owner thread, compose async" only if the tick share is material. This is a correctness-sensitive change |
| Component tree rebuilt every tick even when output is suppressed; dependency caching is opt-in | `HudPlayerImpl.kt:121-160` | Same profile, comparing static and changing HUDs |
| Shader cost: every world-text vertex runs the minimap probe (4 corners × 5 texel fetches); GUI 64×64 and ≥2048 textures run TunaCan probes | Minimap Phase 0 report item 3: noise exceeded any effect on a software renderer | One hardware-GPU frame-time run (already on the minimap's checklist). The compositor's claim pass can gate probes on a shared `textureSize` check, but no benefit is claimed without that run |

Not worth benchmarking: pack generation (reload-time only, in-memory, already de-duplicated by the fork audit),
scheduler wrappers, popup lifecycle, Velocity ownership.

## 9. Minimap integration strategy

**Recommendation: remain a standalone plugin, integrated through the typed API. Do not make it a native Glyph module.**

| Factor | Standalone + API | Native module |
| --- | --- | --- |
| Shared runtime state with HUD | None needed. The minimap owns carriers, terrain cache, composer pool and netty guard | Would couple main-thread terrain snapshots and carrier lifecycle to Glyph reloads |
| Verified optimisations (GPU scrolling, ring buffer, shared tile cache, dual carriers, bounded workers) | Untouched | At risk during a move |
| Standalone mode (`VanillaShaderPatcher`) | Kept for servers without Glyph | Lost or duplicated |
| Release cadence | Independent | Tied to Glyph |
| What Glyph must provide | Extension API (§6), `PackContributor` (§7), extension handles, pinned varyings 4–8, screen-slot reservation diagnostics | Same, plus everything else |

Concrete migration for the minimap (in its repository, separately approved):
`GlyphHook` reflection → `compileOnly` Glyph API; `MM_HOST_GLYPH` main → `VERTEX_CLAIM`/`VERTEX_TRANSFORM`/`FRAGMENT_SHADE`;
−10⁶ fog trick → `FogPolicy.EXEMPT_CLAIMED`; stub base includes → `backends(26.3)`; `merge-other-folders` and the
`onLoad` pre-write → `PackContributor`; atomic `active` flag → `handle.close()`. A screen-slot reservation
(top-right 0.285·H, spec §6) lets Glyph warn when a configured layout overlaps it. Diagnostic only.

**Underwater overlay (optional research).** The minimap is world geometry. Vanilla's `underwater.png` overlay is drawn
after the world by the `block_screen_effect` pipeline (minimap Phase 1 report), so it covers the minimap. Options:
1. Keep it (current 0.1.0 decision).
2. Mask the overlay inside the minimap rectangle. The rectangle is computable from `ScreenSize` and the generated layout
   constants. This is narrow **only if** the 26.3 screen-effect pipeline is distinguishable in its shader (its own shader
   file or a define). First step: read 26.3 `RenderPipelines` for that pipeline's shader and defines. If it shares
   `position_tex_color` with every GUI draw and has no define, reject this option as a broad override.
3. Move the minimap to the GUI pass. No known GUI-pass carrier for dynamic map textures: text object contents cover
   sprites and player heads, as used by TunaCan. **Not feasible without new evidence.**
Not a release requirement. Only option 2's first step is proposed.

## 10. Component classification

| Component | Class | Note |
| --- | --- | --- |
| Layout/text/image/head renderers, layout id Y-bit encoding, `#CreateLayout` | Retain | Core BetterHud technique |
| Popups, compasses, `PopupGroupLifecycle` | Retain | Concurrency fix verified by tests |
| `RenderFrame` sampling, `HudRenderCache`, typed state, dependency cache | Retain | |
| Flow layouts, dynamic image tables, nine-slice | Retain | |
| `BossBarSlotPlan`, `BossBarStateTracker`, `ExternalBossBarText`, Paper and Velocity transports | Retain | Event-loop ownership is correct. Codec: refactor after measurement |
| BetterHud API (`kr.toxicity.hud.api`), shared singleton, ABI verifier | Retain | CI guarantee; extend for the new API |
| `CompiledPack`, `PackMeta` minor formats, `PackOutput` | Retain | Fix description precedence (W11) |
| CraftEngine handoff | Retain | Prior user decision |
| `ShaderTemplateStore` stock upgrade | Retain | Add new stock hashes |
| `tools/shaders` (ShaderC, native link check), `tools/api`, `tools/packs` | Retain and extend | Run against composed variants |
| Velocity module and ownership scope | Retain | Later: shared state-transition model (fork audit) |
| `ShaderManagerImpl` | Replace | `ShaderCompositor` in `glyph-shader`; legacy adapter keeps the API |
| `ShaderFeatures` | Refactor | Per-variant requirements including extensions |
| `PackGenerator` global task map | Refactor | `PackBuild` + `PackContributor` |
| `nms/v26_R1` + `nms/v26_R2` | Refactor | One module |
| `BossBarPacketCodec` JSON bridge | Refactor (conditional) | Only with measured gain and equal output |
| Folia `CraftPlayer`/`CraftEntity` views, `.adapt`, `IS_PAPER`, Spigot field fallback | Remove | No callers or unreachable. Keep API method stubs |
| Legacy template `SHADER_VERSION < 2` and `checkElement` branches | Remove | Dead for all supported overlays |
| `foliaSupported: true` | Investigate (D2) | |
| 26.1/26.2 client overlays | Investigate (D1) | |
| Render thread placement | Investigate | Profile first |
| Raw dispatcher command registration | Investigate | BetterCommand vs Paper registrar |
| CNP 26.3 shader coexistence | Investigate | Inspect CNP's generated pack |
| Folio | Investigate | Source unavailable |

## 11. Configuration and API migration

* **Configuration:** all BetterHud and Glyph YAML keys keep their meaning. No new mandatory keys. `merge-other-folders`
  stays. Plugins move to `PackContributor` at their own pace.
* **Shader templates:** stock templates upgrade by hash as today. Customised templates keep working in legacy-only mode
  with a warning (§6.3).
* **Public API:** `kr.toxicity.hud.api` is unchanged (ABI-verified). `ShaderManager.addTagSupplier` and `ShaderTag` are kept
  and deprecated, not removed, in 2.0. The new `online.libang.glyph.api.shader` and `api.pack` are additive.
* **Explicit breaking changes (proposed):**
  1. Server versions other than 26.3.x are refused at startup (if D1 and §4.1 are accepted).
  2. `NMS.getFoliaAdaptedPlayer/Entity` return their argument (no known caller).
  3. The composed pack's `pack.mcmeta` description is Glyph's, not the last merged folder's.
  4. Stock legacy templates lose dead branches (byte change; behaviour unchanged for supported formats).
  5. If D2 is accepted, the `folia-supported` flag is removed.
  Legacy tag suppliers keep today's emission into every overlay, so TunaCan and DongwonMinimap 0.1.0 need no change to
  keep working.

## 12. Implementation phases

| Phase | Content | Exit gate |
| --- | --- | --- |
| 0. Decisions and baselines | D1–D5. Leaf 26.3 spark profile with HUD at 1/50/100 players. CNP 26.3 pack inspection. 26.3 preprocessor line reporting and `block_screen_effect` pipeline read. One hardware-GPU run with minimap + TunaCan snippets | Recorded numbers and answers in `GLYPH_PERFORMANCE.md` |
| 1. Platform cleanup | One NMS module, dead code removal (§4.2), version gating | Full test suite, ABI verifier, 26.3 composed shader bytes **identical** to before, offline shader checks |
| 2. Compositor extraction | Move `ShaderManagerImpl` logic into `glyph-shader` with no behaviour change; legacy adapter; stop W2 mutation | Golden tests: identical output for no extension, and for TunaCan and minimap 0.1.0 snippets as fixtures (use their sources only with your permission), apart from the documented W2 fix |
| 3. Structured extensions v1 | Stages, owner varying, allocation and pinning, markers, requirements, backend targeting, handles, diagnostics, source map, export command | ShaderC + native-link checks for every variant; Essential/Vulkan profile without `Globals` when no extension needs it; minimap and TunaCan prototypes in their repos (separately approved) |
| 4. Pack contributions | `PackBuild`, `PackContributor`, description fix | Deterministic hash tests; minimap without `merge-other-folders` |
| 5. Measured performance | Codec bridge; render-thread split only if Phase 0 shows material tick cost | Before/after numbers under the Phase 0 protocol |
| 6. Optional | Underwater masking (if Phase 0 shows a distinct pipeline); CraftEngine final-pack audit (if D4); 26.1/26.2 overlay removal (if D1) | Per item |

Live validation (Leaf + real OpenGL and Vulkan clients + CraftEngine + CNP) remains required at phases 1, 3 and 4.
Offline checks do not certify client rendering.

## 13. Risks and unresolved decisions

**Risks**

* **Composed shader drift.** Any byte change in generated shaders can break user-customised templates or client drivers.
  Mitigation: golden tests, the legacy-only fallback, and identical-output gates in phases 1–2.
* **Varying budget.** 0–3 Glyph, 4–8 minimap and 10–13 TunaCan, plus one owner varying, uses 14 of 16 locations. A third
  renderer must pack data into existing vectors. Packing data into shared ivec4s is a later, measured option.
* **Untested environments.** OpenGL with hardware drivers, Leaf (minimap), Essential with extensions, and the TunaCan
  portrait drawn together with the minimap are all untested (minimap `LIMITATIONS.md`, TunaCan doc).
* **Legacy suppliers cannot be attributed** to plugins (W9). Their diagnostics can only name the registration index.
* **CraftEngine merging is outside Glyph's control.** Composition guarantees stop at Glyph's own pack.
* **Render-thread change** (if pursued) touches Folia and Paper thread-ownership correctness. It is gated on measurement.
* **ABI.** The new API must pass the same descriptor verification. The deprecated API must stay linkable.

**Decisions needed**

| Id | Question | Recommendation |
| --- | --- | --- |
| D1 | Keep 26.1/26.2 client overlays? | **Approved:** retained. No removal is scheduled |
| D2 | Keep declaring Folia support? | **Approved:** remove the declaration and genuinely unused Folia code |
| D3 | Server support beyond 26.3.x? | **Approved:** Paper and Leaf 26.3.x, Java 25. Velocity is kept |
| D4 | Read-only check of CraftEngine's final pack for foreign core text shaders? | **Approved:** optional and read-only. No filtering or modification |
| D5 | Adopt `docs/research/phase0-shader-compat-spec.md` as the normative spec, with Glyph enforcing it? | **Approved:** it is the foundation of the structured extension API. DongwonMinimap stays standalone |
