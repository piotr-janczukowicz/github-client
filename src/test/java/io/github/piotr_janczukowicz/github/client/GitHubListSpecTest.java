package io.github.piotr_janczukowicz.github.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.SoftAssertions.assertSoftly;

import io.github.piotr_janczukowicz.github.pagination.GitHubPage;
import io.github.piotr_janczukowicz.github.pagination.GitHubPageNumberRequest;
import io.github.piotr_janczukowicz.github.pagination.GitHubPageRequest;
import io.github.piotr_janczukowicz.github.pagination.GitHubPageRequestKind;
import io.github.piotr_janczukowicz.github.pagination.GitHubSearchEnvelope;
import io.github.piotr_janczukowicz.github.pagination.GitHubSinceRequest;
import io.github.piotr_janczukowicz.github.pagination.GitHubTaskCounts;
import io.github.piotr_janczukowicz.http.HttpResponse;
import io.github.piotr_janczukowicz.http.client.HttpCall;
import io.github.piotr_janczukowicz.json.JsonCodec;
import io.github.piotr_janczukowicz.json.JsonDecodeException;
import io.github.piotr_janczukowicz.json.JsonType;
import io.github.piotr_janczukowicz.json.JsonTypes;
import io.github.piotr_janczukowicz.pagination.PaginationConfiguration;
import io.github.piotr_janczukowicz.pagination.internal.PageBody;
import io.github.piotr_janczukowicz.pagination.internal.PageDecoder;
import io.github.piotr_janczukowicz.test.TestClients;
import io.github.piotr_janczukowicz.test.http.HttpResponses;
import io.github.piotr_janczukowicz.test.http.ScriptedTransport;
import io.github.piotr_janczukowicz.testsupport.UnitTest;
import java.io.IOException;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@UnitTest
class GitHubListSpecTest {

    private static final JsonType<List<String>> STRINGS = JsonTypes.listOf(String.class);
    private static final String WRAPPED_BODY = "{\"items\":[\"a\"],\"total\":3}";

    @Test
    void pages_shouldAllowPageKind_whenCalled() {
        final GitHubListSpec<String> spec = GitHubListSpec.pages(STRINGS);

        assertThat(spec.allowedKinds()).isEqualTo(Set.of(GitHubPageRequestKind.PAGE));
    }

    @Test
    void array_shouldAllowTheGivenKinds_whenCalled() {
        final Set<GitHubPageRequestKind> kinds = Set.of(GitHubPageRequestKind.PAGE, GitHubPageRequestKind.CURSOR);

        final GitHubListSpec<String> spec = GitHubListSpec.array(kinds, STRINGS);

        assertThat(spec.allowedKinds()).isEqualTo(kinds);
    }

    @Test
    void since_shouldAllowSinceKind_whenCalled() {
        final GitHubListSpec<String> spec = GitHubListSpec.since(STRINGS);

        assertThat(spec.allowedKinds()).isEqualTo(Set.of(GitHubPageRequestKind.SINCE));
    }

    @Test
    void search_shouldAllowPageKind_whenCalled() {
        final GitHubListSpec<String> spec =
                GitHubListSpec.search(String.class, wrapper -> List.of(), wrapper -> 0, wrapper -> false);

        assertThat(spec.allowedKinds()).isEqualTo(Set.of(GitHubPageRequestKind.PAGE));
    }

    @Test
    void search_shouldReadItemsAndTotal_whenReadAsAList() throws IOException {
        final GitHubListSpec<String> spec = GitHubListSpec.search(
                String.class, wrapper -> List.of(wrapper.split(",")), String::length, wrapper -> false);
        final ScriptedTransport script = ScriptedTransport.replying(HttpResponses.ok("\"a,b\""));

        final GitHubPage<String> page = firstPage(spec, script);

        assertSoftly(softly -> {
            softly.assertThat(page.items()).containsExactly("a", "b");
            softly.assertThat(page.totalCount()).isEqualTo(3);
        });
    }

    @Test
    void search_shouldThrow_whenAnArgumentIsNull() {
        final Throwable thrown = catchThrowable(
                () -> GitHubListSpec.<String, String>search(String.class, null, wrapper -> 0, wrapper -> false));

        assertThat(thrown).isInstanceOf(NullPointerException.class).hasMessageContaining("items");
    }

