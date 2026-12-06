package io.github.piotr_janczukowicz.github.client.internal;

import static io.github.piotr_janczukowicz.util.ValidationUtils.requireNonNull;

import io.github.piotr_janczukowicz.github.GitHubHeaders;
import io.github.piotr_janczukowicz.github.client.ratelimit.GitHubRateLimitSnapshot;
import io.github.piotr_janczukowicz.http.HttpHeaders;
import io.github.piotr_janczukowicz.http.client.internal.RateLimitHeaders;
import io.github.piotr_janczukowicz.http.client.internal.RateLimitTracker;
import io.github.piotr_janczukowicz.util.StringUtils;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * Reads the quota that a GitHub response reports in its {@code X-RateLimit-*} headers. Two snapshots describe the same
 * quota when the window, the figures and the spent requests are equal.
 */
public final class GitHubRateLimitReading implements RateLimitTracker.Reader<GitHubRateLimitSnapshot> {

    static final GitHubRateLimitReading INSTANCE = new GitHubRateLimitReading();

    private static final int ABSENT = -1;

    private GitHubRateLimitReading() {}

    @Override
    public String name(final GitHubRateLimitSnapshot snapshot) {
        return snapshot.name();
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

    /**
     * Reads the quota of a response.
     *
     * <p>Present when {@code X-RateLimit-Limit}, {@code X-RateLimit-Remaining} and {@code X-RateLimit-Reset} are all
     * valid numbers. A missing {@code X-RateLimit-Used} is taken as {@code limit - remaining}, and a missing or blank
     * {@code X-RateLimit-Resource} as {@value GitHubRateLimitSnapshot#UNKNOWN_NAME}. The numbers are what this response
     * reported: GitHub may serve a later response of the same window from another region with a higher
     * {@code remaining}, so do not depend on exact counts.
     *
     * @param headers response headers
     * @param observedAt when the response was received
     * @return the snapshot, or empty when the response carries no usable quota
     * @throws NullPointerException if an argument is {@code null}
     */
    public static Optional<GitHubRateLimitSnapshot> read(final HttpHeaders headers, final Instant observedAt) {
        requireNonNull(headers, "headers");
        requireNonNull(observedAt, "observedAt");
        final Optional<RateLimitHeaders> quota = RateLimitHeaders.read(
                headers,
                GitHubHeaders.RATE_LIMIT_LIMIT,
                GitHubHeaders.RATE_LIMIT_REMAINING,
                GitHubHeaders.RATE_LIMIT_RESET);
        if (quota.isEmpty()) {
            return Optional.empty();
        }
        final int limit = quota.get().limit();
        final int remaining = quota.get().remaining();
        final int reported = headers.getInt(GitHubHeaders.RATE_LIMIT_USED).orElse(ABSENT);
        final int used = reported >= 0 ? reported : Math.max(0, limit - remaining);
        final String name = Objects.requireNonNullElse(
                StringUtils.stripToNull(
                        headers.get(GitHubHeaders.RATE_LIMIT_RESOURCE).orElse(null)),
                GitHubRateLimitSnapshot.UNKNOWN_NAME);
        return Optional.of(new GitHubRateLimitSnapshot(
                name, limit, remaining, used, quota.get().resetAt(), observedAt));
    }
}
