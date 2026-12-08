package online.libang.glyph.api.minimap;

import org.jetbrains.annotations.Nullable;

/**
 * Marker sprites of the minimap's marker sheets. Ids are part of the shader contract: a definition's marker image
 * holds one row of sprites per id. Id 4 is reserved for the player's own marker.
 */
public enum MarkerIcon {
    NPC(0),
    QUEST(1),
    PARTY(2),
    DESTINATION(3),
    FAST_TRAVEL(5),
    DANGER(6),
    POINT(7);

    private final int id;

    MarkerIcon(int id) { this.id = id; }

    /** @return the sprite row in the marker sheet */
    public int id() { return id; }

    /**
     * @param id sprite row
     * @return the icon with that id, or null
     */
    public static @Nullable MarkerIcon byId(int id) {
        for (MarkerIcon icon : values()) if (icon.id == id) return icon;
        return null;
    }
}