    @Test
    void search_shouldThrow_whenTheEnvelopeFunctionIsNull() {
        final JsonType<String> type = JsonTypes.of(String.class);

        final Throwable thrown = catchThrowable(() -> GitHubListSpec.<String, String>search(type, null));

        assertThat(thrown).isInstanceOf(NullPointerException.class).hasMessageContaining("envelope");
    }

    @Test
    void search_shouldKeepTheSearchCap_whenThePageSizeIsLimited() throws IOException {
        final GitHubListSpec<String> spec = GitHubListSpec.search(
                        JsonTypes.of(String.class),
                        body -> new GitHubSearchEnvelope<>(2000, false, List.of("a"), null, null))
                .withMaxPerPage(50);
        final ScriptedTransport script = ScriptedTransport.replying(HttpResponses.response(
                200, "\"x\"", "Link", "<https://api.github.com/search/x?page=2&per_page=100>; rel=\"next\""));

        final GitHubPage<String> page = firstPage(spec, script, GitHubPageNumberRequest.of(21, 50));

        assertThat(page.next()).isEmpty();
    }

    @Test
    void pages_shouldNotBeASearchSpec_whenCalled() throws IOException {
        final ScriptedTransport script = ScriptedTransport.replying(
                HttpResponses.response(
                        200, "[\"a\"]", "Link", "<https://api.github.com/x?page=12&per_page=100>; rel=\"next\""),
                HttpResponses.ok("[\"b\"]"));

        final GitHubPage<String> page =
                firstPage(GitHubListSpec.pages(STRINGS), script, GitHubPageNumberRequest.of(11, 100));

        assertThat(page.next()).isPresent();
    }

    @Test
    void withoutPerPage_shouldOmitPerPage_whenCalled() throws IOException {
        final GitHubListSpec<String> spec = GitHubListSpec.array(Set.of(GitHubPageRequestKind.CURSOR), STRINGS)
                .withoutPerPage();
        final ScriptedTransport script = ScriptedTransport.replying(HttpResponses.ok("[]"));

        firstPage(spec, script, GitHubPageRequest.byCursor());

        assertThat(script.request(0).uri()).hasToString("https://api.github.com/x");
    }

    @Test
    void withMaxPerPage_shouldSendTheCap_whenValueInRange() throws IOException {
        final GitHubListSpec<String> spec = GitHubListSpec.pages(STRINGS).withMaxPerPage(30);
        final ScriptedTransport script = ScriptedTransport.replying(HttpResponses.ok("[]"));

        firstPage(spec, script, GitHubPageRequest.byPage());

        assertThat(script.request(0).uri()).hasToString("https://api.github.com/x?page=1&per_page=30");
    }

    @ParameterizedTest
    @ValueSource(ints = {0, PaginationConfiguration.MAX_PER_PAGE + 1})
    void withMaxPerPage_shouldThrow_whenValueOutOfRange(final int maxPerPage) {
        final GitHubListSpec<String> spec = GitHubListSpec.pages(STRINGS);

        final Throwable thrown = catchThrowable(() -> spec.withMaxPerPage(maxPerPage));

        assertThat(thrown).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("maxPerPage");
    }

    @Test
    void wrapped_shouldThrow_whenItemsNull() {
        final Throwable thrown = catchThrowable(
                () -> GitHubListSpec.wrapped(Set.of(GitHubPageRequestKind.CURSOR), String.class, null, unused -> 1));

        assertThat(thrown).isInstanceOf(NullPointerException.class).hasMessageContaining("items");
    }

    @Test
    void wrapped_shouldReturnNullTotalCount_whenExtractorReturnsNull() throws IOException {
        final GitHubListSpec<String> spec = GitHubListSpec.wrapped(
                Set.of(GitHubPageRequestKind.PAGE), Wrapper.class, Wrapper::items, unused -> null);

        final GitHubPage<String> page = firstPage(spec, ScriptedTransport.replying(HttpResponses.ok(WRAPPED_BODY)));

        assertSoftly(softly -> {
            softly.assertThat(page.items()).containsExactly("a");
            softly.assertThat(page.totalCount()).isNull();
        });
    }

