package online.libang.glyph.api.pack;

import net.kyori.adventure.key.Key;
import online.libang.glyph.api.Glyph;
import org.jetbrains.annotations.NotNull;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * An immutable, validated description of what a plugin adds to Glyph's generated resource pack. Build one with
 * {@link #builder(Key)} and register it with {@link GlyphPacks#register(PackContribution)}.
 *
 * <p>A contribution may write only paths it owns (see {@link #owns(String)}):
 * <ul>
 *     <li>{@code assets/<namespace>/...} for each of its {@link #namespaces() namespaces};</li>
 *     <li>{@code <overlay>/assets/<namespace>/...} inside its own overlay directories and Glyph's
 *     {@code glyph_*} overlays;</li>
 *     <li>each exact path it {@link #claims() claims}, for shared locations such as a file in the
 *     {@code minecraft} namespace.</li>
 * </ul>
 * No contribution may write {@code pack.mcmeta}, {@code pack.png}, any {@code assets/minecraft/shaders/core/} file
 * (Glyph's compositor owns them; use {@link online.libang.glyph.api.shader.GlyphShaders}) or Glyph's own namespace.
 *
 * <pre>{@code
 * PackContribution.builder(Key.key("dongwon_minimap", "pack"))
 *     .namespaces("dongwon_minimap")
 *     .overlay(new PackOverlayEntry("dongwon_minimap_26_3", PackFormat.of(97), PackFormat.through(97)))
 *     .contributor(sink -> {
 *         sink.add("assets/dongwon_minimap/font/marker.json", markerJson);
 *         sink.add("dongwon_minimap_26_3/assets/dongwon_minimap/shaders/include/vsh_defs.glsl", vshDefs);
 *     })
 *     .build();
 * }</pre>
 */
public final class PackContribution {
    /** Resource namespaces accepted for {@link Builder#namespaces}. */
    public static final Pattern NAMESPACE = Pattern.compile("[a-z0-9_.-]+");
    private static final Pattern ASSET = Pattern.compile("(?:([^/]+)/)?assets/([^/]+)/.+");
    private static final Pattern CORE_SHADER = Pattern.compile("(?:[^/]+/)?assets/minecraft/shaders/core/.+");

    private final Key key;
    private final Set<String> namespaces;
    private final List<PackOverlayEntry> overlays;
    private final Set<String> overlayDirectories;
    private final Set<String> claims;
    private final PackContributor contributor;

    private PackContribution(Builder builder) {
        key = builder.key;
        namespaces = Collections.unmodifiableSet(new TreeSet<>(builder.namespaces));
        overlays = List.copyOf(builder.overlays.values());
        overlayDirectories = Collections.unmodifiableSet(new TreeSet<>(builder.overlays.keySet()));
        claims = Collections.unmodifiableSet(new TreeSet<>(builder.claims));
        contributor = builder.contributor;
    }

    /**
     * @param key unique contribution key, also used as the owner name in conflict messages
     * @return a builder
     */
    public static @NotNull Builder builder(@NotNull Key key) {
        return new Builder(key);
    }

    /** @return unique key */
    public @NotNull Key key() { return key; }

    /** @return resource namespaces the contribution owns exclusively, sorted */
    public @NotNull Set<String> namespaces() { return namespaces; }

    /** @return overlay directories the contribution owns, in declaration order */
    public @NotNull List<PackOverlayEntry> overlays() { return overlays; }

    /** @return exact paths outside its namespaces the contribution claims exclusively, sorted */
    public @NotNull Set<String> claims() { return claims; }

    /** @return supplier of the contribution's files */
    public @NotNull PackContributor contributor() { return contributor; }

    /**
     * @param path pack-relative path
     * @return whether the path is reserved for Glyph: {@code pack.mcmeta}, {@code pack.png}, core shaders, or
     * Glyph's default namespace. The server's configured namespace is also reserved and checked during the build.
     */
    public static boolean reserved(@NotNull String path) {
        if (path.equals("pack.mcmeta") || path.equals("pack.png")) return true;
        if (CORE_SHADER.matcher(path).matches()) return true;
        Matcher asset = ASSET.matcher(path);
        return asset.matches() && asset.group(2).equals(Glyph.DEFAULT_NAMESPACE);
    }

    /**
     * @param path pack-relative path
     * @return whether this contribution may write the path
     */
    public boolean owns(@NotNull String path) {
        if (reserved(path)) return false;
        if (claims.contains(path)) return true;
        Matcher asset = ASSET.matcher(path);
        if (!asset.matches() || !namespaces.contains(asset.group(2))) return false;
        String overlay = asset.group(1);
        return overlay == null || overlayDirectories.contains(overlay) || overlay.startsWith("glyph_");
    }

    @Override
    public String toString() {
        return "PackContribution[" + key.asString() + "]";
    }

    /** Collects and validates a {@link PackContribution}. */
    public static final class Builder {
        private final Key key;
        private final Set<String> namespaces = new LinkedHashSet<>();
        private final Map<String, PackOverlayEntry> overlays = new LinkedHashMap<>();
        private final Set<String> claims = new LinkedHashSet<>();
        private PackContributor contributor;

        private Builder(@NotNull Key key) {
            this.key = Objects.requireNonNull(key, "key");
        }

        /**
         * @param namespaces resource namespaces to own; not {@code minecraft} and not Glyph's
         * @return this builder
         */
        public @NotNull Builder namespaces(@NotNull String... namespaces) {
            for (String namespace : namespaces) {
                Objects.requireNonNull(namespace, "namespace");
                if (!NAMESPACE.matcher(namespace).matches())
                    throw new IllegalArgumentException("Invalid namespace: " + namespace);
                if (namespace.equals("minecraft") || namespace.equals(Glyph.DEFAULT_NAMESPACE))
                    throw new IllegalArgumentException("Reserved namespace: " + namespace + "; claim exact paths instead");
                this.namespaces.add(namespace);
            }
            return this;
        }

        /**
         * @param overlay an overlay directory to own and add to {@code pack.mcmeta}
         * @return this builder
         */
        public @NotNull Builder overlay(@NotNull PackOverlayEntry overlay) {
            Objects.requireNonNull(overlay, "overlay");
            if (overlays.putIfAbsent(overlay.directory(), overlay) != null)
                throw new IllegalArgumentException("Duplicate overlay directory: " + overlay.directory());
            return this;
        }

        /**
         * @param paths exact pack-relative paths outside the contribution's namespaces to own, e.g.
         *              {@code assets/minecraft/textures/gui/sprites/hud/example.png}
         * @return this builder
         */
        public @NotNull Builder claim(@NotNull String... paths) {
            for (String path : paths) {
                Objects.requireNonNull(path, "path");
                validatePath(path);
                if (reserved(path)) throw new IllegalArgumentException("Reserved path: " + path);
                this.claims.add(path);
            }
            return this;
        }

        /**
         * @param contributor supplier called during every pack build
         * @return this builder
         */
        public @NotNull Builder contributor(@NotNull PackContributor contributor) {
            this.contributor = Objects.requireNonNull(contributor, "contributor");
            return this;
        }

        /**
         * @return the contribution
         * @throws IllegalStateException if the key's namespace is reserved, nothing is owned, or no contributor is set
         */
        public @NotNull PackContribution build() {
            if (key.namespace().equals("minecraft") || key.namespace().equals(Glyph.DEFAULT_NAMESPACE))
                throw new IllegalStateException("Reserved key namespace: " + key.asString());
            if (namespaces.isEmpty() && claims.isEmpty())
                throw new IllegalStateException(key.asString() + " owns no namespace and claims no path");
            if (contributor == null) throw new IllegalStateException(key.asString() + " has no contributor");
            return new PackContribution(this);
        }
    }

    /**
     * Checks the shape of a pack-relative path.
     *
     * @param path path to check
     * @throws IllegalArgumentException if it is empty, absolute, uses {@code \}, {@code :} or NUL, or has an empty,
     *                                  {@code .} or {@code ..} segment
     */
    public static void validatePath(@NotNull String path) {
        if (path.isEmpty() || path.startsWith("/") || path.indexOf('\\') >= 0 || path.indexOf(':') >= 0
                || path.indexOf('\0') >= 0)
            throw new IllegalArgumentException("Invalid pack path: " + path);
        for (String segment : path.split("/", -1)) {
            if (segment.isEmpty() || segment.equals(".") || segment.equals(".."))
                throw new IllegalArgumentException("Invalid pack path: " + path);
        }
    }
}
