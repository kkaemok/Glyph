package online.libang.glyph.api.shader;

import net.kyori.adventure.key.Key;
import org.jetbrains.annotations.NotNull;

import java.util.*;
import java.util.regex.Pattern;

/**
 * An immutable, validated description of a structured shader extension. Build one with {@link #builder(Key)} and
 * register it with {@link GlyphShaders#register(ShaderExtension)}.
 *
 * <pre>{@code
 * ShaderExtension.builder(Key.key("dongwon_minimap", "map"))
 *     .symbolPrefixes("mm", "dw_mm")
 *     .clients(ShaderClient.V26_3)
 *     .variants(TextVariant.WORLD)
 *     .requires(ShaderRequirement.VERTEX_GLOBALS, ShaderRequirement.VERTEX_SAMPLER0)
 *     .varying(new ShaderVarying("mmData", GlslType.IVEC4, Interpolation.FLAT, ShaderVarying.AUTO))
 *     .marker(MarkerClaim.textureSignature(233, 17, 201))
 *     .fog(FogPolicy.EXEMPT_CLAIMED)
 *     .stage(ShaderStage.VERTEX_DECLARATIONS, ShaderSource.include("dongwon_minimap:vsh_defs.glsl"))
 *     .stage(ShaderStage.VERTEX_CLAIM, ShaderSource.inline("return mm_claim();"))
 *     .stage(ShaderStage.VERTEX_TRANSFORM, ShaderSource.inline("mm_transform(pos);"))
 *     .after(Key.key("tunacan", "portrait"))
 *     .build();
 * }</pre>
 */
public final class ShaderExtension {
    /** GLSL identifiers accepted for prefixes and varyings: no reserved {@code gl_} prefix and no {@code __}. */
    public static final Pattern IDENTIFIER = Pattern.compile("(?!gl_)(?!.*__)[A-Za-z_][A-Za-z0-9_]*");

    private final Key key;
    private final List<String> symbolPrefixes;
    private final Set<ShaderClient> clients;
    private final Set<TextVariant> variants;
    private final Set<ShaderRequirement> requirements;
    private final List<ShaderVarying> varyings;
    private final List<MarkerClaim> markers;
    private final FogPolicy fogPolicy;
    private final Map<ShaderStage, ShaderSource> stages;
    private final Set<Key> after;
    private final Set<Key> before;

    private ShaderExtension(Builder builder) {
        key = builder.key;
        symbolPrefixes = List.copyOf(builder.symbolPrefixes);
        clients = Collections.unmodifiableSet(EnumSet.copyOf(builder.clients));
        variants = Collections.unmodifiableSet(EnumSet.copyOf(builder.variants));
        requirements = Collections.unmodifiableSet(builder.requirements.isEmpty()
                ? EnumSet.noneOf(ShaderRequirement.class) : EnumSet.copyOf(builder.requirements));
        varyings = List.copyOf(builder.varyings);
        markers = List.copyOf(builder.markers);
        fogPolicy = builder.fogPolicy;
        stages = Collections.unmodifiableMap(builder.stages.isEmpty()
                ? new EnumMap<>(ShaderStage.class) : new EnumMap<>(builder.stages));
        after = Set.copyOf(builder.after);
        before = Set.copyOf(builder.before);
    }

    /**
     * @param key unique extension key; its namespace owns the extension's includes
     * @return a builder
     */
    public static @NotNull Builder builder(@NotNull Key key) {
        return new Builder(key);
    }

    /** @return unique key */
    public @NotNull Key key() { return key; }

    /** @return identifier prefixes of every file-scope symbol, macro and varying the extension declares */
    public @NotNull List<String> symbolPrefixes() { return symbolPrefixes; }

    /** @return client generations the extension is emitted into */
    public @NotNull Set<ShaderClient> clients() { return clients; }

    /** @return text variants the extension's code and requirements are emitted into */
    public @NotNull Set<TextVariant> variants() { return variants; }

    /** @return additional shader resources */
    public @NotNull Set<ShaderRequirement> requirements() { return requirements; }

    /** @return varyings in declaration order */
    public @NotNull List<ShaderVarying> varyings() { return varyings; }

    /** @return reserved marker signatures */
    public @NotNull List<MarkerClaim> markers() { return markers; }

