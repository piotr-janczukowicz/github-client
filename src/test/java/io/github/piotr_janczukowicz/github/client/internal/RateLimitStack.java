package io.github.piotr_janczukowicz.github.client.internal;

import io.github.piotr_janczukowicz.github.client.GitHubClient;
import io.github.piotr_janczukowicz.github.client.ratelimit.GitHubRateLimitListener;
import io.github.piotr_janczukowicz.http.transport.HttpTransport;
import io.github.piotr_janczukowicz.http.transport.RetryConfiguration;
import io.github.piotr_janczukowicz.test.TestClients;
import io.github.piotr_janczukowicz.test.http.TestRetryingTransports;
import java.util.function.UnaryOperator;
import java.util.random.RandomGenerator;
import org.jspecify.annotations.Nullable;

final class RateLimitStack
        extends io.github.piotr_janczukowicz.testsupport.client.RateLimitStack<GitHubClient, GitHubRateLimitListener> {

    RateLimitStack(final HttpTransport delegate) {
        this(delegate, builder -> builder);
    }

    RateLimitStack(final HttpTransport delegate, final UnaryOperator<RetryConfiguration.Builder> customize) {
        this(delegate, customize, null, null);
    }

    RateLimitStack(
            final HttpTransport delegate,
            final UnaryOperator<RetryConfiguration.Builder> customize,
            final @Nullable RandomGenerator random,
            final TestRetryingTransports.@Nullable Pause pause) {
        this(delegate, customize, random, pause, null);
    }

    private RateLimitStack(
            final HttpTransport delegate,
            final UnaryOperator<RetryConfiguration.Builder> customize,
            final @Nullable RandomGenerator random,
            final TestRetryingTransports.@Nullable Pause pause,
            final @Nullable GitHubRateLimitListener listener) {
        super(
                delegate,
                new GitHubRateLimitDetector(TestClients.GITHUB_BASE),
                TestClients.auth(),
                (transport, credential, quota) -> DefaultGitHubClient.builder(
                                transport,
                                TestClients.configurationBuilder(TestClients.GITHUB_BASE)
                                        .rateLimitListener(quota)
                                        .build(),
                                credential)
                        .userAgent(TestClients.USER_AGENT)
                        .build(),
                customize,
                random,
                pause,
                listener);
    }

    static RateLimitStack listening(final HttpTransport delegate, final GitHubRateLimitListener listener) {
        return new RateLimitStack(delegate, builder -> builder, null, null, listener);
    }
}
