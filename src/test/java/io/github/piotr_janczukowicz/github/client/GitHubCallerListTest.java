package io.github.piotr_janczukowicz.github.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.SoftAssertions.assertSoftly;

import io.github.piotr_janczukowicz.github.client.exception.GitHubApiException;
import io.github.piotr_janczukowicz.github.client.pagination.GitHubListSpec;
import io.github.piotr_janczukowicz.github.pagination.GitHubPage;
import io.github.piotr_janczukowicz.github.pagination.GitHubPageNumberRequest;
import io.github.piotr_janczukowicz.github.pagination.GitHubPageRequest;
import io.github.piotr_janczukowicz.github.pagination.GitHubPageRequestKind;
import io.github.piotr_janczukowicz.github.pagination.GitHubSearchEnvelope;
import io.github.piotr_janczukowicz.github.pagination.GitHubSinceRequest;
import io.github.piotr_janczukowicz.github.pagination.GitHubStartIndexRequest;
import io.github.piotr_janczukowicz.github.pagination.GitHubTaskCounts;
import io.github.piotr_janczukowicz.http.HttpBody;
import io.github.piotr_janczukowicz.http.HttpResponse;
import io.github.piotr_janczukowicz.http.client.HttpCall;
import io.github.piotr_janczukowicz.json.JsonDecodeException;
import io.github.piotr_janczukowicz.json.JsonType;
import io.github.piotr_janczukowicz.json.JsonTypes;
import io.github.piotr_janczukowicz.pagination.PaginationConfiguration;
import io.github.piotr_janczukowicz.pagination.PaginationException;
import io.github.piotr_janczukowicz.test.TestClients;
import io.github.piotr_janczukowicz.test.TestHosts;
import io.github.piotr_janczukowicz.test.http.HttpResponses;
import io.github.piotr_janczukowicz.test.http.ScriptedTransport;
import io.github.piotr_janczukowicz.testsupport.UnitTest;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;

@UnitTest
class GitHubCallerListTest {

    private static final JsonType<List<String>> STRINGS = JsonTypes.listOf(String.class);
    private static final GitHubListSpec<String> PAGES = GitHubListSpec.pages(STRINGS);
    private static final String LINK = "Link";
    private static final String API = "https://api.github.com";

    private final List<GitHubClient> clients = new ArrayList<>();

    @Test
    void list_shouldRefuseACallThatIsNotAGet_whenTheCallPosts() {
        final ScriptedTransport script = ScriptedTransport.replying();

        final Throwable thrown = failure(script, HttpCall.post("/users"), GitHubPageRequest.byPage(), PAGES);

        assertThat(thrown)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("a list call must be a GET, not POST");
        assertThat(script.calls()).isZero();
    }

    @Test
    void list_shouldRefuseACallWithABody_whenTheCallIsAGet() {
        final ScriptedTransport script = ScriptedTransport.replying();
        final HttpCall call = HttpCall.get("/users").withBody(HttpBody.of("{}".getBytes(StandardCharsets.UTF_8)));

        final Throwable thrown = failure(script, call, GitHubPageRequest.byPage(), PAGES);

        assertThat(thrown).isInstanceOf(IllegalArgumentException.class).hasMessage("a list call must not have a body");
    }

    @Test
    void list_shouldRefuse_whenAnArgumentIsNull() {
        final ScriptedTransport script = ScriptedTransport.replying();
        final Throwable noRequest = failure(script, HttpCall.get("/users"), null, PAGES);
        final Throwable noSpec = failure(script, HttpCall.get("/users"), GitHubPageRequest.byPage(), null);

        assertSoftly(softly -> {
            softly.assertThat(noRequest).isInstanceOf(NullPointerException.class);
            softly.assertThat(noSpec).isInstanceOf(NullPointerException.class);
        });
    }

    @Test
    void of_shouldRefuseAClientThatIsNull_whenCreating() {
        final Throwable thrown = catchThrowable(() -> GitHubCaller.of(null));

        assertThat(thrown).isInstanceOf(NullPointerException.class).hasMessageContaining("client");
    }

    @Test
    void list_shouldRefuseTheKindBeforeSending_whenTheSpecDoesNotAcceptIt() {
        final ScriptedTransport script = ScriptedTransport.replying();

        final Throwable thrown = failure(script, HttpCall.get("/users"), GitHubPageRequest.byCursor(), PAGES);

        assertThat(thrown)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("unsupported pagination request: this list does not accept a CURSOR page request; it"
                        + " accepts [NONE, PAGE]");
        assertThat(script.calls()).isZero();
    }

