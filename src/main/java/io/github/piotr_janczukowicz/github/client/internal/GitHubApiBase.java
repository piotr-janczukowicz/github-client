package io.github.piotr_janczukowicz.github.client.internal;

import static io.github.piotr_janczukowicz.util.ValidationUtils.requireNonNull;

import io.github.piotr_janczukowicz.github.client.GitHubFlavor;
import io.github.piotr_janczukowicz.http.client.internal.HttpOriginGuard;
import io.github.piotr_janczukowicz.http.uri.HttpUris;
import java.net.URI;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * The shape of the API base URI of a client: github.com, GitHub Enterprise Cloud with data residency
 * ({@code api.SUBDOMAIN.ghe.com}) or a GitHub Enterprise Server API ({@code https://HOST/api/v3/}). The one place that
 * knows where the GraphQL endpoint, the uploads and the management console of such a host are.
 */
// S1075: these paths are fixed parts of GitHub Enterprise Server's API, not deployment settings; a host
// cannot serve them anywhere else, so a configurable parameter would only allow wrong values.
@SuppressWarnings("java:S1075")
public final class GitHubApiBase {

    public static final String GHES_API_PATH = "/api/v3/";
    public static final String MANAGE_PATH = "/manage/v1/";
    private static final String GHES_UPLOADS_PATH = "/api/uploads/";

    private static final String HTTPS = "https";
    private static final int HTTPS_PORT = 443;
    private static final String GRAPHQL_PATH = "/api/graphql";
    private static final String GITHUB_API_HOST = "api.github.com";
    private static final String GITHUB_UPLOADS_HOST = "uploads.github.com";
    private static final String DATA_RESIDENCY_API_PREFIX = "api.";
    private static final String DATA_RESIDENCY_SUFFIX = ".ghe.com";
    private static final String UPLOADS_HOST_PREFIX = "uploads.";

    private final URI uri;

    private GitHubApiBase(final URI uri) {
        this.uri = HttpUris.withTrailingSlash(requireNonNull(uri, "uri"), "baseUri");
    }

    /**
     * Creates the base of a client. A base URI without a trailing slash is read as if it had one.
     *
     * @param uri base URI of a client
     * @return the base
     * @throws NullPointerException if {@code uri} is {@code null}
     * @throws IllegalArgumentException if {@code uri} has no host that Java can parse
     */
    public static GitHubApiBase of(final URI uri) {
        return new GitHubApiBase(uri);
    }

    /**
     * The root that request paths resolve against: the base URI with a trailing slash.
     *
     * @return the API root
     */
    public URI apiUri() {
        return uri;
    }

    /**
     * Whether the base is the API of a GitHub Enterprise Server host, {@code https://HOST/api/v3/}: the only form whose
     * console and uploads this library knows.
     *
     * @return {@code true} for a GitHub Enterprise Server API base URI
     */
    public boolean isGhes() {
        return GHES_API_PATH.equals(uri.getPath());
    }

    /**
     * The URI of the GraphQL endpoint: {@code graphql} below the base, or {@code /api/graphql} on the port of the API
     * for a GitHub Enterprise Server host.
     *
     * @return the URI, with no trailing slash
     */
    public URI graphqlUri() {
        return isGhes() ? uri.resolve(GRAPHQL_PATH) : HttpUris.resolveApiPath(uri, "/graphql", Map.of());
    }

    /**
     * The flavor that the base implies: {@link GitHubFlavor#GHES} for a GitHub Enterprise Server API,
     * {@link GitHubFlavor#GHEC} for a data-residency host, otherwise {@link GitHubFlavor#CLOUD}. GitHub Enterprise
     * Cloud on github.com has the host of GitHub.com, so it is never inferred.
     *
     * @return the implied flavor
     */
    public GitHubFlavor impliedFlavor() {
        if (isGhes()) {
            return GitHubFlavor.GHES;
        }
        final String host = uri.getHost();
        final boolean isDataResidency = !GITHUB_API_HOST.equalsIgnoreCase(host) && uploadsHost() != null;
        return isDataResidency ? GitHubFlavor.GHEC : GitHubFlavor.CLOUD;
    }

    /**
     * The base that upload paths resolve against: {@code https://uploads.github.com/} for github.com,
     * {@code https://uploads.SUBDOMAIN.ghe.com/} for {@code api.SUBDOMAIN.ghe.com}, {@code https://HOST/api/uploads/}
     * on the port of the API for a GitHub Enterprise Server host. A github.com or data-residency base on a port other
     * than 443, or over plain {@code http}, is a proxy whose uploads origin is unknown.
     *
     * @return the uploads base URI, or empty if the base has no known uploads origin
     */
    Optional<URI> uploadsUri() {
        if (isGhes()) {
            return Optional.of(uri.resolve(GHES_UPLOADS_PATH));
        }
        if (!HTTPS.equalsIgnoreCase(uri.getScheme()) || port() != HTTPS_PORT) {
            return Optional.empty();
        }
        return Optional.ofNullable(uploadsHost()).map(host -> URI.create("https://" + host + "/"));
    }

    /**
     * The host that takes uploads of this API: {@code uploads.github.com} for github.com,
     * {@code uploads.SUBDOMAIN.ghe.com} for {@code api.SUBDOMAIN.ghe.com}.
     *
     * @return the uploads host, or {@code null} if the host has no separate uploads host
     */
    @Nullable String uploadsHost() {
        final String host = uri.getHost();
        if (GITHUB_API_HOST.equalsIgnoreCase(host)) {
            return GITHUB_UPLOADS_HOST;
        }
        final String lower = host.toLowerCase(Locale.ROOT);
        if (lower.startsWith(DATA_RESIDENCY_API_PREFIX)
                && lower.endsWith(DATA_RESIDENCY_SUFFIX)
                && lower.length() > DATA_RESIDENCY_API_PREFIX.length() + DATA_RESIDENCY_SUFFIX.length()) {
            return UPLOADS_HOST_PREFIX + host.substring(DATA_RESIDENCY_API_PREFIX.length());
        }
        return null;
    }

    /**
     * The guard of a client of this base: it accepts what lies under the base, and a {@code POST} to the GraphQL
     * endpoint and to the uploads of the instance, which lie outside the base.
     *
     * @param uploadsUri uploads base that replaces the one the base implies, or {@code null} for none; a {@code POST}
     *     is accepted below its path
     * @return the guard
     */
    HttpOriginGuard originGuard(final @Nullable URI uploadsUri) {
        final Set<URI> postBases = new LinkedHashSet<>();
        postBases.add(graphqlUri());
        uploadsUri().ifPresent(postBases::add);
        if (uploadsUri != null) {
            postBases.add(HttpUris.withTrailingSlash(uploadsUri, "uploadsUri"));
        }
        return new HttpOriginGuard(uri, postBases);
    }

    /**
     * The management console of a GitHub Enterprise Server host, {@code https://HOST/manage/v1/}, on the port of the
     * API.
     *
     * @return the console base URI, or empty if the base is not a GitHub Enterprise Server API
     */
    Optional<URI> consoleUri() {
        return isGhes() ? Optional.of(uri.resolve(MANAGE_PATH)) : Optional.empty();
    }

    private int port() {
        return uri.getPort() == -1 ? HTTPS_PORT : uri.getPort();
    }
}
