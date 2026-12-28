package io.github.piotr_janczukowicz.github.client.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.SoftAssertions.assertSoftly;

import io.github.piotr_janczukowicz.github.client.GitHubClientConfiguration;
import io.github.piotr_janczukowicz.github.client.exception.GitHubForbiddenException;
import io.github.piotr_janczukowicz.github.client.exception.GitHubRateLimitException;
import io.github.piotr_janczukowicz.github.client.ratelimit.GitHubRateLimitSnapshot;
import io.github.piotr_janczukowicz.http.HttpBody;
import io.github.piotr_janczukowicz.http.HttpHeaders;
import io.github.piotr_janczukowicz.http.HttpResponse;
import io.github.piotr_janczukowicz.http.client.HttpCall;
import io.github.piotr_janczukowicz.http.client.authentication.AuthenticationProviders;
import io.github.piotr_janczukowicz.http.client.internal.RetryingTransports;
import io.github.piotr_janczukowicz.http.transport.RateLimitDetector;
import io.github.piotr_janczukowicz.test.http.HttpResponses;
import io.github.piotr_janczukowicz.test.http.ScriptedTransport;
import io.github.piotr_janczukowicz.test.http.TestRetryingTransports;
import io.github.piotr_janczukowicz.testsupport.MutableClock;
import io.github.piotr_janczukowicz.testsupport.UnitTest;
import java.io.IOException;
import java.net.URI;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

@UnitTest
class ClientStacksRateLimitTest {

    private static final URI BASE = URI.create("https://api.github.com/");
    private static final Instant NOW = Instant.parse("2024-01-05T11:00:00Z");

    private final List<Duration> sleeps = new ArrayList<>();
    private final MutableClock clock = new MutableClock(NOW);

    @Test
    void assemble_shouldInstallTheGitHubDetectorInTheRetryLayer_whenTheStackIsBuilt() {
        final AtomicReference<RateLimitDetector> installed = new AtomicReference<>();
        final ScriptedTransport scripted = ScriptedTransport.replying(ok());

        final DefaultGitHubClient client = ClientStacks.assemble(
                        scripted.transport(),
                        AuthenticationProviders.bearer("token"),
                        "github-test/1.0",
                        GitHubClientConfiguration.builder()
                                .settings(s -> s.baseUri(BASE))
                                .build(),
                        (transport, retry, detector) -> {
                            installed.set(detector);
                            return transport;
                        })
                .build();
        try (client) {
            assertThat(installed.get()).isInstanceOf(GitHubRateLimitDetector.class);
        }
    }

    @Test
    void execute_shouldWaitForRetryAfterAndSucceed_whenTheQuotaThatFiredIsExhausted() throws IOException {
        final ScriptedTransport scripted = ScriptedTransport.replying(
                throttled(
                        "Retry-After",
                        "2",
                        "X-RateLimit-Remaining",
                        "0",
                        "X-RateLimit-Reset",
                        reset(2),
                        "X-RateLimit-Resource",
                        "core"),
                ok());

        final HttpResponse response;
        try (DefaultGitHubClient client = client(scripted)) {
            response = client.execute(HttpCall.get("/user"));
        }

        assertSoftly(softly -> {
            softly.assertThat(response.statusCode()).isEqualTo(200);
            softly.assertThat(scripted.calls()).isEqualTo(2);
            softly.assertThat(sleeps).hasSize(1);
            softly.assertThat(sleeps.getFirst()).isBetween(Duration.ofSeconds(2), Duration.ofSeconds(30));
        });
    }

    @Test
    void execute_shouldWaitAtLeastAMinute_whenThe429HasNoUsableHeader() throws IOException {
        final ScriptedTransport scripted = ScriptedTransport.replying(throttled(), ok());

        final HttpResponse response;
        try (DefaultGitHubClient client = client(scripted)) {
            response = client.execute(HttpCall.get("/user"));
        }

        assertSoftly(softly -> {
            softly.assertThat(response.statusCode()).isEqualTo(200);
            softly.assertThat(sleeps).hasSize(1);
            softly.assertThat(sleeps.getFirst()).isBetween(Duration.ofSeconds(30), Duration.ofSeconds(90));
        });
    }

    @Test
    void execute_shouldNotHoldOtherResources_whenTheSearchQuotaIsSpentUntilAfterTheCap() throws IOException {
        final ScriptedTransport scripted = ScriptedTransport.replying(
                throttled(
                        "X-RateLimit-Remaining",
                        "0",
                        "X-RateLimit-Reset",
                        reset(3600),
                        "X-RateLimit-Resource",
                        "search"),
                ok(),
                ok());

        final Throwable search;
        final HttpResponse core;
        final Throwable searchAgain;
        try (DefaultGitHubClient client = client(scripted)) {
            search = catchThrowable(() -> client.execute(HttpCall.get("/search/issues")));
            core = client.execute(HttpCall.get("/user"));
            searchAgain = catchThrowable(() -> client.execute(HttpCall.get("/search/repositories")));
        }

        assertSoftly(softly -> {
            softly.assertThat(search).isInstanceOf(GitHubRateLimitException.class);
            softly.assertThat(core.statusCode()).isEqualTo(200);
            softly.assertThat(searchAgain).isInstanceOf(GitHubRateLimitException.class);
            softly.assertThat(scripted.calls()).isEqualTo(2);
            softly.assertThat(sleeps).isEmpty();
        });
    }

