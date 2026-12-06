package io.github.piotr_janczukowicz.github.client;

import static io.github.piotr_janczukowicz.http.HttpHeaderNames.AUTHORIZATION;
import static io.github.piotr_janczukowicz.http.HttpHeaderNames.CONTENT_TYPE;
import static io.github.piotr_janczukowicz.http.HttpHeaderNames.ETAG;
import static io.github.piotr_janczukowicz.http.HttpHeaderNames.IF_NONE_MATCH;
import static io.github.piotr_janczukowicz.http.HttpMethod.GET;
import static io.github.piotr_janczukowicz.http.HttpMethod.POST;
import static io.github.piotr_janczukowicz.http.HttpStatus.ACCEPTED;
import static io.github.piotr_janczukowicz.http.HttpStatus.NOT_MODIFIED;
import static io.github.piotr_janczukowicz.http.HttpStatus.OK;
import static io.github.piotr_janczukowicz.test.http.StubHttpServer.status;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.SoftAssertions.assertSoftly;

import io.github.piotr_janczukowicz.github.client.exception.GitHubApiException;
import io.github.piotr_janczukowicz.http.HttpBody;
import io.github.piotr_janczukowicz.http.HttpMethod;
import io.github.piotr_janczukowicz.http.client.HttpCall;
import io.github.piotr_janczukowicz.http.client.HttpEmptyResponseException;
import io.github.piotr_janczukowicz.http.client.HttpResult;
import io.github.piotr_janczukowicz.http.client.authentication.AuthenticationProviders;
import io.github.piotr_janczukowicz.json.JsonTypes;
import io.github.piotr_janczukowicz.test.TestClients;
import io.github.piotr_janczukowicz.test.http.StubHttpServer;
import io.github.piotr_janczukowicz.test.model.TestStateReason;
import io.github.piotr_janczukowicz.testsupport.client.AbstractCallerIntegrationTest;
import io.github.piotr_janczukowicz.testsupport.client.WireOptions;
import io.github.piotr_janczukowicz.testsupport.client.WireVendor;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

class GitHubCallerIntegrationTest extends AbstractCallerIntegrationTest<GitHubClient> {

    @RegisterExtension
    static final StubHttpServer OTHER = HTTP.secondOrigin();

    private static final String PATH = "/thing";
    private static final String ETAG_VALUE = "W/\"abc123\"";

    record Thing(String name) {}

    record Item(long id, TestStateReason stateReason) {}

    @Override
    protected WireVendor<GitHubClient> vendor() {
        return GitHubWireVendor.INSTANCE;
    }

    @Test
    void fetch_shouldThrowEmptyResponseExceptionWithStatusAndPath_whenAccepted() {
        final GitHubCaller caller = GitHubCaller.of(client());
        stub(GET, PATH, status(ACCEPTED));

        final Throwable thrown = catchThrowable(() -> caller.fetch(HttpCall.get(PATH), Thing.class));

        assertThat(thrown)
                .isInstanceOf(HttpEmptyResponseException.class)
                .isNotInstanceOf(IllegalStateException.class)
                .hasMessageContaining("HTTP 202")
                .hasMessageContaining(PATH);
        assertThat(((HttpEmptyResponseException) thrown).statusCode()).isEqualTo(ACCEPTED.code());
    }

    @Test
    void send_shouldReturnNotModified_whenListedInExpectedStatuses() throws Exception {
        final GitHubCaller caller = GitHubCaller.of(client());
        stub(GET, PATH, status(NOT_MODIFIED).header(ETAG, ETAG_VALUE));

        final int statusCode = caller.send(
                        HttpCall.get(PATH).withHeader(IF_NONE_MATCH, ETAG_VALUE), Set.of(NOT_MODIFIED.code()))
                .statusCode();

        assertThat(statusCode).isEqualTo(NOT_MODIFIED.code());
    }

    @Test
    void fetchWithResponse_shouldExposeEtag_whenBodyPresent() throws Exception {
        final GitHubCaller caller = GitHubCaller.of(client());
        stub(
                GET,
                PATH,
                status(OK)
                        .header(CONTENT_TYPE, "application/json")
                        .header(ETAG, ETAG_VALUE)
                        .body(bytes("{\"name\":\"a\"}")));

        final HttpResult<Thing> result = caller.fetchWithResponse(HttpCall.get(PATH), Thing.class);

        assertSoftly(softly -> {
            softly.assertThat(result.value()).contains(new Thing("a"));
            final String stablePrefixOfGzipSuffixedEtag = "W/\"abc123";
            softly.assertThat(result.etag())
                    .hasValueSatisfying(etag -> assertThat(etag).startsWith(stablePrefixOfGzipSuffixedEtag));
            softly.assertThat(result.isNotModified()).isFalse();
        });
    }

