package io.github.piotr_janczukowicz.github.client.pagination;

import static io.github.piotr_janczukowicz.util.ValidationUtils.requireBetween;
import static io.github.piotr_janczukowicz.util.ValidationUtils.requireNonNull;

import io.github.piotr_janczukowicz.github.pagination.GitHubIssueSearchType;
import io.github.piotr_janczukowicz.github.pagination.GitHubLexicalFallbackReason;
import io.github.piotr_janczukowicz.github.pagination.GitHubPageRequest;
import io.github.piotr_janczukowicz.github.pagination.GitHubPageRequestKind;
import io.github.piotr_janczukowicz.github.pagination.GitHubPageRequestKindValidators;
import io.github.piotr_janczukowicz.github.pagination.GitHubSearchEnvelope;
import io.github.piotr_janczukowicz.github.pagination.GitHubStartIndexRequest;
import io.github.piotr_janczukowicz.github.pagination.GitHubTaskCounts;
import io.github.piotr_janczukowicz.http.HttpResponse;
import io.github.piotr_janczukowicz.http.client.internal.ListBodies;
import io.github.piotr_janczukowicz.json.JsonCodec;
import io.github.piotr_janczukowicz.json.JsonType;
import io.github.piotr_janczukowicz.pagination.PaginationConfiguration;
import io.github.piotr_janczukowicz.util.ListUtils;
import io.github.piotr_janczukowicz.util.SetUtils;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;
import org.jspecify.annotations.Nullable;

/**
 * What one list endpoint accepts and returns: the kinds of page request it supports, whether and up to which size it
 * takes a page size, and how the body of a page is read. Further pages come from the {@code Link} header, except for a
 * {@link GitHubStartIndexRequest} walk, which derives them from the body.
 *
 * @param <T> item type
 */
public final class GitHubListSpec<T> {

    private final Set<GitHubPageRequestKind> allowedKinds;
    private final Decoder<T> decoder;
    private final @Nullable SearchDecoder<T> searchDecoder;
    private final boolean isPerPageSent;
    private final int maxPerPage;

    private GitHubListSpec(
            final Set<GitHubPageRequestKind> allowedKinds,
            final Decoder<T> decoder,
            final @Nullable SearchDecoder<T> searchDecoder,
            final boolean isPerPageSent,
            final int maxPerPage) {
        this.allowedKinds = allowedKinds;
        this.decoder = decoder;
        this.searchDecoder = searchDecoder;
        this.isPerPageSent = isPerPageSent;
        this.maxPerPage = requireBetween(maxPerPage, 1, PaginationConfiguration.MAX_PER_PAGE, "maxPerPage");
    }

    /**
     * Numbered {@code page}/{@code per_page} array list.
     *
     * @param type list item type
     * @param <T> item type
     * @return spec
     * @throws NullPointerException if {@code type} is {@code null}
     */
    public static <T> GitHubListSpec<T> pages(final JsonType<List<T>> type) {
        return array(GitHubPageRequestKindValidators.PAGE, type);
    }

    /**
     * JSON array list for {@code allowedKinds}, sending {@code per_page}.
     *
     * @param allowedKinds accepted active pagination kinds
     * @param type list item type
     * @param <T> item type
     * @return spec
     * @throws NullPointerException if {@code allowedKinds} or {@code type} is {@code null}
     */
    public static <T> GitHubListSpec<T> array(
            final Set<GitHubPageRequestKind> allowedKinds, final JsonType<List<T>> type) {
        requireNonNull(type, "type");
        return of(
                allowedKinds,
                (response, json) -> GitHubPageBody.of(ListBodies.decode(json, response.requireBodyBytes(), type)),
                PaginationConfiguration.MAX_PER_PAGE);
    }

