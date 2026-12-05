package io.github.piotr_janczukowicz.github.client.internal;

import static io.github.piotr_janczukowicz.util.ValidationUtils.requireNonNull;

import io.github.piotr_janczukowicz.http.HttpMethod;
import io.github.piotr_janczukowicz.http.client.HttpOriginGuard;
import io.github.piotr_janczukowicz.http.uri.ParsedUrl;
import java.net.URI;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * The origin guard of a GitHub client: it accepts what the base guard accepts under the API base, and additionally a
 * {@code POST} to the uploads of the same instance and to the GraphQL endpoint of the instance, which lie outside that
 * base.
 */
final class GitHubOriginGuard extends HttpOriginGuard {

    private static final String HTTPS = "https";

    private final GitHubApiBase apiBase;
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
        super(baseUri, Set.of(GitHubApiBase.of(baseUri).graphqlUri()));
        apiBase = GitHubApiBase.of(baseUri);
        this.uploadsUri = uploadsUri;
    }

    @Override
    public ParsedUrl requireTarget(final HttpMethod method, final URI uri, final @Nullable ParsedUrl parsed) {
        requireNonNull(method, "method");
        requireNonNull(uri, "uri");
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
        if (method == HttpMethod.POST && isUploadTarget(url)) {
            return url;
        }
        return super.requireTarget(method, url);
    }

    private boolean isUploadTarget(final ParsedUrl url) {
        return isUploadsOrigin(url) || isGhesApiUploadsPath(url) || isConfiguredUploads(url);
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

    private @Nullable String uploadsHost() {
        return apiBase.uploadsHost();
    }
}
