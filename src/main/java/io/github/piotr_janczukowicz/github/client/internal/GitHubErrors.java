package io.github.piotr_janczukowicz.github.client.internal;

import static io.github.piotr_janczukowicz.util.StringUtils.isBlank;
import static io.github.piotr_janczukowicz.util.ValidationUtils.requireNonNull;

import io.github.piotr_janczukowicz.github.client.exception.GitHubApiException;
import io.github.piotr_janczukowicz.github.client.exception.GitHubForbiddenException;
import io.github.piotr_janczukowicz.github.client.exception.GitHubNotFoundException;
import io.github.piotr_janczukowicz.github.client.exception.GitHubRateLimitException;
import io.github.piotr_janczukowicz.github.client.exception.GitHubUnauthorizedException;
import io.github.piotr_janczukowicz.github.client.exception.GitHubValidationError;
import io.github.piotr_janczukowicz.github.client.exception.GitHubValidationException;
import io.github.piotr_janczukowicz.github.client.ratelimit.GitHubRateLimitSnapshot;
import io.github.piotr_janczukowicz.github.json.GitHubJsonCodecs;
import io.github.piotr_janczukowicz.http.HttpErrorBodies;
import io.github.piotr_janczukowicz.http.HttpMethod;
import io.github.piotr_janczukowicz.http.HttpResponse;
import io.github.piotr_janczukowicz.http.client.HttpErrorMapper;
import io.github.piotr_janczukowicz.http.client.internal.ErrorBodyReader;
import io.github.piotr_janczukowicz.http.client.internal.ErrorBodyReader.ErrorBody;
import io.github.piotr_janczukowicz.json.JsonCodec;
import io.github.piotr_janczukowicz.util.ListUtils;
import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.jspecify.annotations.Nullable;

/**
 * Maps the error responses of GitHub to {@link GitHubApiException}s: the status chooses the type, and a rate-limited
 * response, whatever its status, is a {@link GitHubRateLimitException}. The message, documentation URL and validation
 * errors of the body are kept with control characters and invisible formatting replaced by spaces; the raw body is kept
 * as received.
 *
 * <p>An instance maps the failed responses of one client and reads time from the clock that stamps the rate-limit quota
 * of that client.
 */
final class GitHubErrors implements HttpErrorMapper {

    private static final JsonCodec CODEC = GitHubJsonCodecs.defaults();

    private final Clock clock;

    /**
     * Mapper that reads time from {@code clock}.
     *
     * @param clock time source of the rate-limit decisions
     * @throws NullPointerException if {@code clock} is {@code null}
     */
    GitHubErrors(final Clock clock) {
        this.clock = requireNonNull(clock, "clock");
    }

    @Override
    public RuntimeException map(final HttpMethod method, final HttpResponse response, final URI requestUri) {
        return toException(method, response, requestUri, clock);
    }

    @Override
    public RuntimeException redirectFailure(
            final HttpResponse response,
            final String message,
            final @Nullable String rawBody,
            final @Nullable HttpMethod method,
            final URI uri) {
        return new GitHubApiException(response.statusCode(), message, null, rawBody, response.headers(), method, uri);
    }

    static GitHubApiException toException(
            final HttpMethod method, final HttpResponse response, final URI requestUri, final Clock clock) {
        requireNonNull(method, "method");
        requireNonNull(response, "response");
        requireNonNull(requestUri, "requestUri");
        requireNonNull(clock, "clock");

        final ErrorBody<GitHubErrorBody> read = ErrorBodyReader.read(response, CODEC, GitHubErrorBody.class, "GitHub");
        final GitHubErrorBody body = read.body();
        final ParsedError parsed = body == null
                ? new ParsedError(read.fallbackMessage(), null, List.of(), read.rawBody())
                : fromBody(body, read.fallbackMessage(), read.rawBody());
        final Failure failure = new Failure(response, parsed, method, requestUri);
        final Optional<GitHubRateLimitInfo> rateLimit = GitHubRateLimitInfo.from(response, clock);
        if (rateLimit.isPresent()) {
            return failure.rateLimited(rateLimit.orElseThrow());
        }

        return switch (response.status().orElse(null)) {
            case UNAUTHORIZED -> failure.unauthorized();
            case FORBIDDEN -> failure.forbidden();
            case NOT_FOUND -> failure.notFound();
            case UNPROCESSABLE_ENTITY -> failure.invalid();
            case null, default -> failure.generic();
        };
    }

