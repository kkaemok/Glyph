# Shader extensions (Glyph 2.0)

## 26.4 and 26.4.1

Format 104 uses `glyph_26_4` and separate editable templates in `shaders/26.4`. Existing custom
26.3 templates stay in their own folder. Port changes using the new stock files as the base.
The shared vertex source preserves locations 0–3. Vanilla now defines `AFFECTED_BY_FOG_AND_LIGHT`
for world text. In unlit passes Glyph supplies `IS_GUI` for legacy consumers. Vanilla no longer
distinguishes GUI and see-through with separate defines. GUI hooks can run in both unlit passes,
and SEE_THROUGH-only hooks cannot select a separate pass. Gate extensions that depend on the old
distinction with an explicit client list. Marker claims must still discriminate their own textures.
On 26.4 the fog anchor is inside `glyphWorldFog`. Exempt fragments still execute OIT accumulation.
Fullscreen post effects remain on Paper’s API. Glyph installs no fullscreen shader override.


Glyph owns `minecraft:shaders/core/text.*` and `rendertype_text.*`. Other plugins add behaviour to those shaders
through **structured extensions** (`online.libang.glyph.api.shader`). The older `ShaderManager.addTagSupplier`
path also remains and is unchanged. This document is the contract for both. It adopts the shared shader
compatibility spec (DongwonMinimap `docs/research/phase0-shader-compat-spec.md`, draft 0.1) as the basis of
the API. Glyph now validates the spec's reservations at registration time instead of leaving them as
conventions.

## Registering

```kotlin
// compileOnly("online.libang.glyph:Glyph-glyph-api:<version>") (or the glyph-api module/jar)
val handle = Glyph.getInstance().shaders().register(
    ShaderExtension.builder(Key.key("myplugin", "outline"))
        .symbolPrefixes("mo")                                  // every file-scope symbol, macro and varying
        .clients(ShaderClient.V26_3)                           // default: all four generations
        .variants(TextVariant.GUI)                             // default: GUI, WORLD and SEE_THROUGH
        .requires(ShaderRequirement.FRAGMENT_GLOBALS)          // emitted only for the variants above
        .varying(ShaderVarying("moEdge", GlslType.VEC2, Interpolation.SMOOTH, ShaderVarying.AUTO))
        .marker(MarkerClaim.vertexColor(15, 15, 200, 207, 0, 255))
        .stage(ShaderStage.VERTEX_CLAIM, ShaderSource.inline("    return mo_isMarked(Color);"))
        .stage(ShaderStage.VERTEX_DECLARATIONS, ShaderSource.include("myplugin:outline_vsh.glsl"))
        .stage(ShaderStage.VERTEX_TRANSFORM, ShaderSource.inline("    moEdge = UV0;"))
        .stage(ShaderStage.FRAGMENT_SHADE, ShaderSource.inline("    return mo_outline(color, moEdge);"))
        .build())
// later, e.g. on disable:
handle.close()
```

- Registration is thread-safe. Changes apply at the next pack build (`/glyph reload`), because client shaders
  are part of a resource pack.
- `register` throws `IllegalStateException` when the key is already registered, or when the extension conflicts
  with a registered one. Conflicts are:
  - overlapping symbol prefixes from different namespaces;
  - the same pinned location or varying name for a common client;
  - overlapping marker signatures for a common client and variant.
- `build()` throws `IllegalArgumentException` for structural errors. Examples: a claim without a marker, a
  transform without a claim, an include outside the extension's namespace, or an inline include of
  `globals.glsl`.
- Includes are resolved by the client from `assets/<namespace>/shaders/include/`. Ship them in your own
  namespace, preferably through a pack contribution (GLYPH_PACK_CONTRIBUTIONS.md), or through
  `merge-other-folders` or your own pack. Inline lines are inserted verbatim.
- Glyph validates an included declaration stage when it can read the include: from a pack contribution, a
  `merge-other-folders` entry or Glyph's own files. Contributions are collected once per build, before
  composition, so their includes are checked exactly as shipped. An include Glyph cannot read (your own pack)
  skips the symbol checks with an info message.

## Stages

Each extension's code is wrapped in `#if <its variant guard>`. Wrapper names are generated, so extensions never
collide on them.

