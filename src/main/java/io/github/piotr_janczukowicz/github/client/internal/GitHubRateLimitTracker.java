package io.github.piotr_janczukowicz.github.client.internal;

import static io.github.piotr_janczukowicz.util.ValidationUtils.requireNonNull;

import io.github.piotr_janczukowicz.github.client.ratelimit.GitHubRateLimitListener;
import io.github.piotr_janczukowicz.github.client.ratelimit.GitHubRateLimitSnapshot;
import io.github.piotr_janczukowicz.http.HttpHeaders;
import io.github.piotr_janczukowicz.http.client.internal.RateLimitTracker;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import org.jspecify.annotations.Nullable;

/**
 * Reads the quota of every response that reports one and keeps the latest per resource, as {@link RateLimitTracker}
 * does.
 */
final class GitHubRateLimitTracker {

    private final Clock clock;
    private final RateLimitTracker<GitHubRateLimitSnapshot> quotas;

    GitHubRateLimitTracker(final @Nullable GitHubRateLimitListener listener, final Clock clock) {
        this.clock = requireNonNull(clock, "clock");
        this.quotas = new RateLimitTracker<>(new Reader(), listener == null ? null : listener::onRateLimit);
    }

    /**
     * Records the quota of a response, if its headers carry one.
     *
     * @param headers headers of the response
     */
    void observe(final HttpHeaders headers) {
        GitHubRateLimitSnapshot.from(requireNonNull(headers, "headers"), clock.instant())
                .ifPresent(quotas::observe);
    }

    Optional<GitHubRateLimitSnapshot> last() {
        return quotas.last();
    }

    Optional<GitHubRateLimitSnapshot> last(final String resource) {
        return quotas.last(resource);
    }

    Map<String, GitHubRateLimitSnapshot> all() {
        return quotas.all();
    }

    private static final class Reader implements RateLimitTracker.Reader<GitHubRateLimitSnapshot> {

        @Override
        public String name(final GitHubRateLimitSnapshot snapshot) {
            return snapshot.resource();
        }

        @Override
        public int limit(final GitHubRateLimitSnapshot snapshot) {
            return snapshot.limit();
        }

        @Override
        public int remaining(final GitHubRateLimitSnapshot snapshot) {
            return snapshot.remaining();
        }

        @Override
        public Instant resetAt(final GitHubRateLimitSnapshot snapshot) {
            return snapshot.resetAt();
        }

        @Override
        public boolean isSameQuota(final GitHubRateLimitSnapshot first, final GitHubRateLimitSnapshot second) {
            return first.resetAt().equals(second.resetAt())
                    && first.remaining() == second.remaining()
                    && first.limit() == second.limit()
                    && first.used() == second.used();
        }
    }
}
