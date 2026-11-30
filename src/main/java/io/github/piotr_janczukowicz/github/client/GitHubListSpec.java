package io.github.piotr_janczukowicz.github.client;

import static io.github.piotr_janczukowicz.util.ValidationUtils.requireNonNull;

import io.github.piotr_janczukowicz.github.client.internal.GitHubPageAccess;
import io.github.piotr_janczukowicz.github.pagination.GitHubIssueSearchType;
import io.github.piotr_janczukowicz.github.pagination.GitHubLexicalFallbackReason;
import io.github.piotr_janczukowicz.github.pagination.GitHubPage;
import io.github.piotr_janczukowicz.github.pagination.GitHubPageRequest;
import io.github.piotr_janczukowicz.github.pagination.GitHubPageRequestKind;
import io.github.piotr_janczukowicz.github.pagination.GitHubSearchEnvelope;
import io.github.piotr_janczukowicz.github.pagination.GitHubStartIndexRequest;
import io.github.piotr_janczukowicz.github.pagination.GitHubTaskCounts;
import io.github.piotr_janczukowicz.http.HttpResponse;
import io.github.piotr_janczukowicz.http.client.HttpCall;
import io.github.piotr_janczukowicz.http.client.HttpClientExecutor;
import io.github.piotr_janczukowicz.json.JsonCodec;
import io.github.piotr_janczukowicz.json.JsonType;
import io.github.piotr_janczukowicz.json.JsonTypes;
import io.github.piotr_janczukowicz.pagination.PageWalk;
import io.github.piotr_janczukowicz.pagination.PaginationConfiguration;
import io.github.piotr_janczukowicz.pagination.internal.ListShape;
import io.github.piotr_janczukowicz.pagination.internal.ListWalks;
import io.github.piotr_janczukowicz.pagination.internal.NextPage;
import io.github.piotr_janczukowicz.pagination.internal.NextPage.Next;
import io.github.piotr_janczukowicz.pagination.internal.NextPages;
import io.github.piotr_janczukowicz.pagination.internal.PageBody;
import io.github.piotr_janczukowicz.pagination.internal.PageDecoder;
import io.github.piotr_janczukowicz.pagination.internal.PageDecoders;
import io.github.piotr_janczukowicz.util.ListUtils;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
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

    private static final String WRAPPER_TYPE = "wrapperType";
    private static final String START_INDEX_END = "the body shows no results beyond this page";

    private final ListShape<GitHubPageRequestKind, T, GitHubPageDetail<T>> shape;
    private final boolean hasSearchCap;

    private GitHubListSpec(
            final ListShape<GitHubPageRequestKind, T, GitHubPageDetail<T>> shape, final boolean hasSearchCap) {
        this.shape = shape;
        this.hasSearchCap = hasSearchCap;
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
        return array(Set.of(GitHubPageRequestKind.PAGE), type);
    }

    /**
     * A list whose body is a JSON array, for the kinds of request in {@code allowedKinds}. A page reports no total.
     *
     * @param allowedKinds the kinds of request the list accepts besides one without parameters
     * @param type the type of the JSON array of items
     * @return the spec
     * @param <T> type of an item
     * @throws NullPointerException if {@code allowedKinds} or {@code type} is {@code null}
     */
    public static <T> GitHubListSpec<T> array(
            final Set<GitHubPageRequestKind> allowedKinds, final JsonType<List<T>> type) {
        return of(allowedKinds, withoutDetail(PageDecoders.array(type)), false);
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
        return array(Set.of(GitHubPageRequestKind.SINCE), type);
    }

    /**
     * A list whose body is a JSON object that holds the items as one array, for the kinds of request in
     * {@code allowedKinds}. A page reports no total.
     *
     * @param allowedKinds the kinds of request the list accepts besides one without parameters
     * @param wrapperType the type of the JSON object
     * @param items takes the array out of the object; {@code null} stands for an empty list
     * @return the spec
     * @param <T> type of an item
     * @param <W> type of the object
     * @throws NullPointerException if an argument is {@code null}
     */
    public static <T, W> GitHubListSpec<T> wrapped(
            final Set<GitHubPageRequestKind> allowedKinds,
            final JsonType<W> wrapperType,
            final Function<W, @Nullable List<T>> items) {
        return wrappedOf(allowedKinds, wrapperType, items, null);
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
            final JsonType<W> wrapperType,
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
            final JsonType<W> wrapperType,
            final Function<W, @Nullable List<T>> items,
            final @Nullable Function<W, @Nullable Integer> totalCount,
            final int maxPerPage) {
        return wrappedOf(allowedKinds, wrapperType, items, totalCount).withMaxPerPage(maxPerPage);
    }

    /**
     * {@link #wrapped(Set, JsonType, Function, Function)} for a wrapper that is a plain class.
     *
     * @param allowedKinds accepted active pagination kinds
     * @param wrapperType JSON object class
     * @param items array extractor; {@code null} becomes an empty list
     * @param totalCount count extractor, or {@code null} when the object has no count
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
        return wrapped(allowedKinds, JsonTypes.of(requireNonNull(wrapperType, WRAPPER_TYPE)), items, totalCount);
    }

    /**
     * {@link #wrapped(Set, JsonType, Function, Function, int)} for a wrapper that is a plain class.
     *
     * @param allowedKinds accepted active pagination kinds
     * @param wrapperType JSON object class
     * @param items array extractor; {@code null} becomes an empty list
     * @param totalCount count extractor, or {@code null} when the object has no count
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
        return wrapped(
                allowedKinds, JsonTypes.of(requireNonNull(wrapperType, WRAPPER_TYPE)), items, totalCount, maxPerPage);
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
        return wrapped(Set.of(GitHubPageRequestKind.START_INDEX), wrapperType, items, totalResults)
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
        requireNonNull(wrapperType, WRAPPER_TYPE);
        requireNonNull(items, "items");
        requireNonNull(taskCounts, "taskCounts");
        final PageDecoder<T, GitHubPageDetail<T>> decoder = (response, codec) -> {
            final W wrapper = codec.decode(response.requireBodyBytes(), wrapperType);
            final GitHubPageDetail<T> detail = new GitHubPageDetail.Tasks<>(taskCounts.apply(wrapper));
            return new PageBody<>(ListUtils.orEmpty(items.apply(wrapper)), null, detail);
        };
        return of(allowedKinds, decoder, false);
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
        requireNonNull(wrapperType, WRAPPER_TYPE);
        requireNonNull(items, "items");
        requireNonNull(totalCount, "totalCount");
        requireNonNull(incompleteResults, "incompleteResults");
        requireNonNull(searchType, "searchType");
        requireNonNull(lexicalFallbackReasons, "lexicalFallbackReasons");
        return search(
                JsonTypes.of(wrapperType),
                wrapper -> new GitHubSearchEnvelope<>(
                        totalCount.applyAsInt(wrapper),
                        incompleteResults.test(wrapper),
                        ListUtils.orEmpty(items.apply(wrapper)),
                        searchType.apply(wrapper),
                        lexicalFallbackReasons.apply(wrapper)));
    }

    /**
     * Search API page whose body is mapped to the page envelope by {@code envelope}. The walk is a search walk, which
     * stops at the Search API result cap.
     *
     * @param type response body type, including type arguments
     * @param envelope maps the decoded body to the page envelope; it must not return {@code null}, which fails the read
     *     of the page with a {@link NullPointerException}
     * @param <R> response body type
     * @param <T> item type
     * @return spec
     * @throws NullPointerException if {@code type} or {@code envelope} is {@code null}
     */
    public static <R, T> GitHubListSpec<T> search(
            final JsonType<R> type, final Function<R, GitHubSearchEnvelope<T>> envelope) {
        requireNonNull(type, "type");
        requireNonNull(envelope, "envelope");
        final PageDecoder<T, GitHubPageDetail<T>> decoder = new PageDecoder<>() {
            @Override
            public PageBody<T, GitHubPageDetail<T>> decode(final HttpResponse response, final JsonCodec codec) {
                final R body = codec.decode(response.requireBodyBytes(), type);
                return searchBody(requireNonNull(envelope.apply(body), "envelope"));
            }

            @Override
            public PageBody<T, GitHubPageDetail<T>> noContent(final HttpResponse response) {
                return searchBody(new GitHubSearchEnvelope<>(0, false, List.of(), null, null));
            }
        };
        return of(Set.of(GitHubPageRequestKind.PAGE), decoder, true);
    }

    /**
     * Copy that never sends a page size and refuses a request that names one.
     *
     * @return the spec
     */
    public GitHubListSpec<T> withoutPerPage() {
        return new GitHubListSpec<>(shape.withoutPerPage(), hasSearchCap);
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
        return new GitHubListSpec<>(shape.withMaxPerPage(maxPerPage), hasSearchCap);
    }

    /**
     * The kinds of request the endpoint accepts besides {@link GitHubPageRequestKind#NONE}, which every list accepts.
     *
     * @return the kinds; the set cannot be changed
     */
    Set<GitHubPageRequestKind> allowedKinds() {
        return shape.allowedKinds();
    }

    /**
     * Checks that the endpoint accepts a request.
     *
     * @param request the request
     * @throws NullPointerException if {@code request} is {@code null}
     * @throws IllegalArgumentException if the endpoint does not accept this kind of request, or the request names a
     *     page size and the endpoint takes none
     */
    void requireSupported(final GitHubPageRequest request) {
        shape.requireSupported(
                GitHubPageRequestKind.of(requireNonNull(request, "request")),
                GitHubListQueries.perPage(request).isPresent());
    }

    /**
     * Requests the first page of a list and so starts a walk: this is the entry point that the caller uses to start
     * one. The other pages are requested as they are asked for.
     *
     * @param executor sends the requests, with the credentials of the client
     * @param codec reads the body of each page
     * @param pagination the page size and the limit of pages
     * @param call the {@code GET} of the list, without a body; its query and headers apply to every page
     * @param request the page to start at
     * @return the first page
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code call} has no API path (checked first), is not a {@code GET} or has a
     *     body; otherwise if the list does not accept this kind of request, the request names a page size above the
     *     maximum of the list, or the query already holds a parameter that the request sets
     * @throws IOException if a request fails
     */
    GitHubPage<T> firstPage(
            final HttpClientExecutor executor,
            final JsonCodec codec,
            final PaginationConfiguration pagination,
            final HttpCall call,
            final GitHubPageRequest request)
            throws IOException {
        requireNonNull(request, "request");
        final GitHubPageRequest effective = effective(request);
        return ListWalks.start(
                executor,
                codec,
                pagination,
                call,
                GitHubPageRequestKind.of(request),
                GitHubListQueries.perPage(request).isPresent(),
                GitHubListQueries.queryOf(effective),
                shape,
                next(effective),
                this::page);
    }

    static <T> PageDecoder<T, GitHubPageDetail<T>> withoutDetail(final PageDecoder<T, Void> decoder) {
        return new PageDecoder<>() {
            @Override
            public PageBody<T, GitHubPageDetail<T>> decode(final HttpResponse response, final JsonCodec codec) {
                return dropDetail(decoder.decode(response, codec));
            }

            @Override
            public PageBody<T, GitHubPageDetail<T>> noContent(final HttpResponse response) {
                return dropDetail(decoder.noContent(response));
            }
        };
    }

    private GitHubPageRequest effective(final GitHubPageRequest request) {
        final boolean isStartIndexOnly = shape.allowedKinds().equals(Set.of(GitHubPageRequestKind.START_INDEX));
        return isStartIndexOnly && GitHubPageRequestKind.of(request) == GitHubPageRequestKind.NONE
                ? GitHubStartIndexRequest.first()
                : request;
    }

    private NextPage<PageBody<T, GitHubPageDetail<T>>> next(final GitHubPageRequest request) {
        if (request instanceof final GitHubStartIndexRequest first) {
            return byStartIndex(first);
        }
        final NextPage<PageBody<T, GitHubPageDetail<T>>> link = NextPages.link();
        return hasSearchCap ? NextPages.upTo(GitHubPage.SEARCH_RESULT_LIMIT, link) : link;
    }

    private static <T> NextPage<PageBody<T, GitHubPageDetail<T>>> byStartIndex(final GitHubStartIndexRequest first) {
        return read -> {
            final int received = read.body().items().size();
            final int current = first.startIndex() + read.itemsSeen() - received;
            return new GitHubStartIndexRequest(current, first.count())
                    .next(received, read.body().totalCount())
                    .map(following -> {
                        final Map<String, String> parameters = new LinkedHashMap<>();
                        GitHubListQueries.addQuery(following, parameters);
                        return Next.at(read.uriWith(parameters));
                    })
                    .orElseGet(() -> Next.end(START_INDEX_END));
        };
    }

    private GitHubPage<T> page(
            final PageBody<T, GitHubPageDetail<T>> body, final PageWalk<GitHubPage<T>> walk, final int pageCount) {
        return switch (body.detail()) {
            case null -> GitHubPageAccess.list(body.items(), walk, pageCount, body.totalCount());
            case GitHubPageDetail.Tasks<T>(final GitHubTaskCounts taskCounts) ->
                GitHubPageAccess.tasks(body.items(), walk, pageCount, body.totalCount(), taskCounts);
            case GitHubPageDetail.Search<T>(final GitHubSearchEnvelope<T> envelope) ->
                GitHubPageAccess.search(envelope, walk, pageCount);
        };
    }

    // S4276: a body may omit total_count, so the extractor returns null; ToIntFunction cannot express that.
    @SuppressWarnings("java:S4276")
    private static <T, W> GitHubListSpec<T> wrappedOf(
            final Set<GitHubPageRequestKind> allowedKinds,
            final JsonType<W> wrapperType,
            final Function<W, @Nullable List<T>> items,
            final @Nullable Function<W, @Nullable Integer> totalCount) {
        requireNonNull(items, "items");
        return of(allowedKinds, withoutDetail(PageDecoders.wrapped(wrapperType, items, totalCount)), false);
    }

    private static <T> GitHubListSpec<T> of(
            final Set<GitHubPageRequestKind> allowedKinds,
            final PageDecoder<T, GitHubPageDetail<T>> decoder,
            final boolean hasSearchCap) {
        return new GitHubListSpec<>(
                ListShape.of(GitHubPageRequestKind.NONE, allowedKinds, decoder, PaginationConfiguration.MAX_PER_PAGE),
                hasSearchCap);
    }

    private static <T> PageBody<T, GitHubPageDetail<T>> searchBody(final GitHubSearchEnvelope<T> envelope) {
        return new PageBody<>(envelope.items(), envelope.totalCount(), new GitHubPageDetail.Search<>(envelope));
    }

    private static <T> PageBody<T, GitHubPageDetail<T>> dropDetail(final PageBody<T, Void> body) {
        return new PageBody<>(body.items(), body.totalCount(), null);
    }
}