| Stage | Inserted as | Runs |
| --- | --- | --- |
| `VERTEX_DECLARATIONS` | file scope of `text.vsh`, after Glyph's declarations | – |
| `VERTEX_CLAIM` | body of `bool glyph_claim_N()` | Vertices: after Glyph's HUD processing, in extension order. The first claim that returns `true` sets `glyphOwner` |
| `VERTEX_TRANSFORM` | body of `void glyph_transform_N(vec3 pos)` | Claimed vertices: at the end of `main`, after `vertexColor`, `texCoord0` and `gl_Position` are written. It may overwrite any output |
| `FRAGMENT_DECLARATIONS` | file scope of `text.fsh` | – |
| `FRAGMENT_SHADE` | body of `vec4 glyph_shade_N(vec4 color)` | Fragments of claimed vertices: before Glyph's discard, fog and order-independent-transparency handling. Must return the colour |

- `FogPolicy.EXEMPT_CLAIMED`: fragments of claimed world vertices skip fog. The fragment template's
  `#GlyphFragmentFog` anchor sits directly before fog is applied (on 26.3 inside `calculateFinalColor`, after
  order-independent-transparency handling); there an exempt owner's fragment returns its colour unfogged. Fog
  distances are not touched, so no negative-distance workaround is needed.
- `glyphOwner` is a flat varying. It is set to 0 at the start of `main`, so a legacy snippet that returns early
  never inherits an owner.

## Variants, requirements and Globals

`TextVariant.GUI` is `defined(IS_GUI)`. `SEE_THROUGH` is `defined(IS_SEE_THROUGH)`. `WORLD` is neither, and covers
world, polygon-offset and order-independent-transparency text.

On 26.3 and 26.4.x, every declared uniform block survives compilation and must be bound by the pass that draws the variant.
A block counts as declared even if nothing uses it (Phase 0, section 1). Essential's GUI font pass does not bind
`Globals`. Requirements are therefore emitted once per stage, guarded by the union of the requesting extensions'
variants:

| Requirement | 26.3/26.4.x | 26.1/26.2 |
| --- | --- | --- |
| `VERTEX_GLOBALS` | guarded `#include <minecraft:globals.glsl>` | already in the template |
| `FRAGMENT_GLOBALS` | guarded `#include <minecraft:globals.glsl>` | guarded `#moj_import <minecraft:globals.glsl>` |
| `VERTEX_SAMPLER0` | guarded `uniform sampler2D Sampler0` behind `DW_SAMPLER0_DECLARED` | already in the template; the guard macro is defined |

Structured extensions never switch Glyph to the FULL shader environment. A GUI-only extension therefore leaves
world variants untouched, and the reverse is also true.

## Varyings, markers, prefixes and ordering

- **Locations.**
  - 0–3 belong to vanilla and Glyph.
  - `glyphOwner` and automatic varyings are allocated from 15 downward, skipping pins and the locations legacy
    snippets declare. Glyph scans legacy snippets, and their includes where it can see them.
  - If a legacy include cannot be inspected, 4–8 and 10–13 (the spec ranges of the minimap and TunaCan) stay
    reserved.
  - 16 locations exist. An extension that does not fit is excluded with an error, and the rest still build.
  - On 26.1 and 26.2 varyings are name-bound, so no `layout(location)` is emitted.
- **Markers.** These are the inputs a claim recognises, as vertex-colour ranges or texture texel signatures. Glyph
  compares only signatures on the same channel. Known reservations from the spec are below. Register yours so
  conflicts fail at registration rather than corrupting rendering.
- **Prefixes.** File-scope symbols, macros and varyings must start with a declared prefix (case-insensitive).
  `gl…` is reserved for GLSL and Glyph.
  - A foreign symbol produces a warning.
  - A symbol that another namespace or a legacy snippet already declares excludes the later extension. That
    collision would be a certain compile failure.
- **Order.** Topological on `after` and `before` (unknown keys are ignored), with ties broken by key. Cycle
  members are excluded with an error. Legacy snippets always follow structured code at their tags.

| Contributor | Namespace | Prefixes | Varyings | Markers |
| --- | --- | --- | --- | --- |
| Glyph | `glyph` | `glyph`, `GLYPH_` | 0–3, `glyphOwner` | HUD layout id in the glyph Y position (not a colour marker) |
| DongwonMinimap | `dongwon_minimap` | `mm`, `MM_`, `DW_MM_` | 4–8 (structured, pinned; legacy with Glyph before 2.0) | texture signatures `233,17,201` (marker sprite) and `0,217,58` (map header digit A at texel 0,0); world variants only |
| TunaCan | `tunacan` | `tc`, `TC_` | 10–13 (legacy, Vulkan) | colours R=15 with G 160–167, R=13/14 with (G&224)=160; texture signatures `84,67,80` and `84,67,69` |
| Shared | – | `dw_`, `DW_` (e.g. `DW_SAMPLER0_DECLARED`) | 14–15 free | – |

