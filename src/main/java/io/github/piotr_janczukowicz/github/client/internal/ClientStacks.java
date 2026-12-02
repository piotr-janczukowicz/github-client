package io.github.piotr_janczukowicz.github.client.internal;

import static io.github.piotr_janczukowicz.util.ValidationUtils.requireNonNull;

import io.github.piotr_janczukowicz.github.GitHubHeaders;
import io.github.piotr_janczukowicz.github.client.GitHubClientConfiguration;
import io.github.piotr_janczukowicz.github.client.ratelimit.GitHubRateLimitDetector;
import io.github.piotr_janczukowicz.http.HttpHeaderNames;
import io.github.piotr_janczukowicz.http.client.authentication.AuthenticationProvider;
import io.github.piotr_janczukowicz.http.client.internal.ClientStack;
import io.github.piotr_janczukowicz.http.client.internal.RetryingTransports;
import io.github.piotr_janczukowicz.http.transport.HttpTransport;
import io.github.piotr_janczukowicz.http.transport.HttpTransportConfiguration;
import io.github.piotr_janczukowicz.http.transport.RateLimitDetector;
import io.github.piotr_janczukowicz.http.transport.RetryConfiguration;
import io.github.piotr_janczukowicz.http.transport.RetryingHttpTransport;
import io.github.piotr_janczukowicz.http.uri.HttpUris;
import java.time.Clock;
import java.time.Duration;
import java.util.Set;
import java.util.random.RandomGenerator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Builds the transport stack and the client on it. Exported only to the modules that build clients over their own
 * transport; it is not part of the API.
 */
public final class ClientStacks {

    private static final Logger LOG = LoggerFactory.getLogger(ClientStacks.class);

    // The representation of a GitHub response depends on Accept and on the REST API version, so both key the cache.
    private static final Set<String> CONDITIONAL_CACHE_VARYING_HEADERS =
            Set.of(HttpHeaderNames.ACCEPT, GitHubHeaders.API_VERSION);

    private ClientStacks() {
        throw new UnsupportedOperationException("Utility class");
    }

    /**
     * Wraps {@code delegate} in the retry layer of the GitHub stack, with GitHub's rate-limit detector.
     *
     * @param delegate transport to retry
     * @param retry retry settings
     * @return retrying transport that closes {@code delegate} when it is closed
     * @throws NullPointerException if an argument is {@code null}
     */
    public static HttpTransport retrying(final HttpTransport delegate, final RetryConfiguration retry) {
        return new RetryingHttpTransport(requireNonNull(delegate, "delegate"), retry, GitHubRateLimitDetector.INSTANCE);
    }

    /**
     * Wraps {@code delegate} in the retry layer of the GitHub stack, with GitHub's rate-limit detector, a given pause
     * and a given clock.
     *
     * @param delegate transport to retry
     * @param retry retry settings
     * @param sleeper pause between attempts
     * @param clock time source for reset times and gate blocks
     * @return retrying transport that closes {@code delegate} when it is closed
     * @throws NullPointerException if an argument is {@code null}
     */
    public static RetryingHttpTransport retrying(
            final HttpTransport delegate,
            final RetryConfiguration retry,
            final RetryingHttpTransport.Sleeper sleeper,
            final Clock clock) {
        return RetryingTransports.create(delegate, retry, GitHubRateLimitDetector.INSTANCE, sleeper, clock);
    }

    /**
     * Wraps {@code delegate} in the retry layer of the GitHub stack, with GitHub's rate-limit detector, a given pause,
     * clock and jitter source.
     *
     * @param delegate transport to retry
     * @param retry retry settings
     * @param sleeper pause between attempts
     * @param clock time source for reset times and gate blocks
     * @param random jitter source
     * @return retrying transport that closes {@code delegate} when it is closed
     * @throws NullPointerException if an argument is {@code null}
     */
    public static RetryingHttpTransport retrying(
            final HttpTransport delegate,
            final RetryConfiguration retry,
            final RetryingHttpTransport.Sleeper sleeper,
            final Clock clock,
            final RandomGenerator random) {
        return RetryingTransports.create(delegate, retry, GitHubRateLimitDetector.INSTANCE, sleeper, clock, random);
    }

    /**
     * Builds the GitHub stack over {@code base} and returns a builder of the client on it. The builder's client owns
     * the stack: if the client cannot be built, {@code build()} of the returned builder closes the stack. If a
     * decorator or the builder refuses an argument, {@code base} is closed here and the rejection is rethrown.
     *
     * @param base transport at the bottom of the stack, closed with the client or on a refusal
     * @param auth source of the bearer token
     * @param userAgent application name sent as {@code User-Agent}
     * @param configuration concurrency, retry and listener configuration
     * @param mutationInterval least time between the starts of two mutations; zero (GHES only, see
     *     {@link GitHubClientConfiguration}) leaves the mutations unpaced
     * @param retrying builds the retry layer over the pacing layer, with GitHub's rate-limit detector
     * @return builder of the client
     */
    public static DefaultGitHubClient.Builder assemble(
            final HttpTransport base,
            final AuthenticationProvider auth,
            final String userAgent,
            final GitHubClientConfiguration configuration,
            final Duration mutationInterval,
            final RetryLayer retrying) {
        final HttpTransport stack;
        try {
            final HttpTransportConfiguration transport = configuration.transport();
            logStack(configuration, transport, mutationInterval);
            stack = ClientStack.assemble(
                    base,
                    transport,
                    configuration.retry(),
                    GitHubRateLimitDetector.INSTANCE,
                    mutationInterval,
                    configuration.conditionalCache(),
                    CONDITIONAL_CACHE_VARYING_HEADERS,
                    retrying::apply);
        } catch (final RuntimeException rejected) {
            logRefused(rejected);
            throw rejected;
        }
        try {
            return DefaultGitHubClient.builder(stack, configuration, auth).userAgent(userAgent);
        } catch (final RuntimeException rejected) {
            // The builder refused an argument, so no client owns the stack yet, and it is released here.
            logRefused(rejected);
            stack.close();
            throw rejected;
        }
    }

    private static void logRefused(final RuntimeException rejected) {
        LOG.atDebug()
                .setMessage("The GitHub client was refused with {}: {}; the transport is closed")
                .addArgument(rejected.getClass().getName())
                .addArgument(rejected.getMessage())
                .log();
    }

    private static void logStack(
            final GitHubClientConfiguration configuration,
            final HttpTransportConfiguration transport,
            final Duration mutationInterval) {
        LOG.atDebug()
                .setMessage("GitHub client stack for {}: at most {} concurrent request(s), mutation pacing {}, retry"
                        + " attempts {}, conditional cache {} entries")
                .addArgument(() -> HttpUris.describeSafe(configuration.baseUri()))
                .addArgument(transport.maxConcurrentRequests())
                .addArgument(() -> mutationInterval.isZero() ? "off" : mutationInterval)
                .addArgument(() -> configuration.retry().attempts())
                .addArgument(configuration.conditionalCache().maxEntries())
                .log();
    }

    @FunctionalInterface
    public interface RetryLayer {

        /**
         * Wraps {@code delegate} in a retry layer.
         *
         * @param delegate transport to retry
         * @param retry retry settings
         * @param detector recognizes rate-limited responses
         * @return transport that closes {@code delegate} when it is closed
         */
        HttpTransport apply(HttpTransport delegate, RetryConfiguration retry, RateLimitDetector detector);
    }
}
