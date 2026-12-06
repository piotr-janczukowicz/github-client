package io.github.piotr_janczukowicz.github.client.ratelimit;

import static io.github.piotr_janczukowicz.util.ValidationUtils.requireAtLeast;
import static io.github.piotr_janczukowicz.util.ValidationUtils.requireNonNull;
import static io.github.piotr_janczukowicz.util.ValidationUtils.requireNotBlank;

import java.io.Serial;
import java.io.Serializable;
import java.time.Duration;
import java.time.Instant;

/**
 * Quota of one GitHub rate-limit resource as reported by the {@code X-RateLimit-*} headers of a response.
 *
 * <p>GitHub sends these headers on successful responses as well as on rejected ones, so a client can see how much of a
 * budget is left without spending a request on {@code GET /rate_limit}. A snapshot is taken at {@link #observedAt()}
 * and only describes the quota at that moment.
 *
 * @param name rate-limit resource such as {@code core}, {@code search} or {@code graphql}
 * @param limit requests allowed in the current window
 * @param remaining requests left in the current window
 * @param used requests spent in the current window
 * @param resetAt when the window resets
 * @param observedAt when the response carrying these values was received
 */
public record GitHubRateLimitSnapshot(
        String name, int limit, int remaining, int used, Instant resetAt, Instant observedAt) implements Serializable {

    /**
     * Name of a response that carries quota headers but no {@code X-RateLimit-Resource}. It is a name of its own, so
     * that such a response never overwrites the quota of {@code core}.
     */
    public static final String UNKNOWN_NAME = "unknown";

    @Serial
    private static final long serialVersionUID = 1L;

    public GitHubRateLimitSnapshot {
        requireNotBlank(name, "name");
        requireAtLeast(limit, 0, "limit");
        requireAtLeast(remaining, 0, "remaining");
        requireAtLeast(used, 0, "used");
        requireNonNull(resetAt, "resetAt");
        requireNonNull(observedAt, "observedAt");
    }

    /**
     * Whether no request is left in the current window.
     *
     * @return {@code true} when {@link #remaining()} is {@code 0}
     */
    public boolean isExhausted() {
        return remaining == 0;
    }

    /**
     * Time left until the window resets, never negative.
     *
     * <p>{@link #resetAt()} is on GitHub's clock and {@code now} is on yours, so the result is exact only when the two
     * agree. This snapshot keeps no server date to correct for a difference; for a wait that is corrected for it, use
     * {@link io.github.piotr_janczukowicz.github.client.exception.GitHubRateLimitException#retryAt()} on a rate-limit
     * exception.
     *
     * @param now current time
     * @return duration until {@link #resetAt()}, or {@link Duration#ZERO} when it has passed
     * @throws NullPointerException if {@code now} is {@code null}
     */
    public Duration untilReset(final Instant now) {
        requireNonNull(now, "now");
        final Duration left = Duration.between(now, resetAt);
        return left.isNegative() ? Duration.ZERO : left;
    }
}
