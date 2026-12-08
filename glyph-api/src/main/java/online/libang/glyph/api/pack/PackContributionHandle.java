package online.libang.glyph.api.pack;

import net.kyori.adventure.key.Key;
import org.jetbrains.annotations.NotNull;

import java.util.Optional;

/** A registration. Closing it removes the contribution from the next pack build; closing twice is harmless. */
public interface PackContributionHandle extends AutoCloseable {
    /** @return the registered contribution's key */
    @NotNull Key key();

    /** @return whether the contribution is still registered */
    boolean active();

    /**
     * The result of the last resource pack build that completed while this registration was active. Builds that fail
     * publish nothing, so the previous result stays. To react to a build, read this from a reload end task
     * ({@code addReloadEndTask}).
     *
     * @return the last completed build's result, or empty if no build completed since registration
     */
    default @NotNull Optional<PackContributionResult> lastBuild() {
        return Optional.empty();
    }

    @Override
    void close();
}