    /** @return fog policy for claimed world vertices */
    public @NotNull FogPolicy fogPolicy() { return fogPolicy; }

    /** @return stage sources */
    public @NotNull Map<ShaderStage, ShaderSource> stages() { return stages; }

    /** @return whether the extension claims vertices */
    public boolean claims() { return stages.containsKey(ShaderStage.VERTEX_CLAIM); }

    /** @return keys this extension is composed after, when registered */
    public @NotNull Set<Key> after() { return after; }

    /** @return keys this extension is composed before, when registered */
    public @NotNull Set<Key> before() { return before; }

    /**
     * @param identifier a GLSL identifier
     * @return whether it starts with one of the symbol prefixes (case-insensitive)
     */
    public boolean ownsSymbol(@NotNull String identifier) {
        var lower = identifier.toLowerCase(Locale.ROOT);
        for (var prefix : symbolPrefixes) if (lower.startsWith(prefix.toLowerCase(Locale.ROOT))) return true;
        return false;
    }

    @Override
    public String toString() {
        return "ShaderExtension[" + key.asString() + "]";
    }

    /** Builder. Every method validates its argument; {@link #build()} validates the combination. */
    public static final class Builder {
        private final Key key;
        private final List<String> symbolPrefixes = new ArrayList<>();
        private final Set<ShaderClient> clients = EnumSet.allOf(ShaderClient.class);
        private final Set<TextVariant> variants = EnumSet.allOf(TextVariant.class);
        private final Set<ShaderRequirement> requirements = EnumSet.noneOf(ShaderRequirement.class);
        private final List<ShaderVarying> varyings = new ArrayList<>();
        private final List<MarkerClaim> markers = new ArrayList<>();
        private FogPolicy fogPolicy = FogPolicy.APPLY;
        private final Map<ShaderStage, ShaderSource> stages = new EnumMap<>(ShaderStage.class);
        private final Set<Key> after = new LinkedHashSet<>();
        private final Set<Key> before = new LinkedHashSet<>();

        private Builder(Key key) {
            this.key = Objects.requireNonNull(key, "key");
            if (key.namespace().equals(Key.MINECRAFT_NAMESPACE))
                throw new IllegalArgumentException("Shader extensions cannot use the minecraft namespace");
        }

        /**
         * @param prefixes identifier prefixes, for example {@code "mm"} and {@code "dw_mm"}; {@code gl}-prefixed
         *                 names are reserved for GLSL and Glyph
         * @return this
         */
        public @NotNull Builder symbolPrefixes(@NotNull String... prefixes) {
            for (var prefix : prefixes) {
                Objects.requireNonNull(prefix, "prefix");
                if (!IDENTIFIER.matcher(prefix).matches() || prefix.toLowerCase(Locale.ROOT).startsWith("gl"))
                    throw new IllegalArgumentException("Invalid symbol prefix: " + prefix);
                if (!symbolPrefixes.contains(prefix)) symbolPrefixes.add(prefix);
            }
            return this;
        }

        /**
         * @param targets client generations (default: all)
         * @return this
         */
        public @NotNull Builder clients(@NotNull ShaderClient... targets) {
            if (targets.length == 0) throw new IllegalArgumentException("At least one client is required");
            clients.clear();
            clients.addAll(Arrays.asList(targets));
            return this;
        }

        /**
         * @param targets text variants (default: all)
         * @return this
         */
        public @NotNull Builder variants(@NotNull TextVariant... targets) {
            if (targets.length == 0) throw new IllegalArgumentException("At least one variant is required");
            variants.clear();
            variants.addAll(Arrays.asList(targets));
            return this;
        }

        /**
         * @param needed additional resources
         * @return this
         */
        public @NotNull Builder requires(@NotNull ShaderRequirement... needed) {
            requirements.addAll(Arrays.asList(needed));
            return this;
        }

        /**
         * @param varying a varying
         * @return this
         */
        public @NotNull Builder varying(@NotNull ShaderVarying varying) {
            varyings.add(Objects.requireNonNull(varying, "varying"));
            return this;
        }

        /**
         * @param marker a reserved marker signature
         * @return this
         */
        public @NotNull Builder marker(@NotNull MarkerClaim marker) {
            markers.add(Objects.requireNonNull(marker, "marker"));
            return this;
        }