    /**
     * Id {@code since} + {@code per_page} array list (no {@code page}).
     *
     * @param type list item type
     * @param <T> item type
     * @return spec
     * @throws NullPointerException if {@code type} is {@code null}
     */
    public static <T> GitHubListSpec<T> since(final JsonType<List<T>> type) {
        return array(GitHubPageRequestKindValidators.SINCE, type);
    }

    /**
     * Wrapped object list ({@code total_count} plus one array, or a single array).
     *
     * @param allowedKinds accepted active pagination kinds
     * @param wrapperType JSON object type
     * @param items array extractor; {@code null} becomes an empty list
     * @param totalCount count extractor, or {@code null} when the object has no count; may return {@code null} when the
     *     body omits it
     * @param <T> item type
     * @param <W> wrapper type
     * @return spec
     * @throws NullPointerException if {@code allowedKinds}, {@code wrapperType}, or {@code items} is {@code null}
     */
    public static <T, W> GitHubListSpec<T> wrapped(
            final Set<GitHubPageRequestKind> allowedKinds,
            final Class<W> wrapperType,
            final Function<W, @Nullable List<T>> items,
            final @Nullable Function<W, @Nullable Integer> totalCount) {
        return wrapped(allowedKinds, wrapperType, items, totalCount, PaginationConfiguration.MAX_PER_PAGE);
    }

    /**
     * Wrapped object list ({@code total_count} plus one array, or a single array) for an endpoint whose
     * {@code per_page} maximum is below the default.
     *
     * @param allowedKinds accepted active pagination kinds
     * @param wrapperType JSON object type
     * @param items array extractor; {@code null} becomes an empty list
     * @param totalCount count extractor, or {@code null} when the object has no count; may return {@code null} when the
     *     body omits it
     * @param maxPerPage endpoint maximum for {@code per_page}
     * @param <T> item type
     * @param <W> wrapper type
     * @return spec
     * @throws NullPointerException if {@code allowedKinds}, {@code wrapperType}, or {@code items} is {@code null}
     * @throws IllegalArgumentException if {@code maxPerPage} is outside {@code 1..MAX_PER_PAGE}
     */
    // S4276: a body may omit total_count, so the extractor returns null; ToIntFunction cannot express that.
    @SuppressWarnings("java:S4276")
    public static <T, W> GitHubListSpec<T> wrapped(
            final Set<GitHubPageRequestKind> allowedKinds,
            final Class<W> wrapperType,
            final Function<W, @Nullable List<T>> items,
            final @Nullable Function<W, @Nullable Integer> totalCount,
            final int maxPerPage) {
        requireNonNull(wrapperType, "wrapperType");
        requireNonNull(items, "items");
        return of(
                allowedKinds,
                (response, json) -> {
                    final W wrapper = json.decode(response.requireBodyBytes(), wrapperType);
                    final List<T> decoded = ListUtils.orEmpty(items.apply(wrapper));
                    final Integer total = totalCount == null ? null : totalCount.apply(wrapper);
                    return total == null ? GitHubPageBody.of(decoded) : GitHubPageBody.of(decoded, total);
                },
                maxPerPage);
    }

    /**
     * SCIM-style wrapped list: {@code totalResults} plus one array, paged by {@code startIndex} and {@code count}. The
     * next page is derived from the body (see {@link GitHubStartIndexRequest#next(int, Integer)}), not from the
     * {@code Link} header, and {@code per_page} is never sent.
     *
     * @param wrapperType JSON object type
     * @param items array extractor; {@code null} becomes an empty list
     * @param totalResults total-results extractor; a body without a total ends the walk after its first page
     * @param <T> item type
     * @param <W> wrapper type
     * @return spec
     * @throws NullPointerException if {@code wrapperType}, {@code items}, or {@code totalResults} is {@code null}
     */
    public static <T, W> GitHubListSpec<T> wrappedStartIndex(
            final Class<W> wrapperType,
            final Function<W, @Nullable List<T>> items,
            final Function<W, @Nullable Integer> totalResults) {
        requireNonNull(totalResults, "totalResults");
        return wrapped(GitHubPageRequestKindValidators.START_INDEX, wrapperType, items, totalResults)
                .withoutPerPage();
    }

