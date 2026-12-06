package io.github.piotr_janczukowicz.github.pagination;

import static io.github.piotr_janczukowicz.util.ValidationUtils.requireNonNull;

/** The kinds of page request that a list endpoint can accept. */
public enum GitHubPageRequestKind {
    /** No pagination query parameters; every list accepts it. */
    NONE,

    /** A page by number, with {@code page} and {@code per_page}. */
    PAGE,

    /** An id to start after, with {@code since} and {@code per_page}. */
    SINCE,

    /** A cursor, with {@code before} or {@code after}. */
    CURSOR,

    /** A webhook delivery cursor, with {@code cursor}. */
    DELIVERY_CURSOR,

    /** A SCIM index, with {@code startIndex} and {@code count}. */
    START_INDEX;

    /**
     * Kind for {@code request}'s runtime type.
     *
     * @param request pagination token
     * @return kind
     * @throws NullPointerException if {@code request} is {@code null}
     */
    public static GitHubPageRequestKind of(final GitHubPageRequest request) {
        requireNonNull(request, "request");
        return switch (request) {
            case final GitHubNoneRequest ignored -> NONE;
            case final GitHubPageNumberRequest ignored -> PAGE;
            case final GitHubSinceRequest ignored -> SINCE;
            case final GitHubCursorRequest ignored -> CURSOR;
            case final GitHubDeliveryCursorRequest ignored -> DELIVERY_CURSOR;
            case final GitHubStartIndexRequest ignored -> START_INDEX;
        };
    }
}
