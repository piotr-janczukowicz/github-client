package io.github.piotr_janczukowicz.github.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.entry;

import io.github.piotr_janczukowicz.github.pagination.GitHubCursorRequest;
import io.github.piotr_janczukowicz.github.pagination.GitHubDeliveryCursorRequest;
import io.github.piotr_janczukowicz.github.pagination.GitHubPageNumberRequest;
import io.github.piotr_janczukowicz.github.pagination.GitHubPageRequest;
import io.github.piotr_janczukowicz.github.pagination.GitHubSinceRequest;
import io.github.piotr_janczukowicz.github.pagination.GitHubStartIndexRequest;
import io.github.piotr_janczukowicz.testsupport.UnitTest;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.OptionalInt;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

@UnitTest
class GitHubListQueriesTest {

    @Test
    void addQuery_shouldWriteNothing_whenGitHubNoneRequest() {
        final Map<String, String> query = new LinkedHashMap<>();

        GitHubListQueries.INSTANCE.addQuery(GitHubPageRequest.none(), query);

        assertThat(query).isEmpty();
    }

    @Test
    void addQuery_shouldWritePage_whenAPageNumberRequestIsGiven() {
        final Map<String, String> query = new LinkedHashMap<>();

        GitHubListQueries.INSTANCE.addQuery(GitHubPageNumberRequest.of(3, 10), query);

        assertThat(query).containsExactly(entry("page", "3"));
    }

    @Test
    void addQuery_shouldWriteSince_whenSincePresent() {
        final Map<String, String> query = new LinkedHashMap<>();

        GitHubListQueries.INSTANCE.addQuery(GitHubSinceRequest.of(9L), query);

        assertThat(query).containsExactly(entry("since", "9"));
    }

    @Test
    void addQuery_shouldWriteAfter_whenCursorPresent() {
        final Map<String, String> query = new LinkedHashMap<>();

        GitHubListQueries.INSTANCE.addQuery(GitHubCursorRequest.after("token"), query);

        assertThat(query).containsExactly(entry("after", "token"));
    }

    @Test
    void addQuery_shouldWriteCursor_whenDeliveryCursorPresent() {
        final Map<String, String> query = new LinkedHashMap<>();

        GitHubListQueries.INSTANCE.addQuery(GitHubDeliveryCursorRequest.of("next"), query);

        assertThat(query).containsExactly(entry("cursor", "next"));
    }

    @Test
    void addQuery_shouldWriteStartIndexAndCount_whenBothPresent() {
        final Map<String, String> query = new LinkedHashMap<>();

        GitHubListQueries.INSTANCE.addQuery(GitHubStartIndexRequest.of(3, 2), query);

        assertThat(query).containsExactly(entry("startIndex", "3"), entry("count", "2"));
    }

    @ParameterizedTest
    @MethodSource("sizedRequests")
    void pageSize_shouldReadEachSizedRequest_whenOneIsGiven(final GitHubPageRequest request, final int size) {
        final OptionalInt pageSize = GitHubListQueries.INSTANCE.pageSize(request);

        assertThat(pageSize).hasValue(size);
    }

    @Test
    void pageSize_shouldBeEmpty_whenTheRequestIsStartIndex() {
        final OptionalInt pageSize = GitHubListQueries.INSTANCE.pageSize(GitHubStartIndexRequest.of(1, 50));

        assertThat(pageSize).isEmpty();
    }

    private static Stream<Arguments> sizedRequests() {
        return Stream.of(
                Arguments.of(GitHubPageNumberRequest.of(1, 50), 50),
                Arguments.of(GitHubSinceRequest.first(20), 20),
                Arguments.of(GitHubCursorRequest.of(10), 10),
                Arguments.of(GitHubDeliveryCursorRequest.of(5), 5));
    }
}