    @Test
    void list_shouldRefuseAPageSizeAboveTheMaximum_whenTheRequestNamesOne() {
        final ScriptedTransport script = ScriptedTransport.replying();

        final Throwable thrown = failure(script, HttpCall.get("/users"), GitHubSinceRequest.first(101), sinceSpec());

        assertThat(thrown)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("perPage")
                .hasMessageContaining("100");
    }

    @Test
    void list_shouldSendThePageAndTheConfiguredSize_whenTheRequestAsksForAPage() throws IOException {
        final ScriptedTransport script = ScriptedTransport.replying(page("[\"a\"]"));

        list(script, "/users", GitHubPageRequest.byPage(), PAGES);

        assertThat(script.request(0).uri()).hasToString(API + "/users?page=1&per_page=100");
    }

    @Test
    void list_shouldSendNoPaginationQuery_whenTheRequestAsksForNone() throws IOException {
        final ScriptedTransport script = ScriptedTransport.replying(page("[\"a\"]"));

        list(script, "/users", GitHubPageRequest.none(), PAGES);

        assertThat(script.request(0).uri()).hasToString(API + "/users");
    }

    @Test
    void list_shouldSendTheLimitOfTheSpec_whenItIsBelowTheConfiguredSize() throws IOException {
        final ScriptedTransport script = ScriptedTransport.replying(page("[\"a\"]"));

        list(script, "/users", GitHubPageRequest.byPage(), PAGES.withMaxPerPage(30));

        assertThat(script.request(0).uri()).hasToString(API + "/users?page=1&per_page=30");
    }

    @Test
    void list_shouldSendNoPageSize_whenTheSpecHasNone() throws IOException {
        final ScriptedTransport script = ScriptedTransport.replying(page("[\"a\"]"));

        list(script, "/users", GitHubPageRequest.byPage(), PAGES.withoutPerPage());

        assertThat(script.request(0).uri()).hasToString(API + "/users?page=1");
    }

    @Test
    void list_shouldFollowTheLinkThroughEveryPage_whenEachPageNamesTheNextOne() throws IOException {
        final ScriptedTransport script = ScriptedTransport.replying(
                page("[\"a\"]", next(API + "/users?page=2&per_page=100")),
                page("[\"b\"]", next(API + "/users?page=3&per_page=100")),
                page("[\"c\"]"));

        final List<String> items =
                list(script, "/users", GitHubPageRequest.byPage(), PAGES).all();

        assertThat(items).containsExactly("a", "b", "c");
        assertThat(script.calls()).isEqualTo(3);
    }

    @Test
    void list_shouldEndTheWalk_whenTheLinkHasNoNext() throws IOException {
        final ScriptedTransport script =
                ScriptedTransport.replying(page("[\"a\"]", LINK, "<" + API + "/users?page=1>; rel=\"prev\""));

        final Optional<GitHubPage<String>> second =
                list(script, "/users", GitHubPageRequest.byPage(), PAGES).next();

        assertThat(second).isEmpty();
    }

    @Test
    void list_shouldResolveARelativeLinkAgainstTheRequest_whenTheBaseHasAPath() throws IOException {
        final ScriptedTransport script =
                ScriptedTransport.replying(page("[\"a\"]", LINK, "<more?page=2>; rel=\"next\""), page("[\"b\"]"));

        final List<String> items = list(TestHosts.GHES, script, "/users/list", GitHubPageRequest.byPage(), PAGES)
                .all();

        assertThat(items).containsExactly("a", "b");
        assertThat(script.request(1).uri()).hasToString("https://ghe.example/api/v3/users/more?page=2");
    }

    @Test
    void list_shouldSendTheOverlayHeadersOnEveryPage_whenTheCallCarriesHeaders() throws IOException {
        final ScriptedTransport script =
                ScriptedTransport.replying(page("[\"a\"]", next(API + "/users?page=2&per_page=100")), page("[\"b\"]"));
        final HttpCall call = HttpCall.get("/users").withHeader("X-Probe", "yes");

        list(script, call, GitHubPageRequest.byPage(), PAGES).all();

        assertThat(script.requests())
                .allSatisfy(
                        request -> assertThat(request.headers().get("X-Probe")).contains("yes"));
    }

