package io.github.piotr_janczukowicz.github.client.internal;

import io.github.piotr_janczukowicz.github.pagination.GitHubPage;
import io.github.piotr_janczukowicz.github.pagination.GitHubSearchEnvelope;
import io.github.piotr_janczukowicz.github.pagination.GitHubTaskCounts;
import io.github.piotr_janczukowicz.pagination.PageWalk;
import io.github.piotr_janczukowicz.pagination.internal.PageFactoryHolder;
import java.lang.invoke.MethodHandles;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Builds a {@link GitHubPage} for the list walk of the client, which lives in another package than the page. Only the
 * client builds pages; the constructors of a page are not part of the supported API.
 */
public final class GitHubPageAccess {

    private static final PageFactoryHolder<Factory> FACTORY = new PageFactoryHolder<>(GitHubPageAccess::initializePage);

    private GitHubPageAccess() {
        throw new UnsupportedOperationException("Utility class");
    }

    /**
     * Registers the factory; called once by {@link GitHubPage}.
     *
     * @param factory builds pages
     * @throws NullPointerException if {@code factory} is {@code null}
     */
    public static void register(final Factory factory) {
        FACTORY.register(factory);
    }

    /**
     * Builds a page of a list.
     *
     * @param items the items of the page; copied
     * @param walk how to reach the next page
     * @param pageCount the number of the page in its walk, counted from one
     * @param totalCount the total number of items that GitHub reports, or {@code null} for a bare array
     * @return the page
     * @param <T> type of an item
     * @throws NullPointerException if {@code items} or {@code walk} is {@code null}
     * @throws IllegalArgumentException if {@code pageCount} is below one
     * @throws IllegalStateException if initializing {@link GitHubPage} registers no factory
     */
    public static <T> GitHubPage<T> list(
            final List<T> items,
            final PageWalk<GitHubPage<T>> walk,
            final int pageCount,
            final @Nullable Integer totalCount) {
        return FACTORY.get().list(items, walk, pageCount, totalCount);
    }

    /**
     * Builds a page of a list whose body also carries the agent task counts.
     *
     * @param items the items of the page; copied
     * @param walk how to reach the next page
     * @param pageCount the number of the page in its walk, counted from one
     * @param totalCount the total number of items that GitHub reports, or {@code null} if it does not
     * @param taskCounts the counts of the task list body
     * @return the page
     * @param <T> type of an item
     * @throws NullPointerException if {@code items}, {@code walk} or {@code taskCounts} is {@code null}
     * @throws IllegalArgumentException if {@code pageCount} is below one
     * @throws IllegalStateException if initializing {@link GitHubPage} registers no factory
     */
    public static <T> GitHubPage<T> tasks(
            final List<T> items,
            final PageWalk<GitHubPage<T>> walk,
            final int pageCount,
            final @Nullable Integer totalCount,
            final GitHubTaskCounts taskCounts) {
        return FACTORY.get().tasks(items, walk, pageCount, totalCount, taskCounts);
    }

    /**
     * Builds a page of a search.
     *
     * @param envelope the envelope and the items of the page
     * @param walk how to reach the next page
     * @param pageCount the number of the page in its walk, counted from one
     * @return the page
     * @param <T> type of an item
     * @throws NullPointerException if {@code envelope} or {@code walk} is {@code null}
     * @throws IllegalArgumentException if {@code pageCount} is below one
     * @throws IllegalStateException if initializing {@link GitHubPage} registers no factory
     */
    public static <T> GitHubPage<T> search(
            final GitHubSearchEnvelope<T> envelope, final PageWalk<GitHubPage<T>> walk, final int pageCount) {
        return FACTORY.get().search(envelope, walk, pageCount);
    }

    static void initialize(final Class<?> type) {
        try {
            MethodHandles.lookup().ensureInitialized(type);
        } catch (final IllegalAccessException denied) {
            throw new IllegalStateException("Cannot initialize " + type.getName(), denied);
        }
    }

    static void initializePage() {
        initialize(GitHubPage.class);
    }

    /** Builds pages. */
    public interface Factory {

        /**
         * Builds a page of a list.
         *
         * @param items the items of the page
         * @param walk how to reach the next page
         * @param pageCount the number of the page in its walk
         * @param totalCount the total number of items, or {@code null} if unknown
         * @param <T> type of an item
         * @return the page
         */
        <T> GitHubPage<T> list(
                List<T> items, PageWalk<GitHubPage<T>> walk, int pageCount, @Nullable Integer totalCount);

        /**
         * Builds a page of a task list.
         *
         * @param items the items of the page
         * @param walk how to reach the next page
         * @param pageCount the number of the page in its walk
         * @param totalCount the total number of items, or {@code null} if unknown
         * @param taskCounts the counts of the task list body
         * @param <T> type of an item
         * @return the page
         */
        <T> GitHubPage<T> tasks(
                List<T> items,
                PageWalk<GitHubPage<T>> walk,
                int pageCount,
                @Nullable Integer totalCount,
                GitHubTaskCounts taskCounts);

        /**
         * Builds a page of a search.
         *
         * @param envelope the envelope and the items of the page
         * @param walk how to reach the next page
         * @param pageCount the number of the page in its walk
         * @param <T> type of an item
         * @return the page
         */
        <T> GitHubPage<T> search(GitHubSearchEnvelope<T> envelope, PageWalk<GitHubPage<T>> walk, int pageCount);
    }
}
