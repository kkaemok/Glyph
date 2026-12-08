package online.libang.glyph.api.shader;

import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * What one completed resource pack build did with a registered extension.
 *
 * @param included clients whose composed text shaders contain the extension
 * @param excluded clients the extension targets whose shaders do not contain it (see {@link #messages()})
 * @param messages Glyph's diagnostics about the extension in that build, most important first
 */
public record ShaderBuildResult(
        @NotNull Set<ShaderClient> included,
        @NotNull Set<ShaderClient> excluded,
        @NotNull List<String> messages
) {
    public ShaderBuildResult {
        included = Set.copyOf(Objects.requireNonNull(included, "included"));
        excluded = Set.copyOf(Objects.requireNonNull(excluded, "excluded"));
        messages = List.copyOf(Objects.requireNonNull(messages, "messages"));
    }

    /** @return whether every client the extension targets received it */
    public boolean fullyIncluded() {
        return excluded.isEmpty() && !included.isEmpty();
    }
}