    @Test
    void next_shouldExplainTheHostname_whenTheLinkDiffersOnlyByHost() throws IOException {
        final ScriptedTransport script =
                ScriptedTransport.replying(page("[\"a\"]", next("https://ghe.internal/api/v3/users?page=2")));
        final GitHubPage<String> first = list(TestHosts.GHES, script, "/users", GitHubPageRequest.byPage(), PAGES);

        final Throwable thrown = catchThrowable(first::next);

        assertThat(thrown)
                .isInstanceOf(PaginationException.class)
                .hasMessageContaining("outside the API base URI")
                .hasMessageContaining("the Link scheme, host or port differs from the base URI: configure the client"
                        + " with the host name the server answers with, which a proxy may change");
    }

    @Test
    void next_shouldNotHint_whenTheLinkLeavesTheApiPath() throws IOException {
        final ScriptedTransport script =
                ScriptedTransport.replying(page("[\"a\"]", next("https://ghe.example/elsewhere/users?page=2")));
        final GitHubPage<String> first = list(TestHosts.GHES, script, "/users", GitHubPageRequest.byPage(), PAGES);

        final Throwable thrown = catchThrowable(first::next);

        assertThat(thrown)
                .isInstanceOf(PaginationException.class)
                .hasMessageContaining("outside the API base URI")
                .hasMessageNotContaining("host name the server answers with");
    }

    @Test
    void next_shouldRefuseAPageTheWalkHasMovedPast_whenAnEarlierPageIsAdvancedAgain() throws IOException {
        final ScriptedTransport script =
                ScriptedTransport.replying(page("[\"a\"]", next(API + "/users?page=2&per_page=100")), page("[\"b\"]"));
        final GitHubPage<String> first = list(script, "/users", GitHubPageRequest.byPage(), PAGES);
        first.next();

        final Throwable thrown = catchThrowable(first::next);

        assertThat(thrown)
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("this page is not the latest of its walk: a walk goes forward only, so advance from the"
                        + " page that next() returned last");
    }

    @Test
    void next_shouldRetryTheSamePage_whenTheNextPageFailsBeforeItIsRead() throws IOException {
        final ScriptedTransport script = ScriptedTransport.replying(
                page("[\"a\"]", next(API + "/users?page=2&per_page=100")),
                HttpResponses.response(404, "{\"message\":\"Not Found\"}"),
                page("[\"b\"]"));
        final GitHubPage<String> first = list(script, "/users", GitHubPageRequest.byPage(), PAGES);

        final Throwable thrown = catchThrowable(first::next);
        final Optional<GitHubPage<String>> second = first.next();

        assertThat(thrown).isInstanceOf(GitHubApiException.class);
        assertThat(second).isPresent();
        assertThat(script.request(2).uri()).isEqualTo(script.request(1).uri());
    }

    @Test
    void list_shouldReadAnEmptyPage_whenTheAnswerIsNoContent() throws IOException {
        final ScriptedTransport script = ScriptedTransport.replying(HttpResponses.response(204, null));

        final GitHubPage<String> first = list(script, "/users", GitHubPageRequest.byPage(), PAGES);

        assertSoftly(softly -> {
            softly.assertThat(first.items()).isEmpty();
            softly.assertThat(first.totalCount()).isNull();
        });
    }

    @Test
    void list_shouldFollowTheLinkOfANoContentPage_whenTheAnswerCarriesOne() throws IOException {
        final ScriptedTransport script = ScriptedTransport.replying(
                HttpResponses.response(204, null, LINK, "<" + API + "/users?page=2&per_page=100>; rel=\"next\""),
                page("[\"b\"]"));

        final List<String> items =
                list(script, "/users", GitHubPageRequest.byPage(), PAGES).all();

        assertThat(items).containsExactly("b");
    }

    @Test
    void list_shouldFail_whenASuccessfulAnswerHasNoBody() {
        final ScriptedTransport script = ScriptedTransport.replying(HttpResponses.response(200, null));

        final Throwable thrown = failure(script, HttpCall.get("/users"), GitHubPageRequest.byPage(), PAGES);

        assertThat(thrown).isInstanceOf(IllegalStateException.class).hasMessageContaining("no body");
    }

    @Test
    void list_shouldFollowTheLinkOfACursorRequest_whenTheListAcceptsCursors() throws IOException {
        final ScriptedTransport script = ScriptedTransport.replying(
                page("[\"a\"]", next(API + "/events?per_page=100&after=abc")), page("[\"b\"]"));
        final GitHubListSpec<String> spec = GitHubListSpec.array(Set.of(GitHubPageRequestKind.CURSOR), STRINGS);

        final List<String> items =
                list(script, "/events", GitHubPageRequest.byCursor(), spec).all();

        assertThat(items).containsExactly("a", "b");
        assertThat(script.request(1).uri()).hasToString(API + "/events?per_page=100&after=abc");
    }

