package io.github.piotr_janczukowicz.github.client.pagination;

import io.github.piotr_janczukowicz.github.pagination.GitHubSearchEnvelope;
import io.github.piotr_janczukowicz.github.pagination.GitHubTaskCounts;

/**
 * What a page body carries besides its items and total: the task counts of an agent task list or the envelope of a
 * search.
 *
 * @param <T> item type
 */
sealed interface GitHubPageDetail<T> {

    /**
     * The counts of an agent task list body.
     *
     * @param taskCounts the counts
     * @param <T> item type
     */
    record Tasks<T>(GitHubTaskCounts taskCounts) implements GitHubPageDetail<T> {}

    /**
     * The envelope of a search body.
     *
     * @param envelope the envelope
     * @param <T> item type
     */
    record Search<T>(GitHubSearchEnvelope<T> envelope) implements GitHubPageDetail<T> {}
}
