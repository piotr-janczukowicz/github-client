package io.github.piotr_janczukowicz.github.client;

import static io.github.piotr_janczukowicz.github.GitHubHeaders.API_VERSION;
import static io.github.piotr_janczukowicz.http.HttpHeaderNames.ACCEPT;
import static io.github.piotr_janczukowicz.http.HttpHeaderNames.AUTHORIZATION;
import static io.github.piotr_janczukowicz.http.HttpHeaderNames.CONTENT_TYPE;
import static io.github.piotr_janczukowicz.http.HttpHeaderNames.LINK;
import static io.github.piotr_janczukowicz.http.HttpMethod.GET;
import static io.github.piotr_janczukowicz.test.http.StubHttpServer.status;
import static io.github.piotr_janczukowicz.test.support.GitHubClientWireMockSupport.client;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.piotr_janczukowicz.github.client.pagination.GitHubListSpec;
import io.github.piotr_janczukowicz.github.pagination.GitHubPageRequest;
import io.github.piotr_janczukowicz.github.pagination.GitHubPageRequestKind;
import io.github.piotr_janczukowicz.http.client.HttpCall;
import io.github.piotr_janczukowicz.json.JsonType;
import io.github.piotr_janczukowicz.json.JsonTypes;
import io.github.piotr_janczukowicz.test.TestClients;
import io.github.piotr_janczukowicz.test.http.StubHttpServer;
import io.github.piotr_janczukowicz.test.support.GitHubClientWireMockSupport.WireMockClient;
import io.github.piotr_janczukowicz.testsupport.IntegrationTest;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

@IntegrationTest
class GitHubListWalkIntegrationTest {

    private static final String ITEMS_PATH = "/items";
    private static final JsonType<List<Item>> ITEMS = JsonTypes.listOf(Item.class);

    @RegisterExtension
    static final StubHttpServer HTTP = new StubHttpServer();

    record Item(long id) {}

    @Test
    void list_shouldSendTheCursorAsTheServerEncodedIt_whenTheLinkCarriesEncodedCharacters() throws IOException {
        final String link = "<" + HTTP.uri(ITEMS_PATH) + "?per_page=1&after=ab%2Bc%3D%3D%2Fd%7Ce>; rel=\"next\"";
        HTTP.stub(GET, ITEMS_PATH, json("[{\"id\":1}]").header(LINK, link), json("[{\"id\":2}]"));
        final GitHubListSpec<Item> spec = GitHubListSpec.array(Set.of(GitHubPageRequestKind.CURSOR), ITEMS);

        final List<Item> items;
        try (WireMockClient wire = client(HTTP)) {
            items = wire.caller()
                    .list(HttpCall.get(ITEMS_PATH), GitHubPageRequest.byCursor(), spec)
                    .all();
        }

        assertThat(items).extracting(Item::id).containsExactly(1L, 2L);
        HTTP.verifyQueryParam(GET, ITEMS_PATH, "after", "ab+c==/d|e");
    }

    @Test
    void list_shouldRepeatTheParameter_whenAQueryNameHasSeveralValues() throws IOException {
        HTTP.stub(GET, "/repeated", json("[{\"id\":1}]"));
        final HttpCall call = HttpCall.get("/repeated").withQueryValues(Map.of("iids[]", List.of("1", "2")));

        try (WireMockClient wire = client(HTTP)) {
            wire.caller().list(call, GitHubPageRequest.byPage(), GitHubListSpec.pages(ITEMS));
        }

        HTTP.verifyQueryParam(GET, "/repeated", "iids[]", "1");
        HTTP.verifyQueryParam(GET, "/repeated", "iids[]", "2");
    }

    @Test
    void list_shouldSendTheDefaultAuthAndOverlayHeadersOnEveryPage_whenTheWalkFollowsALink() throws IOException {
        final String nextPath = "/items/second";
        HTTP.stub(
                GET,
                "/items/first",
                json("[{\"id\":1}]").header(LINK, "<" + HTTP.uri(nextPath) + "?page=2>; rel=\"next\""));
        HTTP.stub(GET, nextPath, json("[{\"id\":2}]"));

        try (WireMockClient wire = client(HTTP)) {
            wire.caller()
                    .list(
                            HttpCall.get("/items/first").withHeader("X-Overlay", "walk-1"),
                            GitHubPageRequest.byPage(),
                            GitHubListSpec.pages(ITEMS))
                    .all();
        }

        HTTP.verifyHeader(GET, nextPath, API_VERSION, GitHubClient.API_VERSION);
        HTTP.verifyHeader(GET, nextPath, ACCEPT, GitHubClient.DEFAULT_ACCEPT);
        HTTP.verifyHeader(GET, nextPath, AUTHORIZATION, "Bearer " + TestClients.TOKEN);
        HTTP.verifyHeader(GET, nextPath, "X-Overlay", "walk-1");
    }

    @Test
    void list_shouldKeepTheEncodedPathOfARelativeLink_whenTheLinkNamesAnEncodedSegment() throws IOException {
        HTTP.stub(GET, "/orgs/start", json("[{\"id\":1}]").header(LINK, "</groups/a%2Fb/items?page=2>; rel=\"next\""));
        HTTP.stub(GET, "/groups/a%2Fb/items", json("[{\"id\":2}]"));

        final List<Item> items;
        try (WireMockClient wire = client(HTTP)) {
            items = wire.caller()
                    .list(HttpCall.get("/orgs/start"), GitHubPageRequest.byPage(), GitHubListSpec.pages(ITEMS))
                    .all();
        }

        assertThat(items).extracting(Item::id).containsExactly(1L, 2L);
        HTTP.verifyRequested(GET, "/groups/a%2Fb/items");
    }

    private static StubHttpServer.StubResponse json(final String body) {
        return status(200).header(CONTENT_TYPE, "application/json").body(body.getBytes(StandardCharsets.UTF_8));
    }
}
