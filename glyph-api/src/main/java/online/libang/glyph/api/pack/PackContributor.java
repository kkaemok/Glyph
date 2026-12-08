package online.libang.glyph.api.pack;

import org.jetbrains.annotations.NotNull;

/** Supplies a contribution's files. Called once per pack build. */
@FunctionalInterface
public interface PackContributor {
    /**
     * Adds this build's files. Called on Glyph's reload thread, which may be any thread: do not touch world state,
     * and never wait for the server's main thread, which can deadlock a reload started from it.
     * If this method throws, none of its files or overlays are used in this build and Glyph logs the error.
     *
     * @param sink receives the files
     * @throws Exception to skip this contribution for this build
     */
    void contribute(@NotNull PackSink sink) throws Exception;
}
