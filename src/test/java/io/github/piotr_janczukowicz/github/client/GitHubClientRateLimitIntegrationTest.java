package io.github.piotr_janczukowicz.github.client;

import static io.github.piotr_janczukowicz.github.GitHubHeaders.RATE_LIMIT_LIMIT;
import static io.github.piotr_janczukowicz.github.GitHubHeaders.RATE_LIMIT_REMAINING;
import static io.github.piotr_janczukowicz.github.GitHubHeaders.RATE_LIMIT_RESET;
import static io.github.piotr_janczukowicz.github.GitHubHeaders.RATE_LIMIT_RESOURCE;
import static io.github.piotr_janczukowicz.github.GitHubHeaders.RATE_LIMIT_USED;
import static io.github.piotr_janczukowicz.http.HttpHeaderNames.DATE;
import static io.github.piotr_janczukowicz.http.HttpMethod.GET;
import static io.github.piotr_janczukowicz.http.HttpMethod.POST;
import static io.github.piotr_janczukowicz.http.HttpStatus.FORBIDDEN;
import static io.github.piotr_janczukowicz.http.HttpStatus.NOT_FOUND;
import static io.github.piotr_janczukowicz.http.HttpStatus.OK;
import static io.github.piotr_janczukowicz.test.http.StubHttpServer.status;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.SoftAssertions.assertSoftly;

import io.github.piotr_janczukowicz.github.client.exception.GitHubNotFoundException;
import io.github.piotr_janczukowicz.github.client.ratelimit.GitHubRateLimitListener;
import io.github.piotr_janczukowicz.github.client.ratelimit.GitHubRateLimitSnapshot;
import io.github.piotr_janczukowicz.http.HttpBody;
import io.github.piotr_janczukowicz.http.client.HttpCall;
import io.github.piotr_janczukowicz.http.client.authentication.AuthenticationProviders;
import io.github.piotr_janczukowicz.http.transport.RateLimitEvent;
import io.github.piotr_janczukowicz.http.transport.RateLimitEvent.Type;
import io.github.piotr_janczukowicz.test.TestClients;
import io.github.piotr_janczukowicz.test.http.StubHttpServer.StubResponse;
import io.github.piotr_janczukowicz.testsupport.client.AbstractRateLimitIntegrationTest;
import io.github.piotr_janczukowicz.testsupport.client.WireOptions;
import io.github.piotr_janczukowicz.testsupport.client.WireVendor;
import io.github.piotr_janczukowicz.util.DateTimeUtils;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.Test;

class GitHubClientRateLimitIntegrationTest extends AbstractRateLimitIntegrationTest<GitHubClient> {

    private static final byte[] EMPTY_OBJECT = "{}".getBytes(StandardCharsets.UTF_8);
    private static final long RESET_SECONDS = 1_767_225_600L;

    @Override
    protected WireVendor<GitHubClient> vendor() {
        return GitHubWireVendor.INSTANCE;
    }

    private static StubResponse withQuota(final StubResponse response, final int left, final String resource) {
        return response.header(RATE_LIMIT_LIMIT, "5000")
                .header(RATE_LIMIT_REMAINING, String.valueOf(left))
                .header(RATE_LIMIT_USED, String.valueOf(5000 - left))
                .header(RATE_LIMIT_RESET, String.valueOf(RESET_SECONDS))
                .header(RATE_LIMIT_RESOURCE, resource);
    }

    private GitHubClient listening(final GitHubRateLimitListener listener) {
        return GitHubClients.create(
                AuthenticationProviders.bearer(TestClients.TOKEN),
                TestClients.USER_AGENT,
                GitHubWireVendor.configurationBuilder(HTTP.baseUri(), WireOptions.defaults())
                        .rateLimitListener(listener)
                        .build());
    }

    @Test
    void lastRateLimit_shouldReportQuota_whenResponseIsSuccessful() throws Exception {
        stub(GET, "/user", withQuota(status(OK).body(EMPTY_OBJECT), 4990, "core"));
        final GitHubClient client = client();
        assertThat(client.lastRateLimit("core")).isEmpty();

        client.execute(HttpCall.get("/user"));

        final GitHubRateLimitSnapshot snapshot = client.lastRateLimit("core").orElseThrow();
        assertSoftly(softly -> {
            softly.assertThat(snapshot.remaining()).isEqualTo(4990);
            softly.assertThat(snapshot.limit()).isEqualTo(5000);
            softly.assertThat(snapshot.resetAt()).isEqualTo(Instant.ofEpochSecond(RESET_SECONDS));
            softly.assertThat(client.lastRateLimits()).containsOnlyKeys("core");
        });
    }

    @Test
    void lastRateLimit_shouldReportTheLatestQuotaOfAnyResource_whenNoResourceIsGiven() throws Exception {
        stub(GET, "/user", withQuota(status(OK).body(EMPTY_OBJECT), 4990, "core"));
        final GitHubClient client = client();
        assertThat(client.lastRateLimit()).isEmpty();

        client.execute(HttpCall.get("/user"));

        assertThat(client.lastRateLimit()).contains(client.lastRateLimit("core").orElseThrow());
    }

    @Test
    void lastRateLimit_shouldBeUpdated_whenResponseIsAnError() {
        stub(GET, "/missing", withQuota(status(NOT_FOUND), 4000, "core"));
        final GitHubClient client = client();

        final Throwable thrown = catchThrowable(() -> client.execute(HttpCall.get("/missing")));

        assertSoftly(softly -> {
            softly.assertThat(thrown).isInstanceOf(GitHubNotFoundException.class);
            softly.assertThat(client.lastRateLimit("core").orElseThrow().remaining())
                    .isEqualTo(4000);
        });
    }

