package io.github.piotr_janczukowicz.github.pagination;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.piotr_janczukowicz.testsupport.UnitTest;
import io.github.piotr_janczukowicz.testsupport.enums.AbstractOpenStringEnumTest;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

@UnitTest
class GitHubLexicalFallbackReasonTest extends AbstractOpenStringEnumTest<GitHubLexicalFallbackReason> {

    GitHubLexicalFallbackReasonTest() {
        super(
                GitHubLexicalFallbackReason.class,
                GitHubLexicalFallbackReason::of,
                GitHubLexicalFallbackReason::value,
                "brand_new_value",
                GitHubLexicalFallbackReason.UNRECOGNIZED);
    }

    @ParameterizedTest
    @MethodSource("knownValues")
    void of_shouldReturnTheConstant_whenTheWireValueIsKnown(
            final String wire, final GitHubLexicalFallbackReason constant) {
        assertThat(GitHubLexicalFallbackReason.of(wire)).isEqualTo(constant);
    }

    private static Stream<Arguments> knownValues() {
        return Stream.of(
                Arguments.of("no_text_terms", GitHubLexicalFallbackReason.NO_TEXT_TERMS),
                Arguments.of("quoted_text", GitHubLexicalFallbackReason.QUOTED_TEXT),
                Arguments.of("non_issue_target", GitHubLexicalFallbackReason.NON_ISSUE_TARGET),
                Arguments.of("or_boolean_not_supported", GitHubLexicalFallbackReason.OR_BOOLEAN_NOT_SUPPORTED),
                Arguments.of("no_accessible_repos", GitHubLexicalFallbackReason.NO_ACCESSIBLE_REPOS),
                Arguments.of("server_error", GitHubLexicalFallbackReason.SERVER_ERROR),
                Arguments.of(
                        "only_non_semantic_fields_requested",
                        GitHubLexicalFallbackReason.ONLY_NON_SEMANTIC_FIELDS_REQUESTED),
                Arguments.of("service_unavailable", GitHubLexicalFallbackReason.SERVICE_UNAVAILABLE));
    }
}
