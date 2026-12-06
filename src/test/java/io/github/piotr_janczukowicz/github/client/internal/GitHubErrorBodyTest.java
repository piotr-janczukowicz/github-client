package io.github.piotr_janczukowicz.github.client.internal;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.piotr_janczukowicz.github.client.exception.GitHubValidationError;
import io.github.piotr_janczukowicz.testsupport.UnitTest;
import java.util.ArrayList;
import org.junit.jupiter.api.Test;

@UnitTest
class GitHubErrorBodyTest {

    @Test
    void constructor_shouldCopyTheErrors_whenTheListIsChangedLater() {
        final ArrayList<GitHubValidationError> errors = new ArrayList<>();
        errors.add(new GitHubValidationError("Issue", "title", "missing_field", null));

        final GitHubErrorBody body = new GitHubErrorBody(null, null, errors);
        errors.add(new GitHubValidationError("Issue", "body", "invalid", null));

        assertThat(body.errors()).hasSize(1);
    }
}
