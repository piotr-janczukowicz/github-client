package io.github.piotr_janczukowicz.github.client.pagination;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.SoftAssertions.assertSoftly;

import io.github.piotr_janczukowicz.github.pagination.GitHubPageRequest;
import io.github.piotr_janczukowicz.github.pagination.GitHubPageRequestKind;
import io.github.piotr_janczukowicz.github.pagination.GitHubSinceRequest;
import io.github.piotr_janczukowicz.github.pagination.GitHubTaskCounts;
import io.github.piotr_janczukowicz.http.HttpResponse;
import io.github.piotr_janczukowicz.json.JsonCodec;
import io.github.piotr_janczukowicz.json.JsonDecodeException;
import io.github.piotr_janczukowicz.json.JsonType;
import io.github.piotr_janczukowicz.json.JsonTypes;
import io.github.piotr_janczukowicz.json.jackson.JacksonJsonCodec;
import io.github.piotr_janczukowicz.json.jackson.JsonMappers;
import io.github.piotr_janczukowicz.pagination.PaginationConfiguration;
import io.github.piotr_janczukowicz.test.http.HttpResponses;
import io.github.piotr_janczukowicz.testsupport.UnitTest;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@UnitTest
class GitHubListSpecTest {

    private static final JsonCodec CODEC =
            new JacksonJsonCodec(JsonMappers.snakeCase().build());
    private static final JsonType<List<String>> STRINGS = JsonTypes.listOf(String.class);

    @Test
    void pages_shouldAllowPageKindAndSendPerPage_whenCalled() {
        final GitHubListSpec<String> spec = GitHubListSpec.pages(STRINGS);

        assertSoftly(softly -> {
            softly.assertThat(spec.allowedKinds()).isEqualTo(Set.of(GitHubPageRequestKind.PAGE));
            softly.assertThat(spec.isPerPageSent()).isTrue();
            softly.assertThat(spec.maxPerPage()).isEqualTo(PaginationConfiguration.MAX_PER_PAGE);
        });
    }

    @Test
    void array_shouldAllowPageOrCursorKinds_whenCalled() {
        assertThat(GitHubListSpec.array(Set.of(GitHubPageRequestKind.PAGE, GitHubPageRequestKind.CURSOR), STRINGS)
                        .allowedKinds())
                .isEqualTo(Set.of(GitHubPageRequestKind.PAGE, GitHubPageRequestKind.CURSOR));
    }

    @Test
    void cursor_shouldAllowCursorKind_whenCalled() {
        final GitHubListSpec<String> spec = GitHubListSpec.array(Set.of(GitHubPageRequestKind.CURSOR), STRINGS);

        assertSoftly(softly -> {
            softly.assertThat(spec.allowedKinds()).isEqualTo(Set.of(GitHubPageRequestKind.CURSOR));
            softly.assertThat(spec.isPerPageSent()).isTrue();
        });
    }

    @Test
    void search_shouldAllowPageKindAndBeASearchSpec_whenCalled() {
        final GitHubListSpec<String> spec =
                GitHubListSpec.search(String.class, wrapper -> List.of(), wrapper -> 0, wrapper -> false);

        assertSoftly(softly -> {
            softly.assertThat(spec.allowedKinds()).isEqualTo(Set.of(GitHubPageRequestKind.PAGE));
            softly.assertThat(spec.isPerPageSent()).isTrue();
            softly.assertThat(spec.decoder()).isInstanceOf(GitHubListSpec.SearchDecoder.class);
        });
    }

    @Test
    void search_shouldReadItemsAndTotal_whenReadAsAList() {
        final GitHubListSpec<String> spec = GitHubListSpec.search(
                String.class, wrapper -> List.of(wrapper.split(",")), String::length, wrapper -> false);

        final GitHubPageBody<String> body = spec.decoder().decode(HttpResponses.ok("\"a,b\""), CODEC);

        assertSoftly(softly -> {
            softly.assertThat(body.items()).containsExactly("a", "b");
            softly.assertThat(body.totalCount()).isEqualTo(3);
        });
    }

