package io.github.piotr_janczukowicz.github.client.internal;

import static io.github.piotr_janczukowicz.util.ValidationUtils.requireNonNull;

import io.github.piotr_janczukowicz.http.HttpMethod;
import io.github.piotr_janczukowicz.http.client.HttpOriginGuard;
import io.github.piotr_janczukowicz.http.uri.ParsedUrl;
import java.net.URI;
import org.jspecify.annotations.Nullable;

/**
 * The origin guard of a GitHub client: it accepts what the base guard accepts under the API base, and additionally a
 * {@code POST} to the uploads of the same instance and to the GraphQL endpoint of a GitHub Enterprise Server host,
 * which lie outside that base.
 */
final class GitHubOriginGuard extends HttpOriginGuard {

    private static final String HTTPS = "https";

    private final GitHubApiBase apiBase;
    private final ParsedUrl graphql;
    private final @Nullable URI uploadsUri;

    GitHubOriginGuard(final URI baseUri) {
        this(baseUri, null);
    }

    /**
     * Guard of {@code baseUri} that also lets a POST reach {@code uploadsUri}.
     *
     * @param baseUri API base URI
     * @param uploadsUri uploads base that replaces the one {@code baseUri} implies, or {@code null} for none
     */
    GitHubOriginGuard(final URI baseUri, final @Nullable URI uploadsUri) {
        super(baseUri);
        apiBase = GitHubApiBase.of(baseUri);
        this.graphql = ParsedUrl.of(apiBase.graphqlUri());
        this.uploadsUri = uploadsUri;
    }

    @Override
    public ParsedUrl requireTarget(final HttpMethod method, final URI uri, final @Nullable ParsedUrl parsed) {
        requireNonNull(method, "method");
        requireNonNull(uri, "uri");
        if (parsed != null && !hasDotSegments(uri) && isGraphql(method, parsed)) {
            return parsed;
        }
        if (method == HttpMethod.POST
                && parsed != null
                && (isUploadsOrigin(parsed)
                        || (!hasDotSegments(uri) && (isGhesApiUploadsPath(parsed) || isConfiguredUploads(parsed))))) {
            return parsed;
        }
        return super.requireTarget(method, uri, parsed);
    }

    @Override
    public ParsedUrl requireTarget(final HttpMethod method, final ParsedUrl url) {
        requireNonNull(method, "method");
        requireNonNull(url, "url");
        if (isGraphql(method, url)) {
            return url;
        }
        if (method == HttpMethod.POST) {
            return allowUploadPost(url);
        }
        return requireApiTarget(url);
    }

    /**
     * Allows {@code url} as a POST target: an uploads origin, the {@code /api/uploads/} or {@code /api/graphql} path of
     * a GitHub Enterprise Server host, or an API target. {@code url} is already normalised, so a {@code .} or
     * {@code ..} segment, literal or percent-encoded, has been resolved and cannot lead out of the checked prefix; the
     * raw-URI overload checks dot segments itself.
     *
     * @param url absolute URL
     * @return {@code url}
     * @throws NullPointerException if {@code url} is {@code null}
     * @throws io.github.piotr_janczukowicz.http.client.HttpOriginViolationException if {@code url} is not an allowed
     *     target
     */
    ParsedUrl allowUploadPost(final ParsedUrl url) {
        requireNonNull(url, "url");
        if (isUploadsOrigin(url) || isGhesApiUploadsPath(url) || isConfiguredUploads(url)) {
            return url;
        }
        return requireApiTarget(url);
    }

    private boolean isUploadsOrigin(final ParsedUrl actual) {
        final String uploadsHost = uploadsHost();
        return uploadsHost != null
                && HTTPS.equalsIgnoreCase(scheme)
                && port == 443
                && scheme.equalsIgnoreCase(actual.scheme())
                && uploadsHost.equalsIgnoreCase(actual.host())
                && port == actual.port();
    }

    private boolean isConfiguredUploads(final ParsedUrl actual) {
        if (uploadsUri == null) {
            return false;
        }
        final ParsedUrl configured = ParsedUrl.of(uploadsUri);
        return configured.scheme().equalsIgnoreCase(actual.scheme())
                && configured.host().equalsIgnoreCase(actual.host())
                && configured.port() == actual.port()
                && actual.encodedPath().startsWith(configured.encodedPath());
    }

    private boolean isGhesApiUploadsPath(final ParsedUrl actual) {
        return !isOffOrigin(actual) && apiBase.isGhesUploadsPath(actual.encodedPath());
    }

    private boolean isGraphql(final HttpMethod method, final ParsedUrl url) {
        return method == HttpMethod.POST
                && !isOffOrigin(url)
                && graphql.encodedPath().equals(url.encodedPath());
    }

    private @Nullable String uploadsHost() {
        return apiBase.uploadsHost();
    }
}
