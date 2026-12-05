package io.github.piotr_janczukowicz.github.client;

import io.github.piotr_janczukowicz.github.client.internal.ClientStacks;
import io.github.piotr_janczukowicz.github.client.internal.DefaultGitHubClient;
import io.github.piotr_janczukowicz.github.client.ratelimit.GitHubRateLimitDetector;
import io.github.piotr_janczukowicz.http.client.authentication.AuthenticationProvider;
import io.github.piotr_janczukowicz.http.client.internal.RetryingTransports;
import io.github.piotr_janczukowicz.http.transport.HttpTransport;
import io.github.piotr_janczukowicz.http.transport.RetryConfiguration;
import io.github.piotr_janczukowicz.pagination.PaginationConfiguration;
import io.github.piotr_janczukowicz.test.TestClients;
import io.github.piotr_janczukowicz.test.TestHosts;
import io.github.piotr_janczukowicz.test.http.TestRetryingTransports;
import io.github.piotr_janczukowicz.testsupport.MutableClock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

public final class TestGitHubClients {

    private TestGitHubClients() {
        throw new UnsupportedOperationException("Utility class");
    }

    public static GitHubClient raw(final HttpTransport transport) {
        return raw(transport, TestClients.configuration(TestClients.GITHUB_BASE));
    }

    public static GitHubClient flavored(final HttpTransport transport, final GitHubFlavor flavor) {
        return raw(
                transport,
                TestClients.configurationBuilder(TestClients.GITHUB_BASE)
                        .flavor(flavor)
                        .build());
    }

    public static GitHubClient ghes(final HttpTransport transport, final GhesVersion version) {
        return ghes(transport, TestClients.configuration(TestHosts.GHES), version);
    }

    public static GitHubClient ghes(
            final HttpTransport transport, final GitHubClientConfiguration configuration, final GhesVersion version) {
        return raw(
                transport,
                copyOf(configuration)
                        .flavor(GitHubFlavor.GHES)
                        .ghesVersion(version)
                        .build());
    }

    public static GitHubClient raw(final HttpTransport transport, final GitHubClientConfiguration configuration) {
        return raw(transport, configuration, TestClients.auth());
    }

    public static GitHubClient raw(
            final HttpTransport transport,
            final GitHubClientConfiguration configuration,
            final AuthenticationProvider auth) {
        return DefaultGitHubClient.builder(transport, configuration, auth)
                .userAgent(TestClients.USER_AGENT)
                .build();
    }

    public static GitHubClient raw(
            final HttpTransport transport,
            final GitHubClientConfiguration configuration,
            final PaginationConfiguration pagination) {
        return raw(transport, copyOf(configuration).pagination(pagination).build());
    }

    private static GitHubClientConfiguration.Builder copyOf(final GitHubClientConfiguration configuration) {
        return GitHubClientConfiguration.builder()
                .baseUri(configuration.baseUri())
                .defaultHeaders(configuration.defaultHeaders())
                .transport(configuration.transport())
                .retry(configuration.retry())
                .mutationInterval(configuration.mutationInterval())
                .conditionalCache(configuration.conditionalCache())
                .rateLimitListener(configuration.rateLimitListener())
                .callObserver(configuration.callObserver())
                .allowInsecureHttp(configuration.allowInsecureHttp())
                .flavor(configuration.flavor().orElse(null))
                .ghesVersion(configuration.ghesVersion().orElse(null))
                .pagination(configuration.pagination())
                .uploadsUri(configuration.uploadsUri().orElse(null));
    }

    public static GitHubClient defaultStack(final HttpTransport transport) {
        return defaultStack(transport, GitHubClientConfiguration.defaults());
    }

    public static GitHubClient defaultStack(
            final HttpTransport transport, final GitHubClientConfiguration configuration) {
        return defaultStack(transport, TestClients.auth(), configuration);
    }

    public static GitHubClient defaultStack(
            final HttpTransport transport,
            final GitHubClientConfiguration configuration,
            final Duration mutationInterval) {
        return defaultStack(
                transport,
                copyOf(configuration)
                        .baseUri(TestHosts.GHES)
                        .flavor(GitHubFlavor.GHES)
                        .ghesVersion(new GhesVersion(3, 22))
                        .mutationInterval(mutationInterval)
                        .build());
    }

    public static GitHubClient defaultStack(final HttpTransport transport, final AuthenticationProvider auth) {
        return defaultStack(transport, auth, GitHubClientConfiguration.defaults());
    }

    public static GitHubClient defaultStack(
            final HttpTransport transport,
            final AuthenticationProvider auth,
            final GitHubClientConfiguration configuration) {
        final MutableClock clock = new MutableClock(Instant.EPOCH);
        final List<Duration> sleeps = new ArrayList<>();
        return ClientStacks.assemble(
                        transport,
                        auth,
                        TestClients.USER_AGENT,
                        configuration,
                        (delegate, retry, detector) -> RetryingTransports.create(
                                delegate,
                                retry,
                                GitHubRateLimitDetector.INSTANCE,
                                TestRetryingTransports.recordingAndAdvancing(sleeps, clock)::sleep,
                                clock))
                .build();
    }

    public static HttpTransport retrying(final HttpTransport delegate, final RetryConfiguration retry) {
        return ClientStacks.retrying(delegate, retry);
    }
}
