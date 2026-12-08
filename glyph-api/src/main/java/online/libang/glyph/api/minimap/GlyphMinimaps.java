package online.libang.glyph.api.minimap;

import kr.toxicity.hud.api.player.HudPlayer;
import net.kyori.adventure.key.Key;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Set;

/**
 * The built-in minimap. Call on the server's main thread. Global waypoints and providers are kept while the minimap
 * is unavailable and apply once it runs; every per-player method throws {@link IllegalStateException} while
 * {@link #available()} is false or the player has no minimap session (not online).
 */
public interface GlyphMinimaps {
    /** @return whether the minimap is enabled in {@code minimap.yml} and runs on this platform */
    boolean available();

    /** @return names of the minimap definitions of the last reload */
    @NotNull Set<String> definitions();

    boolean isEnabled(@NotNull HudPlayer player);

    /** Shows or hides the player's minimap; the choice is saved with the player. */
    void setEnabled(@NotNull HudPlayer player, boolean enabled);

    /** @return 0..3: a map cell covers 2^zoom blocks */
    int zoom(@NotNull HudPlayer player);

    void setZoom(@NotNull HudPlayer player, int zoom);

    /** @return whether the map turns with the player (false: north-up) */
    boolean isRotating(@NotNull HudPlayer player);

    void setRotating(@NotNull HudPlayer player, boolean rotating);

    /** @return the name of the definition the player's minimap uses */
    @NotNull String definition(@NotNull HudPlayer player);

    /**
     * Switches the player's minimap to another definition; the choice is saved with the player.
     *
     * @throws IllegalArgumentException if no definition has that name
     */
    void setDefinition(@NotNull HudPlayer player, @NotNull String definition);

    /** Adds or replaces a personal waypoint. Personal waypoints last until the player quits. */
    void putWaypoint(@NotNull HudPlayer player, @NotNull Waypoint waypoint);

    boolean removeWaypoint(@NotNull HudPlayer player, @NotNull Key key);

    /** Removes the player's personal waypoints whose key has this namespace. */
    void clearWaypoints(@NotNull HudPlayer player, @NotNull String namespace);

    /** Adds or replaces a waypoint shown to everyone in its world. */
    void putGlobalWaypoint(@NotNull Waypoint waypoint);

    boolean removeGlobalWaypoint(@NotNull Key key);

    /**
     * Registers a provider of dynamic waypoints; a provider with the same key is replaced. Unregister it when the
     * owning plugin disables.
     */
    void registerProvider(@NotNull Key key, @NotNull WaypointProvider provider);

    boolean unregisterProvider(@NotNull Key key);

    /** Re-evaluates providers and re-sends markers for the player, or for everyone when null. */
    void refresh(@Nullable HudPlayer player);
}