        /**
         * @param policy fog policy for claimed world vertices
         * @return this
         */
        public @NotNull Builder fog(@NotNull FogPolicy policy) {
            fogPolicy = Objects.requireNonNull(policy, "policy");
            return this;
        }

        /**
         * @param stage  insertion point
         * @param source code for it
         * @return this
         */
        public @NotNull Builder stage(@NotNull ShaderStage stage, @NotNull ShaderSource source) {
            Objects.requireNonNull(stage, "stage");
            Objects.requireNonNull(source, "source");
            if (stages.putIfAbsent(stage, source) != null)
                throw new IllegalArgumentException("Stage " + stage + " is already set");
            return this;
        }

        /**
         * @param other an extension this one must be composed after, if it is registered
         * @return this
         */
        public @NotNull Builder after(@NotNull Key other) {
            after.add(Objects.requireNonNull(other, "other"));
            return this;
        }

        /**
         * @param other an extension this one must be composed before, if it is registered
         * @return this
         */
        public @NotNull Builder before(@NotNull Key other) {
            before.add(Objects.requireNonNull(other, "other"));
            return this;
        }

        /**
         * @return the extension
         * @throws IllegalArgumentException if the combination is invalid
         */
        public @NotNull ShaderExtension build() {
            var id = key.asString();
            if (symbolPrefixes.isEmpty()) throw new IllegalArgumentException(id + ": at least one symbol prefix is required");
            if (stages.isEmpty() && varyings.isEmpty() && requirements.isEmpty())
                throw new IllegalArgumentException(id + ": the extension contributes nothing");
            boolean claim = stages.containsKey(ShaderStage.VERTEX_CLAIM);
            boolean perOwner = stages.containsKey(ShaderStage.VERTEX_TRANSFORM) || stages.containsKey(ShaderStage.FRAGMENT_SHADE)
                    || fogPolicy == FogPolicy.EXEMPT_CLAIMED;
            if (perOwner && !claim)
                throw new IllegalArgumentException(id + ": VERTEX_TRANSFORM, FRAGMENT_SHADE and EXEMPT_CLAIMED fog need a VERTEX_CLAIM");
            if (claim && !perOwner)
                throw new IllegalArgumentException(id + ": a VERTEX_CLAIM needs VERTEX_TRANSFORM, FRAGMENT_SHADE or EXEMPT_CLAIMED fog");
            if (claim && markers.isEmpty())
                throw new IllegalArgumentException(id + ": a VERTEX_CLAIM must reserve at least one marker signature");
            if (after.contains(key) || before.contains(key))
                throw new IllegalArgumentException(id + ": an extension cannot be ordered relative to itself");
            var names = new HashSet<String>();
            var locations = new HashSet<Integer>();
            var probe = new ShaderExtension(this);
            for (var varying : varyings) {
                if (!probe.ownsSymbol(varying.name()))
                    throw new IllegalArgumentException(id + ": varying " + varying.name() + " does not start with " + symbolPrefixes);
                if (!names.add(varying.name())) throw new IllegalArgumentException(id + ": duplicate varying " + varying.name());
                if (!varying.automatic() && !locations.add(varying.location()))
                    throw new IllegalArgumentException(id + ": two varyings pin location " + varying.location());
            }
            for (var entry : stages.entrySet()) {
                switch (entry.getValue()) {
                    case ShaderSource.Include include -> {
                        if (!include.namespace().equals(key.namespace()))
                            throw new IllegalArgumentException(id + ": " + entry.getKey() + " includes " + include.id()
                                    + " outside the extension namespace " + key.namespace());
                    }
                    case ShaderSource.Inline inline -> {
                        for (var line : inline.lines()) {
                            var trimmed = line.trim();
                            if (trimmed.startsWith("#version"))
                                throw new IllegalArgumentException(id + ": " + entry.getKey() + " must not contain #version");
                            if (trimmed.matches("#\\s*(include|moj_import)\\s*<minecraft:globals\\.glsl>.*"))
                                throw new IllegalArgumentException(id + ": declare ShaderRequirement.VERTEX_GLOBALS/FRAGMENT_GLOBALS instead of including globals.glsl");
                        }
                    }
                }
            }
            return probe;
        }
    }
}
