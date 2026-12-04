package io.github.piotr_janczukowicz.github.client.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.SoftAssertions.assertSoftly;

import io.github.piotr_janczukowicz.github.pagination.GitHubPageNumberRequest;
import io.github.piotr_janczukowicz.github.pagination.GitHubPageRequest;
import io.github.piotr_janczukowicz.github.pagination.GitHubPageRequestKind;
import io.github.piotr_janczukowicz.http.client.HttpCall;
import io.github.piotr_janczukowicz.pagination.PaginationConfiguration;
import io.github.piotr_janczukowicz.pagination.internal.PageQuery;
import io.github.piotr_janczukowicz.testsupport.UnitTest;
import java.lang.reflect.Constructor;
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
}
