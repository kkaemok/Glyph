package online.libang.glyph.api.shader;

import net.kyori.adventure.key.Key;
import org.jetbrains.annotations.NotNull;

/** A registration. Closing it removes the extension from the next composition; closing twice is harmless. */
public interface ShaderExtensionHandle extends AutoCloseable {
    /** @return the registered extension's key */
    @NotNull Key key();

    /** @return whether the extension is still registered */
    boolean active();

    @Override
    void close();
}
