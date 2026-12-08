# Shared text shader compatibility (26.3)

The reported issue is Essential menu buttons failing on Vulkan while Glyph's
HUD itself renders normally. OpenGL with shader packs was subsequently confirmed
working; no OpenGL HUD regression is established by this report.

## Evidence

The client's log reports `Missing uniform Globals (should be UNIFORM_BUFFER)`
from Essential's `UFontRenderer.render`, through its UI font renderer and overlay
texture baking. Inspection of the installed UniversalCraft 26.3 build 534 shows
that this pass binds projection, dynamic transforms, fog and textures, but omits
Globals. Its glyph draw path selects Minecraft's GUI text pipeline.

Minecraft 26.3's text pipeline allows Globals. Vanilla's text vertex shader does
not read that block, whereas Glyph's shared text shader referenced ScreenSize
and GameTime even for layouts that did not need either. Vulkan's compiled shader
retained the uniform block, exposing Essential's incomplete pass bindings.

The inspected pack downloaded on 2026-10-11 had no shader properties enabled and
no static scaling. It therefore had no functional need for Globals. BetterHud's
current upstream 26.3 shader also includes Globals; the uniform alone does not
establish a Glyph-specific difference from every BetterHud version.

## Implementation

ShaderFeatures aggregates shader property bits and static scaling from the
registered HUD layouts on each pack compilation. The 26.3 template uses those
compile-time constants to include only configured wave/rainbow branches and
ScreenSize calculations. Ordinary positioning, opacity, relative scaling,
server-driven image/timeline animation and text rendering require no Globals.
The normal text pipeline, font keys and external bossbar handling are unchanged.

Shader API tag extensions conservatively retained the complete uniform/effect
environment in 1.x. Since 2.0, that applies unchanged on 26.1/26.2; on 26.3 it is
kept only for legacy snippets that use Globals without visibly declaring it
(shader.yml `legacy-extension-environment`, see GLYPH_SHADER_EXTENSIONS.md).
Structured extensions declare their needs per variant and never select FULL. There is no Essential-name check, client-mod dependency, or disabling
of configured HUD effects. The user confirmed that this restored Essential's
buttons on Vulkan with the reported pack.

Existing pristine 26.3 templates are upgraded using the normalized SHA-256
fingerprints of the previously shipped stock revisions (including the pre-2.0
vertex and fragment templates, which lacked the compositor anchors). Both LF and CRLF
files qualify. Custom shader files, including stock files with user edits, are
preserved. For customized templates, port the conditional feature guards into
the customized shader before expecting the dependency removal.

## Glyph 2.0 composition (Phase 1)

Composed 26.3 outputs (ordinary HUD; TunaCan, DongwonMinimap and both legacy
snippets; a world-only structured extension; structured plus legacy) were
compiled with the client's exact ShaderC options and reflected with SPIRV-Cross
for GUI, grayscale GUI, world, see-through and OIT variants: 72/72 compile.
Globals appears only in: TunaCan's GUI fragment; the minimap's world,
see-through and OIT vertex; the structured extension's world and OIT vertex.
The ordinary HUD declares none. Before 2.0 either legacy consumer forced FULL,
adding Globals to the GUI vertex shader as well. Vertex outputs and fragment
inputs agree in every variant. Reproduce with `:glyph-core:test` (writes
`glyph-core/build/composed-shaders`) and `tools/shaders/ReflectVariants.java`.

