# Glyph 2.0 Phase 0 findings

Phase 0 resolved four uncertainties before the compositor work began. The
method was to decompile the 26.3 client (sha1 `e877b6a0…`) and run its exact
ShaderC options and SPIRV-Cross reflection with
`tools/shaders/ReflectVariants.java`. No GPU was used, and no client was
launched.

## 1. When a text variant requires Globals

Minecraft 26.3 compiles every core shader through renderpearl `GlslCompiler`
with LWJGL ShaderC, on both the OpenGL and the Vulkan backend. The options are:

- target env Vulkan 1.2;
- `auto_bind_uniforms`, without preserved bindings;
- debug info and `-O0`;
- `<ns:path>` includes resolved to `assets/<ns>/shaders/include/<path>`.

The client reflects uniforms with `spvc_compiler_create_shader_resources`.
Every text pipeline's layout permits Globals. The failure is the draw-time check
`FrontendRenderPass`: `Missing uniform Globals`. It fires when the compiled
module declares Globals and the caller's pass does not bind it, which is the
case for Essential's GUI font pass.

| Experiment | Result |
| --- | --- |
| Vanilla `text.vsh` and `text.fsh`, all variants | No Globals |
| `globals.glsl` included, never referenced | **Globals present** |
| Referenced only in `if (false)` or behind a runtime branch | Globals present |
| Referenced only in preprocessor-dead code, include kept | Globals present |

**Rule: at `-O0` glslang keeps every declared uniform block. A variant requires
Globals exactly when its preprocessed source declares the block, whether or not
the block is used.** Guards therefore have to stop the *include or declaration*
in each variant. Guarding only the uses is not enough.

glslang predefines `VULKAN` as `100` for this target, on both backends.
`#ifdef VULKAN` therefore means the 26.3 ShaderC path. Legacy 26.1 and 26.2
overlays, which the GL driver compiles, do not see it.

### Which variants declare Globals today

The generated Glyph 26.3 template was reflected for each variant and
configuration. All OIT fragment variants were checked; none declares Globals.
"GUI" means `IS_GUI`. "World" covers world text and OIT vertex.

| Configuration | GUI vsh | GUI fsh | World vsh | See-through vsh | Any fsh outside GUI |
| --- | --- | --- | --- | --- | --- |
| Ordinary (no wave/rainbow, no static scale) | – | – | – | – | – |
| Any GPU property or static scale (also undefined = FULL) | **Globals** | – | Globals | Globals | – |
| Legacy TunaCan snippets, ordinary Glyph | – | **Globals** | – | – | – |
| Legacy minimap snippets, ordinary Glyph | – | – | Globals | Globals | – |

Consequences for Phase 1:

- Each contributor's Globals requirement is already scoped by variant.
  - The minimap declares Globals only in `!IS_GUI` variants.
  - TunaCan declares it only in the GUI fragment.
- Today any registered extension switches Glyph to FULL
  (`ShaderFeatures.withExtensions`). That adds Globals to the **GUI vertex**
  variant even when the only extension is the minimap, which never touches GUI.
  This is exactly the "unnecessary Globals in unrelated GUI variants" defect.
- The compositor must compute Globals per `(stage, variant)` as the union of:
  - Glyph's own features (wave, rainbow, static scale, which are vertex-only);
  - structured extensions' declared requirements, restricted to their
    targeted variants.

  It must emit one guarded include per stage.
- Legacy snippets cannot declare requirements, so the adapter inspects them
  without rewriting them. The legacy `withExtensions → FULL` behaviour existed
  so that extensions could use `GameTime` and `ScreenSize` without declaring
  them.
  - Both known legacy consumers include or declare the block themselves under
    their own guards. E6 compiled both with Glyph in ordinary mode.
  - The adapter keeps FULL for a stage only when a legacy snippet references a
    Globals member and Glyph cannot see a declaration or include of the block in
    the snippet's own text or its resolvable includes. An include it cannot
    resolve counts as possibly needing Globals.
  - So unknown third-party snippets keep their old environment, and the two
    known consumers stop pulling Globals into unrelated GUI variants.

