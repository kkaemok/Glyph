package online.libang.glyph.api.pack;

import org.jetbrains.annotations.NotNull;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * An overlay directory a contribution owns, added to the generated {@code pack.mcmeta}.
 *
 * @param directory overlay directory at the pack root; lowercase {@code [a-z0-9_.-]}, not {@code assets} and not
 *                  starting with {@code glyph}, which Glyph reserves for its own overlays
 * @param min       lowest format the overlay applies to, inclusive
 * @param max       highest format the overlay applies to, inclusive
 */
public record PackOverlayEntry(@NotNull String directory, @NotNull PackFormat min, @NotNull PackFormat max) {
    private static final Pattern DIRECTORY = Pattern.compile("[a-z0-9_.-]+");

    public PackOverlayEntry {
        Objects.requireNonNull(directory, "directory");
        Objects.requireNonNull(min, "min");
        Objects.requireNonNull(max, "max");
        if (!DIRECTORY.matcher(directory).matches() || directory.equals(".") || directory.equals(".."))
            throw new IllegalArgumentException("Invalid overlay directory: " + directory);
        if (directory.equals("assets") || directory.startsWith("glyph"))
            throw new IllegalArgumentException("Reserved overlay directory: " + directory);
        if (min.compareTo(max) > 0) throw new IllegalArgumentException("Overlay " + directory + " has min > max");
    }
}
