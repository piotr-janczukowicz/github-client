package io.github.piotr_janczukowicz.github.client.internal;

import static io.github.piotr_janczukowicz.github.GitHubHeaders.RATE_LIMIT_LIMIT;
import static io.github.piotr_janczukowicz.github.GitHubHeaders.RATE_LIMIT_REMAINING;
import static io.github.piotr_janczukowicz.github.GitHubHeaders.RATE_LIMIT_RESET;
import static io.github.piotr_janczukowicz.github.GitHubHeaders.RATE_LIMIT_RESOURCE;
import static io.github.piotr_janczukowicz.github.GitHubHeaders.RATE_LIMIT_USED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.SoftAssertions.assertSoftly;

import io.github.piotr_janczukowicz.github.client.ratelimit.GitHubRateLimitSnapshot;
import io.github.piotr_janczukowicz.http.HttpHeaders;
import io.github.piotr_janczukowicz.testsupport.UnitTest;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@UnitTest
class GitHubRateLimitReadingTest {

    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");

    @Test
    void read_shouldReadAllHeaders_whenPresent() {
        final HttpHeaders headers = HttpHeaders.of(
                RATE_LIMIT_LIMIT, "5000",
                RATE_LIMIT_REMAINING, "4990",
                RATE_LIMIT_USED, "10",
                RATE_LIMIT_RESET, "1767225600",
                RATE_LIMIT_RESOURCE, "search");

        final Optional<GitHubRateLimitSnapshot> snapshot = GitHubRateLimitReading.read(headers, NOW);

        assertThat(snapshot)
                .contains(new GitHubRateLimitSnapshot(
                        "search", 5000, 4990, 10, Instant.ofEpochSecond(1_767_225_600L), NOW));
    }

    @Test
    void read_shouldDeriveUsedAndDefaultResource_whenOnlyRequiredHeadersPresent() {
        final HttpHeaders headers =
                HttpHeaders.of(RATE_LIMIT_LIMIT, "60", RATE_LIMIT_REMAINING, "55", RATE_LIMIT_RESET, "1767225600");

        final GitHubRateLimitSnapshot snapshot =
                GitHubRateLimitReading.read(headers, NOW).orElseThrow();

        assertSoftly(softly -> {
            softly.assertThat(snapshot.used()).isEqualTo(5);
            softly.assertThat(snapshot.name()).isEqualTo(GitHubRateLimitSnapshot.UNKNOWN_NAME);
            softly.assertThat(snapshot.name()).isEqualTo("unknown");
        });
    }

    @Test
    void read_shouldDeriveUsed_whenReportedUsedIsNotANumber() {
        final HttpHeaders headers = HttpHeaders.of(
                RATE_LIMIT_LIMIT, "60",
                RATE_LIMIT_REMAINING, "55",
                RATE_LIMIT_USED, "many",
                RATE_LIMIT_RESET, "1767225600",
                RATE_LIMIT_RESOURCE, " ");

        final GitHubRateLimitSnapshot snapshot =
                GitHubRateLimitReading.read(headers, NOW).orElseThrow();

        assertSoftly(softly -> {
            softly.assertThat(snapshot.used()).isEqualTo(5);
            softly.assertThat(snapshot.name()).isEqualTo(GitHubRateLimitSnapshot.UNKNOWN_NAME);
        });
    }

