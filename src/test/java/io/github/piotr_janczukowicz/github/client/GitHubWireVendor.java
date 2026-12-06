package io.github.piotr_janczukowicz.github.client;

import static io.github.piotr_janczukowicz.http.HttpHeaderNames.CONTENT_TYPE;
import static io.github.piotr_janczukowicz.test.http.StubHttpServer.status;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.piotr_janczukowicz.github.GitHubHeaders;
import io.github.piotr_janczukowicz.github.client.exception.GitHubApiException;
import io.github.piotr_janczukowicz.github.client.exception.GitHubForbiddenException;
import io.github.piotr_janczukowicz.github.client.exception.GitHubNotFoundException;
import io.github.piotr_janczukowicz.github.client.exception.GitHubRateLimitException;
import io.github.piotr_janczukowicz.github.client.exception.GitHubUnauthorizedException;
import io.github.piotr_janczukowicz.github.client.exception.GitHubValidationException;
import io.github.piotr_janczukowicz.github.client.ratelimit.GitHubRateLimitSnapshot;
import io.github.piotr_janczukowicz.github.pagination.GitHubPage;
import io.github.piotr_janczukowicz.github.pagination.GitHubPageRequest;
import io.github.piotr_janczukowicz.http.HttpHeaders;
import io.github.piotr_janczukowicz.http.client.AbstractHttpCaller;
import io.github.piotr_janczukowicz.http.client.HttpCall;
import io.github.piotr_janczukowicz.http.client.HttpException;
import io.github.piotr_janczukowicz.http.client.authentication.AuthenticationProviders;
import io.github.piotr_janczukowicz.json.JsonTypes;
import io.github.piotr_janczukowicz.test.TestClients;
import io.github.piotr_janczukowicz.test.http.StubHttpServer.StubResponse;
import io.github.piotr_janczukowicz.testsupport.client.CredentialCase;
import io.github.piotr_janczukowicz.testsupport.client.ErrorCase;
import io.github.piotr_janczukowicz.testsupport.client.WireList;
import io.github.piotr_janczukowicz.testsupport.client.WireOptions;
import io.github.piotr_janczukowicz.testsupport.client.WireVendor;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.stream.Stream;

public final class GitHubWireVendor implements WireVendor<GitHubClient> {

    public static final GitHubWireVendor INSTANCE = new GitHubWireVendor();

    private static final String API_ROOT = "/api/v3";
    private static final String DOCUMENTATION_URL = "https://docs.github.com/rest/overview/resources-in-the-rest-api";
    private static final String VALIDATION_FIELD = "title";
    private static final String REQUEST_ID = "ABCD:1234:5678";

    private GitHubWireVendor() {}

    record Item(long id) {}

    @Override
    public GitHubClient client(final URI server, final WireOptions options) {
        return GitHubClients.create(
                AuthenticationProviders.bearer(options.token()),
                TestClients.USER_AGENT,
                configuration(server, options));
    }

    public static GitHubClientConfiguration configuration(final URI server, final WireOptions options) {
        return configurationBuilder(server, options).build();
    }

    public static GitHubClientConfiguration.Builder configurationBuilder(final URI server, final WireOptions options) {
        return GitHubClientConfiguration.builder()
                .baseUri(URI.create(server + API_ROOT + "/"))
                .flavor(GitHubFlavor.GHES)
                .ghesVersion(GhesVersion.supported().getLast())
                .transport(transport -> transport
                        .maxSlotWait(options.maxSlotWait())
                        .connectTimeout(options.connectTimeout())
                        .responseTimeout(options.responseTimeout())
                        .maxResponseBytes(options.maxResponseBytes())
                        .maxConcurrentRequests(options.maxConcurrentRequests()))
                .retry(options.retry())
                .pagination(options.pagination())
                .mutationInterval(options.mutationInterval())
                .defaultHeaders(HttpHeaders.of(options.defaultHeaders()));
    }

    @Override
    public AbstractHttpCaller caller(final GitHubClient client) {
        return GitHubCaller.of(client);
    }

    @Override
    public String graphqlPath() {
        return "/api/graphql";
    }

    @Override
    public HttpCall graphqlCall(final GitHubClient client) {
        return GitHubCaller.of(client).graphql();
    }

    @Override
    public boolean graphqlKeepsServerPath() {
        return false;
    }

    @Override
    public String apiRoot() {
        return API_ROOT;
    }

    @Override
    public List<CredentialCase<GitHubClient>> credentialCases() {
        return List.of(new CredentialCase<>(
                "bearer",
                server -> client(server, WireOptions.defaults()),
                Map.of("Authorization", "Bearer " + WireOptions.defaults().token())));
    }

    @Override
    public List<ErrorCase> errorCases() {
        return Stream.of(400, 401, 403, 404, 409, 410, 422, 429, 500, 502, 503)
                .flatMap(code -> Stream.of(withBody(code), withoutBody(code)))
                .toList();
    }

    private static ErrorCase withBody(final int code) {
        final String body = "{\"message\":\"failed-" + code + "\",\"documentation_url\":\"" + DOCUMENTATION_URL
                + "\",\"errors\":[{\"resource\":\"Issue\",\"field\":\"" + VALIDATION_FIELD
                + "\",\"code\":\"missing_field\"}]}";
        return new ErrorCase(
                code + " with a body",
                code,
                Map.of(CONTENT_TYPE, "application/json", GitHubHeaders.REQUEST_ID, REQUEST_ID),
                body,
                typeOf(code),
                "failed-" + code,
                failure -> checkBody(code, (GitHubApiException) failure));
    }