    private static ParsedError fromBody(
            final GitHubErrorBody body, final String fallbackMessage, final @Nullable String rawBody) {
        final String jsonMessage = HttpErrorBodies.scrubbed(body.message());
        final String message = jsonMessage == null || isBlank(jsonMessage) ? fallbackMessage : jsonMessage;
        final String documentationUrl = HttpErrorBodies.scrubbed(body.documentationUrl());
        return new ParsedError(
                message,
                documentationUrl == null || isBlank(documentationUrl) ? null : documentationUrl,
                body.errors().stream().map(GitHubErrors::scrubbed).toList(),
                rawBody);
    }

    private static GitHubValidationError scrubbed(final GitHubValidationError error) {
        return new GitHubValidationError(
                HttpErrorBodies.scrubbed(error.resource()),
                HttpErrorBodies.scrubbed(error.field()),
                HttpErrorBodies.scrubbed(error.code()),
                HttpErrorBodies.scrubbed(error.message()));
    }

    private record ParsedError(
            String message,
            @Nullable String documentationUrl,
            List<GitHubValidationError> errors,
            @Nullable String rawBody) {

        ParsedError {
            requireNonNull(message, "message");
            errors = ListUtils.copyOf(errors, "errors");
        }
    }

    private record Failure(HttpResponse response, ParsedError parsed, HttpMethod method, URI uri) {

        GitHubApiException generic() {
            return new GitHubApiException(
                    response.statusCode(),
                    parsed.message(),
                    parsed.documentationUrl(),
                    parsed.rawBody(),
                    response.headers(),
                    method,
                    uri);
        }

        GitHubApiException unauthorized() {
            return new GitHubUnauthorizedException(
                    response.statusCode(),
                    parsed.message(),
                    parsed.documentationUrl(),
                    parsed.rawBody(),
                    response.headers(),
                    method,
                    uri);
        }

        GitHubApiException forbidden() {
            return new GitHubForbiddenException(
                    response.statusCode(),
                    parsed.message(),
                    parsed.documentationUrl(),
                    parsed.rawBody(),
                    GitHubSsoHeaders.authorizationUrl(response.headers()).orElse(null),
                    response.headers(),
                    method,
                    uri);
        }

        GitHubApiException notFound() {
            return new GitHubNotFoundException(
                    response.statusCode(),
                    parsed.message(),
                    parsed.documentationUrl(),
                    parsed.rawBody(),
                    response.headers(),
                    method,
                    uri);
        }

        GitHubApiException rateLimited(final GitHubRateLimitInfo info) {
            final Instant now = info.observedAt();
            final GitHubRateLimitSnapshot rateLimit =
                    GitHubRateLimitReading.read(response.headers(), now).orElse(null);
            return new GitHubRateLimitException(
                    parsed.message() + " [" + info.describe() + "]",
                    parsed.documentationUrl(),
                    new GitHubRateLimitException.ResponseDetails(
                            response.statusCode(), parsed.rawBody(), response.headers(), method, uri),
                    rateLimit,
                    info.retryAt(),
                    info.resource(),
                    info.kind());
        }

        GitHubApiException invalid() {
            return new GitHubValidationException(
                    response.statusCode(),
                    parsed.message(),
                    parsed.documentationUrl(),
                    parsed.rawBody(),
                    parsed.errors(),
                    response.headers(),
                    method,
                    uri);
        }
    }
}