DongwonMinimap's structured extension composed with TunaCan's legacy snippets
(`tunacan-minimap-structured`, includes from the minimap's 26.3 overlay) compiles
in the same six variants for both stages, 12/12, with matching interfaces. The
minimap adds Globals only to the world and OIT vertex variants; GUI and
see-through vertex variants get none of its code.

## Verification and limitations

Regression tests cover feature aggregation/removal, static and relative scaling,
API extension fallback, new template installation, stock LF/CRLF upgrade,
preservation of edited shaders and idempotent reloads.

The offline shader check now inspects SPIR-V block names, in addition to compiling
the text variants. Ordinary, wave, rainbow, tiny rainbow, combined effects,
static scaling and extension profiles each pass OpenGL and Vulkan compilation.
The ordinary profile declares no Globals. Required profiles retain it. The old
stock template fails the ordinary profile's absent-Globals assertion.

Full `test build` passed in 2m 28s: 93 tests, zero failures/errors. The actual
shader sources emitted by the shaded Paper distribution passed 392 OpenGL/Vulkan
compilation and uniform-contract checks. Stock template checks also passed 392
checks; the old stock template negative control failed all 28 vertex assertions
as expected. Both distribution archives passed integrity/metadata checks, and
the upstream-compiled BetterHud API consumer and command-tree checks passed.

Historical 2026-10-11 Paper JAR SHA-256:
`FE7FC6E581CB3F16399A9F05012FD7F2EAF181BCFB0D931052AE10ABFDB6560D`.

This removes Glyph's unnecessary uniform dependency for the reported pack. It
does not supply a client render-pass binding: Essential still needs to bind
Globals when a configured GPU effect, static scaling or shader extension requires
that block. Compilation checks do not replace a live Essential/Vulkan client test.

## Install

Replace the Paper plugin with `build/libs/Glyph-paper-0.1.0-SNAPSHOT.jar` and restart
the server. After Glyph rebuilds its pack, run `ce reload all` to distribute the
updated merged pack. Reconnect and accept the refreshed server resource pack,
then test Essential's pause menu and quick-access menu on Vulkan. CNP, dialogue
and CraftEngine resource/configuration files do not need rewriting.

## Reproduce shader contract checks

Supply the matching official client JAR and LWJGL ShaderC runtime/natives. For example:

```text
python tools/shaders/prepare_checks.py CLIENT.jar OUTPUT 26.3 --profile ordinary
java -cp CLASSES_AND_LWJGL_CP ValidateShaders OUTPUT false
```

Use `true` for the profiles that require Globals. ValidateShaders.java must first
be compiled against the LWJGL and ShaderC libraries. The check forces GLSL 450
for offline SPIR-V generation; it does not emulate the client's GL driver or
Essential's actual draw pass.

## 26.2 colored rectangles with a 26.1–26.3 merged pack (2026-10-18)

The inspected cached CraftEngine ZIP already declared `min_format: [84, 0]`
and `max_format: [97, 1]`. Its three Glyph overlays had the correct independent
ranges. A 26.2 client therefore selected the intended overlay. Widening the pack's
accepted range cannot repair a shader's interface with the client pipeline.

The legacy vertex template forced Position/Color/UV0/UV2 to slots 0/1/2/3.
That fits 26.1's text format but contradicts 26.2's formats:

| Pipeline | Client's ordered vertex attributes |
| --- | --- |
| 26.1 text | Position, Color, UV0, UV2 |
| 26.2 GUI / grayscale / see-through text | Position, UV0, Color |
| 26.2 world text | Position, UV0, UV2, Color |

Explicit GLSL locations override the client's `glBindAttribLocation` calls. The
shader could consequently consume texture coordinates or lightmap coordinates
as colors, and color data as texture coordinates. This explains why corruption
extended into ordinary chat, nametags and other text rather than only HUD glyphs.

The fix removes fixed legacy stage-interface locations, restoring binding by
name for 26.1/26.2. It leaves the explicit 26.3 interface and its Vulkan uniform
specialization intact. Both legacy shader stages use the same existing stock-only
upgrade mechanism; customized templates are preserved. CraftEngine registration,
pack bounds, overlay ranges and font/resource files are unchanged.

`tools/shaders/ValidateTextBindings.java` creates a hidden OpenGL 3.3 context and
links expanded Glyph shaders using vertex formats read from the matching official
Minecraft client. The old 26.2 shader reproduced 18 wrong bindings out of 26 checks.
The corrected shader passes all 26 checks on 26.2 and all 20 checks on 26.1. This
native linking check covers a gap in the previous ShaderC smoke test: automatically
mapped SPIR-V locations do not validate Minecraft's actual OpenGL bindings.

Portable regressions cover GUI/world/26.1 bindings, retention of the 26.3 interface,
stock legacy shader migration with LF/CRLF, preservation of customized templates,
and exclusive overlay selection for every supported client format. The 26.2 live
client screenshots must be retested after distributing the rebuilt pack.

The 2026-10-18 full `test build` passed: 100 tests, zero failures/errors. Both
distribution archives passed integrity/metadata checks. Runtime probes confirmed
stock migration and emitted shader interfaces in the shaded core, followed by all
46 native binding checks. Paper and Velocity package identical corrected shader
resources and core migration classes; the normalized 26.3 shader sources remain
unchanged. The 26.1/26.2 ShaderC checks also passed all 64 compilations.
The unchanged upstream-compiled BetterHud API consumer, binary descriptor checks
and distributed command-tree checks passed.

2026-10-18 Paper JAR SHA-256:
`6D3F78B6CDC2377CC157C244B7FFF3C878B3939152F78E45DC195EEDE0EA8353`.
