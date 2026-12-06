package io.github.piotr_janczukowicz.github.client.internal;

import static io.github.piotr_janczukowicz.util.ValidationUtils.requireNonNull;

import io.github.piotr_janczukowicz.github.GitHubHeaders;
import io.github.piotr_janczukowicz.github.client.exception.GitHubRateLimitException;
import io.github.piotr_janczukowicz.http.HttpMethod;
import io.github.piotr_janczukowicz.http.HttpRequest;
import io.github.piotr_janczukowicz.http.HttpResponse;
import io.github.piotr_janczukowicz.http.client.internal.RateLimitHeaders;
import io.github.piotr_janczukowicz.http.transport.RateLimitDetector;
import io.github.piotr_janczukowicz.http.transport.RateLimitSignal;
import io.github.piotr_janczukowicz.http.uri.HttpUris;
import java.net.URI;
import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * Lets the generic retry layer wait out GitHub rate limits. The classification is that of
 * {@link io.github.piotr_janczukowicz.github.client.exception.GitHubRateLimitException}: a 429, or a 403 whose error
 * message names a secondary limit, whose {@code X-RateLimit-Remaining} is {@code 0}, or that has a positive
 * {@code Retry-After} with {@code X-RateLimit-*} headers; a 403 that is only a permission error, or only has a
 * {@code Retry-After} from a proxy, is left alone.
 *
 * <p>What the signal asks for follows GitHub's documentation. A primary limit carries both its reset instant and its
 * {@code Retry-After} (if any), and the retry layer waits for the later one. A secondary limit carries
 * {@code Retry-After} if there is one, else the reset instant if {@code X-RateLimit-Remaining} is {@code 0}, else
 * nothing, which makes the retry layer wait at least a minute and longer for each repetition.
 *
 * <p><strong>GraphQL.</strong> The GraphQL endpoint answers a rate limit with a 200 whose body carries the error, so
 * {@link #detect(HttpResponse, HttpRequest, Clock)} also reads a 200 answer to a request of the {@code graphql} bucket,
 * if its body is at most 8 KiB of JSON with an {@code errors} list. An error of type {@code RATE_LIMITED} (or with that
 * {@code extensions.code}) is a primary limit when {@code X-RateLimit-Remaining} is {@code 0}, bound to the
 * {@code graphql} bucket; an error whose message names a secondary limit is a secondary one. A successful query that
 * spent the last point is not a limit here: {@link #detectSpent(HttpResponse, HttpRequest, Clock)} reports it. Without
 * a request, {@link #detect(HttpResponse, Clock)} cannot tell a GraphQL answer from any other 200 and reports only a
 * 429 or a 403.
 *
 * <p><strong>Buckets.</strong> A primary limit is bound to one bucket, and a secondary limit to all of them (it covers
 * concurrency, request points, CPU time and content creation of the whole account). The bucket of a primary limit is
 * the {@code X-RateLimit-Resource} that GitHub names, when that name is one of the bucket names listed below;
 * otherwise, when the header is missing or names a resource this detector does not know, it is
 * {@link #bucketOf(HttpRequest)} of the request. So an exhausted {@code search} quota does not hold back {@code core}
 * requests, and a mismatch between the header and the path blocks the header's name, and the path's name too when the
 * header's name is unknown. Without a request ({@link #detect(HttpResponse, Clock)}), a primary limit names only a
 * known header resource and otherwise applies to every bucket.
 *
 * <p>{@link #bucketOf(HttpRequest)} maps a request to the resource that GitHub counts it against. The names are
 * {@code core}, {@code search}, {@code code_search} ({@code /search/code}), {@code graphql}, {@code rate_limit}
 * ({@code /rate_limit}, which GitHub does not count against any quota) and the families of the documented resources:
 * {@code code_scanning_upload} ({@code POST /repos/{owner}/{repo}/code-scanning/sarifs}), {@code code_scanning_autofix}
 * ({@code /repos/{owner}/{repo}/code-scanning/alerts/{number}/autofix}), {@code dependency_snapshots} ({@code POST
 * /repos/{owner}/{repo}/dependency-graph/snapshots}), {@code dependency_sbom}
 * ({@code /repos/{owner}/{repo}/dependency-graph/sbom}), {@code actions_runner_registration}
 * ({@code .../actions/runners/ registration-token} and {@code .../remove-token} under a repository, organization or
 * enterprise), {@code scim} ({@code /scim/v2/...}), {@code integration_manifest} ({@code POST
 * /app-manifests/{code}/conversions}), {@code source_import} ({@code /repos/{owner}/{repo}/import...}) and
 * {@code audit_log} ({@code /orgs/{org}/audit-log} and {@code /enterprises/{enterprise}/audit-log}). Other requests are
 * {@code core}. The path of the base URI (such as {@code /api/v3} of a GitHub Enterprise Server host, or the prefix of
 * a gateway) is ignored; the GraphQL endpoint is the exact path of {@link GitHubApiBase#graphqlUri()}.
 *
 * <p><strong>Proactive block.</strong> A response that was not rejected can still spend the quota: a 2xx or 3xx (a
 * {@code 304} included) with {@code X-RateLimit-Remaining: 0} and a reset instant in the future. That is reported by
 * {@link #detectSpent(HttpResponse, HttpRequest, Clock)} with the reset as its instant and no {@code Retry-After}, so
 * that the retry layer holds back the bucket until the reset, as it does after a rejection, and the response itself is
 * returned unchanged.
 */
final class GitHubRateLimitDetector implements RateLimitDetector {

    private static final String RESPONSE_PARAMETER = "response";
    private static final String REQUEST_PARAMETER = "request";
    private static final String CLOCK_PARAMETER = "clock";
    private static final String CORE = "core";
    private static final String SEARCH = "search";
    private static final String CODE_SEARCH = "code_search";
    private static final String GRAPHQL = "graphql";
    private static final String RATE_LIMIT = "rate_limit";
    private static final String CODE_SCANNING_UPLOAD = "code_scanning_upload";
    private static final String CODE_SCANNING_AUTOFIX = "code_scanning_autofix";
    private static final String DEPENDENCY_SNAPSHOTS = "dependency_snapshots";
    private static final String DEPENDENCY_SBOM = "dependency_sbom";
    private static final String ACTIONS_RUNNER_REGISTRATION = "actions_runner_registration";
    private static final String SCIM = "scim";
    private static final String INTEGRATION_MANIFEST = "integration_manifest";
    private static final String SOURCE_IMPORT = "source_import";
    private static final String AUDIT_LOG = "audit_log";

    static final Set<String> BUCKETS = Set.of(
            CORE,
            SEARCH,
            CODE_SEARCH,
            GRAPHQL,
            RATE_LIMIT,
            CODE_SCANNING_UPLOAD,
            CODE_SCANNING_AUTOFIX,
            DEPENDENCY_SNAPSHOTS,
            DEPENDENCY_SBOM,
            ACTIONS_RUNNER_REGISTRATION,
            SCIM,
            INTEGRATION_MANIFEST,
            SOURCE_IMPORT,
            AUDIT_LOG);

    private static final List<Family> FAMILIES = List.of(
            family(CODE_SEARCH, null, Match.PREFIX, "/search/code"),
            family(SEARCH, null, Match.PREFIX, "/search"),
            family(RATE_LIMIT, null, Match.PREFIX, "/rate_limit"),
            family(CODE_SCANNING_UPLOAD, HttpMethod.POST, Match.EXACT, "/repos/*/*/code-scanning/sarifs"),
            family(CODE_SCANNING_AUTOFIX, null, Match.EXACT, "/repos/*/*/code-scanning/alerts/*/autofix"),
            family(DEPENDENCY_SNAPSHOTS, HttpMethod.POST, Match.EXACT, "/repos/*/*/dependency-graph/snapshots"),
            family(DEPENDENCY_SBOM, null, Match.EXACT, "/repos/*/*/dependency-graph/sbom"),
            family(ACTIONS_RUNNER_REGISTRATION, null, Match.SUFFIX, "/actions/runners/registration-token"),
            family(ACTIONS_RUNNER_REGISTRATION, null, Match.SUFFIX, "/actions/runners/remove-token"),
            family(SCIM, null, Match.PREFIX, "/scim/v2"),
            family(INTEGRATION_MANIFEST, HttpMethod.POST, Match.EXACT, "/app-manifests/*/conversions"),
            family(SOURCE_IMPORT, null, Match.PREFIX, "/repos/*/*/import"),
            family(AUDIT_LOG, null, Match.PREFIX, "/orgs/*/audit-log"),
            family(AUDIT_LOG, null, Match.PREFIX, "/enterprises/*/audit-log"));

    private static final String WILDCARD = "*";

    private final String basePath;
    private final String graphqlPath;

    /**
     * Creates the detector of a client.
     *
     * @param baseUri the API base URI of the client; request paths are matched below its path, and the GraphQL endpoint
     *     is the one {@link GitHubApiBase#graphqlUri()} names
     * @throws NullPointerException if {@code baseUri} is {@code null}
     */
    GitHubRateLimitDetector(final URI baseUri) {
        final GitHubApiBase base = GitHubApiBase.of(requireNonNull(baseUri, "baseUri"));
        this.basePath = HttpUris.withTrailingSlash(baseUri, "baseUri").getRawPath();
        this.graphqlPath = base.graphqlUri().getRawPath();
    }

    @Override
    public Optional<RateLimitSignal> detect(final HttpResponse response, final Clock clock) {
        requireNonNull(response, RESPONSE_PARAMETER);
        requireNonNull(clock, CLOCK_PARAMETER);
        return signal(response, clock, null);
    }

    @Override
    public Optional<RateLimitSignal> detect(final HttpResponse response, final HttpRequest request, final Clock clock) {
        requireNonNull(response, RESPONSE_PARAMETER);
        requireNonNull(request, REQUEST_PARAMETER);
        requireNonNull(clock, CLOCK_PARAMETER);
        return signal(response, clock, request);
    }

    @Override
    public Optional<RateLimitSignal> detectSpent(
            final HttpResponse response, final HttpRequest request, final Clock clock) {
        requireNonNull(response, RESPONSE_PARAMETER);
        requireNonNull(request, REQUEST_PARAMETER);
        requireNonNull(clock, CLOCK_PARAMETER);
        return RateLimitHeaders.spentReset(
                        response, clock, GitHubHeaders.RATE_LIMIT_REMAINING, GitHubHeaders.RATE_LIMIT_RESET)
                .map(resetAt -> new RateLimitSignal(null, resetAt, primaryBucket(response, request)));
    }

    @Override
    public String bucketOf(final HttpRequest request) {
        requireNonNull(request, REQUEST_PARAMETER);
        return pathBucket(request);
    }

    private Optional<GitHubRateLimitInfo> graphQlLimit(
            final HttpResponse response, final HttpRequest request, final Clock clock) {
        if (!GRAPHQL.equals(pathBucket(request))) {
            return Optional.empty();
        }
        return GitHubRateLimitInfo.fromGraphQl(response, clock);
    }

    private Optional<RateLimitSignal> signal(
            final HttpResponse response, final Clock clock, final @Nullable HttpRequest request) {
        final Optional<GitHubRateLimitInfo> info = GitHubRateLimitInfo.from(response, clock);
        final Optional<GitHubRateLimitInfo> limit =
                request == null ? info : info.or(() -> graphQlLimit(response, request, clock));
        return limit.map(found -> {
            if (found.kind() == GitHubRateLimitException.Kind.PRIMARY) {
                return new RateLimitSignal(
                        found.retryAfter(), found.resetAt(), resourceBucket(found.resource(), request));
            }
            final boolean isSpent = Integer.valueOf(0).equals(found.remaining());
            return new RateLimitSignal(
                    found.retryAfter(), found.retryAfter() == null && isSpent ? found.resetAt() : null, null);
        });
    }

    private String primaryBucket(final HttpResponse response, final HttpRequest request) {
        return response.header(GitHubHeaders.RATE_LIMIT_RESOURCE)
                .map(String::trim)
                .filter(BUCKETS::contains)
                .orElseGet(() -> pathBucket(request));
    }

    private @Nullable String resourceBucket(final @Nullable String resource, final @Nullable HttpRequest request) {
        if (resource != null && BUCKETS.contains(resource)) {
            return resource;
        }
        return request == null ? null : pathBucket(request);
    }

    private String pathBucket(final HttpRequest request) {
        final String path = request.encodedPath();
        if (path.equals(graphqlPath)) {
            return GRAPHQL;
        }
        final List<String> segments = segmentsOf(belowBase(path));
        for (final Family family : FAMILIES) {
            if (family.isMatching(segments, request.method())) {
                return family.bucket();
            }
        }
        return CORE;
    }

    // The path relative to the base path, rooted; a path outside the base is matched as it is.
    private String belowBase(final String path) {
        return path.startsWith(basePath) ? "/" + path.substring(basePath.length()) : path;
    }

    // The segments below the leading slash, so that a suffix pattern does not start with an empty segment.
    private static List<String> segmentsOf(final String path) {
        final String rooted = path.startsWith("/") ? path.substring(1) : path;
        return List.of(rooted.split("/"));
    }

    private static Family family(
            final String bucket, final @Nullable HttpMethod method, final Match match, final String pattern) {
        return new Family(bucket, method, match, segmentsOf(pattern));
    }

    /**
     * A documented resource family: the requests whose method (any when {@code null}) and path segments match
     * {@code pattern}, where a {@value #WILDCARD} segment matches any one segment.
     */
    private record Family(String bucket, @Nullable HttpMethod method, Match match, List<String> pattern) {

        boolean isMatching(final List<String> segments, final HttpMethod requestMethod) {
            if ((method != null && method != requestMethod) || segments.size() < pattern.size()) {
                return false;
            }
            return switch (match) {
                case EXACT -> segments.size() == pattern.size() && isAlignedAt(segments, 0);
                case PREFIX -> isAlignedAt(segments, 0);
                case SUFFIX -> isAlignedAt(segments, segments.size() - pattern.size());
            };
        }

        private boolean isAlignedAt(final List<String> segments, final int start) {
            for (int index = 0; index < pattern.size(); index++) {
                final String expected = pattern.get(index);
                if (!WILDCARD.equals(expected) && !expected.equals(segments.get(start + index))) {
                    return false;
                }
            }
            return true;
        }
    }

    private enum Match {
        EXACT,
        PREFIX,
        SUFFIX
    }
}
