package online.libang.glyph.api.pack;

/** How a contributed file treats another source that writes the same path in the same build. */
public enum PackPolicy {
    /** The path has one writer. Any other source writing it fails the build, even with identical bytes. Default. */
    EXCLUSIVE,
    /** Another source may write the same path if its bytes are identical; differing bytes fail the build. */
    IDENTICAL_OK
}
