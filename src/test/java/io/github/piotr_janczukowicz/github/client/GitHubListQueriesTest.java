package io.github.piotr_janczukowicz.github.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.Assertions.entry;
import static org.assertj.core.api.SoftAssertions.assertSoftly;

import io.github.piotr_janczukowicz.github.pagination.GitHubCursorRequest;
import io.github.piotr_janczukowicz.github.pagination.GitHubDeliveryCursorRequest;
import io.github.piotr_janczukowicz.github.pagination.GitHubPageNumberRequest;
import io.github.piotr_janczukowicz.github.pagination.GitHubPageRequest;
import io.github.piotr_janczukowicz.github.pagination.GitHubPageRequestKind;
import io.github.piotr_janczukowicz.github.pagination.GitHubSinceRequest;
import io.github.piotr_janczukowicz.github.pagination.GitHubStartIndexRequest;
import io.github.piotr_janczukowicz.http.client.HttpCall;
import io.github.piotr_janczukowicz.pagination.PaginationConfiguration;
import io.github.piotr_janczukowicz.pagination.internal.PageQuery;
import io.github.piotr_janczukowicz.testsupport.UnitTest;
import java.lang.reflect.Constructor;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.Set;
import org.junit.jupiter.api.Test;

@UnitTest
class GitHubListQueriesTest {

