package io.github.piotr_janczukowicz.github.client.internal;

import static io.github.piotr_janczukowicz.util.ValidationUtils.isNonPositive;

import io.github.piotr_janczukowicz.github.GitHubHeaders;
import io.github.piotr_janczukowicz.github.client.exception.GitHubRateLimitException;
import io.github.piotr_janczukowicz.github.json.GitHubJsonCodecs;
import io.github.piotr_janczukowicz.graphql.GraphQLError;
import io.github.piotr_janczukowicz.http.HttpErrorBodies;
import io.github.piotr_janczukowicz.http.HttpResponse;
import io.github.piotr_janczukowicz.http.HttpStatus;
import io.github.piotr_janczukowicz.http.client.internal.GraphQLErrors;
import io.github.piotr_janczukowicz.http.client.internal.RateLimitHeaders;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Decides from the status, the headers and the body of a response whether GitHub rejected the request because of a rate
 * limit, and whether the limit is the primary or a secondary one.
 */
final class GitHubRateLimitClassifiers {

    private static final Logger LOG = LoggerFactory.getLogger(GitHubRateLimitClassifiers.class);

    private static final String RATE_LIMITED = "RATE_LIMITED";
    private static final String SECONDARY_MESSAGE = "secondary rate limit";
    private static final String ABUSE_MESSAGE = "abuse detection";
    private static final String SECONDARY_DOCUMENTATION = "secondary-rate-limit";
    private static final String ABUSE_DOCUMENTATION = "abuse-rate-limit";

    private GitHubRateLimitClassifiers() {
        throw new UnsupportedOperationException("Utility class");
    }

    /**
     * Classifies {@code response} from its status, its error message and its headers. Only HTTP 429 and 403 can be a
     * rate limit.
     *
     * <p>A body that names a secondary limit makes the response {@link GitHubRateLimitException.Kind#SECONDARY},
     * whatever the headers say, and otherwise {@code X-RateLimit-Remaining: 0} makes it
     * {@link GitHubRateLimitException.Kind#PRIMARY}. A 429 that is neither is secondary. A 403 that is neither is a
     * rate limit only when it carries a positive {@code Retry-After} together with {@code X-RateLimit-*} headers, which
     * GitHub sends on every REST response; a {@code Retry-After} alone, as a proxy might add, is not evidence of a rate
     * limit.
     *
     * @param response HTTP response
     * @param clock clock for an HTTP-date {@code Retry-After} in a response without a {@code Date}
     * @return the kind of limit, or empty when the response is not a rate-limit response
     */
    static Optional<GitHubRateLimitException.Kind> classify(final HttpResponse response, final Clock clock) {
        final boolean isTooManyRequests = response.hasStatus(HttpStatus.TOO_MANY_REQUESTS);
        if (!isTooManyRequests && !response.hasStatus(HttpStatus.FORBIDDEN)) {
            return Optional.empty();
        }

        if (isSecondaryMessage(response)) {
            return classified(
                    response, GitHubRateLimitException.Kind.SECONDARY, "the body names a secondary rate limit");
        }

        if (isRemainingZero(response)) {
            return classified(response, GitHubRateLimitException.Kind.PRIMARY, "X-RateLimit-Remaining is 0");
        }

        if (isTooManyRequests) {
            return classified(response, GitHubRateLimitException.Kind.SECONDARY, "HTTP 429 without a primary limit");
        }
        if (hasRetryAfter(response, clock) && hasRateLimitHeaders(response)) {
            return classified(
                    response,
                    GitHubRateLimitException.Kind.SECONDARY,
                    "HTTP 403 with a positive Retry-After and X-RateLimit headers");
        }

        LOG.atDebug()
                .setMessage("HTTP {} is not a rate limit: no secondary-limit text, remaining is not 0, and no"
                        + " Retry-After together with X-RateLimit headers")
                .addArgument(response::statusCode)
                .log();
        return Optional.empty();
    }

    /**
     * Classifies the answer of the GraphQL endpoint that carries its errors in a 200 response. The body must be at most
     * 8 KiB of JSON with an {@code errors} list. An entry whose {@code message} names a secondary limit makes the
     * response {@link GitHubRateLimitException.Kind#SECONDARY}. An entry whose {@code type}, or else
     * {@code extensions.code}, is {@code RATE_LIMITED} makes it {@link GitHubRateLimitException.Kind#PRIMARY}, but only
     * together with {@code X-RateLimit-Remaining: 0}: a response that spent the last point and carries data is not a
     * rate limit.
     *
     * @param response the 200 response of the GraphQL endpoint
     * @return the kind of limit, or empty when the response is not a rate-limit response
     */
    static Optional<GitHubRateLimitException.Kind> classifyGraphQlErrors(final HttpResponse response) {
        final List<GraphQLError> errors =
                response.mapBody(body -> GraphQLErrors.read(body, HttpErrorBodies.ERROR_BODY_SCAN_BYTES), List::of);
        if (errors.stream().anyMatch(error -> isSecondaryLimitMentioned(error.message()))) {
            return classified(
                    response, GitHubRateLimitException.Kind.SECONDARY, "a GraphQL error names a secondary rate limit");
        }
        if (isRemainingZero(response) && errors.stream().anyMatch(GitHubRateLimitClassifiers::isRateLimitedError)) {
            return classified(
                    response,
                    GitHubRateLimitException.Kind.PRIMARY,
                    "a GraphQL error is RATE_LIMITED and X-RateLimit-Remaining is 0");
        }
        return Optional.empty();
    }