    private static ErrorCase withoutBody(final int code) {
        return new ErrorCase(
                code + " without a body",
                code,
                Map.of(),
                "",
                typeOf(code),
                "HTTP " + code,
                failure -> assertThat(((GitHubApiException) failure).documentationUrl())
                        .isEmpty());
    }

    private static void checkBody(final int code, final GitHubApiException failure) {
        assertThat(failure.requestId()).contains(REQUEST_ID);
        assertThat(failure.documentationUrl()).contains(DOCUMENTATION_URL);
        if (code == 422) {
            assertThat(((GitHubValidationException) failure).errors())
                    .singleElement()
                    .satisfies(error -> {
                        assertThat(error.resource()).isEqualTo("Issue");
                        assertThat(error.field()).isEqualTo(VALIDATION_FIELD);
                        assertThat(error.code()).isEqualTo("missing_field");
                    });
        }
        if (typeOf(code) == GitHubApiException.class) {
            assertThat(failure).isExactlyInstanceOf(GitHubApiException.class);
        }
    }

    private static Class<? extends GitHubApiException> typeOf(final int code) {
        return switch (code) {
            case 401 -> GitHubUnauthorizedException.class;
            case 403 -> GitHubForbiddenException.class;
            case 404 -> GitHubNotFoundException.class;
            case 422 -> GitHubValidationException.class;
            case 429 -> GitHubRateLimitException.class;
            default -> GitHubApiException.class;
        };
    }

    @Override
    public StubResponse rateLimited(final Duration retryAfter, final Instant reset, final int remaining) {
        final StubResponse response = quotaHeaders(status(429), remaining, reset)
                .header(CONTENT_TYPE, "application/json")
                .body("{\"message\":\"API rate limit exceeded\"}".getBytes(StandardCharsets.UTF_8));
        return retryAfter.isZero() ? response : response.header("Retry-After", String.valueOf(retryAfter.toSeconds()));
    }

    @Override
    public StubResponse quota(final int remaining, final Instant reset) {
        return quotaHeaders(status(200), remaining, reset)
                .header(CONTENT_TYPE, "application/json")
                .body("{}".getBytes(StandardCharsets.UTF_8));
    }

    private static StubResponse quotaHeaders(final StubResponse response, final int remaining, final Instant reset) {
        return response.header("X-RateLimit-Limit", "5000")
                .header("X-RateLimit-Remaining", String.valueOf(remaining))
                .header("X-RateLimit-Used", String.valueOf(5000 - remaining))
                .header("X-RateLimit-Reset", String.valueOf(reset.getEpochSecond()))
                .header("X-RateLimit-Resource", "core");
    }

    @Override
    public OptionalInt lastRemaining(final GitHubClient client) {
        return client.lastRateLimit()
                .map(GitHubRateLimitSnapshot::remaining)
                .map(OptionalInt::of)
                .orElse(OptionalInt.empty());
    }

    @Override
    public WireList list(final GitHubClient client, final HttpCall call) throws IOException {
        final GitHubPage<Item> first = GitHubCaller.of(client)
                .list(call, GitHubPageRequest.byPage(), GitHubListSpec.pages(JsonTypes.listOf(Item.class)));
        return new GitHubList(first);
    }

    @Override
    public void checkRateLimitException(final HttpException thrown, final Instant reset) {
        final GitHubRateLimitException limited = (GitHubRateLimitException) thrown;
        assertThat(limited.rateLimit())
                .hasValueSatisfying(snapshot -> assertThat(snapshot.resetAt())
                        .isEqualTo(reset.truncatedTo(java.time.temporal.ChronoUnit.SECONDS)));
        assertThat(limited.limitName()).contains("core");
        assertThat(limited.kind()).isEqualTo(GitHubRateLimitException.Kind.PRIMARY);
        assertThat(limited.isBlockedLocally()).isFalse();
    }

    @Override
    public Class<GitHubRateLimitException> rateLimitException() {
        return GitHubRateLimitException.class;
    }

    @Override
    public Map<String, String> standardHeaders() {
        return Map.of("Accept", "application/vnd.github+json", "User-Agent", TestClients.USER_AGENT);
    }

    @Override
    public Class<GitHubApiException> apiException() {
        return GitHubApiException.class;
    }

    @Override
    public Class<GitHubNotFoundException> notFoundException() {
        return GitHubNotFoundException.class;
    }

    private record GitHubList(GitHubPage<Item> page) implements WireList {

        @Override
        public List<Long> ids() {
            return page.items().stream().map(Item::id).toList();
        }

        @Override
        public int pageCount() {
            return page.pageCount();
        }

        @Override
        public Optional<WireList> next() throws IOException {
            return page.next().map(GitHubList::new);
        }

        @Override
        public List<Long> all() throws IOException {
            return page.all().stream().map(Item::id).toList();
        }

        @Override
        public Stream<Long> stream() {
            return page.stream().map(Item::id);
        }
    }
}