    @Test
    void constructor_shouldRejectInstantiation_whenCalledViaReflection() throws Exception {
        final Constructor<GitHubListQueries> constructor = GitHubListQueries.class.getDeclaredConstructor();
        constructor.setAccessible(true);

        final Throwable thrown = catchThrowable(constructor::newInstance);

        assertThat(thrown).hasCauseInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void queryOf_shouldStartAtThePageOfTheRequest_whenTheRequestIsAPageNumber() {
        final PageQuery query = GitHubListQueries.queryOf(GitHubPageNumberRequest.of(5, 20));

        assertSoftly(softly -> {
            softly.assertThat(query.firstPage()).isEqualTo(5);
            softly.assertThat(query.parameters()).containsEntry("page", "5");
            softly.assertThat(query.perPage()).isEqualTo(OptionalInt.of(20));
            softly.assertThat(query.isNone()).isFalse();
        });
    }

    @Test
    void queryOf_shouldStartAtThePageOne_whenTheRequestNamesNoPage() {
        final PageQuery query = GitHubListQueries.queryOf(GitHubPageRequest.byCursor());

        assertThat(query.firstPage()).isEqualTo(1);
    }

    @Test
    void queryOf_shouldMarkTheQueryNone_whenTheRequestAsksForNoPaging() {
        final PageQuery query = GitHubListQueries.queryOf(GitHubPageRequest.none());

        assertSoftly(softly -> {
            softly.assertThat(query.isNone()).isTrue();
            softly.assertThat(query.parameters()).isEmpty();
        });
    }

    @Test
    void queryOf_shouldThrowNullPointerException_whenTheRequestIsNull() {
        final Throwable thrown = catchThrowable(() -> GitHubListQueries.queryOf(null));

        assertThat(thrown).isInstanceOf(NullPointerException.class).hasMessageContaining("request");
    }

    @Test
    void pageParameters_shouldAddThePageAndItsSize_whenTheKindIsAccepted() {
        final HttpCall call = GitHubListQueries.pageParameters(
                HttpCall.get("/runs"),
                GitHubPageNumberRequest.of(2, 30),
                Set.of(GitHubPageRequestKind.PAGE),
                PaginationConfiguration.defaults());

        assertThat(call.query()).isEqualTo(Map.of("page", List.of("2"), "per_page", List.of("30")));
    }

    @Test
    void pageParameters_shouldCheckTheCallBeforeTheKind_whenBothAreWrong() {
        final Set<GitHubPageRequestKind> kinds = Set.of(GitHubPageRequestKind.PAGE);
        final PaginationConfiguration pagination = PaginationConfiguration.defaults();
        final GitHubPageRequest request = GitHubPageRequest.byCursor();

        final Throwable thrown =
                catchThrowable(() -> GitHubListQueries.pageParameters(null, request, kinds, pagination));

        assertThat(thrown).isInstanceOf(NullPointerException.class).hasMessageContaining("call");
    }

    @Test
    void addQuery_shouldWriteNothing_whenGitHubNoneRequest() {
        final Map<String, String> query = new LinkedHashMap<>();

        GitHubListQueries.addQuery(GitHubPageRequest.none(), query);

        assertThat(query).isEmpty();
    }

    @Test
    void addQuery_shouldWriteSince_whenSincePresent() {
        final Map<String, String> query = new LinkedHashMap<>();

        GitHubListQueries.addQuery(GitHubSinceRequest.of(9L), query);

        assertThat(query).containsExactly(entry("since", "9"));
    }

    @Test
    void addQuery_shouldWriteNothing_whenSinceOmitted() {
        final Map<String, String> query = new LinkedHashMap<>();

        GitHubListQueries.addQuery(GitHubPageRequest.bySince(), query);

        assertThat(query).isEmpty();
    }

    @Test
    void addQuery_shouldWriteNothing_whenCursorOmitted() {
        final Map<String, String> query = new LinkedHashMap<>();

        GitHubListQueries.addQuery(GitHubPageRequest.byCursor(), query);

        assertThat(query).isEmpty();
    }

    @Test
    void addQuery_shouldWriteCursor_whenDeliveryCursorPresent() {
        final Map<String, String> query = new LinkedHashMap<>();

        GitHubListQueries.addQuery(GitHubDeliveryCursorRequest.of("next"), query);

        assertThat(query).containsExactly(entry("cursor", "next"));
    }

    @Test
    void addQuery_shouldWriteNothing_whenDeliveryCursorOmitted() {
        final Map<String, String> query = new LinkedHashMap<>();

        GitHubListQueries.addQuery(GitHubPageRequest.byDeliveryCursor(), query);

        assertThat(query).isEmpty();
    }

    @Test
    void addQuery_shouldWriteStartIndexAndCount_whenBothPresent() {
        final Map<String, String> query = new LinkedHashMap<>();

        GitHubListQueries.addQuery(GitHubStartIndexRequest.of(3, 2), query);

        assertThat(query).containsExactly(entry("startIndex", "3"), entry("count", "2"));
    }

    @Test
    void addQuery_shouldWriteStartIndexOnly_whenCountOmitted() {
        final Map<String, String> query = new LinkedHashMap<>();

        GitHubListQueries.addQuery(GitHubStartIndexRequest.of(4), query);

        assertThat(query).containsExactly(entry("startIndex", "4"));
    }

    @Test
    void addQuery_shouldWriteAfter_whenCursorPresent() {
        final Map<String, String> query = new LinkedHashMap<>();

        GitHubListQueries.addQuery(GitHubCursorRequest.after("token"), query);

        assertThat(query).containsExactly(entry("after", "token"));
    }

    @Test
    void addQuery_shouldWriteBefore_whenCursorPresent() {
        final Map<String, String> query = new LinkedHashMap<>();

        GitHubListQueries.addQuery(GitHubCursorRequest.before("token"), query);

        assertThat(query).containsExactly(entry("before", "token"));
    }

    @Test
    void addQuery_shouldWritePage_whenAPageNumberRequestIsGiven() {
        final Map<String, String> query = new LinkedHashMap<>();

        GitHubListQueries.addQuery(GitHubPageNumberRequest.of(3, 10), query);

        assertThat(query).containsExactly(entry("page", "3"));
    }

    @Test
    void perPage_shouldBeTheSizeOfTheRequest_whenTheRequestNamesOne() {
        assertSoftly(softly -> {
            softly.assertThat(GitHubListQueries.perPage(GitHubPageNumberRequest.of(1, 50)))
                    .hasValue(50);
            softly.assertThat(GitHubListQueries.perPage(GitHubSinceRequest.first(20)))
                    .hasValue(20);
            softly.assertThat(GitHubListQueries.perPage(GitHubCursorRequest.of(10)))
                    .hasValue(10);
            softly.assertThat(GitHubListQueries.perPage(GitHubDeliveryCursorRequest.of(5)))
                    .hasValue(5);
        });
    }

    @Test
    void perPage_shouldBeEmpty_whenTheRequestNamesNoSizeOrSendsItAsCount() {
        assertSoftly(softly -> {
            softly.assertThat(GitHubListQueries.perPage(GitHubPageRequest.byPage()))
                    .isEmpty();
            softly.assertThat(GitHubListQueries.perPage(GitHubPageRequest.none()))
                    .isEmpty();
            softly.assertThat(GitHubListQueries.perPage(GitHubStartIndexRequest.of(1, 50)))
                    .isEmpty();
        });
    }

    @Test
    void addQuery_shouldThrowNullPointerException_whenTheQueryIsNull() {
        final Throwable thrown = catchThrowable(() -> GitHubListQueries.addQuery(GitHubPageRequest.byPage(), null));

        assertThat(thrown).isInstanceOf(NullPointerException.class).hasMessageContaining("query");
    }
}
