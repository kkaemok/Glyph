package online.libang.glyph.api.shader;

/** How world fog treats vertices an extension claimed. */
public enum FogPolicy {
    /** Vanilla fog applies. */
    APPLY,
    /** Claimed world vertices receive no fog (their fog distances are pushed below the fog start). */
    EXEMPT_CLAIMED
}
