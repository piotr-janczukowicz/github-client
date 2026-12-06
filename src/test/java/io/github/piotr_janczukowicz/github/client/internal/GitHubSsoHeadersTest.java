package io.github.piotr_janczukowicz.github.client.internal;

import static io.github.piotr_janczukowicz.github.GitHubHeaders.SSO;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.SoftAssertions.assertSoftly;

import io.github.piotr_janczukowicz.http.HttpHeaders;
import io.github.piotr_janczukowicz.testsupport.UnitTest;
import java.lang.reflect.Constructor;
import java.util.List;
import java.util.Optional;
import nl.altindag.log.LogCaptor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@UnitTest
@Isolated
class GitHubSsoHeadersTest {

    @Test
    void constructor_shouldThrow_whenCalledReflectively() throws Exception {
        final Constructor<GitHubSsoHeaders> constructor = GitHubSsoHeaders.class.getDeclaredConstructor();
        constructor.setAccessible(true);

        final Throwable thrown = catchThrowable(constructor::newInstance);

        assertThat(thrown).hasCauseInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void logPartialResults_shouldCountTheIds_whenPartialResults() {
        assertThat(logged("partial-results; organizations=21955855,20582480"))
                .singleElement()
                .asString()
                .contains("2 SSO-protected organization(s)");
    }

    @Test
    void logPartialResults_shouldTolerateCaseAndWhitespace_whenHeaderIsWrittenLoosely() {
        assertThat(logged("  Partial-Results ;  ORGANIZATIONS = 21955855 , 20582480  "))
                .singleElement()
                .asString()
                .contains("2 SSO-protected organization(s)");
    }

    @Test
    void logPartialResults_shouldIgnoreMalformedIds_whenSomeIdsAreNotNumbers() {
        assertThat(logged("partial-results; organizations=12,,abc,-3,+4,7x,99999999999999999999,8"))
                .singleElement()
                .asString()
                .contains("2 SSO-protected organization(s)");
    }

    @Test
    void logPartialResults_shouldCountTheId_whenNineteenDigitsFitLong() {
        assertThat(logged("partial-results; organizations=9223372036854775807"))
                .singleElement()
                .asString()
                .contains("1 SSO-protected organization(s)");
    }

    @Test
    void logPartialResults_shouldIgnoreOverflowingId_whenIdExceedsLong() {
        assertThat(logged("partial-results; organizations=9223372036854775808,8"))
                .singleElement()
                .asString()
                .contains("1 SSO-protected organization(s)");
    }

    @Test
    void logPartialResults_shouldIgnoreZero_whenIdIsNotPositive() {
        assertThat(logged("partial-results; organizations=0,8"))
                .singleElement()
                .asString()
                .contains("1 SSO-protected organization(s)");
    }

    @ParameterizedTest
    @ValueSource(strings = {"partial-results; extra", "partial-results; other=21955855", "partial-results"})
    void logPartialResults_shouldCountNone_whenNoOrganizationsParameter(final String value) {
        assertThat(logged(value)).singleElement().asString().contains("0 SSO-protected organization(s)");
    }

    @Test
    void logPartialResults_shouldNotLog_whenHeaderIsAbsent() {
        try (final LogCaptor logs = LogCaptor.forClass(GitHubSsoHeaders.class)) {
            logs.setLogLevelToDebug();
            GitHubSsoHeaders.logPartialResults(HttpHeaders.empty());

            assertThat(logs.getDebugLogs()).isEmpty();
        }
    }

    @Test
    void authorizationUrl_shouldReturnLink_whenHeaderHasUrl() {
        final HttpHeaders headers = HttpHeaders.of(SSO, "required; url=https://github.com/orgs/o/sso; extra");

        assertThat(GitHubSsoHeaders.authorizationUrl(headers)).contains("https://github.com/orgs/o/sso");
    }

    @Test
    void authorizationUrl_shouldBeEmpty_whenHeaderHasNoUrl() {
        final Optional<String> withoutUrl = GitHubSsoHeaders.authorizationUrl(HttpHeaders.of(SSO, "required"));
        final Optional<String> absent = GitHubSsoHeaders.authorizationUrl(HttpHeaders.empty());

        assertSoftly(softly -> {
            softly.assertThat(withoutUrl).isEmpty();
            softly.assertThat(absent).isEmpty();
        });
    }

    @Test
    void logPartialResults_shouldLogCountOnce_whenPartialResults() {
        assertThat(logged("partial-results; organizations=21955855,20582480"))
                .singleElement()
                .asString()
                .contains("partial results")
                .doesNotContain("https://")
                .doesNotContain("organizations=");
    }

    @Test
    void logPartialResults_shouldNotLog_whenHeaderRequiresAuthorization() {
        assertThat(logged("required; url=https://github.com/orgs/o/sso")).isEmpty();
    }

    private static List<String> logged(final String header) {
        try (final LogCaptor logs = LogCaptor.forClass(GitHubSsoHeaders.class)) {
            logs.setLogLevelToDebug();
            GitHubSsoHeaders.logPartialResults(HttpHeaders.of(SSO, header));
            return logs.getDebugLogs();
        }
    }
}
