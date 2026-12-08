package online.libang.glyph.api.minimap;

import kr.toxicity.hud.api.player.HudPlayer;
import org.jetbrains.annotations.NotNull;

import java.util.Collection;

/**
 * Supplies dynamic waypoints for one viewer, such as party members or the next quest step. Called on the server's
 * main thread when the minimap refreshes the viewer's markers: after {@link GlyphMinimaps#refresh}, when the viewer
 * changes world and when the viewer's minimap is re-created. Keep it cheap; an exception is logged and skipped.
 */
@FunctionalInterface
public interface WaypointProvider {
    @NotNull Collection<Waypoint> waypoints(@NotNull HudPlayer viewer);
}