## Diagnostics

- Every build logs excluded extensions and warnings. It writes each composed shader to
  `plugins/Glyph/.cache/shaders/<overlay>/text.{vsh,fsh}`, together with `shader-map.json`, which maps
  generated line ranges to their origin.
- On 26.3 and 26.4.x, inline code and legacy snippets are wrapped in `#line 1 "<origin>"` directives. A client error
  then reads, for example, `Couldn't parse GLSL: myplugin:outline/fragment_shade:1: error: …` or
  `legacy:GenerateOtherDefinedMethod:12: …`. Errors in an include name the include id.
- 26.1 and 26.2 do not accept named `#line`. For those, map a reported line with
  `/glyph shader explain 26.2 fragment 118`.
- `/glyph shader status` lists the extensions and the last build's diagnostics.
- `ShaderExtensionHandle.lastBuild()` tells the registering plugin what the last **completed** pack build (composed,
  compiled and written) did with its extension: the clients that received it, the targeted clients that did not, and
  Glyph's messages about it. A failed build publishes nothing, so the previous result stays; the result is empty until
  a build completes after registration. Read it from `Glyph.addReloadEndTask`:

  ```java
  glyph.addReloadEndTask(state -> handle.lastBuild().ifPresent(result -> {
      if (!result.fullyIncluded()) getLogger().warning("Outline shaders missing for " + result.excluded() + ": " + result.messages());
  }));
  ```
- `tools/shaders/ReflectVariants.java` compiles a composed shader with the 26.3 client's exact ShaderC
  options and shows which uniform blocks each variant declares.

## Legacy `addTagSupplier` (unchanged API)

`ShaderManager.addTagSupplier` and `ShaderTag` keep working with existing TunaCan and DongwonMinimap builds.

- Snippet lines are inserted **verbatim**, at the same tags and in the same order as before. Glyph 1.x deleted
  every double space in them and joined lines; 2.0 keeps them exactly.
- `LegacyEquivalenceTest` proves that the stock templates, with and without both consumers' snippets, compile
  to the same token stream as Glyph 1.x on every client.
- On 26.1 and 26.2, any legacy snippet still selects the FULL environment (all effect branches and Globals),
  exactly as before.
- On 26.3 and 26.4.x (shader.yml `legacy-extension-environment: auto`), FULL is kept only when a snippet references a
  Globals member or `uiScreen` and Glyph cannot see it declare or include `Globals`. That check covers the
  snippet and its includes, read from `merge-other-folders`, pack contributions and Glyph's own files. An
  include Glyph cannot see keeps FULL.
  - TunaCan (declares its own block) and DongwonMinimap (includes it outside GUI variants) no longer pull
    Globals into the GUI vertex shader.
  - `full` restores the 1.x behaviour.
- Migrating to the structured API is a separate, later phase for each consumer.

## Templates

The stock templates have four required anchors: `#GlyphDeclarations`, `#GlyphVertexBegin`, `#GlyphVertexEnd` and
`#GlyphFragmentShade`. The fragment templates also have the optional `#GlyphFragmentFog`, directly before world fog
is applied. Without it, `FogPolicy.EXEMPT_CLAIMED` has no effect for that client and the build reports a warning.

- Unmodified installed templates are upgraded automatically.
- A customised template keeps working as before. If it lacks an anchor, structured extensions are skipped for
  that client generation, with an error naming the missing anchors. Legacy snippets still apply.
- Add the anchors at the same positions as in the stock template to enable them.

## Built-in consumer

Glyph's minimap registers `glyph:minimap` through this API, with world variants, varyings and
`FogPolicy.EXEMPT_CLAIMED`, and ships its includes as ordinary pack tasks. It is a working example of an extension
that combines contributed includes, generated layout tables and build status (`GLYPH_MINIMAP.md`). The standalone
DongwonMinimap registers `dongwon_minimap:minimap`; Glyph keeps its own minimap off while that key is registered.

## Limits

- Composition is verified offline: ShaderC compilation and reflection of every 26.3 variant, and token
  equivalence with 1.x. Driver-level GL linking on 26.1/26.2, real GPUs and Essential's live pass have not been
  exercised. See the verification notes in `GLYPH_SHADER_COMPATIBILITY.md`.
- Two extensions claiming the same vertex are ordered: the first claim wins. Marker reservations exist to
  prevent that; channels Glyph cannot compare, such as a colour range against a texture signature, are not
  checked.
