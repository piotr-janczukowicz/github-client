package io.github.piotr_janczukowicz.github.pagination;

/**
 * Pagination token that sends no {@code page}, {@code since}, or {@code per_page}; create it with
 * {@link GitHubPageRequest#none()}.
 *
 * <p>Further pages come only from {@code Link: rel="next"} on the response.
 */
record GitHubNoneRequest() implements GitHubPageRequest {}