    @Test
    void find_shouldFail_whenNotModifiedWithoutConditionalHeader() {
        final GitHubCaller caller = GitHubCaller.of(client());
        stub(GET, PATH, status(NOT_MODIFIED));

        final Throwable thrown = catchThrowable(() -> caller.find(HttpCall.get(PATH), Thing.class));

        assertThat(thrown).isInstanceOf(GitHubApiException.class);
    }

    @Test
    void fetch_shouldDecodeListWithUnknownEnumValue_whenGitHubAddsNewValue() throws Exception {
        final GitHubCaller caller = GitHubCaller.of(client());
        stub(
                GET,
                PATH,
                status(OK)
                        .header(CONTENT_TYPE, "application/json")
                        .body(bytes("[{\"id\":1,\"state_reason\":\"completed\"},"
                                + "{\"id\":2,\"state_reason\":\"brand_new_reason\"}]")));

        final List<Item> items = caller.fetch(HttpCall.get(PATH), JsonTypes.listOf(Item.class));

        assertThat(items).containsExactly(new Item(1, TestStateReason.COMPLETED), new Item(2, null));
    }

    @Test
    void uploadCall_shouldPostTheBinaryBodyToTheUploadsPath_whenTheBaseIsGhes() throws Exception {
        HTTP.stub(POST, "/api/uploads/repos/octo/hello/releases/1/assets", status(201));
        final GitHubCaller caller = GitHubCaller.of(client());
        final byte[] zip = {80, 75, 3, 4};

        final HttpCall upload = caller.binary(
                caller.uploadCall(
                        HttpCall.post("/repos/octo/hello/releases/1/assets").withQuery(Map.of("name", "a.zip"))),
                HttpBody.of(zip),
                "application/zip");
        final int code = caller.send(upload).statusCode();

        assertThat(code).isEqualTo(201);
        assertThat(requests()).singleElement().satisfies(request -> {
            assertThat(request.rawQuery()).isEqualTo("name=a.zip");
            assertThat(request.body()).isEqualTo(zip);
            assertThat(request.header(CONTENT_TYPE)).contains("application/zip");
            assertThat(request.header(AUTHORIZATION))
                    .contains("Bearer " + WireOptions.defaults().token());
        });
    }

    @Test
    void uploadCall_shouldSendToTheConfiguredUploadsOrigin_whenOneIsSet() throws Exception {
        OTHER.stub(POST, "/repos/octo/hello/releases/1/assets", status(201));
        final GitHubClientConfiguration configuration = GitHubWireVendor.configurationBuilder(
                        HTTP.baseUri(), WireOptions.defaults())
                .uploadsUri(OTHER.baseUri())
                .build();

        try (GitHubClient client =
                GitHubClients.create(AuthenticationProviders.bearer("t"), TestClients.USER_AGENT, configuration)) {
            final GitHubCaller caller = GitHubCaller.of(client);
            caller.send(caller.binary(
                    caller.uploadCall(HttpCall.post("/repos/octo/hello/releases/1/assets")),
                    HttpBody.of(new byte[] {1}),
                    "application/zip"));
        }

        OTHER.verifyHeader(POST, "/repos/octo/hello/releases/1/assets", AUTHORIZATION, "Bearer t");
        assertThat(requests()).isEmpty();
    }

    @Test
    void send_shouldRefuseAPostToAnotherOrigin_whenNoUploadsOriginIsSet() {
        OTHER.stub(POST, "/repos/octo/hello/releases/1/assets", status(201));
        final GitHubCaller caller = GitHubCaller.of(client());
        final HttpCall evil = HttpCall.of(POST, OTHER.uri("/repos/octo/hello/releases/1/assets"))
                .withBody(HttpBody.of(new byte[] {1}));

        final Throwable thrown = catchThrowable(() -> caller.send(evil));

        assertThat(thrown).isInstanceOf(IllegalArgumentException.class);
        assertThat(OTHER.requests()).isEmpty();
    }

    @Test
    void managementCall_shouldSendBasicCredentialsToTheConsoleRoot_whenTheClientIsGhes() throws Exception {
        HTTP.stub(
                GET,
                "/manage/v1/version",
                status(OK).header(CONTENT_TYPE, "application/json").body(bytes("{}")));
        final GitHubCaller caller = GitHubCaller.of(client());
        final GitHubCaller console = caller.management();

        final int code = console.send(console.managementCall(
                        HttpMethod.GET, "/manage/v1/version", new GitHubManagementCredentials("secret")))
                .statusCode();

        assertThat(code).isEqualTo(OK.code());
        assertThat(requests()).singleElement().satisfies(request -> {
            assertThat(request.path()).isEqualTo("/manage/v1/version");
            assertThat(request.header(AUTHORIZATION)).contains("Basic YXBpX2tleTpzZWNyZXQ=");
        });
    }

    private static byte[] bytes(final String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }
}
