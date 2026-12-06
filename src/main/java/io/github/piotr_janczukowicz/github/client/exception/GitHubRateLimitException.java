package io.github.piotr_janczukowicz.github.client.exception;

import static io.github.piotr_janczukowicz.util.ValidationUtils.requireNonNull;

import io.github.piotr_janczukowicz.github.client.ratelimit.GitHubRateLimitSnapshot;
import io.github.piotr_janczukowicz.http.HttpHeaders;
import io.github.piotr_janczukowicz.http.HttpMethod;
import io.github.piotr_janczukowicz.http.transport.RateLimitGateHeaders;
import java.io.Serial;
import java.net.URI;
import java.time.Instant;
import java.util.Optional;
import org.jspecify.annotations.Nullable;

/**
 * GitHub refused the request because the caller exceeded a rate limit.
 *
 * <p>It is HTTP 429 or 403, classified by its status, headers and error body: a secondary rate limit when the error
 * body says so ("secondary rate limit", the older "abuse detection", or a {@code documentation_url} about secondary or
 * abuse limits), a primary limit when {@code X-RateLimit-Remaining} is {@code 0}, any other 429 (secondary), and a 403
 * with a positive {@code Retry-After} together with {@code X-RateLimit-*} headers (secondary). A 403 that is only a
 * permission denial is {@link GitHubForbiddenException}, even with a {@code Retry-After} that no {@code X-RateLimit-*}
 * header accompanies. A rejected HEAD has no body, so a secondary limit on HEAD is recognised only by those headers; a
 * HEAD 403 with quota left and no {@code Retry-After} looks like a permission error and is reported as one.
 *
 * <p>The client may have waited out earlier rejections before this one; this exception is the last. When the retry
 * layer's coordination gate refused to send the request because an earlier response set a limit that is still in force,
 * the response behind this exception is that earlier rejection, without a {@code Date} and with {@code Retry-After} set
 * to the time left; no request reached GitHub. {@link #isBlockedLocally()} tells these two cases apart.
 *
 * <p>{@link #rateLimit()} is the quota that the {@code X-RateLimit-*} headers of the response describe.
 * {@link #retryAt()} is the instant at which GitHub's documentation allows the next request. It is the minimum: a
 * caller that retries should add a margin. {@link #kind()} says whether the limit is primary or secondary.
 */
public final class GitHubRateLimitException extends GitHubApiException {

    @Serial
    private static final long serialVersionUID = 1L;

    private final @Nullable GitHubRateLimitSnapshot rateLimit;

    private final @Nullable Instant retryAt;

    private final @Nullable String limitName;

    private final Kind kind;

    private final boolean blockedLocally;

    /**
     * Creates a rate-limit failure with the parsed rate-limit data and the details of the response.
     *
     * @param message GitHub {@code message} field, or a fallback status line
     * @param documentationUrl GitHub {@code documentation_url}, or {@code null}
     * @param response status, body, headers and request of the failed call
     * @param rateLimit the quota that the rate-limit headers describe, or {@code null} if they are missing or unusable
     * @param retryAt earliest instant at which the next request is allowed, or {@code null} if unknown
     * @param limitName the exhausted rate-limit resource, or {@code null} if unknown
     * @param kind primary or secondary
     * @throws NullPointerException if {@code response} or {@code kind} is {@code null}
     */
    public GitHubRateLimitException(
            final String message,
            final @Nullable String documentationUrl,
            final ResponseDetails response,
            final @Nullable GitHubRateLimitSnapshot rateLimit,
            final @Nullable Instant retryAt,
            final @Nullable String limitName,
            final Kind kind) {
        super(
                requireNonNull(response, "response").statusCode(),
                message,
                documentationUrl,
                response.rawBody(),
                response.headers(),
                response.method(),
                response.uri());
        this.rateLimit = rateLimit;
        this.retryAt = retryAt;
        this.limitName = limitName;
        this.kind = requireNonNull(kind, "kind");
        this.blockedLocally = RateLimitGateHeaders.isPresent(response.headers());
    }

    /**
     * The quota that the rate-limit headers of the response describe: the limit, what is left, when it resets and the
     * resource.
     *
     * @return the quota, or empty if the response lacks {@code X-RateLimit-Limit}, {@code X-RateLimit-Remaining} or
     *     {@code X-RateLimit-Reset}, or one of them is not usable
     */
    public Optional<GitHubRateLimitSnapshot> rateLimit() {
        return Optional.ofNullable(rateLimit);
    }

    /**
     * Earliest instant, on the local clock, at which GitHub's documentation allows the next request: the later of the
     * reset and {@code Retry-After} for a primary limit, and {@code Retry-After}, else the reset when
     * {@code X-RateLimit-Remaining} is {@code 0}, else a minute for a secondary one.
     *
     * @return the instant, or empty if it is unknown
     */
    public Optional<Instant> retryAt() {
        return Optional.ofNullable(retryAt);
    }

    /**
     * Whether the limit is a primary (quota exhausted) or a secondary one.
     *
     * @return the kind
     */
    public Kind kind() {
        return kind;
    }

    /**
     * Whether the client refused to send the request because an earlier response reported a limit that is still in
     * force. The rate-limit data of this exception is then that of the earlier rejection, with the time left as
     * {@code Retry-After}, and no request reached GitHub.
     *
     * @return {@code true} when the response behind this exception was replayed by the client, {@code false} when
     *     GitHub sent it
     */
    public boolean isBlockedLocally() {
        return blockedLocally;
    }

    /**
     * The rate-limit resource ({@code X-RateLimit-Resource}) that was exhausted, such as {@code core} or
     * {@code search}.
     *
     * @return the resource, or empty when it is unknown
     */
    public Optional<String> limitName() {
        return Optional.ofNullable(limitName);
    }

    /** Whether a rate limit is a primary or a secondary one. */
    public enum Kind {
        /** The quota of a rate-limit resource is used up. */
        PRIMARY,
        /** A limit on the pace of requests, such as concurrency or content creation. */
        SECONDARY
    }

    /**
     * What the failed response and its request were.
     *
     * @param statusCode HTTP status of the response
     * @param rawBody response body as text, or {@code null}
     * @param headers response headers
     * @param method HTTP method of the request, or {@code null}
     * @param uri request URI, or {@code null}
     */
    public record ResponseDetails(
            int statusCode,
            @Nullable String rawBody,
            HttpHeaders headers,
            @Nullable HttpMethod method,
            @Nullable URI uri) {}
}
