package io.github.piotr_janczukowicz.github.client;

import static io.github.piotr_janczukowicz.util.ValidationUtils.requireNonNull;

import io.github.piotr_janczukowicz.github.client.internal.ClientStacks;
import io.github.piotr_janczukowicz.github.client.internal.DefaultGitHubClient;
import io.github.piotr_janczukowicz.github.client.internal.GitHubApiBase;
import io.github.piotr_janczukowicz.http.HttpUserAgents;
import io.github.piotr_janczukowicz.http.client.ServiceClientSettings;
import io.github.piotr_janczukowicz.http.client.authentication.AuthenticationProvider;
import io.github.piotr_janczukowicz.http.transport.ConditionalCachingHttpTransport;
import io.github.piotr_janczukowicz.http.transport.HttpTransport;
import io.github.piotr_janczukowicz.http.transport.HttpTransportConfiguration;
import io.github.piotr_janczukowicz.http.transport.HttpTransports;
import io.github.piotr_janczukowicz.http.transport.RetryingHttpTransport;
import io.github.piotr_janczukowicz.util.IoUtils;

/**
 * Factory for the default {@link GitHubClient}. Every client it creates owns its transport, which is closed with the
 * client, and sends through the same stack, outermost first:
 *
 * <ol>
 *   <li>conditional cache: keeps the 200 responses to GET requests that carry an {@code ETag} or a
 *       {@code Last-Modified} header, within the {@link ServiceClientSettings#conditionalCache()} limits on the number
 *       of responses and the size of their bodies, and answers a repeated GET from memory when GitHub replies 304 (see
 *       {@link ConditionalCachingHttpTransport}); it is outermost, so that every 304 still passes the layers below,
 *       which record its rate-limit headers and may hold back the next call;
 *   <li>retry: retries failed attempts, and waits out GitHub's primary and secondary rate limits as GitHub's
 *       documentation requires (see {@link GitHubClient}); it also holds back the other calls of the same credential
 *       while a limit lasts, including after a successful response that used up the quota;
 *   <li>mutation pacing: at least {@link ServiceClientSettings#mutationInterval()} (one second by default) between the
 *       starts of POST, PATCH, PUT and DELETE requests, so that a burst of writes does not trip GitHub's
 *       content-creation limits; GET requests and read-only requests such as GraphQL queries are never delayed; a GHES
 *       client, set with the GHES flavor or a {@code /api/v3/} base URI, defaults to zero, which leaves this layer out,
 *       and may set any interval from zero up;
 *   <li>concurrency limit: at most {@link HttpTransportConfiguration#maxConcurrentRequests()} requests in flight,
 *       GitHub's limit on concurrent requests; the default is 1, which sends strictly one request at a time, as
 *       GitHub's best practices recommend, and a higher value raises the risk of secondary rate limits;
 *   <li>OkHttp transport.
 * </ol>
 *
 * <p>Pacing sits above the concurrency limit, so a pause holds no slot, and below retry, so retries are paced too. The
 * stack cannot be switched off: {@link GitHubClientConfiguration} rejects a configuration that would disable rate-limit
 * handling. The client returned here owns and closes the stack. A client shares nothing with another client, the token
 * clients of installation auths included.
 *
 * <p>Responses not read with {@code stream(...)} are buffered in memory up to
 * {@link HttpTransportConfiguration#maxResponseBytes()} (64 MiB by default).
 *
 * <p><strong>Scope.</strong> The waits and blocks of the retry layer and the cached responses are kept per stack and
 * per credential: a limit or a cached copy of one credential never applies to another. An installation is one
 * credential, however often its token rotates
 * ({@link io.github.piotr_janczukowicz.http.client.authentication.Authentication#identity()}). Requests without
 * credentials ({@link io.github.piotr_janczukowicz.http.client.authentication.AuthenticationProviders#none()}) share
 * one anonymous bucket per origin and stack; GitHub counts that limit (60 requests per hour) per IP address, which the
 * client only approximates. Separate root clients share none of it. A client is thread-safe and meant to be shared, so
 * create one per credential and {@link GitHubClient#close() close} it when done: an unclosed client holds its pooled
 * sockets until the connection keep-alive expires (5 minutes by default). See the <a
 * href="https://github.com/piotr-janczukowicz/github-client/blob/main/docs/guide/rate-limiting.md">Rate limiting
 * guide</a> for what the client does for you and what you can tune.
 */
