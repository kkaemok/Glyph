# Built-in minimap

Glyph targets Paper 26.1 through 26.4.1 and matching Mojang-mapped forks. It is configured like compasses: runtime settings live in
`minimap.yml`, and the minimaps themselves are definitions in the `minimaps` folder. Players switch between
definitions at will. No other plugin is needed.

The minimap is **off by default**. While it is off, Glyph:
- adds no files to the resource pack;
- registers no shader extension;
- starts no tasks, listeners or threads;
- never touches players.

The renderer is the one verified in DongwonMinimap, moved into Glyph:
- two packet-only item-frame carriers;
- sub-block scrolling on the GPU;
- ring-buffer terrain with partial updates;
- a shared tile cache;
- bounded asynchronous sampling;
- passenger protection and teleport recovery;
- waypoints;
- fog exemption.

## Enabling

1. Set `enabled: true` in `minimap.yml`.
2. Run `/glyph reload`.

Glyph then does three things:
- adds the minimap's shader extension and pack files to its own pack;
- creates `minimaps/default_minimap.yml` if the folder has no definition;
- starts the runtime once the pack build succeeds.

A failed build leaves the previous state running. Setting `enabled: false` and reloading stops the runtime and removes
the extension and files.

The minimap stays off, with a warning, in these cases:
- the server lacks the required packet, entity metadata or map palette contract, or no overlay includes the extension,
- the server is Folia;
- the server is the Velocity proxy, which has no worlds to map;
- the standalone DongwonMinimap plugin is installed. Both use the same entity data, so only one may run.

Glyph chooses the server adapter separately from the Java rendering contract. ViaVersion on the backend
supplies the original protocol. Otherwise Glyph uses Paper’s handshake. With translation only on a proxy
the backend can see the translated version instead. Run ViaVersion on the backend for reliable detection.
Keep Geyser or Floodgate visible there for Bedrock identification. Unknown protocols, identified Bedrock
players and clients whose overlay rejected the extension receive no sessions or carrier packets.

In the default pack wait mode a self-hosted ZIP requires a successful client status. The grace period
applies to packs supplied outside Glyph where the client may already have loaded one during configuration.
In `any` mode Glyph waits for all observed play-phase requests. An external pack must report
`ACCEPTED` or `DOWNLOADED` before success. A self-hosted ZIP also requires Glyph's own success.
A failure blocks carriers until that same pack UUID is retried and loads successfully. A discarded
replacement may leave an already applied pack usable. A discard cannot clear a failure. Keep pack
UUIDs stable across retries. After more than 128 unresolved IDs the session stays suspended until
reconnect. The debug command reports pending and failed counts.

An external sender must ensure the observed pack contains the minimap shaders. A status event
identifies a pack UUID and conveys no information about its contents. Use `glyph` for delivery during
configuration. Changes to the wait mode restart the minimap, and reloading the
disabled world list immediately updates online sessions.
See [the verification matrix](GLYPH_26_VALIDATION.md) for the limits of these checks.

`minimap.yml` documents every setting inline. The groups:

| Section | Settings |
|---|---|
| `default-minimap` | Definition a player gets until they choose one |
| `defaults` | Initial per-player state: enabled, zoom `0..3`, `north-up` or `player-relative` |
| `waypoints` | Per-player limit, re-projection distance for far waypoints |
| `terrain` | Batching and debounce, snapshots per tick, worker threads and queue, tile cache size, revalidation, first-map readiness, disabled worlds |
| `lifecycle` | Pack wait (`glyph`, `any`, `none`), grace and timeout, teleport and respawn recovery, passenger guard, debug history |

Changing `worker-threads`, `worker-queue` or `passenger-guard` restarts the runtime on reload. Each player's minimap is
re-created once. Other settings apply in place.

## Definitions

A definition is one minimap appearance. There can be up to 16, read from every `.yml` file under `minimaps/` and
indexed by name.

