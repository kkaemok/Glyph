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
