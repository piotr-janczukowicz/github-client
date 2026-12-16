package io.github.piotr_janczukowicz.github.client;

import io.github.piotr_janczukowicz.github.pagination.GitHubCursorRequest;
import io.github.piotr_janczukowicz.github.pagination.GitHubDeliveryCursorRequest;
import io.github.piotr_janczukowicz.github.pagination.GitHubPageNumberRequest;
import io.github.piotr_janczukowicz.github.pagination.GitHubPageRequest;
import io.github.piotr_janczukowicz.github.pagination.GitHubPageRequestKind;
import io.github.piotr_janczukowicz.github.pagination.GitHubSinceRequest;
import io.github.piotr_janczukowicz.github.pagination.GitHubStartIndexRequest;
import io.github.piotr_janczukowicz.pagination.internal.PageRequestBinding;
import java.util.Map;
import java.util.OptionalInt;
import org.jspecify.annotations.Nullable;

/**
 * How a GitHub page request becomes a page kind and the query parameters of a list call: a page number request sends
 * {@code page}, a since request {@code since}, a cursor request {@code before} and {@code after}, a delivery cursor
 * request {@code cursor} and a start index request {@code startIndex} and {@code count}, each only when the request
 * holds a value. The page size goes in {@code per_page}, except for a start index request, which sends its size as
 * {@code count}.
 */
enum GitHubListQueries implements PageRequestBinding<GitHubPageRequest, GitHubPageRequestKind> {
    INSTANCE;

    @Override
    public GitHubPageRequestKind none() {
        return GitHubPageRequestKind.NONE;
    }

    @Override
    public GitHubPageRequestKind kindOf(final GitHubPageRequest request) {
        return GitHubPageRequestKind.of(request);
    }

    @Override
    public OptionalInt pageSize(final GitHubPageRequest request) {
        final Integer size =
                switch (request) {
                    case final GitHubPageNumberRequest numbered -> numbered.pageSize();
                    case final GitHubSinceRequest since -> since.pageSize();
                    case final GitHubCursorRequest cursor -> cursor.pageSize();
                    case final GitHubDeliveryCursorRequest delivery -> delivery.pageSize();
                    default -> null;
                };
        return size == null ? OptionalInt.empty() : OptionalInt.of(size);
    }

    @Override
    public void addQuery(final GitHubPageRequest request, final Map<String, String> query) {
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
    }

    @Override
    public int firstPage(final GitHubPageRequest request) {
        return request instanceof final GitHubPageNumberRequest numbered ? numbered.page() : 1;
    }

    @Override
    public String pageSizeParameter() {
        return "per_page";
    }

    private static void putIfPresent(final Map<String, String> query, final String name, final @Nullable Object value) {
        if (value != null) {
            query.put(name, String.valueOf(value));
        }
    }
}
