# Glyph 2.0 acceptance test

Acceptance testing of the `dev` branch before release, December 2026. Nothing here has been merged, deployed or
published.

## Kinds of evidence

| Kind | What it shows | What it does not show |
|---|---|---|
| **Automated** | `./gradlew test build` (213 tests, 1 skipped, 0 failed). `tools/api/verify_compatibility.py` builds the distributed command tree with Brigadier, parses every minimap command form, and checks the original BetterHud binary API (68 types, 459 member descriptors). | Rendering |
| **Offline shader compilation** | ShaderC compiles and reflects the composed 26.3 shaders (`MinimapPackTest`, `tools/shaders`). | That a driver draws them correctly. The OpenGL fault below passed this check. |
| **Software-rendered client** | An unmodified Minecraft Java Edition 26.3 client (official jar, sha1 checked against Mojang's manifest) on Xvfb, using Mesa 25.2.8 llvmpipe: Vulkan 1.4 (lavapipe) and OpenGL 4.5 core. The client was driven with xdotool and judged by screenshots and logs. | Real GPU drivers |
| **Real GPU** | None | Everything on hardware drivers is untested |

Every in-game result below is software-rendered.

## Rig

- **Server:** Paper 26.3 build 273, offline mode, localhost, a flat world. Leaf could not be downloaded here; see
  Untested.
- **Plugins:** the Glyph Paper jar built from `dev`, plus a test-only helper plugin that mounts a pig on the player
  and calls `GlyphAPI` post effects. TunaCan's `tunacan-portrait-demo-26.3` was built unchanged from TunaCan `c6118de`,
  except one argument to suit its current API. CraftEngine 26.11 was added for the merge test.
- **Client:** `options.txt` and `servers.dat` were the only changes. The pack was accepted through the normal
  server-pack prompt, from Glyph's self-host and then from CraftEngine's host.
- **Test world:** a pattern 160 blocks around the origin, with lines every 8 blocks, markers every 32, a red
  quadrant, and a lime 3×3 at the origin.
- **Comparator:** reproduces the shader's mapping and classifies every minimap pixel against the projected pattern.
  Its sensitivity was checked: the true position scores 100%, and positions off by under a block score 62–87%.
- The rig lives outside the repository. Building Glyph needs no Minecraft installation.

## Results

**Minimap**

Scores are the percentage of minimap pixels that match the reference projection (about 6,000–19,000 per check).

| Check | Vulkan | OpenGL |
|---|---|---|
| Top-right placement and size at 1280×720 with GUI 2 | 100% | 100% |
| North-up at several positions, including negative x and z | 100% | 100%, after the fix below |
| Player-relative rotation, yaw 0 / 37 / 90 / −130 | 100% | 100% (37, −130) |
| Zoom levels | 100% (1, 2, 3) | 100% (0, 1, 2) |
| Walking and sprinting: every captured frame fitted to a sub-block position | 100% per frame; 13 and 15 distinct sub-block phases | 99.0–99.4% per frame (residual: test waypoints left at the edge); 12 and 11 phases |
| Waypoint markers: five icons within 9 px of their projected positions; the far one clamped on its bearing; identical re-puts send 0 updates | ✓ | ✓ |
| Per-player `off`/`on` from the console, and `toggle` from chat by the player | ✓ | ✓ |
| Re-creation after marker changes, and `repair` | ✓ | ✓ |
| Teleport 4,000 blocks and back; kill and respawn; Overworld → End → Overworld; reconnect; server restart | 100% after each | — |
| Sneaking (pitch −90/0/90); F5 behind and in front; swimming underwater | visible; 100% where measurable | — |
| Riding a pig, sprinting 37 blocks with the passenger guard; five ±3,000 teleports | 100%; visible after every teleport | — |
| Terrain: block break shown after 1.6 s; `/fill` revalidated in 17.9 s and 29.7 s (30 s period); 0 compute errors and 0 worker-full events | ✓ | — |
| Resolutions and GUI scales: 1280×720 GUI 4, 1920×1080 GUI 2, 1024×768 GUI 1, 1600×600 GUI 3 | 100% each | — |
| Second definition (`circle`, bottom-left, custom marker sheet) and `use`; definitions switched back | 97.6% (chat covers part of it); markers clamp to the rim | — |
| `/glyph reload` of config and definitions; client F3+T resource reload | 100%, back 9 s after F3+T | — |
| Disabled: no minimap threads; after a runtime disable, the worker pools are gone, frame 0, shader extension not registered; re-enabling restores 100% | ✓ | — |

**Existing features**

| Check | Vulkan | OpenGL |
|---|---|---|
| HUD bars and the compass alongside the minimap; vanilla boss bar pushes the compass down | ✓ | HUD bars and compass ✓; boss bar not repeated |
| Vanilla chat text, inventory screens and tooltips | ✓ | — |
| Post effects through `GlyphAPI` (creeper, invert, clear) apply to the world and minimap; HUD unaffected | ✓ | — |
| Entity health popup with the minimap | ✓ | — |
| TunaCan: equipment portrait through the original BetterHud shader-tag API (`addTagSupplier`), composed with `glyph:minimap` | Full-body skin with iron helmet, diamond chestplate, gold leggings, leather boots, diamond sword and shield; GPU auto-rotation; minimap still 100% | ✓, from the CraftEngine pack, with rotation |
| CraftEngine 26.11: final pack built by CraftEngine with Glyph merged and TunaCan's Rhea content | Glyph reports "12 of 12 composed shader file(s) intact"; minimap 100%; HUD, compass, CraftEngine items and the TunaCan portrait render from the one pack | minimap 100%; portrait ✓ |
| Vanilla underwater darkening | unchanged | — |

**Defects found and fixed**

- **The minimap was wrong on OpenGL.** GLSL leaves `%` undefined for negative operands, and Mesa's OpenGL path takes
  the remainder of the unsigned value. Every negative-z terrain row was drawn 16 cells off. Vulkan and the x axis
  were unaffected, and offline compilation passed.
  - Fixed in `825b95c`.
  - The test evaluates the shipped helpers under truncated, floored and unsigned `%`; it fails on the old code.
- **Two command forms could not be typed.** BetterCommand arguments are single unquoted words, so
  `unwaypoint <players> *` and comma-separated `bench` values could not be entered.
  - Fixed in `367e5a9`: no name clears all waypoints, and `bench 25_30_256_0` takes `_`-separated values.
  - The command-registration compatibility check now parses every minimap form.
- Two smaller changes:
  - Terrain worker threads are named `Glyph-minimap-terrain-N` (`64e13c2`).
  - Placement notes were added (see below).

## Known issues and notes

- **Hand and chat overlap.** The minimap is drawn with the world, so the first-person hand covers a bottom-right map
  and chat covers a bottom-left one. This is documented in `default_minimap.yml` and `GLYPH_MINIMAP.md`.
- **RCON gets no output from `/glyph`.** RCON's sender is neither a console nor a player, so the command does
  nothing over RCON. This predates 2.0 and was not changed.
- **CraftEngine startup race.** If `/ce reload` runs while CraftEngine's startup cache event is still being answered,
  Glyph replies "still on reload" and that one build lacks Glyph's files. Running `/ce reload` again fixes it. This is
  inherited from BetterHud's integration.
- **TunaCan-side observations.** TunaCan was not modified.
  - Mesa reports `param_4/param_5 used uninitialized` warnings for TunaCan's `teMesh` snippet on OpenGL. These are
    warnings only.
  - The portrait demo's `PortraitDemo.java` still calls `RheaSessions.issue` with three arguments.
  - The equipment catalog (`equipment-index.json`) is not committed. It must be generated before armour shows.
- **OpenGL under Xvfb.** The client's OpenGL backend needs an sRGB-capable visual, and Xvfb's GLX offers none. The
  client then falls back to Vulkan. `SDL_VIDEO_FORCE_EGL=1` gets OpenGL running.

## Untested

Nothing below is claimed to work.

- Any real GPU or vendor driver: NVIDIA, AMD, Intel, Apple. The OpenGL defect shows that drivers differ.
- Windows and macOS clients.
- Leaf 26.3: the Leaf download API returned 502, and its GitHub release assets were blocked from the test
  environment.
- CustomNameplates: not on Modrinth or Hangar, and GitHub releases were blocked.
- Velocity proxy deployments.
- Folia, which Glyph 2.0 does not support.
- Essential and other client mods or renderers, such as Sodium-like replacements and shader packs.
- 26.1 and 26.2 clients against this build.
- OpenGL checks not repeated (dashes above): lifecycle, terrain updates, resolutions, definitions and reloads, post effects, popups, boss bars, inventory.
- Online-mode authentication and a public or remote pack host.
- Many concurrent players, and long sessions.

## Install and migrate

1. Use Java 25 and Paper (or Leaf) 26.3.
2. Stop the server. Replace BetterHud, or an older Glyph, with `Glyph-paper-<version>.jar`.
3. Moving from BetterHud: keep its configuration and follow `GLYPH_MIGRATION.md` (namespace, permissions,
   commands, pack ID).
4. Start the server. Glyph builds its pack and serves it through its own host, or through CraftEngine when
   `merge-with-external-resources: true`. With CraftEngine, run `/ce reload all` once the server is idle.
5. Optional minimap: set `enabled: true` in `plugins/Glyph/minimap.yml` and run `/glyph reload`. Clients receive the
   new pack. Grant `glyph.minimap.command` for players' own controls. See `GLYPH_MINIMAP.md`.
6. Do not run the standalone DongwonMinimap plugin together with the built-in minimap. Glyph refuses to start its
   minimap if it is present.
7. Plugins using the BetterHud API, such as TunaCan, need no changes. Regenerate the pack after they register shader
   tags.
