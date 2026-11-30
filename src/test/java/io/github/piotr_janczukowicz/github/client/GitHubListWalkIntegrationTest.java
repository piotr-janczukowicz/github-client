package io.github.piotr_janczukowicz.github.client;

import static io.github.piotr_janczukowicz.github.GitHubHeaders.API_VERSION;
import static io.github.piotr_janczukowicz.http.HttpHeaderNames.ACCEPT;
import static io.github.piotr_janczukowicz.http.HttpHeaderNames.AUTHORIZATION;
import static io.github.piotr_janczukowicz.http.HttpHeaderNames.CONTENT_TYPE;
import static io.github.piotr_janczukowicz.http.HttpHeaderNames.LINK;
import static io.github.piotr_janczukowicz.http.HttpMethod.GET;
import static io.github.piotr_janczukowicz.test.http.StubHttpServer.status;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.SoftAssertions.assertSoftly;

import io.github.piotr_janczukowicz.github.client.exception.GitHubApiException;
import io.github.piotr_janczukowicz.github.pagination.GitHubDeliveryCursorRequest;
import io.github.piotr_janczukowicz.github.pagination.GitHubPage;
import io.github.piotr_janczukowicz.github.pagination.GitHubPageNumberRequest;
import io.github.piotr_janczukowicz.github.pagination.GitHubPageRequest;
import io.github.piotr_janczukowicz.github.pagination.GitHubPageRequestKind;
import io.github.piotr_janczukowicz.github.pagination.GitHubSearchEnvelope;
import io.github.piotr_janczukowicz.github.pagination.GitHubSinceRequest;
import io.github.piotr_janczukowicz.github.pagination.GitHubStartIndexRequest;
import io.github.piotr_janczukowicz.github.pagination.GitHubTaskCounts;
import io.github.piotr_janczukowicz.http.client.HttpCall;
import io.github.piotr_janczukowicz.json.JsonType;
import io.github.piotr_janczukowicz.json.JsonTypes;
import io.github.piotr_janczukowicz.test.http.StubHttpServer.RecordedRequest;
import io.github.piotr_janczukowicz.test.http.StubHttpServer.StubResponse;
import io.github.piotr_janczukowicz.testsupport.client.AbstractListWalkIntegrationTest;
import io.github.piotr_janczukowicz.testsupport.client.WireOptions;
import io.github.piotr_janczukowicz.testsupport.client.WireVendor;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import org.junit.jupiter.api.Test;

class GitHubListWalkIntegrationTest extends AbstractListWalkIntegrationTest<GitHubClient> {

    private static final String ITEMS_PATH = "/items";
    private static final JsonType<List<Item>> ITEMS = JsonTypes.listOf(Item.class);

    record Item(long id) {}

    @Override
    protected WireVendor<GitHubClient> vendor() {
        return GitHubWireVendor.INSTANCE;
    }

    @Test
    void list_shouldSendTheCursorVerbatim_whenTheLinkCarriesEncodedCharacters() throws IOException {
        final String link =
                "<" + HTTP.uri(onServer(ITEMS_PATH)) + "?per_page=1&after=ab%2Bc%3D%3D%2Fd%7Ce>; rel=\"next\"";
        stub(GET, ITEMS_PATH, jsonPage("[{\"id\":1}]").header(LINK, link), jsonPage("[{\"id\":2}]"));
        final GitHubListSpec<Item> spec = GitHubListSpec.array(Set.of(GitHubPageRequestKind.CURSOR), ITEMS);

        final List<Item> items = GitHubCaller.of(client())
                .list(HttpCall.get(ITEMS_PATH), GitHubPageRequest.byCursor(), spec)
                .all();

        assertSoftly(softly -> {
            softly.assertThat(items).extracting(Item::id).containsExactly(1L, 2L);
            softly.assertThat(requests().get(1).rawQuery()).contains("after=ab%2Bc%3D%3D%2Fd%7Ce");
        });
    }

    @Test
    void list_shouldSendTheDefaultAuthAndOverlayHeadersOnEveryPage_whenTheWalkFollowsALink() throws IOException {
        final String nextPath = "/items/second";
        stub(
                GET,
                "/items/first",
                jsonPage("[{\"id\":1}]").header(LINK, "<" + HTTP.uri(onServer(nextPath)) + "?page=2>; rel=\"next\""));
        stub(GET, nextPath, jsonPage("[{\"id\":2}]"));

        GitHubCaller.of(client())
                .list(
                        HttpCall.get("/items/first").withHeader("X-Overlay", "walk-1"),
                        GitHubPageRequest.byPage(),
                        GitHubListSpec.pages(ITEMS))
                .all();

        HTTP.verifyHeader(GET, onServer(nextPath), API_VERSION, GitHubClient.API_VERSION);
        HTTP.verifyHeader(GET, onServer(nextPath), ACCEPT, "application/vnd.github+json");
        HTTP.verifyHeader(
                GET,
                onServer(nextPath),
                AUTHORIZATION,
                "Bearer " + WireOptions.defaults().token());
        HTTP.verifyHeader(GET, onServer(nextPath), "X-Overlay", "walk-1");
    }