    @Test
    void list_shouldReadTheTotalOfAWrapper_whenTheBodyHasOne() throws IOException {
        final ScriptedTransport script = ScriptedTransport.replying(page("{\"items\":[\"a\"],\"total\":7}"));
        final GitHubListSpec<String> spec = GitHubListSpec.wrapped(
                Set.of(GitHubPageRequestKind.PAGE), Wrapper.class, Wrapper::items, Wrapper::total);

        final GitHubPage<String> first = list(script, "/runs", GitHubPageRequest.byPage(), spec);

        assertSoftly(softly -> {
            softly.assertThat(first.items()).containsExactly("a");
            softly.assertThat(first.totalCount()).isEqualTo(7);
        });
    }

    @Test
    void list_shouldCarryTheTaskCounts_whenTheSpecReadsThem() throws IOException {
        final ScriptedTransport script = ScriptedTransport.replying(page("{\"items\":[\"a\"],\"total\":3}"));
        final GitHubListSpec<String> spec = GitHubListSpec.wrappedTask(
                Set.of(GitHubPageRequestKind.PAGE),
                Wrapper.class,
                Wrapper::items,
                wrapper -> new GitHubTaskCounts(wrapper.total(), 5));

        final GitHubPage<String> first = list(script, "/tasks", GitHubPageRequest.byPage(), spec);

        assertSoftly(softly -> {
            softly.assertThat(first.totalCount()).isNull();
            softly.assertThat(first.totalActiveCount()).isEqualTo(3);
            softly.assertThat(first.totalArchivedCount()).isEqualTo(5);
        });
    }

    @Test
    void search_shouldExposeTheEnvelopeAndFollowTheLink_whenAPageHasANext() throws IOException {
        final ScriptedTransport script = ScriptedTransport.replying(
                page(searchBody(2, true, "a"), next(API + "/search/x?q=r&page=2&per_page=100")),
                page(searchBody(2, true, "b")));

        final GitHubPage<String> first = search(script, GitHubPageRequest.byPage());
        final GitHubPage<String> second = first.next().orElseThrow();

        assertSoftly(softly -> {
            softly.assertThat(first.isIncomplete()).isTrue();
            softly.assertThat(first.totalCount()).isEqualTo(2);
            softly.assertThat(first.searchResponse()).isNotNull();
            softly.assertThat(second.items()).containsExactly("b");
            softly.assertThat(script.request(0).uri()).hasToString(API + "/search/x?q=r&page=1&per_page=100");
        });
    }

    @Test
    void search_shouldRefuseTheKindBeforeSending_whenItIsNotAPageRequest() {
        final ScriptedTransport script = ScriptedTransport.replying();

        final Throwable thrown = searchFailure(script, GitHubPageRequest.byCursor());

        assertThat(thrown)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("unsupported pagination request: this list does not accept a CURSOR page request; it"
                        + " accepts [NONE, PAGE]");
        assertThat(script.calls()).isZero();
    }

    @Test
    void search_shouldFail_whenTheEnvelopeIsNull() {
        final ScriptedTransport script = ScriptedTransport.replying(page("{}"));

        final Throwable thrown;
        try (GitHubClient client = TestClients.client(script.transport())) {
            thrown = catchThrowable(() -> GitHubCaller.of(client)
                    .list(
                            HttpCall.get("/search/x"),
                            GitHubPageRequest.byPage(),
                            GitHubListSpec.search(JsonTypes.of(JsonNode.class), unused -> null)));
        }

        assertThat(thrown).isInstanceOf(NullPointerException.class).hasMessageContaining("envelope");
    }

    @Test
    void search_shouldStopAtTheResultCap_whenTheStartingPageReachesIt() throws IOException {
        final ScriptedTransport script = ScriptedTransport.replying(
                page(searchBody(5000, false, "a"), next(API + "/search/x?q=r&page=12&per_page=100")));

        final GitHubPage<String> first = search(script, GitHubPageNumberRequest.of(11, 100));
        final Optional<GitHubPage<String>> second = first.next();

        assertThat(second).isEmpty();
        assertThat(script.calls()).isEqualTo(1);
    }

    @Test
    void search_shouldFollowTheLink_whenTheCapIsNotReached() throws IOException {
        final ScriptedTransport script = ScriptedTransport.replying(
                page(searchBody(5000, false, "a"), next(API + "/search/x?q=r&page=11&per_page=100")),
                page(searchBody(5000, false, "b")));

        final GitHubPage<String> first = search(script, GitHubPageNumberRequest.of(10, 100));

        assertThat(first.next()).isPresent();
    }