    @Test
    void listener_shouldReceiveQuotaOfEachResponse_whenBuiltWithListener() throws Exception {
        stub(GET, "/user", withQuota(status(OK).body(EMPTY_OBJECT), 4990, "core"));
        final List<GitHubRateLimitSnapshot> seen = new CopyOnWriteArrayList<>();

        try (GitHubClient client = listening(seen::add)) {
            client.execute(HttpCall.get("/user"));
            client.execute(HttpCall.get("/user"));
        }

        assertThat(seen).hasSize(2);
    }

    @Test
    void lastRateLimits_shouldBeEmpty_whenResponseHasNoQuotaHeaders() throws Exception {
        stub(GET, "/plain", status(OK).body(EMPTY_OBJECT));
        final GitHubClient client = client();

        client.execute(HttpCall.get("/plain"));

        assertThat(client.lastRateLimits()).isEmpty();
    }

    @Test
    void lastRateLimit_shouldTrackSearchApartFromCore_whenResponsesNameDifferentResources() throws Exception {
        stub(GET, "/user", withQuota(status(OK).body(EMPTY_OBJECT), 4990, "core"));
        stub(GET, "/search/issues", withQuota(status(OK).body(EMPTY_OBJECT), 29, "search"));
        final GitHubClient client = client();

        client.execute(HttpCall.get("/user"));
        client.execute(HttpCall.get("/search/issues"));

        assertSoftly(softly -> {
            softly.assertThat(client.lastRateLimit("core").orElseThrow().remaining())
                    .isEqualTo(4990);
            softly.assertThat(client.lastRateLimit("search").orElseThrow().remaining())
                    .isEqualTo(29);
            softly.assertThat(client.lastRateLimits()).containsOnlyKeys("core", "search");
        });
    }

    @Test
    void send_shouldNotHoldCoreRequests_whenTheSearchQuotaIsSpent() throws Exception {
        final List<RateLimitEvent> events = new CopyOnWriteArrayList<>();
        final Instant reset = Instant.now().plus(Duration.ofHours(1));
        stub(
                GET,
                "/search/issues",
                withQuota(status(OK).body(EMPTY_OBJECT), 0, "search")
                        .header(RATE_LIMIT_RESET, String.valueOf(reset.getEpochSecond())));
        stub(GET, "/user", withQuota(status(OK).body(EMPTY_OBJECT), 4990, "core"));
        final GitHubClient client = client(WireOptions.defaults()
                .withRetry(WireOptions.fastRetry()
                        .rateLimitEventListener(events::add)
                        .build()));
        client.execute(HttpCall.get("/search/issues"));

        final int core = client.execute(HttpCall.get("/user")).statusCode();
        final Throwable search = catchThrowable(() -> client.execute(HttpCall.get("/search/issues")));

        assertSoftly(softly -> {
            softly.assertThat(core).isEqualTo(OK.code());
            softly.assertThat(search).isNotNull();
            softly.assertThat(requestCount(GET, "/search/issues")).isEqualTo(1);
            softly.assertThat(events).extracting(RateLimitEvent::type).contains(Type.GATE_FAIL_FAST);
        });
    }

    @Test
    void execute_shouldRetry_whenTheGraphQLEndpointAnswers200RateLimited() throws Exception {
        final Instant reset = Instant.ofEpochSecond(Instant.now().getEpochSecond());
        final byte[] limited =
                "{\"data\":null,\"errors\":[{\"type\":\"RATE_LIMITED\",\"message\":\"API rate limit exceeded\"}]}"
                        .getBytes(StandardCharsets.UTF_8);
        HTTP.stub(
                POST,
                "/api/graphql",
                status(OK)
                        .header(DATE, DateTimeUtils.toRfc1123(reset))
                        .header(RATE_LIMIT_REMAINING, "0")
                        .header(RATE_LIMIT_RESET, String.valueOf(reset.getEpochSecond()))
                        .header(RATE_LIMIT_RESOURCE, "graphql")
                        .body(limited),
                status(OK).body("{\"data\":{}}".getBytes(StandardCharsets.UTF_8)));
        final GitHubClient client = client();

        final int code = client.execute(GitHubCaller.of(client).graphql().withBody(HttpBody.of(EMPTY_OBJECT)))
                .statusCode();

        assertSoftly(softly -> {
            softly.assertThat(code).isEqualTo(OK.code());
            softly.assertThat(HTTP.requests()).hasSize(2);
        });
    }

    @Test
    void send_shouldRetryASecondaryLimit_whenAForbiddenAnswerNamesIt() throws Exception {
        stub(
                GET,
                "/user",
                status(FORBIDDEN.code())
                        .header("Content-Type", "application/json")
                        .body(RateLimitResponses.SECONDARY_BODY.getBytes(StandardCharsets.UTF_8)),
                status(OK).body(EMPTY_OBJECT));
        final GitHubClient client = client();

        final int code = client.execute(HttpCall.get("/user")).statusCode();

        assertSoftly(softly -> {
            softly.assertThat(code).isEqualTo(OK.code());
            softly.assertThat(requestCount(GET, "/user")).isEqualTo(2);
        });
    }
}
