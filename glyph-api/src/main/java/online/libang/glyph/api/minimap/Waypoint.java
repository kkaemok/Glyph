package online.libang.glyph.api.minimap;

import net.kyori.adventure.key.Key;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;
import java.util.UUID;

/**
 * A point shown on the minimap. Waypoints in other worlds than the viewer's are ignored. When a player has more
 * waypoints than {@code waypoints.max-per-player}, higher {@code priority} wins and ties are broken by distance.
 *
 * @param key      identity; putting a waypoint with the same key replaces it
 * @param world    world UUID
 * @param x        block x
 * @param z        block z
 * @param icon     marker sprite
 * @param priority selection priority
 */
public record Waypoint(@NotNull Key key, @NotNull UUID world, double x, double z, @NotNull MarkerIcon icon, int priority) {
    public Waypoint {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(world, "world");
        Objects.requireNonNull(icon, "icon");
    }

    public Waypoint(@NotNull Key key, @NotNull UUID world, double x, double z, @NotNull MarkerIcon icon) {
        this(key, world, x, z, icon, 0);
    }
}
