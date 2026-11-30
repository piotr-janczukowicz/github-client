package io.github.piotr_janczukowicz.github.client;

import static io.github.piotr_janczukowicz.util.ValidationUtils.requireNonNull;

import io.github.piotr_janczukowicz.github.pagination.GitHubCursorRequest;
import io.github.piotr_janczukowicz.github.pagination.GitHubDeliveryCursorRequest;
import io.github.piotr_janczukowicz.github.pagination.GitHubPageNumberRequest;
import io.github.piotr_janczukowicz.github.pagination.GitHubPageRequest;
import io.github.piotr_janczukowicz.github.pagination.GitHubPageRequestKind;
import io.github.piotr_janczukowicz.github.pagination.GitHubSinceRequest;
import io.github.piotr_janczukowicz.github.pagination.GitHubStartIndexRequest;
import io.github.piotr_janczukowicz.http.client.HttpCall;
import io.github.piotr_janczukowicz.pagination.PaginationConfiguration;
import io.github.piotr_janczukowicz.pagination.internal.ListWalks;
import io.github.piotr_janczukowicz.pagination.internal.PageQuery;
import java.util.Map;
import java.util.OptionalInt;
import java.util.Set;
import java.util.function.Consumer;
import org.jspecify.annotations.Nullable;

/** The query parameters that a GitHub page request adds to a list call. */
final class GitHubListQueries {

    private static final String PARAM_REQUEST = "request";

    private GitHubListQueries() {
        throw new UnsupportedOperationException("Utility class");
    }

    /**
     * Adds the page parameters of a request to a call that is sent once, not as a walk.
     *
     * @param call the call
     * @param request the page to ask for
     * @param kinds the kinds of request the endpoint accepts besides one without parameters
     * @param pagination the page size of a request that names none
     * @return new call
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the endpoint does not accept this kind of request, the request names a page
     *     size above {@value PaginationConfiguration#MAX_PER_PAGE}, or the query already holds a parameter that the
     *     request sets
     */
    static HttpCall pageParameters(
            final HttpCall call,
            final GitHubPageRequest request,
            final Set<GitHubPageRequestKind> kinds,
            final PaginationConfiguration pagination) {
        requireNonNull(call, "call");
        return ListWalks.pageParameters(
                call,
                GitHubPageRequestKind.of(requireNonNull(request, PARAM_REQUEST)),
                GitHubPageRequestKind.NONE,
                kinds,
                queryOf(request),
                pagination);
    }

    /**
     * The walk's view of a page request.
     *
     * @param request the page to start at
     * @return the query: the parameters that name the page, the page size the request names, whether it asks for no
     *     paging, and the page number it starts at, which is 1 for a request that names none
     * @throws NullPointerException if {@code request} is {@code null}
     */
    static PageQuery queryOf(final GitHubPageRequest request) {
        requireNonNull(request, PARAM_REQUEST);
        return ListWalks.pageQuery(
                parameters(request),
                perPage(request),
                GitHubPageRequestKind.of(request) == GitHubPageRequestKind.NONE,
                request instanceof final GitHubPageNumberRequest numbered ? numbered.page() : 1);
    }

    /**
     * Writes the query parameters that name the page of a request, not including {@code per_page}.
     *
     * @param request the page to ask for
     * @param query receives the parameters
     * @throws NullPointerException if an argument is {@code null}
     */
    static void addQuery(final GitHubPageRequest request, final Map<String, String> query) {
        requireNonNull(query, "query");
        parameters(request).accept(query);
    }

    /**
     * The {@code per_page} that a request names.
     *
     * @param request the request
     * @return the size, or empty if the request names none, or sends its size as {@code count}
     * @throws NullPointerException if {@code request} is {@code null}
     */
    static OptionalInt perPage(final GitHubPageRequest request) {
        final Integer size =
                switch (requireNonNull(request, PARAM_REQUEST)) {
                    case final GitHubPageNumberRequest numbered -> numbered.pageSize();
                    case final GitHubSinceRequest since -> since.pageSize();
                    case final GitHubCursorRequest cursor -> cursor.pageSize();
                    case final GitHubDeliveryCursorRequest delivery -> delivery.pageSize();
                    default -> null;
                };
        return size == null ? OptionalInt.empty() : OptionalInt.of(size);
    }

    private static Consumer<Map<String, String>> parameters(final GitHubPageRequest request) {
        return query -> {
            switch (request) {
                case final GitHubPageNumberRequest numbered -> query.put("page", String.valueOf(numbered.page()));
                case final GitHubSinceRequest since -> putIfPresent(query, "since", since.since());
                case final GitHubCursorRequest cursor -> {
                    putIfPresent(query, "before", cursor.before());
                    putIfPresent(query, "after", cursor.after());
                }
                case final GitHubDeliveryCursorRequest delivery -> putIfPresent(query, "cursor", delivery.cursor());
                case GitHubStartIndexRequest(final int startIndex, final Integer count) -> {
                    query.put("startIndex", String.valueOf(startIndex));
                    putIfPresent(query, "count", count);
                }
                default -> {
                    // The server's defaults apply: there is nothing to add.
                }
            }
        };
    }

    private static void putIfPresent(final Map<String, String> query, final String name, final @Nullable Object value) {
        if (value != null) {
            query.put(name, String.valueOf(value));
        }
    }
}