## 2. Compile diagnostics and line numbers

The client logs a failure as
`Couldn't compile pipeline (<pipeline>): ShaderCompileException: Couldn't parse GLSL: <shaderc message>`.
The ShaderC message format is `<source name>:<line>: error: '<token>' : <text>`.

| Case | Reported location |
| --- | --- |
| Error in the main shader | `minecraft:core/text:38` (the main source name is the shader id) |
| Error inside an include | `glyph:bad.glsl:2` (the include's id) |
| Missing include | `minecraft:core/text:3: '#include' : not found for header name: glyph:missing.glsl` |
| `#line 1000` before the error | `minecraft:core/text:1000` |
| `#line 7 "tunacan:portrait/vertex-main"` | `tunacan:portrait/vertex-main:7`, with or without `#extension GL_GOOGLE_cpp_style_line_directive` |

Consequences:

- On 26.3 the compositor can emit `#line N "<owner>/<stage>"` before each
  inserted block, then restore `#line M "minecraft:core/text"`. Client logs then
  name the contributing extension and its own line numbers.
- Named `#line` is valid only through ShaderC with includes enabled. It must
  **not** be emitted into the 26.1 and 26.2 overlays, where the GL driver
  compiles the text directly. There the source map (`glyph-shader-map.json`) is
  the only mapping.
- Missing-include errors report the including line. Legacy snippets that consist
  only of `#include` lines map naturally to their owner.

## 3. Underwater screen effect

`ScreenEffectRenderer` draws `textures/misc/underwater.png` through
`RenderTypes.blockScreenEffect`. That is the `BLOCK_SCREEN_EFFECT` pipeline, which
is `GUI_TEXTURED_SNIPPET` with the location changed. Its shader is
`core/position_tex_color`, with no define of its own. Fire uses the same path.

The overlay is indistinguishable from every other GUI-textured draw by shader
file, define or bind group. Masking it would mean overriding
`position_tex_color` for all GUI-textured rendering and guessing from vertex
colour or UV. That is a broad, fragile override, so it was **rejected**. The
underwater darkening remains an accepted cosmetic limitation, as agreed.

## 4. CustomNameplates on 26.3

Inspected at Xiao-MoMi/Custom-Nameplates `b2a67ca`, 2026-11-15:

- Shader generation is skipped when `minPackVersion() >= 21.4`.
  `minPackVersion` defaults to `SERVER_VERSION`, which `VersionHelper` encodes as
  `10000·major + 100·minor + patch`. On a 26.3 server that is `260300`, so
  **CNP generates no shaders**.
- Its bundled shaders target `rendertype_text.*` in overlays for formats 18–45.
  26.x clients have no `rendertype_text` core shader (the 26.3 client jar has
  none), so even a forced older `supported-version.min` is inert on a 26.3
  client.
- CNP's 1.21.4+ `pack.mcmeta` (format 46, supported 46–99) has a description
  "CustomNameplates". Merged as a sub-pack, it is subject to the same
  description-override defect as DongwonMinimap's pack (Phase 2).

Conclusion: on 26.3, CNP and Glyph do not interact at the shader level. The
remaining interactions are pack metadata, fonts and textures, and actionbar
capture. The compositor needs no CNP accommodation.

## External dependencies not available here

- No GPU, OpenGL driver or Vulkan device, and no live 26.3 client.
  - Driver-level GL linking of the 26.1 and 26.2 overlays is not reproduced.
  - Essential's actual draw pass is not exercised.
  - The final in-client HUD check needs a human tester. It is listed in the
    verification checklist.
- The OIT coefficient constants are computed at runtime. The probe used 8 and
  2, which affects only OIT accumulation array sizes, not uniform-block
  reflection.
- Maven Central returned 429 in this environment. Builds used a session-only
  Gradle init script that puts Paper's Central proxy first. No repository build
  file was changed.
- Baseline before Phase 1: `:glyph-core:test` passes 96 of 96.
