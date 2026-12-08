# Glyph validation and performance

No Glyph production performance claim has been established. Upstream PR #475
reports allocation reductions; those numbers are not a Glyph benchmark.

## Build baseline

Unmodified upstream `e6e835ec`: attempted `gradlew.bat build --console=plain`
with installed Java 25 on Windows, including a separate detached validation
checkout. Its 1.21 R3/R4 paperweight setup failed; remaining legacy/Fabric setup
was stopped after those failures to release resources. A clean full upstream
baseline was **not established**. Logs are retained under `.validation` locally.

Glyph `gradlew.bat build --console=plain --max-workers=2`: passed on Java 25,
including both distributions, 34 core tests and the existing Paper and Velocity
compatibility checks (36 tests total, zero failures/errors/skips). The
26.1.2 adapter/transport and 26.3 modern adapter compile. The modern adapter also
compiled separately against `26.2.build.+` using quoted Gradle property
`'-PpaperModernVersion=26.2.build.+'`. This proves compilation, not live binary
compatibility for every patch release.

The final build completed in 5m 34s. Both distribution archives passed ZIP
integrity checks. Their bootstraps target Java 25, metadata identifies Glyph,
private libraries are relocated, MySQL's JDBC service is included, 26.3 templates
are bundled, and `META-INF/LICENSE-Glyph.txt` exactly matches the preserved MIT
license. No Fabric, 1.21 adapter or old BetterHud implementation classes remain
in either distribution. Logs and the local archive checker are under `.validation`.

## Pack-format merge regression (2026-10-04)

Client OpenGL/Vulkan logs and the downloaded CraftEngine pack confirmed Glyph
fonts/textures were present, but the `glyph_26_3` overlay had `max_format: [97,0]`
while the client used format 97.1. Minecraft's own 26.3 overlay codec selected no
Glyph overlay for that cached pack. This isolates a real metadata failure without
requiring a shader syntax error in the client log.

Glyph now emits explicit full upper bounds, including all minor versions of the
supported major, to survive CraftEngine's integer-to-array normalization. Parsing
also preserves Minecraft's different integer lower/upper semantics, modern
overlays without legacy `formats`, and component descriptions. Conflict checks
use both resource-format components; modern generated metadata omits obsolete
format fields. Root range intersections reject incompatible pack combinations.

The full build passed in 2m 34s: 43 core tests and Paper/Velocity compatibility
checks, 45 total with zero failures/errors/skips. Both jar archives passed checks.
`tools/packs/ValidatePackMetadata.java`, using the official client and libraries,
confirmed generated metadata activates exactly the expected overlay at 84.0,
88.0 and 97.1, excludes 98.0, and activates `glyph_26_3` after a round-trip through
CraftEngine 26.9.1's actual `Overlay` parser/serializer. The cached pack selected
`[]`; corrected metadata selected `[glyph_26_3]`. Regenerate the distributed pack
after installing the rebuilt jar. These codec checks do not certify visual
rendering on the user's client; a refreshed pack/client retest remains necessary.

