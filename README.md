# Glyph

A high-performance HUD engine for Paper and Velocity, based on BetterHud.

Glyph is an independent downstream fork of [BetterHud dev](https://github.com/toxicity188/BetterHud/tree/dev), with full Git history and MIT attribution preserved. Targets Java 25, Paper 26.1 through 26.4.1 and Velocity. Matching Mojang-mapped forks such as Leaf require independent verification. See [version coverage and verification limits](GLYPH_26_VALIDATION.md). Folia remains unsupported.

## Build

Open this directory as a Gradle project in IntelliJ IDEA and select a Java 25 Gradle JVM. Run `gradlew.bat build` on Windows or `./gradlew build` elsewhere. The wrapper supplies Gradle; any compatible Java 25 vendor works.

Paper and Velocity distributions are written to `build/libs` (`Glyph-paper` and `Glyph-velocity`). `pluginJar` and `velocityJar` build individual distributions. `test build` runs the full regression suite and builds both distributions; `:glyph-core:test` runs portable logic tests. First-time NMS setup downloads matching Paper development bundles and can take time.

Velocity HUD rendering is opt-in through `velocity-hud-servers` (empty by default).
Paper HUDs work independently. List backend names only when the proxy should own
their HUD; see [Velocity ownership settings](GLYPH_CONFIGURATION.md#velocity-hud-ownership).

Fabric and Minecraft 1.21 implementations are intentionally removed. Private libraries are bundled at build time. Glyph does not inject URLs into server classloaders, publish to BetterHud registries or report to BetterHud metrics IDs.

## Native state

Use `GlyphAPI.inst().playerManager.getHudPlayer(uuid)` to obtain a HUD player. Its `hudState` accepts immutable `HudValue.Number`, `Boolean`, `Text`, `RichText` and `Identifier` values. `setAll` publishes related values atomically.

Existing BetterHud integrations can use the original `kr.toxicity.hud.api` contracts. `BetterHudAPI.inst()` reaches Glyph's same live instance, and Paper provides the `BetterHud` dependency identity. Glyph's native entrypoints and extensions remain under `online.libang.glyph`. See [migration and compatibility scope](GLYPH_MIGRATION.md).

Patterns support `[state_number:health]`, `[state_boolean:alive]` and `[state:name]`. Text is escaped as literal MiniMessage content; RichText preserves an Adventure component. Existing placeholders remain supported and each source is sampled once per player/event during a render frame.

A layout can declare `dependencies: [health, alive]` to cache its rendered segment until those native inputs change. Declare **all** changing inputs. Leave this absent for legacy polling placeholders, player-following content and animations. An empty list declares a static layout. Force-update bypasses the cache. Unchanged final HUD output skips compaction, conversion and packets even with legacy polling.

## Screen effects

On Paper 26.3+ with a 26.3+ Java client, call `GlyphAPI.inst().postEffects(player)` on the player's owning thread. Use `add`, `remove`, `clear`, `set` and `values`. Check `supported()` on older platforms. Effects must exist in the client's pack; Glyph uses Paper's API without executing commands.

Conflicting pack assets, including `minecraft:end_of_frame`, require explicit resolution rather than silent overwrite.

## Layouts and images

Glyph adds rows with measured widths, compiled columns and stacks alongside
absolute layouts. Image directories can provide an entire selectable icon
library; dynamic patterns use bounded candidates and a fallback. Nine-slice
sources generate named size variants with fixed corners and tiled/stretched
edges. See [configuration examples](GLYPH_CONFIGURATION.md).

## Minimap

Glyph includes an optional terrain minimap for Paper 26.1 through 26.4.1, configured like compasses (`minimap.yml` and
the `minimaps` folder) and off by default. While off it adds nothing to the pack and uses no server resources. See
[the minimap guide](GLYPH_MINIMAP.md).

## Documentation

Use `/glyph` as the primary command. `/betterhud`, `/bh` and `/hud` are aliases
of the same command tree on Paper and Velocity. Non-OP users need `glyph` root
access and the relevant `glyph.*` subcommand permission; root access includes
`glyph.help` on Paper.

- [Upstream review and sync policy](GLYPH_UPSTREAM_NOTES.md)
- [Architecture](GLYPH_ARCHITECTURE.md)
- [Validation and profiling](GLYPH_PERFORMANCE.md)
- [Migration from BetterHud](GLYPH_MIGRATION.md)
- [Configuration extensions](GLYPH_CONFIGURATION.md)
- [External bossbar font and centering audit](GLYPH_EXTERNAL_BOSSBARS.md)
- [26.3 shared text shader and Essential compatibility](GLYPH_SHADER_COMPATIBILITY.md)
- [Shader extension API and legacy shader tags](GLYPH_SHADER_EXTENSIONS.md)
- [Resource pack contribution API](GLYPH_PACK_CONTRIBUTIONS.md)
- [Built-in minimap](GLYPH_MINIMAP.md)
- [Glyph 2.0 acceptance test: results, install and untested environments](GLYPH_2_ACCEPTANCE.md)
- [Glyph 2.0 proposal](GLYPH_2_PROPOSAL.md) and [Phase 0 findings](GLYPH_PHASE0_FINDINGS.md)
- [CraftEngine integration using BetterHud's original behavior](GLYPH_PACK_COMPATIBILITY.md)
- [Async popup lifecycle and Typewriter investigation](GLYPH_POPUP_LIFECYCLE.md)
- [Typewriter version comparison and reload recovery](GLYPH_TYPEWRITER_COMPARISON.md)
- [Fork maintainability audit](GLYPH_FORK_AUDIT.md)
- [Original requirements](GLYPH_REQUIREMENTS.md)

## Attribution

BetterHud was created by toxicity188 and its contributors. Glyph retains and extends their renderer, layouts, packs, head cache, integrations, popup/compass behavior and bossbar interception. See [LICENSE](LICENSE) and upstream history.
