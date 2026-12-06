package io.github.piotr_janczukowicz.github.client.internal;

import static io.github.piotr_janczukowicz.util.ValidationUtils.requireNonNull;

import io.github.piotr_janczukowicz.github.GitHubHeaders;
import io.github.piotr_janczukowicz.github.client.GitHubClientConfiguration;
import io.github.piotr_janczukowicz.http.HttpHeaderNames;
import io.github.piotr_janczukowicz.http.client.authentication.AuthenticationProvider;
import io.github.piotr_janczukowicz.http.client.internal.ClientStack;
import io.github.piotr_janczukowicz.http.transport.HttpTransport;
import io.github.piotr_janczukowicz.http.transport.RetryConfiguration;
import io.github.piotr_janczukowicz.http.transport.RetryingHttpTransport;
import java.net.URI;
import java.util.Set;

/**
 * Builds the transport stack and the client on it. Exported only to the modules that build clients over their own
 * transport; it is not part of the API.
 */
public final class ClientStacks {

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
     * @param baseUri the API base URI of the client, which tells the detector where its resources and the GraphQL
     *     endpoint are
     * @return retrying transport that closes {@code delegate} when it is closed
     * @throws NullPointerException if an argument is {@code null}
     */
    public static HttpTransport retrying(
            final HttpTransport delegate, final RetryConfiguration retry, final URI baseUri) {
        return new RetryingHttpTransport(
                requireNonNull(delegate, "delegate"), retry, new GitHubRateLimitDetector(baseUri));
    }

    /**
     * Stacks the decorators over {@code base} and starts the client that sends through them.
     *
     * @param base the transport that reaches the network; closed if the client is refused
     * @param auth source of the credentials
     * @param userAgent the {@code User-Agent} of every request
     * @param configuration the settings
     * @param retrying adds retry to a transport, with GitHub's rate-limit detector
     * @return a client builder, with the user agent set
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code userAgent} is not visible ASCII
     */
    public static DefaultGitHubClient.Builder assemble(
            final HttpTransport base,
            final AuthenticationProvider auth,
            final String userAgent,
            final GitHubClientConfiguration configuration,
            final ClientStack.RetryLayer retrying) {
        return ClientStack.assembleClient(
                base,
                requireNonNull(configuration, "configuration").transport(),
                configuration.retry(),
                new GitHubRateLimitDetector(configuration.baseUri()),
                configuration.mutationInterval(),
                configuration.conditionalCache(),
                CONDITIONAL_CACHE_VARYING_HEADERS,
                retrying,
                "GitHub",
                configuration.baseUri(),
                stack -> DefaultGitHubClient.builder(stack, configuration, auth).userAgent(userAgent));
    }
}
