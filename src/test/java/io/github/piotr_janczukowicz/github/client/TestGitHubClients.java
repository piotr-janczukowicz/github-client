package io.github.piotr_janczukowicz.github.client;

import io.github.piotr_janczukowicz.github.client.internal.ClientStacks;
import io.github.piotr_janczukowicz.github.client.internal.DefaultGitHubClient;
import io.github.piotr_janczukowicz.http.client.ServiceClientSettings;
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
                new GitHubClientConfiguration(
                        configuration.settings(),
                        configuration.rateLimitListener(),
                        GitHubFlavor.GHES,
                        version,
                        configuration.uploadsUri()));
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
        final ServiceClientSettings settings = configuration.settings();
        return raw(
                transport,
                new GitHubClientConfiguration(
                        new ServiceClientSettings(
                                settings.baseUri(),
                                settings.defaultHeaders(),
                                settings.transport(),
                                settings.retry(),
                                settings.mutationInterval(),
                                settings.conditionalCache(),
                                settings.callObserver(),
                                settings.allowInsecureHttp(),
                                pagination),
                        configuration.rateLimitListener(),
                        configuration.flavor(),
                        configuration.ghesVersion(),
                        configuration.uploadsUri()));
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
        final ServiceClientSettings settings = configuration.settings();
        return defaultStack(
                transport,
                new GitHubClientConfiguration(
                        new ServiceClientSettings(
                                TestHosts.GHES,
                                settings.defaultHeaders(),
                                settings.transport(),
                                settings.retry(),
                                mutationInterval,
                                settings.conditionalCache(),
                                settings.callObserver(),
                                settings.allowInsecureHttp(),
                                settings.pagination()),
                        configuration.rateLimitListener(),
                        GitHubFlavor.GHES,
                        new GhesVersion(3, 22),
                        configuration.uploadsUri()));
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
                                detector,
                                TestRetryingTransports.recordingAndAdvancing(sleeps, clock)::sleep,
                                clock))
                .build();
    }

    public static HttpTransport retrying(final HttpTransport delegate, final RetryConfiguration retry) {
        return ClientStacks.retrying(delegate, retry, TestClients.GITHUB_BASE);
    }
}