Minecraft's [minor-format rules](https://www.minecraft.net/en-us/article/minecraft-snapshot-25w31a)
define integer upper bounds as every minor of that major;
[26.3 uses resource format 97.1](https://www.minecraft.net/en-us/article/minecraft-java-edition-26-3).

The user subsequently confirmed that HUDs appear with OpenGL after applying the
corrected pack. Vulkan retesting remains pending; this is not a visual result
observed by the build tooling.

## Original BetterHud API regression (2026-10-04)

The renamed API caused third-party event registration and popup resolution to
fail with missing `kr.toxicity.hud.api` classes. The inherited contracts now keep
their original names and back the live Glyph objects directly. Paper declares
the BetterHud dependency alias; native entrypoints share the original singleton.
Public Gson and BetterCommand type identities are preserved in distributed jars.

The full build and 45 existing tests passed with no failures/errors/skips.
Both archives passed integrity, attribution, metadata, Java 25 and relocation
checks. `tools/api/verify_compatibility.py` compiled the original API sources at
`UPSTREAM_BASE` independently of Glyph, then checked the actual shaded jars:

- Paper: 82 public types and 522 public/protected member descriptors preserved.
- Velocity: 68 public types and 459 member descriptors preserved.
- A consumer compiled only against the upstream API executed against the Paper
  jar, with upstream API classes absent from its runtime classpath. It verified
  shared singleton/bootstrap/managers, placeholder callbacks and mutable player
  variables, Gson method signatures, registered Bukkit popup listeners, player
  event identity, and popup updater call signatures.

These checks cover the pinned public API and run in CI. They do not establish
every historical BetterHud API, private implementation linkage, Typewriter's
full dialogue behavior on a live server, or Velocity's old plugin dependency ID.
See GLYPH_MIGRATION.md for the compatibility scope. Restart the server after
replacing the jar so existing consumers can register their events again.

## Reproducible profiling

### Player initialization regression (2026-10-04)

A reported Leaf 26.3 join failure exposed a base-constructor call into
`HudPlayerBukkit.scheduleOwned` before Kotlin assigned its `player` field. Two
regression tests reproduced the same null-owner stack through the real
`HudPlayerImpl` constructor before the fix. Task holders now defer creation;
injection starts tasks after platform fields, default objects and transport are
ready. Reload also starts tasks after rebuilding objects. A third test checks
that a failed scheduler restart cancels the previous task without leaking it.

`gradlew.bat :glyph-core:test build --console=plain --max-workers=2` passed in
1m 54s: 37 core tests plus Paper/Velocity compatibility checks, 39 total with
zero failures/errors/skips. Both distributions were rebuilt. The regression is
verified without a server; no live Leaf/client retest was performed here.

### Server profiling scenarios

Use the same Java/server/client versions, configs, hardware and warm-up for
BetterHud and Glyph. Save spark allocation/CPU profiles or JFR recordings.
Run each scenario repeatedly for 1, 20 and 100+ players where feasible:

| Scenario | Capture |
| --- | --- |
| Static HUD | component rebuilds, compact/conversion calls, packets, allocations |
| Changing native values | invalidated segments, unrelated segment reuse |
| Many legacy placeholders | evaluations per frame, CPU, sampled consistency |
| Animations/popups | frame correctness, allocations, lifecycle leaks |
| External bossbars | name/style/progress ordering, packets, buffer ownership |
| CraftEngine pack | generation time, hashes, collisions, reload count |
| Autosave | peak tick/IO time, staggering, DB contention |

Do not centralize tick tasks until both strategies are measured under equivalent
load. Server simulation cannot verify client shader correctness.

## Manual integration matrix

On Paper and Leaf 26.3.x (and 26.1.x/26.2 where still deployed; untested since
2.0), verify join,
quit, reconnect, reload, HUD toggle, popup expiry, compass, force-update,
dimension change and teleport while tasks run. Check vanilla Wither/Dragon bars,
TAB bars, multiple plugin bars, changing names/colors/progress and bar removal.
Test Velocity switches in both directions with backend HUD enabled.

OpenGL and Vulkan clients: verify vanilla text, world labels, inventory, TAB
bitmap logos, CraftEngine textures and CustomNameplates fonts alongside Glyph.
Check shader compilation logs. Test post-effect add/remove/set/clear on 26.3,
missing effect assets and conflicting `minecraft:end_of_frame` definitions.

CraftEngine: regenerate twice, compare pack hashes/assets, ensure no reload
loop, preserve external assets, test both ZIP and folder, switch output types,
delete an output file, rename an asset and reproduce collision diagnostics.

## Automated checks

Tests cover output equality/invalidation, frame sampling, typed-state and
dependency invalidation, layouts/geometry, pack paths/conflicts/hashing/output
recovery, safe MiniMessage names and shader-scale ordering. Record actual test
counts/build outcomes below; live checks remain unverified until performed.

## Recorded primitive profile (2026-10-03)

Command: `gradlew.bat :glyph-core:profileCore`. Windows, Intel Core i5-1340P,
Java 25.0.3, JFR profile settings. Each case warms up for 20,000 iterations and
measures 100,000 frames. Render lambdas are compiled once, matching segment
ownership. Allocation counters use the JVM ThreadMXBean. The resulting recording
is `glyph-core/build/core-profile.jfr`; its recorded run includes 448 execution
samples and 1,548 allocation samples over six seconds.

These are state/cache instances, **not connected Minecraft players**. Values
below measure actual `HudState`, `DependencyCache`, Adventure component creation
and `HudRenderCache` send decisions. They exclude Paper scheduling, real layout
rendering, plugins, network sends, JSON conversion and client work. One run under
shared build-machine load is a reproducible smoke profile, not a production or
BetterHud comparison. Timings varied between runs.

| Instances | Scenario | ns / instance frame | bytes / instance frame | Rebuilds | Send decisions |
| --- | --- | ---: | ---: | ---: | ---: |
| 1 | static | 75 | 0 | 0 | 0 |
| 1 | changing health | 852 | 995 | 100,000 | 100,000 |
| 20 | static | 25 | 0 | 0 | 0 |
| 20 | changing health | 356 | 821 | 2,000,000 | 2,000,000 |
| 100 | static | 23 | 0 | 0 | 0 |
| 100 | changing health | 324 | 821 | 10,000,000 | 10,000,000 |

The static path's reuse and zero steady-state allocation are established only
for this primitive harness. No server TPS or whole-renderer speed claim follows.
We retained per-player ticking and the existing JSON component bridge because
there is no equivalent live benchmark justifying a scheduling/bridge replacement.

## Bossbar component conversion (2026-12-08)

Each changed HUD frame is converted from Adventure to a native component, and external bar names the other way during
reconciliation. Both run on the player's Netty event loop, not on the tick thread. BetterHud converted through a JSON
string (Gson, then `CraftChatMessage`). Upstream PR #545 reported a large tick-time gain from removing that round trip,
measured on BetterHud with 40 simulated players. Glyph already skips unchanged frames, so only the conversion was
measured.

Command: `./gradlew :glyph-transport-paper:test -Dglyph.codecBench=true`. Linux container (shared vCPUs), JDK 25,
20,000 warm-up and 20,000 timed iterations, HUD-shaped frames with N glyph runs in per-element fonts. ns/op; the 26.3
row was run once against the 26.3 dev bundle.

| Classes | Children | JSON → native | Paper bridge → native | JSON → Adventure | Paper bridge → Adventure |
| --- | ---: | ---: | ---: | ---: | ---: |
| 26.1.2 | 10 | 22,292 | 19,226 | 30,493 | 18,729 |
| 26.1.2 | 50 | 104,959 | 71,706 | 149,637 | 93,068 |
| 26.1.2 | 200 | 405,084 | 297,375 | 598,980 | 332,688 |
| 26.3 | 10 | 21,832 | 18,156 | 31,391 | 25,631 |
| 26.3 | 50 | 135,838 | 104,130 | 141,016 | 85,565 |
| 26.3 | 200 | 398,472 | 289,048 | 568,890 | 336,097 |

Paper's bridge (`PaperAdventure.WRAPPER_AWARE_SERIALIZER`, `asAdventure`) is 14–32% faster to native and 18–44%
faster to Adventure. `BossBarCodecEquivalenceTest` shows equal output in both directions over a corpus of styles,
fonts, shadow colours, events, translatable, keybind, selector and score components, on both dev bundles. Glyph 2.0
uses the bridge. Paper's lazy `asVanilla` wrapper was not adopted: the transport compares names every frame, and the
wrapper's `equals` converts anyway. These are single-thread microbenchmarks on a noisy machine, not server
measurements. Netty CPU per player scales with frames that actually change.

Upstream PR #545 (open, unreviewed) makes three changes. Glyph's position on each:

* **JSON round trip.** #545 replaces it with a hand-written, text-only node copier that caches converted styles, and
  falls back to JSON for anything else. Glyph uses Paper's own bridge instead, which handles every component type
  and is proven equal above. The copier's larger reported gain comes from a BetterHud profile in which conversion
  ran on scheduler threads. In Glyph, conversion runs on the Netty event loop. A custom copier would be considered
  only if a live Leaf 26.3 profile shows conversion as a material share of Netty time.
* **Double encoding.** #545 stops encoding each bossbar packet into a scratch buffer just to read its UUID. Glyph's
  interceptor never encodes: it reads packets with `ClientboundBossEventPacket.dispatch` and bypasses its own sends
  with a flag (`BossBarInterceptor`, `BossBarHudTransport.send`).
* **Skipping unchanged frames.** #545 compares a 64-bit digest, so a hash collision can drop a real update. Glyph's
  `HudRenderCache` compares the built component with `equals` (since the fork began, `e05fdd0`).

## Offline shader checks

Used the official release client jars and their actual includes: resource format
84 for 26.1.2, 88 for 26.2, 97.1 for 26.3. LWJGL ShaderC 3.4.3 came from the 26.3
client manifest. `tools/shaders/prepare_checks.py` expands Minecraft imports and
Glyph compiler hooks with representative constants/layout IDs. The Java driver
compiles SPIR-V for OpenGL 4.5 and Vulkan 1.1, forces GLSL 450, and enables automatic
uniform binding/location mapping. These are explicit offline test settings;
they do not claim to reproduce every client compiler option.

- 26.1.2: 32 checks passed.
- 26.2: 32 checks passed.
- 26.3: 56 checks passed, including GUI, world, see-through, grayscale,
  experience-text hiding, OIT accumulation, depth and transmittance variants.

All 120 checks pass. Ordinary world-text lightmapping is preserved. Actual
shader linking, draw-time uniforms, visual isolation, driver behavior and GPU
correctness require OpenGL/Vulkan Minecraft clients. Offline shader success is
not a visual compatibility certificate.

### Glyph 2.0 rerun (2026-12-08)

Linux container, official 26.1.2, 26.2 and 26.3 client jars (SHA-1 checked against Mojang's manifest), LWJGL
ShaderC 3.4.3. `prepare_checks.py` now also strips the 2.0 `#Glyph*` anchors, which the compositor leaves empty when
no extension is registered.

| Client | Profile (Globals expected) | ShaderC (OpenGL + Vulkan) | Native GL bindings (Mesa llvmpipe 4.5 core, Xvfb) |
| --- | --- | --- | --- |
| 26.1 | ordinary (yes), all (yes) | 32 + 32 passed | 20 + 20 passed |
| 26.2 | ordinary (yes), all (yes) | 32 + 32 passed | 26 + 26 passed |
| 26.3 | ordinary (no), all (yes) | 56 + 56 passed | n/a (26.3 is checked with ReflectVariants, GLYPH_SHADER_COMPATIBILITY.md) |

The legacy vertex shaders always import `globals.glsl`, so their contract is "Globals declared". Mesa's software
renderer is not a hardware driver; this confirms linking and attribute binding, not rendering.

## Glyph 2.0 regression run (2026-12-08)

Branch `claude/modest-franklin-1sno79`, Linux container, JDK 25 (Gradle toolchain).

| Check | Result |
| --- | --- |
| `./gradlew clean build` (all modules) | Passed: 164 tests, 0 failures, 1 skipped (opt-in codec benchmark). Core 157, transport 5, Paper 1, Velocity 1 |
| Shader composition, registration, conflicts, uniform selection | `glyph-core` shader/compose suites, including Glyph 1.x token equivalence for stock, TunaCan (c6118de) and DongwonMinimap (da4e1f5) snippets on every client |
| Pack merging and contributions | `PackMetaTest`, `PackContributionTest`, `ExternalPackInspectionTest`, `PackCompilerTest` |
| BetterHud binary API (`tools/api/verify_compatibility.py`) | Paper 82 types / 522 descriptors and Velocity 68 / 459 preserved; upstream-compiled consumer and command tree OK |
| NMS member references (`tools/nms`) | All 14 resolve on 26.1.2 and 26.3 |
| Offline shaders | See the 2.0 rerun above (ShaderC 26.1–26.3, native GL bindings 26.1/26.2) and the 72/72 composed-variant reflection in GLYPH_SHADER_COMPATIBILITY.md |
| Bossbar codec | Equal to the JSON baseline on both dev bundles (`BossBarCodecEquivalenceTest`) |

## Validation still required

No live Paper/Leaf server with clients, Velocity network, CraftEngine,
CustomNameplates or TAB was available in this task. The matrix above remains
unexecuted. Production packet/allocation measurements at 1/20/100+ players,
reconnect/disable restoration and server switches must be performed before
advertising production support/performance.

Not verifiable in the 2.0 container and still required before a release:

* An unmodified 26.3 client (OpenGL and Vulkan, hardware GPU) rendering the HUD, with and without TunaCan and
  DongwonMinimap, and with Essential's GUI passes (the Globals contract is verified offline only).
* 26.1/26.2 clients through the retained overlays (offline linking passed; no live rendering).
* A Leaf 26.3 server: startup on the merged NMS module, command registration, bossbar interception, and a spark
  profile of the codec change under load. 26.1/26.2 servers start with a warning and are untested.
* CraftEngine regenerating its pack with `inspect-external-pack` (the inspection was tested on synthetic ZIP and folder
  packs only) and CustomNameplates alongside it.
* A plugin registering a pack contribution in a running server (the API is tested in isolation and through the
  minimap fixture).