    /**
     * Wrapped agent task list: one array plus the two task counts of the body instead of a single {@code total_count}.
     *
     * @param allowedKinds accepted active pagination kinds
     * @param wrapperType JSON object type
     * @param items array extractor; {@code null} becomes an empty list
     * @param taskCounts extractor of the task counts of the body
     * @param <T> item type
     * @param <W> wrapper type
     * @return spec
     * @throws NullPointerException if an argument is {@code null}
     */
    public static <T, W> GitHubListSpec<T> wrappedTask(
            final Set<GitHubPageRequestKind> allowedKinds,
            final Class<W> wrapperType,
            final Function<W, @Nullable List<T>> items,
            final Function<W, GitHubTaskCounts> taskCounts) {
        requireNonNull(wrapperType, "wrapperType");
        requireNonNull(items, "items");
        requireNonNull(taskCounts, "taskCounts");
        return of(
                allowedKinds,
                (response, json) -> {
                    final W wrapper = json.decode(response.requireBodyBytes(), wrapperType);
                    return GitHubPageBody.of(ListUtils.orEmpty(items.apply(wrapper)), taskCounts.apply(wrapper));
                },
                PaginationConfiguration.MAX_PER_PAGE);
    }

    /**
     * Search API page: an object with the matches, their count and whether the result set is incomplete. The walk is a
     * search walk, which stops at the Search API result cap, and the page carries the envelope.
     *
     * @param wrapperType JSON object type
     * @param items match extractor; {@code null} becomes an empty list
     * @param totalCount total matches
     * @param incompleteResults whether GitHub considers the result set incomplete
     * @param <T> item type
     * @param <W> wrapper type
     * @return spec
     * @throws NullPointerException if an argument is {@code null}
     */
    public static <T, W> GitHubListSpec<T> search(
            final Class<W> wrapperType,
            final Function<W, @Nullable List<T>> items,
            final ToIntFunction<W> totalCount,
            final Predicate<W> incompleteResults) {
        return search(wrapperType, items, totalCount, incompleteResults, wrapper -> null, wrapper -> null);
    }

    /**
     * Search API page of the issue search: like {@link #search(Class, Function, ToIntFunction, Predicate)}, with the
     * search type and the lexical fallback reasons of the body.
     *
     * @param wrapperType JSON object type
     * @param items match extractor; {@code null} becomes an empty list
     * @param totalCount total matches
     * @param incompleteResults whether GitHub considers the result set incomplete
     * @param searchType the search type of the body, or {@code null}
     * @param lexicalFallbackReasons the lexical fallback reasons of the body, or {@code null}
     * @param <T> item type
     * @param <W> wrapper type
     * @return spec
     * @throws NullPointerException if an argument is {@code null}
     */
    public static <T, W> GitHubListSpec<T> search(
            final Class<W> wrapperType,
            final Function<W, @Nullable List<T>> items,
            final ToIntFunction<W> totalCount,
            final Predicate<W> incompleteResults,
            final Function<W, @Nullable GitHubIssueSearchType> searchType,
            final Function<W, @Nullable List<GitHubLexicalFallbackReason>> lexicalFallbackReasons) {
        requireNonNull(wrapperType, "wrapperType");
        requireNonNull(items, "items");
        requireNonNull(totalCount, "totalCount");
        requireNonNull(incompleteResults, "incompleteResults");
        requireNonNull(searchType, "searchType");
        requireNonNull(lexicalFallbackReasons, "lexicalFallbackReasons");
        final SearchDecoder<T> searchDecoder = (response, json) -> {
            final W wrapper = json.decode(response.requireBodyBytes(), wrapperType);
            return new GitHubSearchEnvelope<>(
                    totalCount.applyAsInt(wrapper),
                    incompleteResults.test(wrapper),
                    ListUtils.orEmpty(items.apply(wrapper)),
                    searchType.apply(wrapper),
                    lexicalFallbackReasons.apply(wrapper));
        };
        return new GitHubListSpec<>(
                GitHubPageRequestKindValidators.PAGE,
                (response, json) -> {
                    final GitHubSearchEnvelope<T> envelope = searchDecoder.decode(response, json);
                    return GitHubPageBody.of(envelope.items(), envelope.totalCount());
                },
                searchDecoder,
                true,
                PaginationConfiguration.MAX_PER_PAGE);
    }