| Key | Meaning |
|---|---|
| `default` | Used when `default-minimap` names no definition |
| `size` | Side length, as a fraction of the screen height |
| `position.anchor` | `top-right`, `top-left`, `bottom-right` or `bottom-left` |
| `position.margin-x`, `position.margin-y` | Distance from the anchored corner, as a fraction of the screen height |
| `shape` | `square` or `circle`. Circular maps clamp markers to the rim. |
| `radius-cells` | Cells from the centre to the edge: 1..63, or at most 44 for rotating maps |
| `border.width-px`, `border.color` | Frame |
| `background-color`, `unloaded-color` | Outside the terrain window, and not yet sampled |
| `marker-size` | Marker icon size, as a fraction of the side |
| `markers` | 128×128 marker sheet in `assets/`. Omit it for the built-in sheet. |
| `player-marker.style`, `.color`, `.outline-color`, `.size` | Self marker: `arrow`, `dot` or `none` |

The minimap is drawn with the world, before the hand and the HUD. Over a bottom-right map the first-person hand and
held items are drawn; over a bottom-left map, the chat. The top-right default stays clear of both.

A second definition, as used in the live test (`minimaps/circle.yml`):

```yaml
circle:
  size: 0.32
  position: { anchor: bottom-left, margin-x: 0.03, margin-y: 0.04 }
  shape: circle
  radius-cells: 40
  border: { width-px: 3, color: '#F0C020' }
  background-color: '#102040'
  unloaded-color: '#303848'
  marker-size: 0.1
  markers: minimap/custom_markers.png   # optional: a 128x128 sheet in assets/
  player-marker: { style: dot, color: '#FF3030', outline-color: '#FFFFFF', size: 0.06 }
```

Out-of-range values are clamped with a warning. A definition that fails to parse is skipped. If none is usable, Glyph
uses the built-in default.

The layout is compiled into the shaders: each definition becomes one entry in constant arrays. Changing a definition
therefore needs a reload, and clients receive the new pack.

## Commands and permissions

All commands are under `/glyph minimap` (alias `map`).

| Command | Permission |
|---|---|
| `on`, `off`, `toggle` `[players]` | `glyph.minimap.toggle` |
| `zoom <0..3\|in\|out> [players]` | `glyph.minimap.zoom` |
| `rotate <north-up\|player-relative\|toggle> [players]` | `glyph.minimap.rotate` |
| `use <minimap> [players]` | `glyph.minimap.use` |
| `status [players]` | `glyph.minimap.status` |
| `repair [players]` | `glyph.minimap.repair` (players: once per 5 s) |
| `waypoint <players> <name> <world> <x_y_z> [marker]` | `glyph.minimap.waypoint` |
| `unwaypoint <players> [name]` (all without a name) | `glyph.minimap.waypoint` |
| `stats`, `debug <players> [lines]`, `bench [viewers_seconds_radius_zoom]` | `glyph.minimap.admin` |

Acting on other players also needs `glyph.minimap.others`. Every subcommand needs `glyph.minimap.command`.

Permission bundles:
- `glyph.minimap` grants everything and defaults to OP.
- `glyph.minimap.player` grants Glyph's root command access and the self-service commands, and defaults to nobody.
  Give it to the players who should control their own minimap.

A player's enabled state, zoom, rotation and definition are saved in their persistent data.

Command waypoints use the key `glyph:<name>` and last until the player quits. `bench` is a synthetic multi-viewer
load test that writes `minimap-bench.csv`. Run it on a test server only.

## API

`Glyph.minimaps()` returns `GlyphMinimaps` (`online.libang.glyph.api.minimap`). Call it on the main thread.

- `available()` and `definitions()`.
- Per-player state: enabled, zoom, rotation, definition.
- Personal waypoints, keyed by Adventure `Key`. `clearWaypoints(player, namespace)` removes one plugin's waypoints.
- Global waypoints, per world.
- `WaypointProvider` for dynamic waypoints: a quest target or a party member, for example. A provider that throws is
  logged and skipped.