    @Test
    void list_shouldWalkBySinceThroughTheLink_whenTheListIsASinceList() throws IOException {
        final String next = "<" + HTTP.uri(onServer("/users")) + "?since=2&per_page=2>; rel=\"next\"";
        stub(GET, "/users", jsonPage("[{\"id\":1},{\"id\":2}]").header(LINK, next), jsonPage("[{\"id\":3}]"));

        final List<Item> items = GitHubCaller.of(client())
                .list(HttpCall.get("/users"), GitHubSinceRequest.of(0, 2), GitHubListSpec.since(ITEMS))
                .all();

        final List<String> queries =
                requests().stream().map(RecordedRequest::rawQuery).toList();
        assertSoftly(softly -> {
            softly.assertThat(items).extracting(Item::id).containsExactly(1L, 2L, 3L);
            softly.assertThat(queries).hasSize(2);
            softly.assertThat(queries.get(0)).contains("since=0").contains("per_page=2");
            softly.assertThat(queries.get(1)).isEqualTo("since=2&per_page=2");
        });
    }

    @Test
    void list_shouldWalkByTheDeliveryCursorThroughTheLink_whenTheListIsADeliveryList() throws IOException {
        final String next = "<" + HTTP.uri(onServer("/deliveries")) + "?per_page=2&cursor=v1_ab%3D%3D>; rel=\"next\"";
        stub(GET, "/deliveries", jsonPage("[{\"id\":1},{\"id\":2}]").header(LINK, next), jsonPage("[{\"id\":3}]"));
        final GitHubListSpec<Item> spec = GitHubListSpec.array(Set.of(GitHubPageRequestKind.DELIVERY_CURSOR), ITEMS);

        final List<Item> items = GitHubCaller.of(client())
                .list(HttpCall.get("/deliveries"), GitHubDeliveryCursorRequest.of(2), spec)
                .all();

        final List<String> queries =
                requests().stream().map(RecordedRequest::rawQuery).toList();
        assertSoftly(softly -> {
            softly.assertThat(items).extracting(Item::id).containsExactly(1L, 2L, 3L);
            softly.assertThat(queries.get(0)).isEqualTo("per_page=2");
            softly.assertThat(queries.get(1)).isEqualTo("per_page=2&cursor=v1_ab%3D%3D");
        });
    }

    @Test
    void list_shouldWalkByTheBodyAndKeepTheQuery_whenTheListIsAStartIndexList() throws IOException {
        stub(
                GET,
                "/scim/Users",
                jsonPage("{\"items\":[{\"id\":1},{\"id\":2}],\"total\":5}")
                        .header(LINK, "<" + HTTP.uri("/elsewhere") + ">; rel=\"next\""),
                jsonPage("{\"items\":[{\"id\":3},{\"id\":4}],\"total\":5}"),
                jsonPage("{\"items\":[{\"id\":5}],\"total\":5}"));
        final GitHubListSpec<Item> spec =
                GitHubListSpec.wrappedStartIndex(Wrapper.class, Wrapper::items, Wrapper::total);

        final List<Item> items = GitHubCaller.of(client())
                .list(
                        HttpCall.get("/scim/Users").withQuery(Map.of("filter", "x")),
                        GitHubStartIndexRequest.of(1, 2),
                        spec)
                .all();

        final List<String> queries =
                requests().stream().map(RecordedRequest::rawQuery).toList();
        assertSoftly(softly -> {
            softly.assertThat(items).extracting(Item::id).containsExactly(1L, 2L, 3L, 4L, 5L);
            softly.assertThat(queries).hasSize(3);
            softly.assertThat(queries.get(0))
                    .contains("filter=x")
                    .contains("startIndex=1")
                    .contains("count=2");
            softly.assertThat(queries.get(1))
                    .contains("filter=x")
                    .contains("startIndex=3")
                    .contains("count=2");
            softly.assertThat(queries.get(2))
                    .contains("filter=x")
                    .contains("startIndex=5")
                    .contains("count=2");
        });
    }

    @Test
    void next_shouldRequestTheSameStartIndexAgain_whenTheNextPageFailed() throws IOException {
        stub(
                GET,
                "/scim/Users",
                jsonPage("{\"items\":[{\"id\":1},{\"id\":2}],\"total\":4}"),
                status(500),
                jsonPage("{\"items\":[{\"id\":3},{\"id\":4}],\"total\":4}"));
        final GitHubListSpec<Item> spec =
                GitHubListSpec.wrappedStartIndex(Wrapper.class, Wrapper::items, Wrapper::total);
        final GitHubPage<Item> first =
                GitHubCaller.of(client()).list(HttpCall.get("/scim/Users"), GitHubStartIndexRequest.of(1, 2), spec);

        final Throwable failure = catchThrowable(first::next);
        final GitHubPage<Item> second = first.next().orElseThrow();

        final List<String> queries =
                requests().stream().map(RecordedRequest::rawQuery).toList();
        assertSoftly(softly -> {
            softly.assertThat(failure).isInstanceOf(GitHubApiException.class);
            softly.assertThat(second.items()).extracting(Item::id).containsExactly(3L, 4L);
            softly.assertThat(queries.get(1)).contains("startIndex=3");
            softly.assertThat(queries.get(2)).contains("startIndex=3");
        });
    }