    @Test
    void read_shouldKeepZeroUsed_whenRemainingExceedsLimit() {
        final HttpHeaders headers =
                HttpHeaders.of(RATE_LIMIT_LIMIT, "10", RATE_LIMIT_REMAINING, "12", RATE_LIMIT_RESET, "1767225600");

        assertThat(GitHubRateLimitReading.read(headers, NOW).orElseThrow().used())
                .isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"limit", "remaining", "reset"})
    void read_shouldBeEmpty_whenARequiredHeaderIsMissing(final String missing) {
        HttpHeaders headers = HttpHeaders.empty();
        if (!"limit".equals(missing)) {
            headers = headers.with(RATE_LIMIT_LIMIT, "60");
        }
        if (!"remaining".equals(missing)) {
            headers = headers.with(RATE_LIMIT_REMAINING, "55");
        }
        if (!"reset".equals(missing)) {
            headers = headers.with(RATE_LIMIT_RESET, "1767225600");
        }

        assertThat(GitHubRateLimitReading.read(headers, NOW)).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"abc", "-1", "9999999999999999999999"})
    void read_shouldBeEmpty_whenAHeaderIsInvalid(final String value) {
        final HttpHeaders headers =
                HttpHeaders.of(RATE_LIMIT_LIMIT, "60", RATE_LIMIT_REMAINING, value, RATE_LIMIT_RESET, "1767225600");

        assertThat(GitHubRateLimitReading.read(headers, NOW)).isEmpty();
    }

    @Test
    void read_shouldBeEmpty_whenResetIsNotAnInstant() {
        final HttpHeaders headers = HttpHeaders.of(
                RATE_LIMIT_LIMIT, "60", RATE_LIMIT_REMAINING, "5", RATE_LIMIT_RESET, "9223372036854775807");

        assertThat(GitHubRateLimitReading.read(headers, NOW)).isEmpty();
    }

    @Test
    void read_shouldBeEmpty_whenResetIsNotANumber() {
        final HttpHeaders headers =
                HttpHeaders.of(RATE_LIMIT_LIMIT, "60", RATE_LIMIT_REMAINING, "5", RATE_LIMIT_RESET, "tomorrow");

        assertThat(GitHubRateLimitReading.read(headers, NOW)).isEmpty();
    }

    @Test
    void read_shouldBeEmpty_whenLimitIsNegative() {
        final HttpHeaders headers =
                HttpHeaders.of(RATE_LIMIT_LIMIT, "-5", RATE_LIMIT_REMAINING, "5", RATE_LIMIT_RESET, "1767225600");

        assertThat(GitHubRateLimitReading.read(headers, NOW)).isEmpty();
    }

    @Test
    void read_shouldDeriveUsed_whenReportedUsedIsNegative() {
        final HttpHeaders headers = HttpHeaders.of(
                RATE_LIMIT_LIMIT, "60",
                RATE_LIMIT_REMAINING, "55",
                RATE_LIMIT_USED, "-3",
                RATE_LIMIT_RESET, "1767225600");

        assertThat(GitHubRateLimitReading.read(headers, NOW).orElseThrow().used())
                .isEqualTo(5);
    }

    @Test
    void read_shouldThrow_whenAnArgumentIsNull() {
        assertSoftly(softly -> {
            softly.assertThat(catchThrowable(() -> GitHubRateLimitReading.read(null, NOW)))
                    .isInstanceOf(NullPointerException.class);
            softly.assertThat(catchThrowable(() -> GitHubRateLimitReading.read(HttpHeaders.empty(), null)))
                    .isInstanceOf(NullPointerException.class);
        });
    }

    @Test
    void isSameQuota_shouldCompareTheSpentRequests_whenWindowAndFiguresAreEqual() {
        final Instant reset = NOW.plusSeconds(60);
        final GitHubRateLimitSnapshot first = new GitHubRateLimitSnapshot("core", 60, 50, 10, reset, NOW);
        final GitHubRateLimitSnapshot sameQuota = new GitHubRateLimitSnapshot("core", 60, 50, 10, reset, NOW);
        final GitHubRateLimitSnapshot otherUsed = new GitHubRateLimitSnapshot("core", 60, 50, 9, reset, NOW);

        assertSoftly(softly -> {
            softly.assertThat(GitHubRateLimitReading.INSTANCE.isSameQuota(first, sameQuota))
                    .isTrue();
            softly.assertThat(GitHubRateLimitReading.INSTANCE.isSameQuota(first, otherUsed))
                    .isFalse();
        });
    }
}