    @Test
    void search_shouldReadAnEmptyPage_whenTheAnswerIsNoContent() throws IOException {
        final ScriptedTransport script = ScriptedTransport.replying(HttpResponses.response(204, null));

        final GitHubPage<String> first = search(script, GitHubPageRequest.byPage());
        final Optional<GitHubPage<String>> second = first.next();

        assertSoftly(softly -> {
            softly.assertThat(first.items()).isEmpty();
            softly.assertThat(second).isEmpty();
        });
    }

    @Test
    void search_shouldReportAnEmptyEnvelope_whenTheAnswerIsNoContent() throws IOException {
        final ScriptedTransport script = ScriptedTransport.replying(HttpResponses.response(204, null));

        final GitHubPage<String> first = search(script, GitHubPageRequest.byPage());

        assertSoftly(softly -> {
            softly.assertThat(first.totalCount()).isZero();
            softly.assertThat(first.isIncomplete()).isFalse();
            softly.assertThat(first.searchResponse()).isNotNull();
            softly.assertThat(first.searchResponse().items()).isEmpty();
            softly.assertThat(first.searchResponse().totalCount()).isZero();
        });
    }

    @Test
    void list_shouldWalkByTheBody_whenTheRequestIsAStartIndex() throws IOException {
        final ScriptedTransport script =
                ScriptedTransport.replying(page(scim(5, "a", "b")), page(scim(5, "c", "d")), page(scim(5, "e")));

        final List<String> items = list(script, "/scim/Users", GitHubStartIndexRequest.of(1, 2), scimSpec())
                .all();

        assertThat(items).containsExactly("a", "b", "c", "d", "e");
        assertThat(script.requests())
                .extracting(request -> request.uri().toString())
                .containsExactly(
                        API + "/scim/Users?startIndex=1&count=2",
                        API + "/scim/Users?startIndex=3&count=2",
                        API + "/scim/Users?startIndex=5&count=2");
    }

    @Test
    void list_shouldIgnoreTheLinkHeader_whenTheRequestIsAStartIndex() throws IOException {
        final ScriptedTransport script = ScriptedTransport.replying(
                page(scim(3, "a", "b"), next(API + "/elsewhere?page=9")), page(scim(3, "c")));

        final List<String> items = list(script, "/scim/Users", GitHubStartIndexRequest.of(1), scimSpec())
                .all();

        assertThat(items).containsExactly("a", "b", "c");
        assertThat(script.request(1).uri()).hasToString(API + "/scim/Users?startIndex=3");
    }

    @Test
    void list_shouldEndTheWalk_whenTheBodyShowsNoResultsBeyondThePage() throws IOException {
        final ScriptedTransport script =
                ScriptedTransport.replying(page(scim(2, "a", "b"), next(API + "/scim/Users?startIndex=3")));

        final GitHubPage<String> first = list(script, "/scim/Users", GitHubStartIndexRequest.of(1), scimSpec());

        assertThat(first.next()).isEmpty();
        assertThat(script.calls()).isEqualTo(1);
    }

    @Test
    void list_shouldContinueFromTheItemsReceived_whenAPageHasFewerItemsThanTheCount() throws IOException {
        final ScriptedTransport script = ScriptedTransport.replying(page(scim(4, "a")), page(scim(4, "b", "c", "d")));

        list(script, "/scim/Users", GitHubStartIndexRequest.of(1, 3), scimSpec())
                .all();

        assertThat(script.request(1).uri()).hasToString(API + "/scim/Users?startIndex=2&count=3");
    }

    @Test
    void list_shouldStartAtTheFirstIndex_whenTheRequestAsksForNone() throws IOException {
        final ScriptedTransport script = ScriptedTransport.replying(page(scim(1, "a")));

        list(script, "/scim/Users", GitHubPageRequest.none(), scimSpec());

        assertThat(script.request(0).uri()).hasToString(API + "/scim/Users?startIndex=1");
    }

    @Test
    void list_shouldRetryTheSameIndex_whenTheNextPageFailsBeforeItIsRead() throws IOException {
        final ScriptedTransport script = ScriptedTransport.replying(
                page(scim(3, "a", "b")),
                HttpResponses.response(404, "{\"message\":\"Not Found\"}"),
                page(scim(3, "c")));
        final GitHubPage<String> first = list(script, "/scim/Users", GitHubStartIndexRequest.of(1), scimSpec());

        final Throwable thrown = catchThrowable(first::next);
        final Optional<GitHubPage<String>> second = first.next();

        assertThat(thrown).isInstanceOf(GitHubApiException.class);
        assertThat(second).isPresent();
        assertThat(script.request(2).uri()).isEqualTo(script.request(1).uri());
    }