    @Test
    void execute_shouldFailFastForEveryRequest_whenTheQuotaThatFiredResetsAfterTheCap() {
        final ScriptedTransport scripted = ScriptedTransport.replying(
                throttled(
                        "Retry-After",
                        "3600",
                        "X-RateLimit-Remaining",
                        "0",
                        "X-RateLimit-Reset",
                        reset(3600),
                        "X-RateLimit-Resource",
                        "core"),
                ok());

        final Throwable first;
        final Throwable second;
        try (DefaultGitHubClient client = client(scripted)) {
            first = catchThrowable(() -> client.execute(HttpCall.get("/user")));
            second = catchThrowable(() -> client.execute(HttpCall.get("/orgs/o")));
        }

        assertSoftly(softly -> {
            softly.assertThat(first).isInstanceOf(GitHubRateLimitException.class);
            softly.assertThat(second).isInstanceOf(GitHubRateLimitException.class);
            softly.assertThat(scripted.calls()).isEqualTo(1);
            softly.assertThat(sleeps).isEmpty();
        });
    }

    @Test
    void execute_shouldHoldTheNextCallUntilTheReset_whenASuccessfulResponseUsedUpTheQuota() throws IOException {
        final ScriptedTransport scripted = ScriptedTransport.replying(
                ok(
                        "X-RateLimit-Limit",
                        "60",
                        "X-RateLimit-Remaining",
                        "0",
                        "X-RateLimit-Reset",
                        reset(30),
                        "X-RateLimit-Resource",
                        "core"),
                ok());

        final HttpResponse second;
        try (DefaultGitHubClient client = client(scripted)) {
            client.execute(HttpCall.get("/user"));
            second = client.execute(HttpCall.get("/orgs/o"));
        }

        assertSoftly(softly -> {
            softly.assertThat(second.statusCode()).isEqualTo(200);
            softly.assertThat(scripted.calls()).isEqualTo(2);
            softly.assertThat(sleeps).hasSize(1);
            softly.assertThat(sleeps.getFirst()).isBetween(Duration.ofSeconds(29), Duration.ofSeconds(60));
        });
    }

    @Test
    void execute_shouldRefuseTheNextCallWithARateLimitException_whenTheQuotaResetsAfterTheCap() throws IOException {
        final ScriptedTransport scripted = ScriptedTransport.replying(
                ok(
                        "X-RateLimit-Limit",
                        "60",
                        "X-RateLimit-Remaining",
                        "0",
                        "X-RateLimit-Reset",
                        reset(3600),
                        "X-RateLimit-Resource",
                        "core"),
                ok());

        final Throwable second;
        try (DefaultGitHubClient client = client(scripted)) {
            client.execute(HttpCall.get("/user"));
            second = catchThrowable(() -> client.execute(HttpCall.get("/orgs/o")));
        }

        assertSoftly(softly -> {
            softly.assertThat(second).isInstanceOf(GitHubRateLimitException.class);
            softly.assertThat(scripted.calls()).isEqualTo(1);
        });
    }

    @Test
    void execute_shouldNeverTreatAForbiddenAsARateLimit_whenItOnlyCarriesRetryAfter() throws IOException {
        final ScriptedTransport scripted = ScriptedTransport.replying(
                new HttpResponse(403, HttpHeaders.of("Retry-After", "30"), HttpBody.absent()), ok());

        final Throwable first;
        final HttpResponse second;
        try (DefaultGitHubClient client = client(scripted)) {
            first = catchThrowable(() -> client.execute(HttpCall.get("/user")));
            second = client.execute(HttpCall.get("/user"));
        }

        assertSoftly(softly -> {
            softly.assertThat(first).isInstanceOf(GitHubForbiddenException.class);
            softly.assertThat(second.statusCode()).isEqualTo(200);
            softly.assertThat(sleeps).isEmpty();
        });
    }

    @Test
    void lastRateLimit_shouldReportTheQuotaOfTheLatestResponseAndTellTheListener_whenResponsesCarryHeaders()
            throws IOException {
        final ScriptedTransport scripted = ScriptedTransport.replying(ok(
                "X-RateLimit-Limit", "5000",
                "X-RateLimit-Remaining", "4999",
                "X-RateLimit-Used", "1",
                "X-RateLimit-Reset", reset(60),
                "X-RateLimit-Resource", "core"));
        final List<GitHubRateLimitSnapshot> told = new ArrayList<>();
        final GitHubClientConfiguration configuration = GitHubClientConfiguration.builder()
                .settings(s -> s.baseUri(BASE))
                .rateLimitListener(told::add)
                .build();

        try (DefaultGitHubClient client = client(scripted, configuration)) {
            final Optional<GitHubRateLimitSnapshot> before = client.lastRateLimit("core");
            client.execute(HttpCall.get("/user"));

            assertSoftly(softly -> {
                softly.assertThat(before).isEmpty();
                softly.assertThat(client.lastRateLimit("core")).hasValueSatisfying(snapshot -> {
                    softly.assertThat(snapshot.limit()).isEqualTo(5000);
                    softly.assertThat(snapshot.remaining()).isEqualTo(4999);
                    softly.assertThat(snapshot.name()).isEqualTo("core");
                });
                softly.assertThat(told).hasSize(1);
            });
        }
    }

