package online.libang.glyph.api.shader;

import net.kyori.adventure.key.Key;
import org.jetbrains.annotations.NotNull;

import java.util.Optional;

/** A registration. Closing it removes the extension from the next composition; closing twice is harmless. */
public interface ShaderExtensionHandle extends AutoCloseable {
    /** @return the registered extension's key */
    @NotNull Key key();

    /** @return whether the extension is still registered */
    boolean active();

    /**
     * The result of the last resource pack build that completed (composed, compiled and written) while this
     * registration was active. Builds that fail publish nothing, so the previous result stays. To react to a build,
     * read this from a reload end task ({@code addReloadEndTask}).
     *
     * @return the last completed build's result, or empty if no build completed since registration
     */
    default @NotNull Optional<ShaderBuildResult> lastBuild() {
        return Optional.empty();
    }

    @Override
    void close();
}
