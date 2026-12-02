package io.github.piotr_janczukowicz.github.client.pagination;

import static io.github.piotr_janczukowicz.util.ValidationUtils.requireNonNull;

import io.github.piotr_janczukowicz.github.pagination.GitHubPage;
import io.github.piotr_janczukowicz.github.pagination.GitHubPageNumberRequest;
import io.github.piotr_janczukowicz.github.pagination.GitHubPageRequest;
import io.github.piotr_janczukowicz.github.pagination.GitHubPageRequestKind;
import io.github.piotr_janczukowicz.github.pagination.GitHubPageRequestKindValidators;
import io.github.piotr_janczukowicz.github.pagination.GitHubPageWalk;
import io.github.piotr_janczukowicz.github.pagination.GitHubSearchEnvelope;
import io.github.piotr_janczukowicz.github.pagination.GitHubStartIndexRequest;
import io.github.piotr_janczukowicz.github.pagination.GitHubTaskCounts;
import io.github.piotr_janczukowicz.http.HttpHeaderNames;
import io.github.piotr_janczukowicz.http.HttpHeaders;
import io.github.piotr_janczukowicz.http.HttpResponse;
import io.github.piotr_janczukowicz.http.HttpStatus;
import io.github.piotr_janczukowicz.http.client.HttpCall;
import io.github.piotr_janczukowicz.http.client.HttpClientExecutor;
import io.github.piotr_janczukowicz.http.client.HttpOriginViolationException;
import io.github.piotr_janczukowicz.http.uri.HttpUris;
import io.github.piotr_janczukowicz.json.JsonCodec;
import io.github.piotr_janczukowicz.pagination.LinkHeader;
import io.github.piotr_janczukowicz.pagination.PageLinks;
import io.github.piotr_janczukowicz.pagination.PageWalkGuard;
import io.github.piotr_janczukowicz.pagination.PaginationConfiguration;
import io.github.piotr_janczukowicz.pagination.PaginationException;
import io.github.piotr_janczukowicz.pagination.PaginationLimitExceededException;
import java.io.IOException;
import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Starts a list or search page walk over an {@link HttpClientExecutor}.
 *
 * <p>{@link GitHubListSpec} describes the list endpoint. Search uses {@link #startSearch}. Both construct the same
 * session: the {@code Link} header's {@code rel="next"} is the only source of the next page, as GitHub documents. A
 * response without a {@code Link} header, or with one that has no {@code rel="next"}, ends the walk. The one exception
 * is a walk started with a {@link GitHubStartIndexRequest}: its next index is derived from the body (items received and
 * the wrapper total), and no {@code Link} header is read. Allowed pagination kinds are enforced here (and in
 * {@link io.github.piotr_janczukowicz.github.client.GitHubCaller#pageParameters} for one-shot binds).
 *
 * <p>A list endpoint that answers HTTP 204 No Content (GitHub does this instead of an empty array when there is no
 * data) yields an empty page with a {@code null} total count; the body is not decoded and its {@code Link} header, if
 * any, is still read. A 200 with an empty body is not a 204 and still fails. Search walks do not special-case 204.
 *
 * <p>Search walks stop at the hard 1k cap: the items actually received, plus the starting page offset when
 * {@code per_page} is sent. {@code total_count} is not consulted, so a drifting count never hides a {@code next} link.
 *
 * <p>When {@link PaginationConfiguration#maxPages()} pages were read and another page is still available, loading the
 * next one fails with {@link PaginationLimitExceededException}; it never silently stops early. A relative {@code Link}
 * target is resolved against the URI of the request that returned the header (RFC 8288) and still passes the client's
 * origin guard. The walk is confined to one thread; see {@link GitHubPage}.
 */
public final class GitHubPagers {

    private static final String HOST_HINT = "; the Link host differs from the base URI host: configure the client with"
            + " the instance's configured hostname";

    private static final Logger LOG = LoggerFactory.getLogger(GitHubPagers.class);

    private static final String STALE_MESSAGE =
            "GitHubPage.next()/all()/stream()/pages()/forEachPage() may only be called on the latest page of this walk";

    private GitHubPagers() {
        throw new UnsupportedOperationException("Utility class");
    }

    /**
     * Fetches the first HTTP page of a list endpoint described by {@code spec}.
     *
     * @param executor HTTP executor, normally the GitHub client
     * @param json decodes the body of each page
     * @param pagination page size and page-follow limits
     * @param target path, endpoint-specific filters, and headers merged last
     * @param request pagination token
     * @param spec list decode, kinds, and {@code per_page} bind
     * @param <T> item type
     * @return first decoded page
     * @throws IOException if the transport fails
     * @throws NullPointerException if any argument is {@code null}
     * @throws IllegalArgumentException if the kind of {@code request} is not in {@code spec}'s allowed kinds, or an
     *     explicit {@code per_page} exceeds the endpoint maximum, or the query already holds a parameter that
     *     {@code request} sets
     */
    public static <T> GitHubPage<T> start(
            final HttpClientExecutor executor,
            final JsonCodec json,
            final PaginationConfiguration pagination,
            final GitHubPageTarget target,
            final GitHubPageRequest request,
            final GitHubListSpec<T> spec)
            throws IOException {
        requireNonNull(executor, "executor");
        requireNonNull(json, "json");
        requireNonNull(pagination, "pagination");
        requireNonNull(target, "target");
        requireNonNull(request, "request");
        requireNonNull(spec, "spec");
        spec.requireSupported(request);
        final GitHubListSpec.SearchDecoder<T> searchDecoder = spec.searchDecoder();
        if (searchDecoder != null) {
            return startSearch(executor, pagination, target, request, response -> searchDecoder.decode(response, json));
        }
        final GitHubListSpec.Decoder<T> decoder = spec.decoder();
        final Paging paging = new Paging(spec.isPerPageSent(), spec.maxPerPage());
        final Shape<T> shape = new Shape<>(
                response -> {
                    if (response.statusCode() == HttpStatus.NO_CONTENT.code()) {
                        return new ListPage<>(List.of(), null, null);
                    }
                    final GitHubPageBody<T> body = decoder.decode(response, json);
                    return new ListPage<>(body.items(), body.totalCount(), body.taskCounts());
                },
                false);
        final GitHubPageRequest effective =
                isStartIndexOnly(spec) && GitHubPageRequestKind.of(request) == GitHubPageRequestKind.NONE
                        ? GitHubStartIndexRequest.first()
                        : request;
        return new Session<>(executor, pagination, target, effective, paging, shape).fetchFirst();
    }

    /**
     * Fetches the first HTTP page of a search endpoint. Following pages and the result cap follow the class
     * description.
     *
     * @param executor HTTP executor, normally the GitHub client
     * @param pagination page size and page-follow limits
     * @param target search path, endpoint-specific filters, and headers merged last
     * @param request pagination token
     * @param decoder maps one search HTTP response to an envelope
     * @param <T> item type
     * @return first decoded page
     * @throws IOException if the transport fails
     * @throws NullPointerException if any argument is {@code null}
     * @throws IllegalArgumentException if {@code request} is not a page-number or no-pagination token, or the query
     *     already holds a parameter that {@code request} sets
     */
    public static <T> GitHubPage<T> startSearch(
            final HttpClientExecutor executor,
            final PaginationConfiguration pagination,
            final GitHubPageTarget target,
            final GitHubPageRequest request,
            final GitHubSearchPageDecoder<T> decoder)
            throws IOException {
        requireNonNull(executor, "executor");
        requireNonNull(pagination, "pagination");
        requireNonNull(target, "target");
        requireNonNull(request, "request");
        requireNonNull(decoder, "decoder");
        GitHubListSpec.requireSupported(request, GitHubPageRequestKindValidators.PAGE);
        final Paging paging = new Paging(true, PaginationConfiguration.MAX_PER_PAGE);
        final Shape<T> shape =
                new Shape<>(response -> new SearchPage<>(requireNonNull(decoder.decode(response), "envelope")), true);
        return new Session<>(executor, pagination, target, request, paging, shape).fetchFirst();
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
    public static HttpCall withPageParameters(
            final HttpCall call,
            final GitHubPageRequest request,
            final Set<GitHubPageRequestKind> kinds,
            final PaginationConfiguration pagination) {
        requireNonNull(call, "call");
        GitHubListSpec.requireSupported(request, kinds);
        final int perPage = GitHubPageQueries.boundPerPage(request, pagination, PaginationConfiguration.MAX_PER_PAGE);
        return call.withQueryValues(GitHubPageQueries.queryValues(request, call.query(), perPage, true));
    }

    static boolean isSearchCapReached(final int initialPage, final int perPage, final int resultsSeen) {
        return (long) (initialPage - 1) * perPage + resultsSeen >= GitHubPage.SEARCH_RESULT_LIMIT;
    }

    private static boolean isStartIndexOnly(final GitHubListSpec<?> spec) {
        return spec.allowedKinds().equals(GitHubPageRequestKindValidators.START_INDEX);
    }

    private record Paging(boolean isPerPageSent, int maxPerPage) {}

    private sealed interface DecodedPage<T> permits ListPage, SearchPage {

        List<T> items();

        GitHubPage<T> toPage(GitHubPageWalk<T> walk, int pageCount);
    }

    private record ListPage<T>(
            List<T> items,
            @Nullable Integer totalCount,
            @Nullable GitHubTaskCounts taskCounts) implements DecodedPage<T> {

        @Override
        public GitHubPage<T> toPage(final GitHubPageWalk<T> walk, final int pageCount) {
            if (taskCounts != null) {
                return new GitHubPage<>(items, walk, pageCount, totalCount, taskCounts);
            }
            return new GitHubPage<>(items, walk, pageCount, totalCount);
        }
    }

    private record SearchPage<T>(GitHubSearchEnvelope<T> envelope) implements DecodedPage<T> {

        @Override
        public List<T> items() {
            return envelope.items();
        }

        @Override
        public GitHubPage<T> toPage(final GitHubPageWalk<T> walk, final int pageCount) {
            return new GitHubPage<>(envelope, walk, pageCount);
        }
    }

    private record Shape<T>(Function<HttpResponse, DecodedPage<T>> decode, boolean hasSearchCap) {

        private Shape {
            requireNonNull(decode, "decode");
        }
    }

    private record Walk<T>(Session<T> session) implements GitHubPageWalk<T> {

        @Override
        public Optional<GitHubPage<T>> loadNext(final GitHubPage<T> current) throws IOException {
            return session.advanceFrom(current);
        }

        @Override
        public void requireLatest(final GitHubPage<T> page) {
            session.requireLatest(page.pageCount());
        }
    }

    private static final class Session<T> {

        private final HttpClientExecutor http;
        private final HttpHeaders overlayHeaders;
        private final String path;
        private final Map<String, List<String>> baseQuery;
        private final boolean isPerPageSent;
        private final int perPage;
        private final int initialPage;
        private final Shape<T> shape;
        private final PageWalkGuard guard;
        private final GitHubPageRequest firstRequest;
        private URI currentUri;
        private int latestPageCount;
        private int resultsSeen;
        private @Nullable String linkHeader;
        private @Nullable GitHubStartIndexRequest latestStartIndex;

        private Session(
                final HttpClientExecutor executor,
                final PaginationConfiguration pagination,
                final GitHubPageTarget target,
                final GitHubPageRequest request,
                final Paging paging,
                final Shape<T> shape) {
            this.http = executor;
            this.overlayHeaders = target.overlayHeaders();
            this.path = target.path();
            this.baseQuery = HttpUris.unmodifiableQueryValues(target.query());
            this.isPerPageSent = paging.isPerPageSent();
            this.perPage = GitHubPageQueries.boundPerPage(request, pagination, paging.maxPerPage());
            this.initialPage = pageNumber(request);
            this.firstRequest = request;
            this.latestStartIndex = startIndexOf(request);
            this.currentUri = HttpUris.resolveApiPath(http.baseUri(), path, Map.of());
            this.guard = new PageWalkGuard(
                    pagination.maxPages(),
                    HttpUris.resolveApiPath(
                            http.baseUri(),
                            path,
                            GitHubPageQueries.queryValues(request, this.baseQuery, perPage, isPerPageSent)));
            this.shape = shape;
        }

        private static @Nullable GitHubStartIndexRequest startIndexOf(final GitHubPageRequest request) {
            return request instanceof final GitHubStartIndexRequest start ? start : null;
        }

        private static int pageNumber(final GitHubPageRequest request) {
            return request instanceof final GitHubPageNumberRequest pageRequest ? pageRequest.page() : 1;
        }

        private GitHubPage<T> fetchFirst() throws IOException {
            return toPage(
                    http.execute(HttpCall.get(path)
                            .withQueryValues(
                                    GitHubPageQueries.queryValues(firstRequest, baseQuery, perPage, isPerPageSent))
                            .withHeaders(overlayHeaders)),
                    1);
        }

        private Optional<GitHubPage<T>> advanceFrom(final GitHubPage<T> current) throws IOException {
            final GitHubStartIndexRequest start = latestStartIndex;
            if (start != null) {
                return advanceByStartIndex(start, current);
            }
            final Optional<URI> advance = nextLink();
            if (advance.isEmpty()) {
                return Optional.empty();
            }
            return Optional.of(loadPage(advance.get(), current.pageCount()));
        }

        private Optional<GitHubPage<T>> advanceByStartIndex(
                final GitHubStartIndexRequest start, final GitHubPage<T> current) throws IOException {
            final Optional<GitHubStartIndexRequest> following =
                    start.next(current.items().size(), current.totalCount());
            if (following.isEmpty()) {
                logEnd("the body shows no results beyond this page");
                return Optional.empty();
            }
            final GitHubPage<T> page = loadPage(startIndexLink(following.get()), current.pageCount());
            latestStartIndex = following.get();
            return Optional.of(page);
        }

        private GitHubPage<T> loadPage(final URI link, final int pageCount) throws IOException {
            guard.requireNext(link, pageCount);
            LOG.atDebug()
                    .setMessage("Loading page {} of {}: {}")
                    .addArgument(pageCount + 1)
                    .addArgument(path)
                    .addArgument(() -> HttpUris.describeSafe(link))
                    .log();
            final GitHubPage<T> page = toPage(execute(link), pageCount + 1);
            guard.markFollowed(link);
            currentUri = link;
            return page;
        }

        private URI startIndexLink(final GitHubStartIndexRequest following) {
            final Map<String, List<String>> query =
                    GitHubPageQueries.queryValues(following, baseQuery, perPage, isPerPageSent);
            return HttpUris.resolveApiPath(http.baseUri(), path, query);
        }

        private HttpResponse execute(final URI link) throws IOException {
            try {
                return http.execute(HttpCall.get(link).withHeaders(overlayHeaders));
            } catch (final HttpOriginViolationException ex) {
                // The origin guard refused the server-supplied Link target.
                throw new PaginationException(outsideBaseMessage(link), ex);
            }
        }

        private String outsideBaseMessage(final URI link) {
            final String message = "Link rel=\"next\" is outside the API base URI: " + HttpUris.describeSafe(link);
            return PageLinks.differsOnlyByOrigin(http.baseUri(), link) ? message + HOST_HINT : message;
        }

        private Optional<URI> nextLink() {
            if (shape.hasSearchCap() && isSearchCapReached(initialPage, perPage, resultsSeen)) {
                logEnd("the search result cap is reached");
                return Optional.empty();
            }
            if (linkHeader == null) {
                logEnd("there is no Link header");
                return Optional.empty();
            }
            final Optional<URI> next = parseNext(linkHeader).map(link -> PageLinks.absolute(currentUri, link));
            if (next.isEmpty()) {
                logEnd("the Link header has no rel=\"next\"");
            }
            return next;
        }

        private static Optional<URI> parseNext(final String header) {
            return LinkHeader.parse(header).next();
        }

        private void logEnd(final String reason) {
            LOG.atDebug()
                    .setMessage("No page after page {} of {}: {}")
                    .addArgument(latestPageCount)
                    .addArgument(path)
                    .addArgument(reason)
                    .log();
        }

        private void requireLatest(final int pageCount) {
            if (pageCount != latestPageCount) {
                throw new IllegalStateException(STALE_MESSAGE);
            }
        }

        private GitHubPage<T> toPage(final HttpResponse response, final int pageCount) {
            final DecodedPage<T> decoded = shape.decode().apply(response);
            final List<T> items = requireNonNull(decoded.items(), "items");
            linkHeader = response.header(HttpHeaderNames.LINK).orElse(null);
            latestPageCount = pageCount;
            resultsSeen += items.size();
            return decoded.toPage(new Walk<>(this), pageCount);
        }
    }
}