    @Test
    void list_shouldRefuseAPageRequest_whenTheSpecIsAStartIndexList() {
        final ScriptedTransport script = ScriptedTransport.replying();

        final Throwable page = failure(script, HttpCall.get("/scim/Users"), GitHubPageRequest.byPage(), scimSpec());

        assertThat(page)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("unsupported pagination request: this list does not accept a PAGE page request; it"
                        + " accepts [NONE, START_INDEX]");
        assertThat(script.calls()).isZero();
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2})
    void list_shouldStopAtTheLimitOfPages_whenAStartIndexWalkHasMore(final int maxPages) throws IOException {
        final ScriptedTransport script =
                ScriptedTransport.replying(page(scim(9, "a")), page(scim(9, "b")), page(scim(9, "c")));
        final PaginationConfiguration pagination =
                PaginationConfiguration.builder().maxPages(maxPages).build();

        final Throwable thrown;
        try (GitHubClient client =
                TestGitHubClients.raw(script.transport(), TestClients.configuration(TestHosts.GITHUB), pagination)) {
            final GitHubPage<String> first = GitHubCaller.of(client)
                    .list(HttpCall.get("/scim/Users"), GitHubStartIndexRequest.of(1), scimSpec());
            thrown = catchThrowable(first::all);
        }

        assertThat(thrown).hasMessageContaining(String.valueOf(maxPages));
    }

    @Test
    void list_shouldKeepThePaginationParametersOfTheQuery_whenTheRequestAsksForNone() throws IOException {
        final ScriptedTransport script = ScriptedTransport.replying(page("[\"a\"]"));
        final HttpCall call = HttpCall.get("/users").withQuery(Map.of("page", "9", "per_page", "5"));

        list(script, call, GitHubPageRequest.none(), PAGES);

        assertThat(script.request(0).uri().getRawQuery()).contains("page=9").contains("per_page=5");
    }

    @Test
    void list_shouldWalkFromTheStartIndexOfTheRequest_whenTheWalkStartsPastOne() throws IOException {
        final ScriptedTransport script =
                ScriptedTransport.replying(page(scim(9, "a", "b")), page(scim(9, "c", "d")), page(scim(9, "e")));

        final List<String> items = list(script, "/scim/Users", GitHubStartIndexRequest.of(5, 2), scimSpec())
                .all();

        assertThat(items).containsExactly("a", "b", "c", "d", "e");
        assertThat(script.requests())
                .extracting(request -> request.uri().toString())
                .containsExactly(
                        API + "/scim/Users?startIndex=5&count=2",
                        API + "/scim/Users?startIndex=7&count=2",
                        API + "/scim/Users?startIndex=9&count=2");
    }

    @Test
    void list_shouldResolveARelativeLinkAgainstTheFollowedLink_whenTheWalkContinues() throws IOException {
        final ScriptedTransport script = ScriptedTransport.replying(
                page("[\"a\"]", next(API + "/users/first/list?page=2")),
                page("[\"b\"]", LINK, "<more?page=3>; rel=\"next\""),
                page("[\"c\"]"));

        list(script, "/users", GitHubPageRequest.byPage(), PAGES).all();

        assertThat(script.request(2).uri()).hasToString(API + "/users/first/more?page=3");
    }

    @Test
    void next_shouldRemainRetryable_whenTheDecoderFailsOnTheNextPage() throws IOException {
        final ScriptedTransport script = ScriptedTransport.replying(
                page("[\"a\"]", next(API + "/users?page=2&per_page=100")), page("{}"), page("[\"b\"]"));
        final GitHubPage<String> first = list(script, "/users", GitHubPageRequest.byPage(), PAGES);

        final Throwable thrown = catchThrowable(first::next);
        final Optional<GitHubPage<String>> second = first.next();

        assertThat(thrown).isInstanceOf(JsonDecodeException.class);
        assertThat(second).isPresent();
        assertThat(script.request(2).uri()).isEqualTo(script.request(1).uri());
    }

    @Test
    void next_shouldReturnEmpty_whenTheMaxPagesAreReadAndThereIsNoNextLink() throws IOException {
        final ScriptedTransport script =
                ScriptedTransport.replying(page("[\"a\"]", next(API + "/users?page=2&per_page=100")), page("[\"b\"]"));
        final PaginationConfiguration pagination =
                PaginationConfiguration.builder().maxPages(2).build();

        final Optional<GitHubPage<String>> third;
        try (GitHubClient client =
                TestGitHubClients.raw(script.transport(), TestClients.configuration(TestHosts.GITHUB), pagination)) {
            third = GitHubCaller.of(client)
                    .list(HttpCall.get("/users"), GitHubPageRequest.byPage(), PAGES)
                    .next()
                    .orElseThrow()
                    .next();
        }

        assertThat(third).isEmpty();
    }

    @Test
    void pageParameters_shouldAddThePageAndItsSize_whenTheKindIsAccepted() {
        final ScriptedTransport script = ScriptedTransport.replying();

        final HttpCall call;
        try (GitHubClient client = TestClients.client(script.transport())) {
            call = GitHubCaller.of(client)
                    .pageParameters(
                            HttpCall.get("/runs").withQuery(Map.of("status", "ok")),
                            GitHubPageNumberRequest.of(2, 30),
                            Set.of(GitHubPageRequestKind.PAGE));
        }

        assertThat(call.query())
                .containsEntry("status", List.of("ok"))
                .containsEntry("page", List.of("2"))
                .containsEntry("per_page", List.of("30"));
    }

    @Test
    void pageParameters_shouldRefuse_whenTheKindIsNotAccepted() {
        final ScriptedTransport script = ScriptedTransport.replying();

        final Throwable thrown;
        try (GitHubClient client = TestClients.client(script.transport())) {
            thrown = catchThrowable(() -> GitHubCaller.of(client)
                    .pageParameters(
                            HttpCall.get("/runs"), GitHubPageRequest.byCursor(), Set.of(GitHubPageRequestKind.PAGE)));
        }

        assertThat(thrown)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("does not accept a CURSOR page request");
    }

    @Test
    void list_shouldRefuseTheCall_whenItsQueryHoldsTheStartIndexAndTheRequestAsksForNone() {
        final ScriptedTransport script = ScriptedTransport.replying(page(scim(1, "a")));

        final Throwable thrown = catchThrowable(() -> list(
                script,
                HttpCall.get("/scim/Users").withQuery(Map.of("startIndex", "7")),
                GitHubPageRequest.none(),
                scimSpec()));

        assertSoftly(softly -> {
            softly.assertThat(thrown)
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("startIndex");
            softly.assertThat(script.calls()).isZero();
        });
    }

    @Test
    void list_shouldRefuseTheCall_whenItsQueryHoldsTheStartIndexAndTheRequestIsTheFirstPage() {
        final ScriptedTransport script = ScriptedTransport.replying(page(scim(1, "a")));

        final Throwable thrown = catchThrowable(() -> list(
                script,
                HttpCall.get("/scim/Users").withQuery(Map.of("startIndex", "7")),
                GitHubStartIndexRequest.of(1),
                scimSpec()));

        assertSoftly(softly -> {
            softly.assertThat(thrown)
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("startIndex");
            softly.assertThat(script.calls()).isZero();
        });
    }

    @Test
    void list_shouldKeepTheQueryOfTheCall_whenTheWalkContinuesByStartIndexFromNone() throws IOException {
        final ScriptedTransport script = ScriptedTransport.replying(page(scim(3, "a", "b")), page(scim(3, "c")));

        final List<String> items = list(
                        script,
                        HttpCall.get("/scim/Users").withQuery(Map.of("filter", "active")),
                        GitHubPageRequest.none(),
                        scimSpec())
                .all();

        assertThat(items).containsExactly("a", "b", "c");
        assertThat(script.requests())
                .extracting(request -> request.uri().toString())
                .containsExactly(
                        API + "/scim/Users?filter=active&startIndex=1", API + "/scim/Users?filter=active&startIndex=3");
    }

    @Test
    void list_shouldKeepTheQueryOfTheCall_whenTheWalkContinuesByStartIndexFromTheFirstPage() throws IOException {
        final ScriptedTransport script = ScriptedTransport.replying(page(scim(4, "a", "b")), page(scim(4, "c", "d")));

        list(
                        script,
                        HttpCall.get("/scim/Users").withQuery(Map.of("filter", "active")),
                        GitHubStartIndexRequest.of(1, 2),
                        scimSpec())
                .all();

        assertThat(script.request(1).uri()).hasToString(API + "/scim/Users?filter=active&startIndex=3&count=2");
    }

    @Test
    void pageParameters_shouldRefuse_whenTheQueryAlreadyHoldsAPageParameter() {
        final ScriptedTransport script = ScriptedTransport.replying();

        final Throwable thrown;
        try (GitHubClient client = TestClients.client(script.transport())) {
            thrown = catchThrowable(() -> GitHubCaller.of(client)
                    .pageParameters(
                            HttpCall.get("/runs").withQuery(Map.of("page", "4")),
                            GitHubPageRequest.byPage(),
                            Set.of(GitHubPageRequestKind.PAGE)));
        }

        assertThat(thrown).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("page");
    }

    private record Wrapper(List<String> items, Integer total) {}

    @AfterEach
    void closeClients() {
        clients.forEach(GitHubClient::close);
        clients.clear();
    }

    private GitHubClient open(final GitHubClient client) {
        clients.add(client);
        return client;
    }

    private static GitHubListSpec<String> sinceSpec() {
        return GitHubListSpec.since(STRINGS);
    }

    private static GitHubListSpec<String> scimSpec() {
        return GitHubListSpec.wrappedStartIndex(Wrapper.class, Wrapper::items, Wrapper::total);
    }

    private static String scim(final int total, final String... items) {
        final String quoted = String.join(
                ",", Arrays.stream(items).map(item -> "\"" + item + "\"").toList());
        return "{\"items\":[" + quoted + "],\"total\":" + total + "}";
    }

    private static String searchBody(final int total, final boolean isIncomplete, final String... items) {
        final String quoted = String.join(
                ",", Arrays.stream(items).map(item -> "\"" + item + "\"").toList());
        return "{\"total_count\":" + total + ",\"incomplete_results\":" + isIncomplete + ",\"items\":[" + quoted + "]}";
    }

    private static HttpResponse page(final String body, final String... headers) {
        return HttpResponses.response(200, body, headers);
    }

    private static String[] next(final String uri) {
        return new String[] {LINK, "<" + uri + ">; rel=\"next\""};
    }

    private <T> GitHubPage<T> list(
            final ScriptedTransport script,
            final String path,
            final GitHubPageRequest request,
            final GitHubListSpec<T> spec)
            throws IOException {
        return list(script, HttpCall.get(path), request, spec);
    }

    private <T> GitHubPage<T> list(
            final URI base,
            final ScriptedTransport script,
            final String path,
            final GitHubPageRequest request,
            final GitHubListSpec<T> spec)
            throws IOException {
        final GitHubClient client = open(TestClients.client(base, script.transport()));
        return GitHubCaller.of(client).list(HttpCall.get(path), request, spec);
    }

    private <T> GitHubPage<T> list(
            final ScriptedTransport script,
            final HttpCall call,
            final GitHubPageRequest request,
            final GitHubListSpec<T> spec)
            throws IOException {
        final GitHubClient client = open(TestClients.client(script.transport()));
        return GitHubCaller.of(client).list(call, request, spec);
    }

    private static Throwable failure(
            final ScriptedTransport script,
            final HttpCall call,
            final GitHubPageRequest request,
            final GitHubListSpec<String> spec) {
        try (GitHubClient client = TestClients.client(script.transport())) {
            return catchThrowable(() -> GitHubCaller.of(client).list(call, request, spec));
        }
    }

    private GitHubPage<String> search(final ScriptedTransport script, final GitHubPageRequest request)
            throws IOException {
        final GitHubClient client = open(TestClients.client(script.transport()));
        return GitHubCaller.of(client)
                .list(
                        HttpCall.get("/search/x").withQuery(Map.of("q", "r")),
                        request,
                        GitHubListSpec.search(SEARCH_TYPE, ENVELOPE));
    }

    private static Throwable searchFailure(final ScriptedTransport script, final GitHubPageRequest request) {
        try (GitHubClient client = TestClients.client(script.transport())) {
            return catchThrowable(() -> GitHubCaller.of(client)
                    .list(HttpCall.get("/search/x"), request, GitHubListSpec.search(SEARCH_TYPE, ENVELOPE)));
        }
    }

    private static final JsonType<SearchBody> SEARCH_TYPE = JsonTypes.of(SearchBody.class);
    private static final Function<SearchBody, GitHubSearchEnvelope<String>> ENVELOPE =
            body -> new GitHubSearchEnvelope<>(body.totalCount(), body.incompleteResults(), body.items(), null, null);

    private record SearchBody(int totalCount, boolean incompleteResults, List<String> items) {}
}