    @Test
    void search_shouldExposeTheEnvelopeAndFollowTheLink_whenAPageHasANext() throws IOException {
        final String next = "<" + HTTP.uri(onServer("/search/x")) + "?q=r&page=2&per_page=100>; rel=\"next\"";
        stub(GET, "/search/x", jsonPage(searchBody(2, true, 1)).header(LINK, next), jsonPage(searchBody(2, true, 2)));

        final GitHubPage<Item> first = GitHubCaller.of(client())
                .list(
                        HttpCall.get("/search/x").withQuery(Map.of("q", "r")),
                        GitHubPageRequest.byPage(),
                        GitHubListSpec.search(SEARCH_TYPE, ENVELOPE));
        final GitHubPage<Item> second = first.next().orElseThrow();

        assertSoftly(softly -> {
            softly.assertThat(first.isIncomplete()).isTrue();
            softly.assertThat(first.totalCount()).isEqualTo(2);
            softly.assertThat(first.items()).extracting(Item::id).containsExactly(1L);
            softly.assertThat(second.items()).extracting(Item::id).containsExactly(2L);
            softly.assertThat(requests().get(0).rawQuery()).contains("q=r").contains("page=1");
        });
    }

    @Test
    void search_shouldStopAtTheResultCap_whenTheStartingPageReachesIt() throws IOException {
        final String next = "<" + HTTP.uri(onServer("/search/x")) + "?q=r&page=12&per_page=100>; rel=\"next\"";
        stub(GET, "/search/x", jsonPage(searchBody(5000, false, 1)).header(LINK, next));

        final GitHubPage<Item> first = GitHubCaller.of(client())
                .list(
                        HttpCall.get("/search/x").withQuery(Map.of("q", "r")),
                        GitHubPageNumberRequest.of(11, 100),
                        GitHubListSpec.search(SEARCH_TYPE, ENVELOPE));
        final Optional<GitHubPage<Item>> second = first.next();

        assertSoftly(softly -> {
            softly.assertThat(second).isEmpty();
            softly.assertThat(requestCount(GET, "/search/x")).isEqualTo(1);
        });
    }

    @Test
    void list_shouldReadTheTotalOfAWrapper_whenTheBodyHasOne() throws IOException {
        stub(GET, "/runs", jsonPage("{\"items\":[{\"id\":1}],\"total\":7}"));
        final GitHubListSpec<Item> spec = GitHubListSpec.wrapped(
                Set.of(GitHubPageRequestKind.PAGE), Wrapper.class, Wrapper::items, Wrapper::total);

        final GitHubPage<Item> first =
                GitHubCaller.of(client()).list(HttpCall.get("/runs"), GitHubPageRequest.byPage(), spec);

        assertSoftly(softly -> {
            softly.assertThat(first.items()).extracting(Item::id).containsExactly(1L);
            softly.assertThat(first.totalCount()).isEqualTo(7);
        });
    }

    @Test
    void list_shouldCarryTheTaskCounts_whenTheSpecReadsThem() throws IOException {
        stub(GET, "/tasks", jsonPage("{\"items\":[{\"id\":1}],\"total\":3}"));
        final GitHubListSpec<Item> spec = GitHubListSpec.wrappedTask(
                Set.of(GitHubPageRequestKind.PAGE),
                Wrapper.class,
                Wrapper::items,
                wrapper -> new GitHubTaskCounts(wrapper.total(), 5));

        final GitHubPage<Item> first =
                GitHubCaller.of(client()).list(HttpCall.get("/tasks"), GitHubPageRequest.byPage(), spec);

        assertSoftly(softly -> {
            softly.assertThat(first.totalCount()).isNull();
            softly.assertThat(first.totalActiveCount()).isEqualTo(3);
            softly.assertThat(first.totalArchivedCount()).isEqualTo(5);
        });
    }

    private static String searchBody(final int total, final boolean incomplete, final long id) {
        return "{\"total_count\":" + total + ",\"incomplete_results\":" + incomplete + ",\"items\":[{\"id\":" + id
                + "}]}";
    }

    private record Wrapper(List<Item> items, int total) {}

    private record SearchBody(int totalCount, boolean incompleteResults, List<Item> items) {}

    private static final JsonType<SearchBody> SEARCH_TYPE = JsonTypes.of(SearchBody.class);
    private static final Function<SearchBody, GitHubSearchEnvelope<Item>> ENVELOPE =
            body -> new GitHubSearchEnvelope<>(body.totalCount(), body.incompleteResults(), body.items(), null, null);

    private static StubResponse jsonPage(final String body) {
        return status(200).header(CONTENT_TYPE, "application/json").body(body.getBytes(StandardCharsets.UTF_8));
    }
}
