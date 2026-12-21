# Stable 26.x validation

## Baseline

Started from dev aa12789c (main 00c532fb). CI run 48501660057 succeeded on that exact revision.
The acceptance record in GLYPH_2_ACCEPTANCE.md is historical. Its rig was outside the repository.
On this host, Java 25.0.5.1, Gradle 9.8.0, two CPUs, 8 GiB, Mesa 25.0.7 and Xvfb, the unmodified
26.3 client reached the OpenGL menu. The stock offline check passed 56/56 with
tools/shaders/prepare_checks.py and ValidateShaders. These do not establish in-world accuracy.

The baseline advertises LATEST as 26.2, has no overlay for 104.0 and opens minimap sessions without
a client capability check. Paper 26.1.2 has nextEntityId() and EntityType.ITEM_FRAME, whereas 26.2
and newer have nextEntityId(World) and EntityTypes.ITEM_FRAME. Startup failure after registering
listeners can leave the old tick task running. These are pre-existing issues.

## Repeatable workload

Run the built-in benchmark on a local flat Paper 26.3 build 277 world with seed 12345, simulation
distance 3, view distance 4, Java 25, -Xms800m -Xmx1550m -XX:ActiveProcessorCount=2. Enable the
minimap and run /glyph minimap bench N_8_32_0 for N = 10 (warmup), 1, 10, 50, 100 and 200,
waiting for the CSV row and ticket release each time. These are synthetic viewers.

For a separate deterministic CPU replay, compile tools/minimap/Replay.java against the distributed
Paper plugin and Paper's runtime libraries. Run with the same classpath and -Xms512m -Xmx512m
-XX:ActiveProcessorCount=2. Discard trial zero. The replay uses real MapViews, one shared synthetic
terrain cache, inline composition, periodic invalidations and jumps, and a counting sink. This isolates
the ring buffer. Its timings include composition, exclude world snapshots, network I/O and scheduling
and must not be reported as server MSPT.

## Contracts and compatibility

| Stable clients | Protocol | Format | Overlay | Vanilla pipeline | Representative server |
|---|---:|---:|---|---|---|
| 26.1, 26.1.1, 26.1.2 | 775 | 84.0 | glyph_26_1 | OpenGL, forward depth | Paper 26.1.2 build 74 |
| 26.2 | 776 | 88.0 | glyph_26_2 | OpenGL, reversed depth | Paper 26.2 build 135 |
| 26.3 | 777 | 97.1 | glyph_26_3 | ShaderC, wavelet OIT | Paper build 277 and Leaf build 40 |
| 26.4, 26.4.1 | 778, 779 | 104.0 | glyph_26_4 | ShaderC, depth-bin OIT | Paper 26.4.1 build 79 (alpha) |

Protocols and pack formats come from all seven Mojang release jars. Each overlay carries its own
minimap includes, generated from one source. The root font and marker textures are shared. The
26.1 configuration flips the map and marker depths together. The 26.4 vertex path keeps Position,
Color, UV0 and lit UV2 at 0–3, fog distances at 0–1 and colour/UV at 2–3. The unlit branch omits
world fog and lightmap bindings. See GLYPH_SHADER_EXTENSIONS.md for variant limits. Glyph uses
Paper’s post effect API only when both endpoints support it. Existing packs must contain the effect.

Paper 26.1.2 exposes entity constants on EntityType and a global nextEntityId(). Later versions
use EntityTypes and nextEntityId(World). The adapter binds these once, checks palette digits and
reads metadata ids from server accessors. The ordinary HUD uses Adventure descriptors shared by
4.26.1 and 5.2.0. Paper 26.4 command registration needs both upstreamDispatcher and serializable
argument wrappers for the suggestion tree. Test an actual command after startup. A build alone did
not detect the plain integer argument rejection. The older dispatch path uses getDispatcher().

## Reproducing the checks

Use Java 25, the wrapper and the same commands as Glyph CI. The optional boss bar conversion
microbenchmark is gated by -Dglyph.codecBench=true. To reproduce the composed checks after the tests,
use official client jars and a matching LWJGL classpath including native libraries. Compile
tools/shaders/ReflectVariants.java into a directory on CLASSPATH. Run the two Python tools from
the repository root. The legacy check requires moderngl and Mesa EGL.

    bash gradlew test build :glyph-paper-api:writeCompatibilityClasspath
    python3 tools/api/verify_compatibility.py
    python3 tools/shaders/link_legacy.py 26.1client.jar 26.1.1client.jar 26.1.2client.jar 26.2client.jar
    python3 tools/shaders/check_modern.py 26.3client.jar 26.4client.jar 26.4.1client.jar

The test-generated one- and three-definition packs with TunaCan fixtures linked on Mesa for
14 legacy combinations. ShaderC and SPIRV-Cross matched names and locations for 44 modern pairs,
including alpha-only and accumulation variants. These checks use the actual vanilla includes.
They cannot establish driver or mod compatibility. Compiling the raw 26.4 OIT subpass inputs as
OpenGL GLSL would exercise a different path from the client’s Vulkan-targeted ShaderC frontend.

