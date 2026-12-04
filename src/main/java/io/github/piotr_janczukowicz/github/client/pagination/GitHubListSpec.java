package io.github.piotr_janczukowicz.github.client.pagination;

import static io.github.piotr_janczukowicz.util.ValidationUtils.requireNonNull;

import io.github.piotr_janczukowicz.github.pagination.GitHubIssueSearchType;
import io.github.piotr_janczukowicz.github.pagination.GitHubLexicalFallbackReason;
import io.github.piotr_janczukowicz.github.pagination.GitHubNoneRequest;
import io.github.piotr_janczukowicz.github.pagination.GitHubPage;
import io.github.piotr_janczukowicz.github.pagination.GitHubPageNumberRequest;
import io.github.piotr_janczukowicz.github.pagination.GitHubPageRequest;
import io.github.piotr_janczukowicz.github.pagination.GitHubPageRequestKind;
import io.github.piotr_janczukowicz.github.pagination.GitHubSearchEnvelope;
import io.github.piotr_janczukowicz.github.pagination.GitHubStartIndexRequest;
import io.github.piotr_janczukowicz.github.pagination.GitHubTaskCounts;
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
import io.github.piotr_janczukowicz.pagination.internal.PageQuery;
import io.github.piotr_janczukowicz.pagination.internal.PageTarget;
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
        return of(allowedKinds, withoutDetail(PageDecoders.array(type)), PaginationConfiguration.MAX_PER_PAGE, false);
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
     * Wrapped object list: a JSON object that holds the items as one array and reports no count.
     *
     * @param allowedKinds accepted active pagination kinds
     * @param wrapperType JSON object type
     * @param items array extractor; {@code null} becomes an empty list
     * @param <T> item type
     * @param <W> wrapper type
     * @return spec
     * @throws NullPointerException if {@code allowedKinds}, {@code wrapperType}, or {@code items} is {@code null}
     */
    public static <T, W> GitHubListSpec<T> wrapped(
            final Set<GitHubPageRequestKind> allowedKinds,
            final JsonType<W> wrapperType,
            final Function<W, @Nullable List<T>> items) {
        return wrappedOf(allowedKinds, wrapperType, items, null, PaginationConfiguration.MAX_PER_PAGE);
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
        return wrappedOf(allowedKinds, JsonTypes.of(wrapperType), items, totalCount, maxPerPage);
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
        requireNonNull(wrapperType, "wrapperType");
        requireNonNull(items, "items");
        requireNonNull(taskCounts, "taskCounts");
        final PageDecoder<T, GitHubPageDetail<T>> decoder = (response, codec) -> {
            final W wrapper = codec.decode(response.requireBodyBytes(), wrapperType);
            final GitHubPageDetail<T> detail = new GitHubPageDetail.Tasks<>(taskCounts.apply(wrapper));
            return new PageBody<>(ListUtils.orEmpty(items.apply(wrapper)), null, detail);
        };
        return of(allowedKinds, decoder, PaginationConfiguration.MAX_PER_PAGE, false);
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
     * @param envelope maps the decoded body to the page envelope; it must not return {@code null}
     * @param <R> response body type
     * @param <T> item type
     * @return spec
     * @throws NullPointerException if an argument is {@code null}, or {@code envelope} returns {@code null}
     */
    public static <R, T> GitHubListSpec<T> search(
            final JsonType<R> type, final Function<R, GitHubSearchEnvelope<T>> envelope) {
        requireNonNull(type, "type");
        requireNonNull(envelope, "envelope");
        final PageDecoder<T, GitHubPageDetail<T>> decoder = (response, codec) -> {
            final R body = codec.decode(response.requireBodyBytes(), type);
            final GitHubSearchEnvelope<T> page = requireNonNull(envelope.apply(body), "envelope");
            return new PageBody<>(page.items(), page.totalCount(), new GitHubPageDetail.Search<>(page));
        };
        return of(Set.of(GitHubPageRequestKind.PAGE), decoder, PaginationConfiguration.MAX_PER_PAGE, true);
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
    public Set<GitHubPageRequestKind> allowedKinds() {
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
    public void requireSupported(final GitHubPageRequest request) {
        shape.requireSupported(
                GitHubPageRequestKind.of(requireNonNull(request, "request")),
                request.perPage().isPresent());
    }

    /**
     * Requests the first page of a list endpoint; the others are requested as they are asked for.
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
    public GitHubPage<T> firstPage(
            final HttpClientExecutor executor,
            final JsonCodec codec,
            final PaginationConfiguration pagination,
            final HttpCall call,
            final GitHubPageRequest request)
            throws IOException {
        requireNonNull(executor, "executor");
        requireNonNull(codec, "codec");
        requireNonNull(pagination, "pagination");
        final PageTarget target = PageTarget.of(call);
        requireSupported(request);
        final GitHubPageRequest effective = effective(request);
        return ListWalks.start(
                executor, codec, pagination, target, queryOf(effective), shape, next(effective), this::page);
    }

    /**
     * Adds the page parameters of a request to a call that is sent once, not as a walk.
     *
     * @param call the call
     * @param request the page to ask for
     * @param kinds the kinds of request the endpoint accepts besides one without parameters
     * @param pagination the page size of a request that names none
     * @return new call
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the endpoint does not accept this kind of request, the request names a page
     *     size above 100, or the query already holds a parameter that the request sets
     */
    public static HttpCall pageParameters(
            final HttpCall call,
            final GitHubPageRequest request,
            final Set<GitHubPageRequestKind> kinds,
            final PaginationConfiguration pagination) {
        ListShape.requireKind(
                GitHubPageRequestKind.of(requireNonNull(request, "request")), GitHubPageRequestKind.NONE, kinds);
        return ListWalks.withPageParameters(call, queryOf(request), pagination);
    }

    private GitHubPageRequest effective(final GitHubPageRequest request) {
        final boolean isStartIndexOnly = shape.allowedKinds().equals(Set.of(GitHubPageRequestKind.START_INDEX));
        return isStartIndexOnly && request instanceof GitHubNoneRequest ? GitHubStartIndexRequest.first() : request;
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
                        following.addQuery(parameters);
                        return Next.at(read.uriWith(parameters));
                    })
                    .orElseGet(() -> Next.end(START_INDEX_END));
        };
    }

    private GitHubPage<T> page(
            final PageBody<T, GitHubPageDetail<T>> body, final PageWalk<GitHubPage<T>> walk, final int pageCount) {
        return switch (body.detail()) {
            case null -> new GitHubPage<>(body.items(), walk, pageCount, body.totalCount());
            case GitHubPageDetail.Tasks<T> tasks ->
                new GitHubPage<>(body.items(), walk, pageCount, body.totalCount(), tasks.taskCounts());
            case GitHubPageDetail.Search<T> search -> new GitHubPage<>(search.envelope(), walk, pageCount);
        };
    }

    private static PageQuery queryOf(final GitHubPageRequest request) {
        final Map<String, String> parameters = new LinkedHashMap<>();
        request.addQuery(parameters);
        final int firstPage = request instanceof final GitHubPageNumberRequest number ? number.page() : 1;
        return new PageQuery(parameters, request.perPage(), request instanceof GitHubNoneRequest, firstPage);
    }

    // S4276: a body may omit total_count, so the extractor returns null; ToIntFunction cannot express that.
    @SuppressWarnings("java:S4276")
    private static <T, W> GitHubListSpec<T> wrappedOf(
            final Set<GitHubPageRequestKind> allowedKinds,
            final JsonType<W> wrapperType,
            final Function<W, @Nullable List<T>> items,
            final @Nullable Function<W, @Nullable Integer> totalCount,
            final int maxPerPage) {
        requireNonNull(items, "items");
        return of(allowedKinds, withoutDetail(PageDecoders.wrapped(wrapperType, items, totalCount)), maxPerPage, false);
    }

    private static <T> GitHubListSpec<T> of(
            final Set<GitHubPageRequestKind> allowedKinds,
            final PageDecoder<T, GitHubPageDetail<T>> decoder,
            final int maxPerPage,
            final boolean hasSearchCap) {
        return new GitHubListSpec<>(
                ListShape.of(GitHubPageRequestKind.NONE, allowedKinds, decoder, maxPerPage), hasSearchCap);
    }

    private static <T> PageDecoder<T, GitHubPageDetail<T>> withoutDetail(final PageDecoder<T, Void> decoder) {
        return (response, codec) -> {
            final PageBody<T, Void> body = decoder.decode(response, codec);
            return new PageBody<>(body.items(), body.totalCount(), null);
        };
    }
}