    /**
     * Copy that never sends a page size and refuses a request that names one.
     *
     * @return the spec
     */
    public GitHubListSpec<T> withoutPerPage() {
        return new GitHubListSpec<>(allowedKinds, decoder, searchDecoder, false, maxPerPage);
    }

    /**
     * Copy with a lower limit of the page size, for an endpoint that documents one.
     *
     * @param maxPerPage the largest page size the endpoint accepts
     * @return the spec
     * @throws IllegalArgumentException if {@code maxPerPage} is outside
     *     {@code 1..}{@value PaginationConfiguration#MAX_PER_PAGE}
     */
    public GitHubListSpec<T> withMaxPerPage(final int maxPerPage) {
        return new GitHubListSpec<>(allowedKinds, decoder, searchDecoder, isPerPageSent, maxPerPage);
    }

    /**
     * The kinds of request the endpoint accepts besides {@link GitHubPageRequestKind#NONE}, which every list accepts.
     *
     * @return the kinds; the set cannot be changed
     */
    public Set<GitHubPageRequestKind> allowedKinds() {
        return allowedKinds;
    }

    /**
     * Checks that the endpoint accepts a request.
     *
     * @param request the request
     * @throws NullPointerException if {@code request} is {@code null}
     * @throws IllegalArgumentException if the endpoint does not accept this kind of request, or the request names a
     *     page size and the endpoint takes none
     */
    public void requireSupported(final GitHubPageRequest request) {
        requireSupported(request, allowedKinds);
        if (!isPerPageSent && request.perPage().isPresent()) {
            throw new IllegalArgumentException("unsupported pagination request: this list does not accept a page size");
        }
    }

    static void requireSupported(final GitHubPageRequest request, final Set<GitHubPageRequestKind> allowed) {
        final GitHubPageRequestKind kind = GitHubPageRequestKind.of(requireNonNull(request, "request"));
        final Set<GitHubPageRequestKind> accepted = new TreeSet<>(requireNonNull(allowed, "allowed"));
        accepted.add(GitHubPageRequestKind.NONE);
        if (!accepted.contains(kind)) {
            throw new IllegalArgumentException("unsupported pagination request: this list does not accept a " + kind
                    + " page request; it accepts " + accepted);
        }
    }

    Decoder<T> decoder() {
        return decoder;
    }

    @Nullable SearchDecoder<T> searchDecoder() {
        return searchDecoder;
    }

    boolean isPerPageSent() {
        return isPerPageSent;
    }

    int maxPerPage() {
        return maxPerPage;
    }

    static <T> GitHubListSpec<T> of(
            final Set<GitHubPageRequestKind> allowedKinds, final Decoder<T> decoder, final int maxPerPage) {
        return new GitHubListSpec<>(
                SetUtils.copyOf(allowedKinds, "allowedKinds"),
                requireNonNull(decoder, "decoder"),
                null,
                true,
                maxPerPage);
    }

    @FunctionalInterface
    interface Decoder<T> {

        GitHubPageBody<T> decode(HttpResponse response, JsonCodec json);
    }

    @FunctionalInterface
    interface SearchDecoder<T> {

        GitHubSearchEnvelope<T> decode(HttpResponse response, JsonCodec json);
    }
}
