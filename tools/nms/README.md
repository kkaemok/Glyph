# NMS member check

`glyph-nms` is compiled once against the 26.4.1 dev bundle and loaded on every supported server version.
`check_member_refs.py` lists the Minecraft, CraftBukkit, authlib and brigadier members its classes reference and checks
that each exists in another version's mapped server jar, so a version bump or a new adapter call can be checked
offline. The 26.4-only SerializableArgumentMapper reference is intentionally absent from older jars.
Check the guarded call separately on 26.4.1 and run a real command on both sides of the boundary.
The script cannot validate reflective lookups. It is optional and not part of the build.

```bash
python3 tools/nms/check_member_refs.py glyph-nms/build/classes/kotlin/main \
  <path>/mappedServerJar.jar <authlib.jar> <brigadier.jar> <guava.jar>
```

The mapped jar is paperweight's `taskCache/mappedServerJar.jar` for a module built with that version's dev bundle;
the libraries are under paperweight's `extractFromBundler_*/minecraftLibraries`. Results for 2.0: all 14 references
resolve on 26.1.2 and 26.3.
