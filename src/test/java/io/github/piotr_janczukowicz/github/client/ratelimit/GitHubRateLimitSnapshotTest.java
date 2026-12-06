package io.github.piotr_janczukowicz.github.client.ratelimit;

import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.SoftAssertions.assertSoftly;

import io.github.piotr_janczukowicz.testsupport.UnitTest;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

@UnitTest
class GitHubRateLimitSnapshotTest {

    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");

    @Test
    void isExhausted_shouldBeTrue_whenNothingRemains() {
        final Instant reset = NOW.plusSeconds(60);

        assertSoftly(softly -> {
            softly.assertThat(new GitHubRateLimitSnapshot("core", 60, 0, 60, reset, NOW).isExhausted())
                    .isTrue();
            softly.assertThat(new GitHubRateLimitSnapshot("core", 60, 1, 59, reset, NOW).isExhausted())
                    .isFalse();
        });
    }

    @Test
    void untilReset_shouldBeZero_whenTheResetHasPassed() {
        final GitHubRateLimitSnapshot snapshot =
                new GitHubRateLimitSnapshot("core", 60, 1, 59, NOW.plusSeconds(60), NOW);

        assertSoftly(softly -> {
            softly.assertThat(snapshot.untilReset(NOW)).isEqualTo(Duration.ofSeconds(60));
            softly.assertThat(snapshot.untilReset(NOW.plusSeconds(61))).isEqualTo(Duration.ZERO);
        });
    }

    @Test
    void constructor_shouldReject_whenValuesInvalid() {
        final Instant reset = NOW.plusSeconds(60);

        assertSoftly(softly -> {
            softly.assertThat(catchThrowable(() -> new GitHubRateLimitSnapshot(" ", 1, 1, 0, reset, NOW)))
                    .isInstanceOf(IllegalArgumentException.class);
            softly.assertThat(catchThrowable(() -> new GitHubRateLimitSnapshot("core", -1, 1, 0, reset, NOW)))
                    .isInstanceOf(IllegalArgumentException.class);
            softly.assertThat(catchThrowable(() -> new GitHubRateLimitSnapshot("core", 1, 1, 0, null, NOW)))
                    .isInstanceOf(NullPointerException.class);
            softly.assertThat(catchThrowable(
                            () -> new GitHubRateLimitSnapshot("core", 1, 1, 0, reset, NOW).untilReset(null)))
                    .isInstanceOf(NullPointerException.class);
        });
    }
}
