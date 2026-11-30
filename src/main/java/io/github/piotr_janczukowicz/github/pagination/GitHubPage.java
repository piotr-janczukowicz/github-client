package io.github.piotr_janczukowicz.github.pagination;

import static io.github.piotr_janczukowicz.util.ValidationUtils.requireNonNull;

import io.github.piotr_janczukowicz.github.client.internal.GitHubPageAccess;
import io.github.piotr_janczukowicz.pagination.AbstractPage;
import io.github.piotr_janczukowicz.pagination.PageWalk;
import io.github.piotr_janczukowicz.util.ListUtils;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * One HTTP page of a GitHub list or Search API response. The walk operations are those of {@link AbstractPage}.
 *
 * <p>Search pages carry a {@link GitHubSearchEnvelope}. GitHub Search REST returns at most {@link #SEARCH_RESULT_LIMIT}
 * results per query; the walk stops once the position of the last item received, counted from the first result of the
 * query (pages before the starting page included), reaches that cap, or the response has no {@code Link rel=next}.
 * {@code total_count} is not consulted.
 *
 * <p>A walk started with a {@link GitHubStartIndexRequest} derives each following page from the body (items received
 * and the wrapper total) and reads no {@code Link} header.
 *
 * @param <T> type of an item
 */
public final class GitHubPage<T> extends AbstractPage<T, GitHubPage<T>> {

    /** The most results the Search API returns for one query. */
    public static final int SEARCH_RESULT_LIMIT = 1000;

    static {
        GitHubPageAccess.register(new GitHubPageAccess.Factory() {
            @Override
            public <I> GitHubPage<I> list(
                    final List<I> items,
                    final PageWalk<GitHubPage<I>> walk,
                    final int pageCount,
                    final @Nullable Integer totalCount) {
                return new GitHubPage<>(items, walk, pageCount, totalCount);
            }

            @Override
            public <I> GitHubPage<I> tasks(
                    final List<I> items,
                    final PageWalk<GitHubPage<I>> walk,
                    final int pageCount,
                    final @Nullable Integer totalCount,
                    final GitHubTaskCounts taskCounts) {
                return new GitHubPage<>(items, walk, pageCount, totalCount, taskCounts);
            }

            @Override
            public <I> GitHubPage<I> search(
                    final GitHubSearchEnvelope<I> envelope, final PageWalk<GitHubPage<I>> walk, final int pageCount) {
                return new GitHubPage<>(envelope, walk, pageCount);
            }
        });
    }

    private final Details<T> details;

    /**
     * One decoded list page bound to {@code walk}.
     *
     * @param items items for this HTTP page
     * @param walk walk that produced this page
     * @param pageCount 1-based index of this page in the walk
     * @param totalCount wrapper {@code total_count} for this page, or {@code null} for a bare array
     * @throws NullPointerException if {@code items} or {@code walk} is {@code null}
     * @throws IllegalArgumentException if {@code pageCount} is below one
     */
    GitHubPage(
            final List<T> items,
            final PageWalk<GitHubPage<T>> walk,
            final int pageCount,
            final @Nullable Integer totalCount) {
        this(items, walk, pageCount, totalCount, new ListDetails<>(null));
    }

    /**
     * One decoded list page bound to {@code walk}, whose body also carries the agent task counts.
     *
     * @param items items for this HTTP page
     * @param walk walk that produced this page
     * @param pageCount 1-based index of this page in the walk
     * @param totalCount wrapper {@code total_count} for this page, or {@code null} when the body has none
     * @param taskCounts the counts of the task list body
     * @throws NullPointerException if {@code items}, {@code walk} or {@code taskCounts} is {@code null}
     * @throws IllegalArgumentException if {@code pageCount} is below one
     */
    GitHubPage(
            final List<T> items,
            final PageWalk<GitHubPage<T>> walk,
            final int pageCount,
            final @Nullable Integer totalCount,
            final GitHubTaskCounts taskCounts) {
        this(items, walk, pageCount, totalCount, new ListDetails<>(requireNonNull(taskCounts, "taskCounts")));
    }

    /**
     * One decoded search page bound to {@code walk}.
     *
     * @param envelope envelope metadata and items from this HTTP page
     * @param walk walk that produced this page
     * @param pageCount 1-based index of this page in the walk
     * @throws NullPointerException if {@code envelope} or {@code walk} is {@code null}
     * @throws IllegalArgumentException if {@code pageCount} is below one
     */
    GitHubPage(final GitHubSearchEnvelope<T> envelope, final PageWalk<GitHubPage<T>> walk, final int pageCount) {
        this(
                requireNonNull(envelope, "envelope").items(),
                walk,
                pageCount,
                envelope.totalCount(),
                new SearchDetails<>(envelope));
    }

    private GitHubPage(
            final List<T> items,
            final PageWalk<GitHubPage<T>> walk,
            final int pageCount,
            final @Nullable Integer totalCount,
            final Details<T> details) {
        super(items, totalCount, walk, pageCount);
        this.details = details;
    }

    /**
     * {@code total_active_count} from this page's body when it is an agent task list.
     *
     * @return total count of active (non-archived) tasks, or {@code null} for any other page or when the body omits it
     */
    public @Nullable Integer totalActiveCount() {
        return details.totalActiveCount();
    }

    /**
     * {@code total_archived_count} from this page's body when it is an agent task list.
     *
     * @return total count of archived tasks, or {@code null} for any other page or when the body omits it
     */
    public @Nullable Integer totalArchivedCount() {
        return details.totalArchivedCount();
    }

    /**
     * Search API envelope when this page was decoded from a search response.
     *
     * @return envelope (empty, with a total of 0, for a search that GitHub answered with 204 No Content), or
     *     {@code null} for a list page
     */
    public @Nullable GitHubSearchEnvelope<T> searchResponse() {
        return details.searchResponse();
    }

    /**
     * Whether GitHub considers the search result set incomplete.
     *
     * @return incomplete-results flag, or {@code false} when this is not a search page
     */
    public boolean isIncomplete() {
        return details.isIncomplete();
    }

    /**
     * Issues-search {@code search_type} field when present on the envelope.
     *
     * @return search type, or {@code null} when absent or this is not a search page
     */
    public @Nullable GitHubIssueSearchType searchType() {
        return details.searchType();
    }

    /**
     * Issues-search lexical fallback reasons when present on the envelope.
     *
     * @return unmodifiable reasons, or empty when absent or this is not a search page
     */
    public List<GitHubLexicalFallbackReason> lexicalFallbackReasons() {
        return details.lexicalFallbackReasons();
    }

    @Override
    protected GitHubPage<T> self() {
        return this;
    }

    private sealed interface Details<T> permits ListDetails, SearchDetails {

        @Nullable Integer totalActiveCount();

        @Nullable Integer totalArchivedCount();

        @Nullable GitHubSearchEnvelope<T> searchResponse();

        boolean isIncomplete();

        @Nullable GitHubIssueSearchType searchType();

        List<GitHubLexicalFallbackReason> lexicalFallbackReasons();
    }

    private record ListDetails<T>(@Nullable GitHubTaskCounts taskCounts) implements Details<T> {

        @Override
        public @Nullable Integer totalActiveCount() {
            return taskCounts == null ? null : taskCounts.totalActiveCount();
        }

        @Override
        public @Nullable Integer totalArchivedCount() {
            return taskCounts == null ? null : taskCounts.totalArchivedCount();
        }

        @Override
        public @Nullable GitHubSearchEnvelope<T> searchResponse() {
            return null;
        }

        @Override
        public boolean isIncomplete() {
            return false;
        }

        @Override
        public @Nullable GitHubIssueSearchType searchType() {
            return null;
        }

        @Override
        public List<GitHubLexicalFallbackReason> lexicalFallbackReasons() {
            return List.of();
        }
    }

    private record SearchDetails<T>(GitHubSearchEnvelope<T> searchResponse) implements Details<T> {

        @Override
        public @Nullable Integer totalActiveCount() {
            return null;
        }

        @Override
        public @Nullable Integer totalArchivedCount() {
            return null;
        }

        @Override
        public boolean isIncomplete() {
            return searchResponse.incompleteResults();
        }

        @Override
        public @Nullable GitHubIssueSearchType searchType() {
            return searchResponse.searchType();
        }

        @Override
        public List<GitHubLexicalFallbackReason> lexicalFallbackReasons() {
            final List<GitHubLexicalFallbackReason> reasons = searchResponse.lexicalFallbackReasons();
            return ListUtils.orEmpty(reasons);
        }
    }
}
