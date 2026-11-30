package io.github.piotr_janczukowicz.github.client.internal;

import io.github.piotr_janczukowicz.github.client.exception.GitHubValidationError;
import io.github.piotr_janczukowicz.util.ListUtils;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * GitHub error JSON object: {@code message}, {@code documentation_url}, and {@code errors}.
 *
 * @param message GitHub {@code message}, or {@code null} when missing or not a string
 * @param documentationUrl GitHub {@code documentation_url}, or {@code null}
 * @param errors the {@code errors} entries, a string entry having only a message (empty when absent or not an array)
 */
public record GitHubErrorBody(
        @Nullable String message, @Nullable String documentationUrl, List<GitHubValidationError> errors) {

    public GitHubErrorBody {
        errors = ListUtils.copyOf(errors, "errors");
    }
}
