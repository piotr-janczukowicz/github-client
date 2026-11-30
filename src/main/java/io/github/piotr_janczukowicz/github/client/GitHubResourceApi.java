package io.github.piotr_janczukowicz.github.client;

import static io.github.piotr_janczukowicz.util.ValidationUtils.requireNonNull;

import io.github.piotr_janczukowicz.github.pagination.GitHubPage;
import io.github.piotr_janczukowicz.github.pagination.GitHubPageRequest;
import io.github.piotr_janczukowicz.http.HttpHeaders;
import io.github.piotr_janczukowicz.http.client.HttpResourceApi;
import io.github.piotr_janczukowicz.json.JsonType;
import io.github.piotr_janczukowicz.uri.PathTemplate;
import java.io.IOException;
import java.util.List;
import java.util.Map;

/**
 * Shared helpers for GitHub REST resource APIs (calls and page lists). A call is built with the verb helpers of
 * {@link HttpResourceApi} and the {@code with...} methods of {@link io.github.piotr_janczukowicz.http.client.HttpCall},
 * and sent through {@link #caller}.
 *
 * <p>JSON encoding stays on {@code caller.json(call, value)}.
 *
 * <p>A resource API keeps no state besides its caller, so it is safe to share between threads when the client is.
 */
public abstract class GitHubResourceApi extends HttpResourceApi {

    private static final String PARAM_REQUEST = "request";

    protected final GitHubCaller caller;

    /**
     * Resource API that sends its calls through {@code caller}.
     *
     * @param caller executes and decodes the calls of this resource
     * @throws NullPointerException if {@code caller} is {@code null}
     */
    protected GitHubResourceApi(final GitHubCaller caller) {
        super(caller);
        this.caller = caller;
    }

    /**
     * Rejects the call before any request when the client is limited to a flavor that does not carry the operation, see
     * {@link GitHubClientConfiguration#flavor()}. Methods annotated with {@code @Flavors} call it first.
     *
     * @param operation id of the operation, named in the message
     * @param available flavors whose REST description carries the operation
     * @throws UnsupportedOperationException if a flavor is configured and is not in {@code available}
     */
    protected final void requireFlavor(final String operation, final GitHubFlavor... available) {
        caller.requireFlavor(operation, available);
    }

    /**
     * Rejects the call before any request when the client is a GitHub Enterprise Server client of a release outside
     * {@code since} to {@code until}, see {@link GitHubClientConfiguration#ghesVersion()}. Methods annotated with
     * {@code @GhesVersions} call it right after {@link #requireFlavor(String, GitHubFlavor...)}.
     *
     * @param operation id of the operation, named in the message
     * @param since first release that carries the operation, or empty for the oldest supported release
     * @param until last release that carries the operation, or empty for the newest supported release
     * @throws UnsupportedOperationException if a release is configured and is not in the range
     */
    protected final void requireGhesVersion(final String operation, final String since, final String until) {
        caller.requireGhesVersion(operation, since, until);
    }

    /**
     * First page of a numbered {@code page}/{@code per_page} list endpoint.
     *
     * <p>Accepts {@link io.github.piotr_janczukowicz.github.pagination.GitHubPageRequest#none()} and numbered
     * {@code page}/{@code per_page} tokens only.
     *
     * @param path API path template
     * @param query endpoint-specific filters
     * @param request pagination token
     * @param type list item type
     * @param values placeholder values in order
     * @param <T> item type
     * @return first HTTP page
     * @throws IOException if the transport fails
     * @throws NullPointerException if {@code path} or {@code request} is {@code null} or a value is {@code null}
     * @throws IllegalArgumentException if expansion fails or {@code request} is not a page or none variant
     */
    protected final <T> GitHubPage<T> list(
            final PathTemplate path,
            final Map<String, String> query,
            final GitHubPageRequest request,
            final JsonType<List<T>> type,
            final Object... values)
            throws IOException {
        return list(path, query, request, GitHubListSpec.pages(type), values);
    }

    /**
     * First page of a list endpoint described by {@code spec}.
     *
     * @param path API path template
     * @param query endpoint-specific filters
     * @param request pagination token
     * @param spec decode, kinds, and {@code per_page} bind
     * @param values placeholder values in order
     * @param <T> item type
     * @return first HTTP page
     * @throws IOException if the transport fails
     * @throws NullPointerException if {@code path}, {@code request}, or {@code spec} is {@code null} or a value is
     *     {@code null}
     * @throws IllegalArgumentException if expansion fails or {@code request} is not an allowed kind
     */
    protected final <T> GitHubPage<T> list(
            final PathTemplate path,
            final Map<String, String> query,
            final GitHubPageRequest request,
            final GitHubListSpec<T> spec,
            final Object... values)
            throws IOException {
        requireNonNull(path, "path");
        requireNonNull(request, PARAM_REQUEST);
        requireNonNull(spec, "spec");
        return caller.list(get(path, values).withQuery(query), request, spec);
    }

    /**
     * First page of a list endpoint with headers of its own.
     *
     * @param path API path template
     * @param query endpoint-specific filters
     * @param request pagination token
     * @param spec decode, kinds, and {@code per_page} bind
     * @param overlayHeaders per-request headers merged onto version headers
     * @param values placeholder values in order
     * @param <T> item type
     * @return first HTTP page
     * @throws IOException if the transport fails
     * @throws NullPointerException if {@code path}, {@code request}, {@code spec}, or {@code overlayHeaders} is
     *     {@code null} or a value is {@code null}
     * @throws IllegalArgumentException if expansion fails or {@code request} is not an allowed kind
     */
    protected final <T> GitHubPage<T> list(
            final PathTemplate path,
            final Map<String, String> query,
            final GitHubPageRequest request,
            final GitHubListSpec<T> spec,
            final HttpHeaders overlayHeaders,
            final Object... values)
            throws IOException {
        requireNonNull(path, "path");
        requireNonNull(request, PARAM_REQUEST);
        requireNonNull(spec, "spec");
        return caller.list(get(path, values).withQuery(query).withHeaders(overlayHeaders), request, spec);
    }

    /**
     * First page of a list endpoint with a multi-valued filter query.
     *
     * @param path API path template
     * @param query endpoint-specific filters
     * @param request pagination token
     * @param spec decode, kinds, and {@code per_page} bind
     * @param values placeholder values in order
     * @param <T> item type
     * @return first HTTP page
     * @throws IOException if the transport fails
     * @throws NullPointerException if {@code path}, {@code request}, or {@code spec} is {@code null} or a value is
     *     {@code null}
     * @throws IllegalArgumentException if expansion fails or {@code request} is not an allowed kind
     */
    protected final <T> GitHubPage<T> listValues(
            final PathTemplate path,
            final Map<String, List<String>> query,
            final GitHubPageRequest request,
            final GitHubListSpec<T> spec,
            final Object... values)
            throws IOException {
        requireNonNull(path, "path");
        requireNonNull(request, PARAM_REQUEST);
        requireNonNull(spec, "spec");
        return caller.list(get(path, values).withQueryValues(query), request, spec);
    }
}