    @Test
    void execute_shouldReturnTheResponse_whenASuccessCarriesAResetBeyondTheInstantRange() throws IOException {
        final ScriptedTransport scripted = ScriptedTransport.replying(ok(
                "X-RateLimit-Limit",
                "1",
                "X-RateLimit-Remaining",
                "0",
                "X-RateLimit-Reset",
                Long.toString(Long.MAX_VALUE),
                "X-RateLimit-Resource",
                "core"));

        final HttpResponse response;
        try (DefaultGitHubClient client = client(scripted)) {
            response = client.execute(HttpCall.get("/user"));
        }

        assertThat(response.statusCode()).isEqualTo(200);
    }

    @Test
    void execute_shouldNotFailWithADateTimeException_whenRetryAfterIsTheLargestWholeNumber() {
        final ScriptedTransport scripted =
                ScriptedTransport.replying(throttled("Retry-After", Long.toString(Long.MAX_VALUE)), ok());

        final Throwable thrown;
        try (DefaultGitHubClient client = client(scripted)) {
            thrown = catchThrowable(() -> client.execute(HttpCall.get("/user")));
        }

        assertThat(thrown).isNotInstanceOf(DateTimeException.class);
    }

    private DefaultGitHubClient client(final ScriptedTransport scripted) {
        return client(
                scripted,
                GitHubClientConfiguration.builder()
                        .settings(s -> s.baseUri(BASE))
                        .build());
    }

    private DefaultGitHubClient client(
            final ScriptedTransport scripted, final GitHubClientConfiguration configuration) {
        return ClientStacks.assemble(
                        scripted.transport(),
                        AuthenticationProviders.bearer("token"),
                        "github-test/1.0",
                        configuration,
                        (transport, retry, detector) -> RetryingTransports.create(
                                transport,
                                retry,
                                detector,
                                TestRetryingTransports.recordingAndAdvancing(sleeps, clock)::sleep,
                                clock))
                .build();
    }

    private static String reset(final long seconds) {
        return Long.toString(NOW.plusSeconds(seconds).getEpochSecond());
    }

    private static HttpResponse ok(final String... headers) {
        return HttpResponses.response(200, null, headers);
    }

    @Test
    void execute_shouldNotHoldOtherResources_whenTheBaseHasAPathPrefixAndTheSearchQuotaIsSpent() throws IOException {
        final ScriptedTransport scripted = ScriptedTransport.replying(
                throttled(
                        "X-RateLimit-Remaining",
                        "0",
                        "X-RateLimit-Reset",
                        reset(3600),
                        "X-RateLimit-Resource",
                        "search"),
                ok());

        final Throwable search;
        final HttpResponse core;
        final Throwable searchAgain;
        try (DefaultGitHubClient client = client(scripted, prefixed())) {
            search = catchThrowable(() -> client.execute(HttpCall.get("/search/issues")));
            core = client.execute(HttpCall.get("/user"));
            searchAgain = catchThrowable(() -> client.execute(HttpCall.get("/search/repositories")));
        }

        assertSoftly(softly -> {
            softly.assertThat(search).isInstanceOf(GitHubRateLimitException.class);
            softly.assertThat(core.statusCode()).isEqualTo(200);
            softly.assertThat(searchAgain).isInstanceOf(GitHubRateLimitException.class);
            softly.assertThat(scripted.calls()).isEqualTo(2);
        });
    }

    @Test
    void execute_shouldWaitOutAGraphQlLimit_whenTheBaseHasAPathPrefix() throws IOException {
        final ScriptedTransport scripted = ScriptedTransport.replying(
                HttpResponses.response(
                        200,
                        "{\"errors\":[{\"type\":\"RATE_LIMITED\",\"message\":\"limit\"}]}",
                        "X-RateLimit-Remaining",
                        "0",
                        "X-RateLimit-Reset",
                        reset(2)),
                ok());

        final HttpResponse response;
        try (DefaultGitHubClient client = client(scripted, prefixed())) {
            response = client.execute(HttpCall.post("/graphql"));
        }

        assertSoftly(softly -> {
            softly.assertThat(response.statusCode()).isEqualTo(200);
            softly.assertThat(scripted.calls()).isEqualTo(2);
            softly.assertThat(sleeps).hasSize(1);
            softly.assertThat(sleeps.getFirst()).isBetween(Duration.ofSeconds(2), Duration.ofSeconds(30));
        });
    }

    private static GitHubClientConfiguration prefixed() {
        return GitHubClientConfiguration.builder()
                .settings(s -> s.baseUri(URI.create("https://gateway.example/github/")))
                .build();
    }

    private static HttpResponse throttled(final String... headers) {
        return HttpResponses.response(429, null, headers);
    }
}