    @Test
    void wrapped_shouldReturnTotalCount_whenExtractorReturnsValue() throws IOException {
        final GitHubListSpec<String> spec = GitHubListSpec.wrapped(
                Set.of(GitHubPageRequestKind.PAGE), Wrapper.class, Wrapper::items, Wrapper::total);

        final GitHubPage<String> page = firstPage(spec, ScriptedTransport.replying(HttpResponses.ok(WRAPPED_BODY)));

        assertSoftly(softly -> {
            softly.assertThat(page.items()).containsExactly("a");
            softly.assertThat(page.totalCount()).isEqualTo(3);
        });
    }

    @Test
    void wrapped_shouldReturnNullTotalCount_whenNoExtractor() throws IOException {
        final GitHubListSpec<String> spec =
                GitHubListSpec.wrapped(Set.of(GitHubPageRequestKind.PAGE), Wrapper.class, Wrapper::items, null);

        final GitHubPage<String> page = firstPage(spec, ScriptedTransport.replying(HttpResponses.ok(WRAPPED_BODY)));

        assertThat(page.totalCount()).isNull();
    }

    @Test
    void wrapped_shouldReadAnObjectByJsonType_whenTheTypeIsGiven() throws IOException {
        final GitHubListSpec<String> spec =
                GitHubListSpec.wrapped(Set.of(GitHubPageRequestKind.PAGE), JsonTypes.of(Wrapper.class), Wrapper::items);

        final GitHubPage<String> page = firstPage(spec, ScriptedTransport.replying(HttpResponses.ok(WRAPPED_BODY)));

        assertSoftly(softly -> {
            softly.assertThat(page.items()).containsExactly("a");
            softly.assertThat(page.totalCount()).isNull();
        });
    }

    @Test
    void wrapped_shouldReturnAnEmptyList_whenTheItemsAreNull() throws IOException {
        final GitHubListSpec<String> spec = GitHubListSpec.wrapped(
                Set.of(GitHubPageRequestKind.PAGE), Wrapper.class, Wrapper::items, Wrapper::total);

        final GitHubPage<String> page =
                firstPage(spec, ScriptedTransport.replying(HttpResponses.ok("{\"items\":null,\"total\":3}")));

        assertSoftly(softly -> {
            softly.assertThat(page.items()).isEmpty();
            softly.assertThat(page.totalCount()).isEqualTo(3);
        });
    }

    @Test
    void wrapped_shouldSetMaxPerPage_whenOverloadGiven() throws IOException {
        final GitHubListSpec<String> spec = GitHubListSpec.wrapped(
                Set.of(GitHubPageRequestKind.PAGE), Wrapper.class, Wrapper::items, Wrapper::total, 30);
        final ScriptedTransport script = ScriptedTransport.replying(HttpResponses.ok(WRAPPED_BODY));

        firstPage(spec, script, GitHubPageRequest.byPage());

        assertThat(script.request(0).uri()).hasToString("https://api.github.com/x?page=1&per_page=30");
    }

    @Test
    void wrappedTask_shouldCarryTaskCountsInsteadOfTotalCount_whenBodyHasThem() throws IOException {
        final GitHubListSpec<String> spec = GitHubListSpec.wrappedTask(
                Set.of(GitHubPageRequestKind.PAGE),
                Wrapper.class,
                Wrapper::items,
                wrapper -> new GitHubTaskCounts(wrapper.total(), 7));

        final GitHubPage<String> page = firstPage(spec, ScriptedTransport.replying(HttpResponses.ok(WRAPPED_BODY)));

        assertSoftly(softly -> {
            softly.assertThat(page.items()).containsExactly("a");
            softly.assertThat(page.totalCount()).isNull();
            softly.assertThat(page.totalActiveCount()).isEqualTo(3);
            softly.assertThat(page.totalArchivedCount()).isEqualTo(7);
        });
    }

