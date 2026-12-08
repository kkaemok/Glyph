package online.libang.glyph.api.pack;

import org.jetbrains.annotations.NotNull;

/**
 * A resource pack format version, {@code [major, minor]} as in {@code pack.mcmeta}.
 *
 * @param major major format
 * @param minor minor format; {@link Integer#MAX_VALUE} covers every minor version of {@code major}
 */
public record PackFormat(int major, int minor) implements Comparable<PackFormat> {
    public PackFormat {
        if (major < 0 || minor < 0) throw new IllegalArgumentException("Negative pack format: [" + major + ", " + minor + "]");
    }

    /** @return {@code [major, 0]} */
    public static @NotNull PackFormat of(int major) { return new PackFormat(major, 0); }

    /** @return {@code [major, Integer.MAX_VALUE]}, the inclusive upper bound covering every minor version */
    public static @NotNull PackFormat through(int major) { return new PackFormat(major, Integer.MAX_VALUE); }

    @Override
    public int compareTo(@NotNull PackFormat other) {
        int compare = Integer.compare(major, other.major);
        return compare != 0 ? compare : Integer.compare(minor, other.minor);
    }
}
