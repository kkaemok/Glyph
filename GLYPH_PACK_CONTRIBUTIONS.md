# Resource pack contributions

Glyph 2.0 lets plugins add files to Glyph's generated resource pack through a declared-ownership API
(`online.libang.glyph.api.pack`). Server operators keep `merge-other-folders` for their own folders and ZIPs; it is
unchanged.

## Contract

```java
PackContributionHandle handle = Glyph.getInstance().packs().register(
    PackContribution.builder(Key.key("dongwon_minimap", "pack"))
        .namespaces("dongwon_minimap")
        .overlay(new PackOverlayEntry("dongwon_minimap_26_3", PackFormat.of(97), PackFormat.through(97)))
        .claim("assets/minecraft/textures/gui/sprites/hud/example.png")   // only for shared locations
        .contributor(sink -> {
            sink.add("assets/dongwon_minimap/font/markers.json", markerJson);
            sink.add("dongwon_minimap_26_3/assets/dongwon_minimap/shaders/include/vsh_defs.glsl", vshDefs);
        })
        .build());
// onDisable:
handle.close();
```

### Ownership

A contribution may write only the paths it owns (`PackContribution.owns(path)`):

| Path | Owned when |
| --- | --- |
| `assets/<ns>/...` | `<ns>` is one of its namespaces |
| `<overlay>/assets/<ns>/...` | `<ns>` is one of its namespaces and `<overlay>` is one of its own overlay directories or one of Glyph's `glyph_*` overlays |
| any other exact path | it claims that path with `claim(...)` |

Reserved for Glyph, never writable: `pack.mcmeta`, `pack.png`, every `assets/minecraft/shaders/core/` file at the root
or in any overlay (the compositor's output, owned by `glyph:shader-compositor`; contribute shader code with the
[shader extension API](GLYPH_SHADER_EXTENSIONS.md)), the `glyph` namespace and the server's configured `namespace`.
The `minecraft` namespace cannot be owned as a whole; claim exact paths instead. Overlay directories may not be `assets`
or start with `glyph`.

### Registration and conflicts

`GlyphPacks.register` is thread-safe. It throws `IllegalStateException`, and registers nothing, when the key is already
registered or when the contribution overlaps a registered one: a shared namespace, overlay directory or claimed path,
or a claim inside the other's namespace. `close()` on the handle removes exactly that registration; closing twice, or
after the key was registered again by someone else, has no effect.

### Build lifecycle

Registrations and removals apply at the next pack build (a Glyph reload, including the one CraftEngine triggers). A
build uses the registrations present when its contribution step starts: contributors run once per build, at the
latest when Glyph composes its core shaders, so shader includes you contribute are validated (GLYPH_SHADER_EXTENSIONS.md)
and the pack contains exactly the files that were validated. During a reload, Glyph's managers first queue their
files, including the composed shaders. Pack generation then adds, in this order:

1. `merge-other-folders`, in configuration order, merged into Glyph's default metadata (unchanged).
2. Glyph's overlay assets.
3. Contributions, by key (`namespace:value` string order). Each contributor is called once, on the reload thread,
   which can be any thread: it must not touch world state or wait for the main thread.
4. `pack.mcmeta` and `pack.png`.

Everything is then compiled into one sorted, hashed pack; the output does not depend on this order, only which owner a
conflict message names first.

A contribution is skipped **as a whole** for that build, with an error in the log, when its contributor throws, adds a
path it does not own or adds a path twice, owns the server's configured Glyph namespace, or declares an overlay whose
directory already exists with a different format range. The rest of the pack is built normally. Byte arrays are copied
when added.

`PackContributionHandle.lastBuild()` reports the last **completed** build: whether the contribution was included, how
many files it added, and the reason it was skipped. A failed build publishes nothing; read it from
`Glyph.addReloadEndTask`.

### Merge policies

Every contributed file has a policy:

* `EXCLUSIVE` (default): no other source may write the path, even with identical bytes.
* `IDENTICAL_OK`: another source may write identical bytes; they coalesce.

Differing bytes at one path always fail the build with a message naming both owners (`contribution <key>`, the operator
folder path, `Glyph`, or `glyph:shader-compositor`). Glyph's existing internal writers and `merge-other-folders` keep
their 1.x behaviour (identical bytes coalesce). There is no automatic JSON merging.

### Metadata

Glyph owns `pack.mcmeta`. Its description is Glyph's; neither merged folders nor contributions replace it (merged
folders did before 2.0). Supported formats are the intersection of Glyph's range and each merged folder's range.
Contributed overlays are added to the overlay list; an overlay already declared with the same range is kept once.

## Migrating from `merge-other-folders`

A plugin that asks operators to add its folder to `merge-other-folders` can register a contribution instead. The
minimap fixture shows the two produce the same files and overlays (`PackContributionTest`). Do not do both: with the
default `EXCLUSIVE` policy, the same file from the contribution and the operator folder fails the build, which makes a
double merge visible instead of silent. Current consumer builds keep working unmodified. DongwonMinimap's Glyph 2.0
host registers a contribution and skips it, with a warning, while its folder is still listed in
`merge-other-folders`; TunaCan is not migrated.

## CraftEngine final-pack inspection

With `merge-with-external-resources: true` and `inspect-external-pack: true` (default), Glyph reads CraftEngine's
final pack after `AsyncResourcePackGenerateEvent`. The check is read-only and logs findings:

* how many of Glyph's composed core shaders are present and byte-identical, and which are missing or replaced;
* Glyph overlays missing from the final `pack.mcmeta` or no longer applying to their client's format;
* foreign core shaders with the same names: at the root (informational; Glyph's overlays take precedence where they
  apply) or in another overlay (a warning, since precedence depends on overlay order).

It never filters, modifies or removes anything; CraftEngine remains responsible for its merge. Set
`inspect-external-pack: false` to turn it off.
