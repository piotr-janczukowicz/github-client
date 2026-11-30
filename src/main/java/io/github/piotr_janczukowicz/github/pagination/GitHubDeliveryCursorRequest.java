package io.github.piotr_janczukowicz.github.pagination;

import static io.github.piotr_janczukowicz.util.ValidationUtils.rejectBlank;
import static io.github.piotr_janczukowicz.util.ValidationUtils.requireAtLeast;
import static io.github.piotr_janczukowicz.util.ValidationUtils.requireNotBlank;

import org.jspecify.annotations.Nullable;

/**
 * Webhook delivery cursor pagination token.
 *
 * @param cursor delivery cursor for the next page, or {@code null}
 * @param pageSize the page size, or {@code null} to use the configured one; GitHub accepts at most 100
 */
public record GitHubDeliveryCursorRequest(
        @Nullable String cursor, @Nullable Integer pageSize) implements GitHubPageRequest {

    private static final String PARAM_CURSOR = "cursor";

    public GitHubDeliveryCursorRequest {
        rejectBlank(cursor, PARAM_CURSOR);
        requireAtLeast(pageSize, 1, "pageSize");
    }

    /**
     * Delivery cursor pagination without {@code cursor}; per-page size comes from client configuration at bind.
     *
     * @return delivery cursor request
     */
    public static GitHubDeliveryCursorRequest unpositioned() {
        return new GitHubDeliveryCursorRequest(null, null);
    }

    /**
     * Delivery cursor pagination without {@code cursor}.
     *
     * @param perPage items per page
     * @return delivery cursor request
     * @throws IllegalArgumentException if {@code perPage} is invalid
     */
    public static GitHubDeliveryCursorRequest of(final int perPage) {
        return new GitHubDeliveryCursorRequest(null, perPage);
    }

    /**
     * Delivery cursor pagination with {@code cursor}; per-page size comes from client configuration at bind.
     *
     * @param cursor delivery cursor for later items
     * @return delivery cursor request
     * @throws NullPointerException if {@code cursor} is {@code null}
     * @throws IllegalArgumentException if {@code cursor} is blank
     */
    public static GitHubDeliveryCursorRequest of(final String cursor) {
        return new GitHubDeliveryCursorRequest(requireNotBlank(cursor, PARAM_CURSOR), null);
    }

    /**
     * Delivery cursor pagination with {@code cursor}.
     *
     * @param cursor delivery cursor for later items
     * @param perPage items per page
     * @return delivery cursor request
     * @throws NullPointerException if {@code cursor} is {@code null}
     * @throws IllegalArgumentException if {@code cursor} or {@code perPage} is invalid
     */
    public static GitHubDeliveryCursorRequest of(final String cursor, final int perPage) {
        return new GitHubDeliveryCursorRequest(requireNotBlank(cursor, PARAM_CURSOR), perPage);
    }
}