    @Test
    void pages_shouldNotBeASearchSpec_whenCalled() {
        assertThat(GitHubListSpec.pages(STRINGS).decoder()).isNotInstanceOf(GitHubListSpec.SearchDecoder.class);
    }

    @Test
    void withMaxPerPage_shouldKeepTheSearchDecoder_whenSearchSpec() {
        final GitHubListSpec<String> spec =
                GitHubListSpec.search(String.class, wrapper -> List.of(), wrapper -> 0, wrapper -> false);

        assertThat(spec.withMaxPerPage(30).withoutPerPage().decoder()).isSameAs(spec.decoder());
    }

    @Test
    void search_shouldThrow_whenAnArgumentIsNull() {
        final Throwable thrown = catchThrowable(
                () -> GitHubListSpec.<String, String>search(String.class, null, wrapper -> 0, wrapper -> false));

        assertThat(thrown).isInstanceOf(NullPointerException.class).hasMessageContaining("items");
    }

    @Test
    void withoutPerPage_shouldOmitPerPage_whenCalled() {
        assertThat(GitHubListSpec.array(Set.of(GitHubPageRequestKind.CURSOR), STRINGS)
                        .withoutPerPage()
                        .isPerPageSent())
                .isFalse();
    }

    @Test
    void withMaxPerPage_shouldReturnCopyWithCap_whenValueInRange() {
        final GitHubListSpec<String> spec = GitHubListSpec.pages(STRINGS);

        final GitHubListSpec<String> capped = spec.withMaxPerPage(30);

        assertSoftly(softly -> {
            softly.assertThat(spec.maxPerPage()).isEqualTo(PaginationConfiguration.MAX_PER_PAGE);
            softly.assertThat(capped.maxPerPage()).isEqualTo(30);
            softly.assertThat(capped.allowedKinds()).isEqualTo(Set.of(GitHubPageRequestKind.PAGE));
            softly.assertThat(capped.isPerPageSent()).isTrue();
        });
    }

    @ParameterizedTest
    @ValueSource(ints = {0, PaginationConfiguration.MAX_PER_PAGE + 1})
    void withMaxPerPage_shouldThrow_whenValueOutOfRange(final int maxPerPage) {
        final GitHubListSpec<String> spec = GitHubListSpec.pages(STRINGS);

        final Throwable thrown = catchThrowable(() -> spec.withMaxPerPage(maxPerPage));

        assertThat(thrown).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("maxPerPage");
    }

    @Test
    void deliveryCursor_shouldAllowDeliveryKind_whenCalled() {
        assertThat(GitHubListSpec.array(Set.of(GitHubPageRequestKind.DELIVERY_CURSOR), STRINGS)
                        .allowedKinds())
                .isEqualTo(Set.of(GitHubPageRequestKind.DELIVERY_CURSOR));
    }

    @Test
    void since_shouldAllowSinceKindAndSendPerPage_whenCalled() {
        final GitHubListSpec<String> spec = GitHubListSpec.since(STRINGS);

        assertSoftly(softly -> {
            softly.assertThat(spec.allowedKinds()).isEqualTo(Set.of(GitHubPageRequestKind.SINCE));
            softly.assertThat(spec.isPerPageSent()).isTrue();
        });
    }

    @Test
    void sinceWithoutPerPage_shouldOmitPerPage_whenCalled() {
        assertThat(GitHubListSpec.since(STRINGS).withoutPerPage().isPerPageSent())
                .isFalse();
    }

    @Test
    void wrapper_shouldThrow_whenItemsNull() {
        final Throwable thrown = catchThrowable(
                () -> GitHubListSpec.wrapped(Set.of(GitHubPageRequestKind.CURSOR), String.class, null, unused -> 1));

        assertThat(thrown).isInstanceOf(NullPointerException.class).hasMessageContaining("items");
    }

