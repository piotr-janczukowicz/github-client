package io.github.piotr_janczukowicz.github.pagination;

import static io.github.piotr_janczukowicz.util.ValidationUtils.requireAtLeast;

import org.jspecify.annotations.Nullable;

/**
 * A request for a page by number, GitHub's {@code page} and {@code per_page} pagination. A page number below one, or a
 * page size below one, is refused with an {@link IllegalArgumentException}.
 *
 * @param page the page to start at, counted from one
 * @param pageSize the page size, or {@code null} to use the configured one; GitHub accepts at most 100
 */
public record GitHubPageNumberRequest(int page, @Nullable Integer pageSize) implements GitHubPageRequest {

    public GitHubPageNumberRequest {
        requireAtLeast(page, 1, "page");
        requireAtLeast(pageSize, 1, "pageSize");
    }

    /**
     * Page {@code page} with the configured page size.
     *
     * @param page the page, counted from one
     * @return the request
     * @throws IllegalArgumentException if {@code page} is below one
     */
    public static GitHubPageNumberRequest of(final int page) {
        return new GitHubPageNumberRequest(page, null);
    }

    /**
     * Page {@code page} with pages of {@code perPage} items.
     *
     * @param page the page, counted from one
     * @param perPage the page size; GitHub accepts at most 100
     * @return the request
     * @throws IllegalArgumentException if {@code page} or {@code perPage} is below one
     */
    public static GitHubPageNumberRequest of(final int page, final int perPage) {
        return new GitHubPageNumberRequest(page, perPage);
    }
}