- `refresh(player)` re-evaluates providers for one player, or `refresh(null)` for everyone.

A `Waypoint` has:
- a key;
- a world UUID;
- x and z;
- a `MarkerIcon`: `NPC`, `QUEST`, `PARTY`, `DESTINATION`, `FAST_TRAVEL`, `DANGER` or `POINT`;
- a priority.

Global waypoints and providers are kept while the minimap is off. Per-player calls throw `IllegalStateException`
while `available()` is false or the player is offline.

## How it works

The minimap is drawn by a `glyph:minimap` structured shader extension. It is composed into each generation’s shared text
shaders like any third-party extension, with world variants, varyings and `FogPolicy.EXEMPT_CLAIMED`. Its includes,
marker sheets and marker font are ordinary Glyph pack tasks under `assets/<namespace>/`. There is no separate pack,
host or shader copy. `/glyph shader status` lists the registered extensions and the last build's diagnostics;
`/glyph minimap status` reports whether the minimap's extension was included in the last build.

Each player gets two item frames that exist only in packets. Their map data is a 128×128 ring buffer of terrain
colours plus a header. The header carries the camera, scale, rotation, a sequence number and the definition index.

The vertex stage recognises the carriers by a palette signature and moves them onto the screen. The fragment stage
then:
- samples the ring buffer at sub-block precision;
- applies the definition's layout from the compiled arrays;
- draws the markers. Each marker character encodes the definition, icon, scale and rotation, so each definition can
  use its own sheet.

Terrain comes from loaded chunks only: the minimap never loads or generates chunks. Main-thread chunk snapshots are
processed by a bounded worker pool into a tile cache shared by all viewers. Block changes are batched and debounced.
Only the changed tiles' cells are sent.

Leaving vanilla's underwater screen darkening as it is was a deliberate decision.

## Shader contract (for pack authors)

- Includes: `glyph_26_<generation>/assets/<namespace>/shaders/include/minimap/` (`config`, `palette`, `layout`, `vsh_core`,
  `fsh_core`).
- Marker font: `<namespace>:minimap_markers`, with characters `U+E000 + definition*64 + icon*8 + scale*2 + rotate`.
- Marker sheets: `<namespace>:minimap/markers_<definition>.png`.
- Symbols use the `mm` prefix; guard macros are `MM_*_GUARD`.

A custom shader template must keep Glyph's anchors (see `GLYPH_SHADER_EXTENSIONS.md`). Otherwise the extension is
reported as not included, and the minimap draws nothing for that client.

## Differences from DongwonMinimap

The standalone plugin is unchanged and remains a reference. The built-in minimap removes:
- the reflection bridge to Glyph and the API stubs;
- external pack contribution of its own assets;
- the separate pack host;
- the legacy shader adapters;
- duplicate shader configuration.

It adds:
- definitions, with anchors, circle shape, player-marker styles and per-definition markers;
- Glyph commands, permissions and API.

Reproduction tools that existed only for investigating the original carrier bugs are not included.

## Verification

Automated tests:
- codec and header round trips, including definitions;
- definition and settings parsing, clamping and warnings;
- generated layout arrays, marker stamping, font and pack paths;
- the manager lifecycle: disabled adds nothing and stops the platform; enabled applies only after a successful build;
  an unsupported platform or the standalone plugin is refused; at most 16 definitions;
- API behaviour while unavailable, and provider isolation;
- ring-buffer partial updates and header-only definition switches;
- terrain loading and tile levels.

ShaderC compiles and reflects every 26.3 world variant of the composed shaders, with one and with three definitions,
alongside a TunaCan-style extension.

In game, on an unmodified 26.3 client with software rendering (Mesa llvmpipe), through both the Vulkan and the
OpenGL backend: screenshots compared pixel by pixel with a reference projection of a patterned test world. The results,
the method and the environments not covered are in `GLYPH_2_ACCEPTANCE.md`. No real GPU has been tested.
