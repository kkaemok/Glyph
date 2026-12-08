package online.libang.glyph.api.shader;

import net.kyori.adventure.key.Key;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Optional;

/**
 * Registry of structured shader extensions. Thread-safe. Changes apply at the next pack build (Glyph reload);
 * the generated client shaders are a resource pack and cannot change for connected players without one.
 */
public interface GlyphShaders {
    /**
     * Registers an extension.
     *
     * @param extension the extension
     * @return a handle that removes the extension when closed
     * @throws IllegalStateException if the key is already registered, or the extension's symbol prefixes, pinned
     *                               varying locations or marker signatures conflict with a registered extension
     */
    @NotNull ShaderExtensionHandle register(@NotNull ShaderExtension extension);

    /** @return registered extensions in composition order */
    @NotNull List<ShaderExtension> extensions();

    /**
     * @param key extension key
     * @return the registered extension with that key
     */
    @NotNull Optional<ShaderExtension> extension(@NotNull Key key);
}
