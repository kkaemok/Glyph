package online.libang.glyph.api.pack;

import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Objects;

/**
 * What one completed resource pack build did with a registered contribution.
 *
 * @param included whether the contribution's files and overlays are in the pack
 * @param files number of files it added (0 when it was skipped)
 * @param messages Glyph's diagnostics about the contribution in that build, such as why it was skipped
 */
public record PackContributionResult(boolean included, int files, @NotNull List<String> messages) {
    public PackContributionResult {
        messages = List.copyOf(Objects.requireNonNull(messages, "messages"));
    }
}