    /**
     * Whether the body of {@code response} says that a secondary rate limit was hit. A body of at most 8 KiB that is a
     * GitHub error object is judged by its {@code message} ("secondary rate limit", or the older "abuse detection") and
     * its {@code documentation_url} ({@code secondary-rate-limit}, {@code abuse-rate-limit}). Any other body is
     * searched for the two phrases in its first 8 KiB.
     *
     * @param response HTTP response
     * @return {@code true} when the body names a secondary limit
     */
    static boolean isSecondaryMessage(final HttpResponse response) {
        return response.mapBody(GitHubRateLimitClassifiers::isSecondaryBody, () -> false);
    }

    /**
     * {@code Retry-After} as a delay, when it is positive. A zero, negative or unparsable value is absent.
     *
     * @param response HTTP response
     * @param clock clock for an HTTP-date value in a response without a {@code Date}
     * @return the delay, or empty
     */
    static Optional<Duration> retryAfter(final HttpResponse response, final Clock clock) {
        return response.retryAfter(clock).filter(delay -> !isNonPositive(delay));
    }

    /**
     * Value of {@code X-RateLimit-Remaining} when it is zero. A value that is not a number is not zero.
     *
     * @param response HTTP response
     * @return {@code true} when remaining parses to {@code 0}
     */
    private static boolean isRemainingZero(final HttpResponse response) {
        return RateLimitHeaders.isSpent(response.headers(), GitHubHeaders.RATE_LIMIT_REMAINING);
    }

    private static boolean isRateLimitedError(final GraphQLError error) {
        return RATE_LIMITED.equals(error.type())
                || RATE_LIMITED.equals(error.extensions().get("code"));
    }

    private static boolean hasRetryAfter(final HttpResponse response, final Clock clock) {
        return retryAfter(response, clock).isPresent();
    }

    private static boolean hasRateLimitHeaders(final HttpResponse response) {
        return response.header(GitHubHeaders.RATE_LIMIT_LIMIT).isPresent()
                || response.header(GitHubHeaders.RATE_LIMIT_REMAINING).isPresent();
    }

    private static boolean isSecondaryBody(final byte[] bytes) {
        if (bytes.length <= HttpErrorBodies.ERROR_BODY_SCAN_BYTES) {
            try {
                final GitHubErrorBody body = GitHubJsonCodecs.defaults().decode(bytes, GitHubErrorBody.class);
                return isSecondaryLimitMentioned(body.message())
                        || isSecondaryLimitDocumentation(body.documentationUrl());
            } catch (final RuntimeException unused) {
                // Not a GitHub error object (a proxy's page, say): the phrases are looked for in the raw text.
                LOG.atDebug()
                        .setMessage("A {} byte error body is not a GitHub error object ({}); scanning its text instead")
                        .addArgument(bytes.length)
                        .addArgument(unused.getClass().getSimpleName())
                        .log();
                return isSecondaryLimitMentioned(bytes);
            }
        }
        return isSecondaryLimitMentioned(bytes);
    }

    private static boolean isSecondaryLimitMentioned(final @Nullable String message) {
        if (message == null) {
            return false;
        }
        final String lower = message.toLowerCase(Locale.ROOT);
        return lower.contains(SECONDARY_MESSAGE) || lower.contains(ABUSE_MESSAGE);
    }

    private static boolean isSecondaryLimitMentioned(final byte[] bytes) {
        final String prefix = new String(
                        bytes, 0, Math.min(bytes.length, HttpErrorBodies.ERROR_BODY_SCAN_BYTES), StandardCharsets.UTF_8)
                .toLowerCase(Locale.ROOT);
        return prefix.contains(SECONDARY_MESSAGE) || prefix.contains(ABUSE_MESSAGE);
    }

    private static boolean isSecondaryLimitDocumentation(final @Nullable String documentationUrl) {
        return documentationUrl != null
                && (documentationUrl.contains(SECONDARY_DOCUMENTATION)
                        || documentationUrl.contains(ABUSE_DOCUMENTATION));
    }

    private static Optional<GitHubRateLimitException.Kind> classified(
            final HttpResponse response, final GitHubRateLimitException.Kind kind, final String reason) {
        LOG.atDebug()
                .setMessage("HTTP {} classified as a {} rate limit: {}")
                .addArgument(response::statusCode)
                .addArgument(kind)
                .addArgument(reason)
                .log();
        return Optional.of(kind);
    }
}
