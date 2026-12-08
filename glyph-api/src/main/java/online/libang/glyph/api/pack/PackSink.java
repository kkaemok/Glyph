package online.libang.glyph.api.pack;

import org.jetbrains.annotations.NotNull;

/**
 * Receives one contribution's files during a pack build. Valid only for the duration of
 * {@link PackContributor#contribute}; not thread-safe.
 */
public interface PackSink {
    /**
     * Adds a file with {@link PackPolicy#EXCLUSIVE}.
     *
     * @param path  pack-relative path with {@code /} separators, e.g. {@code assets/example/font/marker.json}
     * @param bytes file content; copied
     * @throws IllegalArgumentException if the path is invalid, reserved or not owned by the contribution
     *                                  (see {@link PackContribution#owns}), or was already added by it
     */
    default void add(@NotNull String path, byte @NotNull [] bytes) {
        add(path, bytes, PackPolicy.EXCLUSIVE);
    }

    /**
     * Adds a file.
     *
     * @param path   pack-relative path with {@code /} separators
     * @param bytes  file content; copied
     * @param policy how another source writing the same path is treated
     * @throws IllegalArgumentException if the path is invalid, reserved or not owned by the contribution, or was
     *                                  already added by it
     */
    void add(@NotNull String path, byte @NotNull [] bytes, @NotNull PackPolicy policy);
}
