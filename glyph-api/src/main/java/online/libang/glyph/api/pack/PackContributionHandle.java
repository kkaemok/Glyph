package online.libang.glyph.api.pack;

import net.kyori.adventure.key.Key;
import org.jetbrains.annotations.NotNull;

/** A registration. Closing it removes the contribution from the next pack build; closing twice is harmless. */
public interface PackContributionHandle extends AutoCloseable {
    /** @return the registered contribution's key */
    @NotNull Key key();

    /** @return whether the contribution is still registered */
    boolean active();

    @Override
    void close();
}