    @Test
    void wrappedTask_shouldReturnNoItems_whenExtractorReturnsNull() throws IOException {
        final GitHubListSpec<String> spec = GitHubListSpec.wrappedTask(
                Set.of(GitHubPageRequestKind.PAGE),
                Wrapper.class,
                unused -> null,
                unused -> new GitHubTaskCounts(null, null));

        final GitHubPage<String> page =
                firstPage(spec, ScriptedTransport.replying(HttpResponses.ok("{\"items\":[\"a\"]}")));

        assertThat(page.items()).isEmpty();
    }

    @Test
    void wrappedTask_shouldThrow_whenAnArgumentIsNull() {
        final Throwable noItems = catchThrowable(() -> GitHubListSpec.wrappedTask(
                Set.of(GitHubPageRequestKind.PAGE), Wrapper.class, null, unused -> new GitHubTaskCounts(1, 1)));
        final Throwable noCounts = catchThrowable(() ->
                GitHubListSpec.wrappedTask(Set.of(GitHubPageRequestKind.PAGE), Wrapper.class, Wrapper::items, null));

        assertThat(noItems).isInstanceOf(NullPointerException.class).hasMessageContaining("items");
        assertThat(noCounts).isInstanceOf(NullPointerException.class).hasMessageContaining("taskCounts");
    }

    @Test
    void pages_shouldThrow_whenTypeNull() {
        final Throwable thrown = catchThrowable(() -> GitHubListSpec.pages(null));

        assertThat(thrown).isInstanceOf(NullPointerException.class).hasMessageContaining("type");
    }

    @Test
    void array_shouldThrow_whenAllowedKindsNull() {
        final Throwable thrown = catchThrowable(() -> GitHubListSpec.array(null, STRINGS));

        assertThat(thrown).isInstanceOf(NullPointerException.class).hasMessageContaining("allowedKinds");
    }

    @Test
    void array_shouldRefuseTheBody_whenItIsNoArray() {
        final GitHubListSpec<Wrapper> spec = GitHubListSpec.pages(JsonTypes.listOf(Wrapper.class));
        final ScriptedTransport script = ScriptedTransport.replying(HttpResponses.ok("{\"message\":\"moved\"}"));

        final Throwable thrown;
        try (GitHubClient client = TestClients.client(script.transport())) {
            final GitHubCaller caller = GitHubCaller.of(client);
            thrown = catchThrowable(() -> caller.list(HttpCall.get("/x"), GitHubPageRequest.byPage(), spec));
        }

        assertThat(thrown).isInstanceOf(JsonDecodeException.class).hasMessageContaining("JSON array");
    }

    @Test
    void requireSupported_shouldNameTheKindAndTheAcceptedOnes_whenTheSpecDoesNotAllowIt() {
        final GitHubListSpec<String> spec = GitHubListSpec.pages(STRINGS);
        final GitHubPageRequest cursor = GitHubPageRequest.byCursor();

        final Throwable thrown = catchThrowable(() -> spec.requireSupported(cursor));

        assertThat(thrown)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage(
                        "unsupported pagination request: this list does not accept a CURSOR page request; it accepts"
                                + " [NONE, PAGE]");
    }

    @Test
    void requireSupported_shouldAcceptTheKindAndNone_whenTheSpecAllowsIt() {
        final GitHubListSpec<String> spec = GitHubListSpec.pages(STRINGS);

        assertSoftly(softly -> {
            softly.assertThatCode(() -> spec.requireSupported(GitHubPageRequest.byPage()))
                    .doesNotThrowAnyException();
            softly.assertThatCode(() -> spec.requireSupported(GitHubPageRequest.none()))
                    .doesNotThrowAnyException();
        });
    }

    @Test
    void requireSupported_shouldRefuseAPageSize_whenNoneIsSent() {
        final GitHubListSpec<String> spec = GitHubListSpec.since(STRINGS).withoutPerPage();
        final GitHubPageRequest sized = GitHubSinceRequest.first(20);

        final Throwable thrown = catchThrowable(() -> spec.requireSupported(sized));

        assertThat(thrown)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("unsupported pagination request: this list does not accept a page size");
    }