    @Test
    void wrapper_shouldReturnNullTotalCount_whenExtractorReturnsNull() {
        final GitHubListSpec<String> spec = GitHubListSpec.wrapped(
                Set.of(GitHubPageRequestKind.PAGE), Wrapper.class, Wrapper::items, unused -> null);

        final GitHubPageBody<String> body = decodeWrapper(spec, "{\"items\":[\"a\"],\"total\":3}");

        assertSoftly(softly -> {
            softly.assertThat(body.items()).containsExactly("a");
            softly.assertThat(body.totalCount()).isNull();
        });
    }

    @Test
    void wrapper_shouldReturnTotalCount_whenExtractorReturnsValue() {
        final GitHubListSpec<String> spec = GitHubListSpec.wrapped(
                Set.of(GitHubPageRequestKind.PAGE), Wrapper.class, Wrapper::items, Wrapper::total);

        final GitHubPageBody<String> body = decodeWrapper(spec, "{\"items\":[\"a\"],\"total\":3}");

        assertSoftly(softly -> {
            softly.assertThat(body.items()).containsExactly("a");
            softly.assertThat(body.totalCount()).isEqualTo(3);
        });
    }

    @Test
    void wrapper_shouldReturnNullTotalCount_whenNoExtractor() {
        final GitHubListSpec<String> spec =
                GitHubListSpec.wrapped(Set.of(GitHubPageRequestKind.PAGE), Wrapper.class, Wrapper::items, null);

        assertThat(decodeWrapper(spec, "{\"items\":[\"a\"],\"total\":3}").totalCount())
                .isNull();
    }

    @Test
    void taskWrapper_shouldCarryTaskCountsInsteadOfTotalCount_whenBodyHasThem() {
        final GitHubListSpec<String> spec = GitHubListSpec.wrappedTask(
                Set.of(GitHubPageRequestKind.PAGE),
                Wrapper.class,
                Wrapper::items,
                wrapper -> new GitHubTaskCounts(wrapper.total(), 7));

        final GitHubPageBody<String> body = decodeWrapper(spec, "{\"items\":[\"a\"],\"total\":3}");

        assertSoftly(softly -> {
            softly.assertThat(body.items()).containsExactly("a");
            softly.assertThat(body.totalCount()).isNull();
            softly.assertThat(body.taskCounts()).isEqualTo(new GitHubTaskCounts(3, 7));
        });
    }

    @Test
    void taskWrapper_shouldReturnNoItems_whenExtractorReturnsNull() {
        final GitHubListSpec<String> spec = GitHubListSpec.wrappedTask(
                Set.of(GitHubPageRequestKind.PAGE),
                Wrapper.class,
                unused -> null,
                unused -> new GitHubTaskCounts(null, null));

        final GitHubPageBody<String> body = decodeWrapper(spec, "{\"items\":[\"a\"]}");

        assertThat(body.items()).isEmpty();
    }

    @Test
    void taskWrapper_shouldThrow_whenAnArgumentIsNull() {
        final Throwable noItems = catchThrowable(() -> GitHubListSpec.wrappedTask(
                Set.of(GitHubPageRequestKind.PAGE), Wrapper.class, null, unused -> new GitHubTaskCounts(1, 1)));
        final Throwable noCounts = catchThrowable(() ->
                GitHubListSpec.wrappedTask(Set.of(GitHubPageRequestKind.PAGE), Wrapper.class, Wrapper::items, null));

        assertThat(noItems).isInstanceOf(NullPointerException.class).hasMessageContaining("items");
        assertThat(noCounts).isInstanceOf(NullPointerException.class).hasMessageContaining("taskCounts");
    }

    @Test
    void wrapper_shouldSetMaxPerPage_whenOverloadGiven() {
        final GitHubListSpec<String> spec = GitHubListSpec.wrapped(
                Set.of(GitHubPageRequestKind.PAGE), Wrapper.class, Wrapper::items, Wrapper::total, 30);

        assertThat(spec.maxPerPage()).isEqualTo(30);
    }