## In-world verification

The test rig uses disposable offline, loopback-only servers, Xvfb and Mesa llvmpipe. The grid
uses white concrete, a red positive X/Z quadrant, black lines every eight blocks and a lime centre
at Y = -60. For the reference frame put the viewer at (0.5, -59, 0.5), facing south, zoom zero,
north up. At 960 × 540 the expected side is floor(0.26 × 540) = 140 pixels, with a 13 pixel margin.
The spacing is 8 × 140 / 88 = 12.727 pixels. Measure a horizontal row above the arrow. Use a
waypoint at (16, 8) for an independent check of direction and scale.

| Pairing | Observed in a stock client |
|---|---|
| 26.1.2 → Paper 74, GL | Stock HUD and compass, square with waypoint, circular second definition, reload off and on with a passenger |
| 26.2 → Paper 135, GL | Stock HUD, compass and map at GUI scale 1 |
| 26.3 → Velocity 4.4.1 → Paper 277, Vulkan | Pack prompt, HUD, map, sub-block offset and invert effect |
| 26.3 → Leaf 40, GL | CraftEngine 26.11 final pack, 16 of 16 composed files intact, TunaCan portrait snippets present, HUD and map visible |
| 26.4.1 → Paper 79, GL | Stock HUD and compass, zoom 0–3, rotation, waypoint, water, third person, teleport, dimension return, respawn, invert effect |
| 26.4.1 → ViaVersion 5.13.2 on Paper 26.2, Vulkan | Client 779 while Paper saw 776, HUD and map rendered |

All four generations produced 11 line centres at 960 × 540 with mean spacing 12.70 px and maximum
horizontal error 0.28 px or less. The 1024 × 640 Leaf frame measured 15.10 px against 15.09 expected,
maximum error under 0.37 px. The waypoint centre was within 0.17 px per axis on 26.1.2 and 26.4.1.
The measurements describe these frames only. The 26.2 and 26.4.1 live checks preceded the final
Adventure and session fixes. The final runtime was exercised on 26.1.2 and 26.3.

These are software rendering results. Patch releases 26.1, 26.1.1 and 26.4 have offline checks only.
The TunaCan shader snippets were registered by a test plugin. The complete consumer UI, physical
GPUs, modded clients, live Bedrock translation and production concurrency still need independent
testing. Use a backend-visible protocol and Bedrock provider. A proxy that hides these details
prevents reliable detection. CraftEngine 26.11 derives the final pack bounds from
`resource-pack.supported-version`. On 26.3 its default `min: server` and `max: latest` both select 97.1.
Even if all four overlays survive, that root range excludes the other three stable formats. Inspect
the final ZIP with Glyph after generation. This CraftEngine build only knows versions through 26.3.
Use a compatible assembler for a mixed fleet. The standalone Glyph ZIP was used with ViaVersion.

An additional 26.4.1 Vulkan pass on Paper 79 exercised the external boss bar, compass pointer,
invert effect and stock entity health popup. The popup uses the entity_attack trigger. Adding it
as a persistent object also requests an empty update each frame, which has no entity. Glyph now
retires that invalid iterator and leaves the player's registration and real trigger intact. Test
both /glyph popup add and an actual entity hit. The health text and portrait require the latter.

## Separate performance investigations

These follow-ups concern the Paper 26.3 build 277 synthetic workload with a counting sink.
It excludes network encoding and delivery. Neither finding establishes a new regression.

### 100-viewer latency tail

The three paired launches per build comparing aa12789c to feef18b5 gave a 127.38 → 122.56 µs
mean and 821.77 → 861.72 µs p99 per update tick. The separate reverse-order pair against 23e3ecd9
gave a 110.11 → 119.71 µs mean and 526.11 → 836.88 µs p99. Six candidate updates exceeded
1 ms. Four had no recorded context switch. The largest used 4.317 ms of thread CPU without an
overlapping recorded GC pause or long compilation. That sample cannot identify the responsible method.

Test whether rare on-CPU work clusters at a particular update stage. Capture stage timings and
CPU samples on slow ticks in a dedicated 100-viewer comparison, retaining allocation, GC, JIT
and context-switch data. Check reproducibility across JVMs before changing the update loop.

### Terrain cache key distribution

All eight recordings sampled reflection allocations on the composer under TerrainCache.Sampler.tile,
ConcurrentHashMap.TreeBin.find and comparableClassFor. The packed Long key hashes X XOR Z, so
equal-coordinate chunks share a hash of zero. The cache and update code matched across builds.
This shared worker-side observation does not explain server-thread tail latency.

Test the effect of key distribution with equal-size diagonal, axial and representative chunk traces
at a fixed hit rate. Measure tree-bin frequency, bytes per lookup and CPU per sample. Verify coordinate
round trips including negative extremes and check real-world prevalence before proposing a key change.