    @Test
    void firstPage_shouldStartAtTheFirstIndex_whenAStartIndexOnlySpecIsGivenNone() throws IOException {
        final GitHubListSpec<String> spec =
                GitHubListSpec.wrappedStartIndex(Wrapper.class, Wrapper::items, Wrapper::total);
        final ScriptedTransport script = ScriptedTransport.replying(HttpResponses.ok(WRAPPED_BODY));

        firstPage(spec, script, GitHubPageRequest.none());

        assertThat(script.request(0).uri()).hasToString("https://api.github.com/x?startIndex=1");
    }

    @Test
    void firstPage_shouldRefuseAPageSize_whenTheSpecTakesNone() {
        final GitHubListSpec<String> spec = GitHubListSpec.since(STRINGS).withoutPerPage();
        final ScriptedTransport script = ScriptedTransport.replying(HttpResponses.ok("[]"));
        final GitHubPageRequest sized = GitHubSinceRequest.first(20);

        final Throwable thrown = catchThrowable(() -> firstPage(spec, script, sized));

        assertThat(thrown)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("unsupported pagination request: this list does not accept a page size");
    }

    @Test
    void since_shouldThrow_whenTypeNull() {
        final Throwable thrown = catchThrowable(() -> GitHubListSpec.since(null));

        assertThat(thrown).isInstanceOf(NullPointerException.class).hasMessageContaining("type");
    }

    @Test
    void wrappedStartIndex_shouldAllowStartIndexKind_whenCalled() {
        final GitHubListSpec<String> spec =
                GitHubListSpec.wrappedStartIndex(Wrapper.class, Wrapper::items, Wrapper::total);

        assertThat(spec.allowedKinds()).isEqualTo(Set.of(GitHubPageRequestKind.START_INDEX));
    }

    @Test
    void wrappedStartIndex_shouldReturnTotalResults_whenBodyHasTotal() throws IOException {
        final GitHubListSpec<String> spec =
                GitHubListSpec.wrappedStartIndex(Wrapper.class, Wrapper::items, Wrapper::total);

        final GitHubPage<String> page = firstPage(spec, ScriptedTransport.replying(HttpResponses.ok(WRAPPED_BODY)));

        assertSoftly(softly -> {
            softly.assertThat(page.items()).containsExactly("a");
            softly.assertThat(page.totalCount()).isEqualTo(3);
        });
    }

    @Test
    void wrappedStartIndex_shouldThrow_whenTotalResultsNull() {
        final Throwable thrown =
                catchThrowable(() -> GitHubListSpec.wrappedStartIndex(Wrapper.class, Wrapper::items, null));

        assertThat(thrown).isInstanceOf(NullPointerException.class).hasMessageContaining("totalResults");
    }

    private static GitHubPage<String> firstPage(final GitHubListSpec<String> spec, final ScriptedTransport script)
            throws IOException {
        return firstPage(spec, script, GitHubPageRequest.byPage());
    }

    private static GitHubPage<String> firstPage(
            final GitHubListSpec<String> spec, final ScriptedTransport script, final GitHubPageRequest request)
            throws IOException {
        final GitHubClient client = TestClients.client(script.transport());
        return GitHubCaller.of(client).list(HttpCall.get("/x"), requestFor(spec, request), spec);
    }

    private static GitHubPageRequest requestFor(final GitHubListSpec<String> spec, final GitHubPageRequest request) {
        return spec.allowedKinds().contains(GitHubPageRequestKind.of(request)) ? request : GitHubPageRequest.none();
    }

    record Wrapper(List<String> items, Integer total) {}

    @Test
    void withoutDetail_shouldKeepTheNoContentOfTheDecoder_whenTheDecoderReadsATotalFromIt() {
        final PageDecoder<String, Void> source = new PageDecoder<>() {
            @Override
            public PageBody<String, Void> decode(final HttpResponse response, final JsonCodec codec) {
                return PageBody.empty();
            }

            @Override
            public PageBody<String, Void> noContent(final HttpResponse response) {
                return new PageBody<>(List.of(), 7, null);
            }
        };

        final PageDecoder<String, GitHubPageDetail<String>> adapted = GitHubListSpec.withoutDetail(source);

        assertThat(adapted.noContent(HttpResponses.response(204, null)).totalCount())
                .isEqualTo(7);
    }
}