    @Test
    void wrapper_shouldUseDefaultMaxPerPage_whenOverloadOmitted() {
        final GitHubListSpec<String> spec = GitHubListSpec.wrapped(
                Set.of(GitHubPageRequestKind.PAGE), Wrapper.class, Wrapper::items, Wrapper::total);

        assertThat(spec.maxPerPage()).isEqualTo(PaginationConfiguration.MAX_PER_PAGE);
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
        final HttpResponse response = HttpResponses.ok("{\"message\":\"moved\"}");

        final Throwable thrown = catchThrowable(() -> spec.decoder().decode(response, CODEC));

        assertThat(thrown).isInstanceOf(JsonDecodeException.class).hasMessageContaining("JSON array");
    }

    @Test
    void requireSupported_shouldNameTheKindAndTheAcceptedOnes_whenTheSpecDoesNotAllowIt() {
        final GitHubListSpec<String> spec = GitHubListSpec.pages(STRINGS);

        final Throwable thrown = catchThrowable(() -> spec.requireSupported(GitHubPageRequest.byCursor()));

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
    void since_shouldThrow_whenTypeNull() {
        final Throwable thrown = catchThrowable(() -> GitHubListSpec.since(null));

        assertThat(thrown).isInstanceOf(NullPointerException.class).hasMessageContaining("type");
    }

    @Test
    void startIndexWrapper_shouldAllowStartIndexKindWithoutPerPage_whenCalled() {
        final GitHubListSpec<String> spec =
                GitHubListSpec.wrappedStartIndex(Wrapper.class, Wrapper::items, Wrapper::total);

        assertSoftly(softly -> {
            softly.assertThat(spec.allowedKinds()).isEqualTo(Set.of(GitHubPageRequestKind.START_INDEX));
            softly.assertThat(spec.isPerPageSent()).isFalse();
            softly.assertThat(spec.maxPerPage()).isEqualTo(PaginationConfiguration.MAX_PER_PAGE);
        });
    }

    @Test
    void startIndexWrapper_shouldReturnTotalResults_whenBodyHasTotal() {
        final GitHubListSpec<String> spec =
                GitHubListSpec.wrappedStartIndex(Wrapper.class, Wrapper::items, Wrapper::total);

        final GitHubPageBody<String> body = decodeWrapper(spec, "{\"items\":[\"a\"],\"total\":3}");

        assertSoftly(softly -> {
            softly.assertThat(body.items()).containsExactly("a");
            softly.assertThat(body.totalCount()).isEqualTo(3);
        });
    }

    @Test
    void startIndexWrapper_shouldThrow_whenTotalResultsNull() {
        final Throwable thrown =
                catchThrowable(() -> GitHubListSpec.wrappedStartIndex(Wrapper.class, Wrapper::items, null));

        assertThat(thrown).isInstanceOf(NullPointerException.class).hasMessageContaining("totalResults");
    }

    private static GitHubPageBody<String> decodeWrapper(final GitHubListSpec<String> spec, final String json) {
        return spec.decoder().decode(HttpResponses.ok(json), CODEC);
    }

    record Wrapper(List<String> items, Integer total) {}

    @Test
    void wrapper_shouldReturnAnEmptyList_whenTheItemsAreNull() {
        final GitHubListSpec<String> spec = GitHubListSpec.wrapped(
                Set.of(GitHubPageRequestKind.PAGE), Wrapper.class, Wrapper::items, Wrapper::total);

        final GitHubPageBody<String> body = decodeWrapper(spec, "{\"items\":null,\"total\":3}");

        assertSoftly(softly -> {
            softly.assertThat(body.items()).isEmpty();
            softly.assertThat(body.totalCount()).isEqualTo(3);
        });
    }
}
