package online.libang.glyph.api.pack;

import net.kyori.adventure.key.Key;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Optional;

/**
 * Registry of resource pack contributions. Thread-safe. Changes apply at the next pack build (Glyph reload); a build
 * uses the registrations present when it starts.
 */
public interface GlyphPacks {
    /**
     * Registers a contribution.
     *
     * @param contribution the contribution
     * @return a handle that removes the contribution when closed
     * @throws IllegalStateException if the key is already registered, or the contribution's namespaces, overlay
     *                               directories or claimed paths overlap a registered contribution's
     */
    @NotNull PackContributionHandle register(@NotNull PackContribution contribution);

    /** @return registered contributions in build order (by key) */
    @NotNull List<PackContribution> contributions();

    /**
     * @param key contribution key
     * @return the registered contribution with that key
     */
    @NotNull Optional<PackContribution> contribution(@NotNull Key key);
}