public final class GitHubClients {

    private static final String CONFIGURATION_PARAMETER = "configuration";

    private GitHubClients() {
        throw new UnsupportedOperationException("Utility class");
    }

    /**
     * Client for the GitHub.com REST API with the default configuration: {@link GitHubClientConfiguration#defaults()}.
     *
     * @param auth source of the bearer token, read on every request
     * @param userAgent application name sent as {@code User-Agent}; GitHub requires one, and it must be visible ASCII
     * @return client that owns its transport; close it when done
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code userAgent} is blank or has characters other than visible ASCII
     */
    public static GitHubClient create(final AuthenticationProvider auth, final String userAgent) {
        return create(auth, userAgent, GitHubClientConfiguration.defaults());
    }

    /**
     * Client with the given configuration. Every argument is checked before the transport is created, so a bad one
     * leaves nothing to close.
     *
     * @param auth source of the bearer token, read on every request
     * @param userAgent application name sent as {@code User-Agent}; GitHub requires one, and it must be visible ASCII
     * @param configuration base URI, transport, concurrency, retry, mutation interval and listeners of the client
     * @return client that owns its transport; close it when done
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code userAgent} is blank or has characters other than visible ASCII
     * @throws IllegalStateException if the base URI or the uploads URI is plain {@code http} on a non-loopback host and
     *     the configuration does not allow insecure http
     */
    public static GitHubClient create(
            final AuthenticationProvider auth, final String userAgent, final GitHubClientConfiguration configuration) {
        requireNonNull(auth, "auth");
        HttpUserAgents.requireValid(userAgent);
        requireNonNull(configuration, CONFIGURATION_PARAMETER);
        final HttpTransport okHttp =
                HttpTransports.create(configuration.settings().transport());
        return ClientStacks.assemble(okHttp, auth, userAgent, configuration, RetryingHttpTransport::new)
                .build();
    }

    /**
     * Client for the few requests that obtain a token, such as the installation access token request of a GitHub App.
     * Its stack is shorter than the one of {@link #create(AuthenticationProvider, String, GitHubClientConfiguration)}:
     * the OkHttp transport from {@link ServiceClientSettings#transport()} and the retry layer on it, so that rate
     * limits and transient failures of the token endpoint are waited out. It has no conditional cache, mutation pacing
     * or concurrency limit, which a handful of POST requests does not need. It uses the base URI, default headers,
     * transport, retry, {@code allowInsecureHttp}, listener and call observer of {@code configuration}, so that it
     * reaches the same host, through the same proxy and with the same trust, as a client made from the same
     * configuration. The client owns its transport; close it when done.
     *
     * @param auth source of the credentials of the token requests, read on every request
     * @param userAgent application name sent as {@code User-Agent}; GitHub requires one, and it must be visible ASCII
     * @param configuration base URI, transport, retry and listeners of the client
     * @return client that owns its transport; close it when done
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code userAgent} is blank or has characters other than visible ASCII
     * @throws IllegalStateException if the base URI or the uploads URI is plain {@code http} on a non-loopback host and
     *     the configuration does not allow insecure http
     */
    public static GitHubClient createTokenClient(
            final AuthenticationProvider auth, final String userAgent, final GitHubClientConfiguration configuration) {
        requireNonNull(auth, "auth");
        HttpUserAgents.requireValid(userAgent);
        requireNonNull(configuration, CONFIGURATION_PARAMETER);
        return createTokenClient(
                HttpTransports.create(configuration.settings().transport()), auth, userAgent, configuration);
    }

    static GitHubClient createTokenClient(
            final HttpTransport base,
            final AuthenticationProvider auth,
            final String userAgent,
            final GitHubClientConfiguration configuration) {
        final DefaultGitHubClient.Builder builder;
        try {
            builder = DefaultGitHubClient.builder(
                            ClientStacks.retrying(
                                    base,
                                    configuration.settings().retry(),
                                    GitHubApiBase.of(configuration.settings().baseUri())
                                            .apiUri()),
                            configuration,
                            auth)
                    .userAgent(userAgent);
        } catch (final RuntimeException refused) {
            IoUtils.closeSuppressing(base, refused);
            throw refused;
        }
        return builder.build();
    }
}
