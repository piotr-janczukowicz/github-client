package io.github.piotr_janczukowicz.github.pagination;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.piotr_janczukowicz.testsupport.UnitTest;
import io.github.piotr_janczukowicz.testsupport.enums.AbstractOpenStringEnumTest;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

@UnitTest
class GitHubIssueSearchTypeTest extends AbstractOpenStringEnumTest<GitHubIssueSearchType> {

    GitHubIssueSearchTypeTest() {
        super(
                GitHubIssueSearchType.class,
                GitHubIssueSearchType::of,
                GitHubIssueSearchType::value,
                "brand_new_value",
                GitHubIssueSearchType.UNRECOGNIZED);
    }

    @ParameterizedTest
    @MethodSource("knownValues")
    void of_shouldReturnTheConstant_whenTheWireValueIsKnown(final String wire, final GitHubIssueSearchType constant) {
        assertThat(GitHubIssueSearchType.of(wire)).isEqualTo(constant);
    }

    private static Stream<Arguments> knownValues() {
        return Stream.of(
                Arguments.of("lexical", GitHubIssueSearchType.LEXICAL),
                Arguments.of("semantic", GitHubIssueSearchType.SEMANTIC),
                Arguments.of("hybrid", GitHubIssueSearchType.HYBRID));
    }
}
