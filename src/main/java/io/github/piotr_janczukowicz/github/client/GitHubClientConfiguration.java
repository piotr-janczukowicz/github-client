package io.github.piotr_janczukowicz.github.client;

import static io.github.piotr_janczukowicz.util.ValidationUtils.requireAtLeast;
import static io.github.piotr_janczukowicz.util.ValidationUtils.requireNonNull;

import io.github.piotr_janczukowicz.github.GitHubHeaders;
import io.github.piotr_janczukowicz.github.client.internal.GitHubApiBase;
import io.github.piotr_janczukowicz.github.client.ratelimit.GitHubRateLimitListener;
import io.github.piotr_janczukowicz.http.HttpHeaderNames;
import io.github.piotr_janczukowicz.http.HttpHeaders;
import io.github.piotr_janczukowicz.http.client.HttpCallObserver;
import io.github.piotr_janczukowicz.http.client.internal.ClientSettings;
import io.github.piotr_janczukowicz.http.client.internal.RateLimitSettings;
import io.github.piotr_janczukowicz.http.transport.ConditionalCacheConfiguration;
import io.github.piotr_janczukowicz.http.transport.HttpTransportConfiguration;
import io.github.piotr_janczukowicz.http.transport.RetryConfiguration;
import io.github.piotr_janczukowicz.http.uri.HttpUris;
import io.github.piotr_janczukowicz.pagination.PaginationConfiguration;
import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.function.UnaryOperator;
import org.jspecify.annotations.Nullable;

/**
 * Configuration of the GitHub stack that {@link GitHubClients} builds around the transport. The stack is always the
 * same: a conditional cache, then retry (which waits out GitHub's rate limits), then mutation pacing, then a limit on
 * concurrent requests, then the OkHttp transport. No setting turns one of these layers off; {@link Builder#build()}
 * rejects a retry configuration that would disable the handling of rate limits.
 *
 * <p>Defaults: one request in flight at a time, as GitHub's best practices recommend for serial requests; a conditional
 * cache of 64 responses, at most 1 MiB per body and 4 MiB of bodies in all; 60 seconds of waiting for a slot; and one
 * second between the starts of two mutations (POST, PATCH, PUT and DELETE requests, except read-only ones such as
 * GraphQL queries). The interval is at least the minimum of the client's flavor: one second, and zero for GitHub
 * Enterprise Server, whether the GHES flavor is set or follows from a {@code /api/v3/} base URI.
 *
 * <p>The concurrency limit and the slot wait are those of {@link #transport()},
 * {@link HttpTransportConfiguration#maxConcurrentRequests()} and {@link HttpTransportConfiguration#maxSlotWait()}.
 */
public final class GitHubClientConfiguration {

    /** The API root of github.com, the base URI of a configuration unless it names another. */
    public static final URI DEFAULT_BASE_URI = URI.create("https://api.github.com/");

    private static final List<String> CREDENTIAL_HEADERS = List.of(HttpHeaderNames.AUTHORIZATION);
    private static final String CREDENTIAL_HEADER_REASON =
            "the credentials come from the authentication provider, such as AuthenticationProviders.bearer";

    private final URI baseUri;
    private final HttpHeaders defaultHeaders;
    private final HttpTransportConfiguration transport;
    private final RetryConfiguration retry;
    private final Duration mutationInterval;
    private final ConditionalCacheConfiguration conditionalCache;
    private final @Nullable GitHubRateLimitListener rateLimitListener;
    private final @Nullable HttpCallObserver callObserver;
    private final boolean isInsecureHttpAllowed;
    private final @Nullable GitHubFlavor flavor;
    private final @Nullable GhesVersion ghesVersion;
    private final PaginationConfiguration pagination;
    private final @Nullable URI uploadsUri;

    @SuppressWarnings("PMD.LawOfDemeter")
    private GitHubClientConfiguration(final Builder builder, final URI baseUri, final @Nullable URI uploadsUri) {
        this.baseUri = baseUri;
        this.defaultHeaders = builder.defaultHeaders;
        this.transport = builder.transport;
        this.retry = builder.retry;
        this.mutationInterval = builder.mutationInterval;
        this.conditionalCache = builder.conditionalCache;
        this.rateLimitListener = builder.rateLimitListener;
        this.callObserver = builder.callObserver;
        this.isInsecureHttpAllowed = builder.isInsecureHttpAllowed;
        this.flavor = builder.flavor;
        this.ghesVersion = builder.ghesVersion;
        this.pagination = builder.pagination;
        this.uploadsUri = uploadsUri;
    }

    /**
     * Configuration with every default: the GitHub.com API, a transport with one request in flight at a time and 60
     * seconds of waiting for a slot, {@link RetryConfiguration#defaults()}, one second between mutations, the default
     * conditional cache limits, the default pagination, and no listener or observer.
     *
     * @return default configuration
     */
    public static GitHubClientConfiguration defaults() {
        return builder().build();
    }

    /**
     * Builder initialized to {@link #defaults()}.
     *
     * @return a new builder
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Root of the REST API, always with a trailing slash: {@code https://api.github.com/} for GitHub.com, and
     * {@code https://HOST/api/v3/} for GitHub Enterprise Server.
     *
     * @return the API root
     */
    public URI baseUri() {
        return baseUri;
    }

    /**
     * Headers sent with every request, after the headers the client sets itself and before the headers of a call.
     *
     * @return the headers; never contains {@code User-Agent}, which is an argument of the client factories, or the API
     *     version header, which the client always sets
     */
    public HttpHeaders defaultHeaders() {
        return defaultHeaders;
    }

    /**
     * Transport of the client: timeouts, proxy, TLS, response size limit, connection pool, and the limit on requests in
     * flight with the wait for a slot. The default allows one request in flight at a time, as GitHub recommends.
     *
     * <p>GitHub's best practices recommend one request at a time, which serializes calls, so the throughput of one
     * client stays flat however many threads share it (a small GET took about 170 microseconds in a local benchmark,
     * roughly 5,800 calls per second). Raising the limit raises throughput, and the risk of GitHub's secondary rate
     * limits.
     *
     * @return transport configuration
     */
    public HttpTransportConfiguration transport() {
        return transport;
    }

    /**
     * Retry settings. Rate-limited responses are always retried and rate limits are always coordinated across calls.
     *
     * @return retry configuration
     */
    public RetryConfiguration retry() {
        return retry;
    }

    /**
     * Least time between the starts of two mutations of a client. Only the pause before a request is affected; a GET is
     * never delayed.
     *
     * @return duration of at least the minimum of the flavor: one second, zero for GitHub Enterprise Server
     */
    public Duration mutationInterval() {
        return mutationInterval;
    }

    /**
     * Limits of the conditional cache. The cache cannot be switched off.
     *
     * @return cache limits
     */
    public ConditionalCacheConfiguration conditionalCache() {
        return conditionalCache;
    }

    /**
     * Listener that gets the rate-limit quota of every response.
     *
     * @return listener, or {@code null} if none was set
     */
    public @Nullable GitHubRateLimitListener rateLimitListener() {
        return rateLimitListener;
    }

    /**
     * Observer that gets every finished call.
     *
     * @return observer, or {@code null} if none was set
     */
    public @Nullable HttpCallObserver callObserver() {
        return callObserver;
    }

    /**
     * Whether a plain-{@code http} base URI on a host other than loopback is accepted.
     *
     * @return {@code true} if such a base URI is accepted
     */
    public boolean allowInsecureHttp() {
        return isInsecureHttpAllowed;
    }

    /**
     * The GitHub flavor whose REST description the client is limited to. When set, a method that exists in other
     * flavors only (see {@code @Flavors}) throws {@link UnsupportedOperationException} before any request is sent.
     *
     * @return the flavor, or empty if the client does not check flavors (the default)
     */
    public Optional<GitHubFlavor> flavor() {
        return Optional.ofNullable(flavor);
    }

    /**
     * The GitHub Enterprise Server release of a {@link GitHubFlavor#GHES} client. A method that exists only in some
     * releases (see {@code @GhesVersions}) throws {@link UnsupportedOperationException} before any request is sent when
     * the release is not among them.
     *
     * @return the release, or empty if the flavor is not {@link GitHubFlavor#GHES}
     */
    public Optional<GhesVersion> ghesVersion() {
        return Optional.ofNullable(ghesVersion);
    }

    /**
     * Page size and page-follow limits of list endpoints.
     *
     * @return pagination settings
     */
    public PaginationConfiguration pagination() {
        return pagination;
    }

    /**
     * The origin that uploads are sent to, instead of the one derived from the base URI.
     *
     * @return the uploads base URI, or empty if uploads go to the origin the base URI implies
     */
    public Optional<URI> uploadsUri() {
        return Optional.ofNullable(uploadsUri);
    }

    /** Collects the settings of a {@link GitHubClientConfiguration}; {@link #build()} checks them. */
    public static final class Builder {

        private URI baseUri = DEFAULT_BASE_URI;
        private HttpHeaders defaultHeaders = HttpHeaders.empty();
        private HttpTransportConfiguration transport = transportDefaults().build();
        private RetryConfiguration retry = RetryConfiguration.defaults();
        private Duration mutationInterval = GitHubFlavor.CLOUD.minMutationInterval();
        private ConditionalCacheConfiguration conditionalCache = ConditionalCacheConfiguration.defaults();
        private @Nullable GitHubRateLimitListener rateLimitListener;
        private @Nullable HttpCallObserver callObserver;
        private boolean isInsecureHttpAllowed;
        private @Nullable GitHubFlavor flavor;
        private @Nullable GhesVersion ghesVersion;
        private PaginationConfiguration pagination = PaginationConfiguration.defaults();
        private @Nullable URI uploadsUri;

        private Builder() {}

        /**
         * Root of the REST API. Defaults to the GitHub.com API, {@link #DEFAULT_BASE_URI}. A trailing slash is added
         * when it is missing. GitHub Enterprise Cloud with data residency is served from
         * {@code https://api.SUBDOMAIN.ghe.com}, and a {@link GitHubFlavor#GHES} client needs the path
         * {@code /api/v3/}. Another base, such as a proxy or gateway with a path prefix, is accepted: requests, the
         * GraphQL endpoint ({@code graphql} below the base) and rate-limit buckets follow its path. It has no derived
         * uploads origin, so set {@link #uploadsUri(URI)} for uploads.
         *
         * @param baseUri the API root
         * @return this builder
         * @throws NullPointerException if {@code baseUri} is {@code null}
         */
        public Builder baseUri(final URI baseUri) {
            this.baseUri = requireNonNull(baseUri, "baseUri");
            return this;
        }

        /**
         * Headers to send with every request. Defaults to none.
         *
         * @param defaultHeaders the headers; they must not set {@code User-Agent}, which is an argument of the client
         *     factories, {@code Authorization}, which the authentication provider supplies, or the API version header,
         *     which the client always sets
         * @return this builder
         * @throws NullPointerException if {@code defaultHeaders} is {@code null}
         */
        public Builder defaultHeaders(final HttpHeaders defaultHeaders) {
            this.defaultHeaders = requireNonNull(defaultHeaders, "defaultHeaders");
            return this;
        }

        /**
         * Transport of the client: timeouts, proxy, TLS, response size limit, connection pool, and the limit on
         * requests in flight with the wait for a slot. {@code customiser} receives a builder that already has the
         * defaults of a GitHub client, one request in flight at a time as GitHub recommends, so a setting it does not
         * touch keeps its default. Raising {@code maxConcurrentRequests} is allowed, but increases the risk of
         * secondary rate limits.
         *
         * @param customiser changes the builder it is given and returns the builder to build from; the built
         *     {@code maxConcurrentRequests} must be between 1 and 100
         * @return this builder
         * @throws NullPointerException if {@code customiser} or the builder it returns is {@code null}
         * @throws IllegalArgumentException if the built configuration is invalid
         */
        public Builder transport(final UnaryOperator<HttpTransportConfiguration.Builder> customiser) {
            this.transport = requireNonNull(
                            requireNonNull(customiser, "customiser").apply(transportDefaults()), "customised transport")
                    .build();
            return this;
        }

        /**
         * Retry settings. Defaults to {@link RetryConfiguration#defaults()}. A GitHub client always waits out GitHub's
         * rate limits, because GitHub bans clients that keep sending requests while limited: {@link #build()} refuses
         * settings that do not retry rate-limited responses, do not coordinate rate limits across calls, or allow fewer
         * than two rate-limit attempts.
         *
         * @param retry retry configuration
         * @return this builder
         * @throws NullPointerException if {@code retry} is {@code null}
         */
        public Builder retry(final RetryConfiguration retry) {
            this.retry = requireNonNull(retry, "retry");
            return this;
        }

        /**
         * Least time between the starts of two mutations. Defaults to one second. The floor of one second protects
         * against the content-creation limits of GitHub.com; a GitHub Enterprise Server client, set with
         * {@link GitHubFlavor#GHES} or implied by a {@code /api/v3/} base URI, may use any interval from zero up, and
         * zero switches the pacing off, because a server has its own limits.
         *
         * @param mutationInterval duration of at least the minimum of the flavor: one second, zero for GHES
         * @return this builder
         * @throws NullPointerException if {@code mutationInterval} is {@code null}
         */
        public Builder mutationInterval(final Duration mutationInterval) {
            this.mutationInterval = requireNonNull(mutationInterval, "mutationInterval");
            return this;
        }

        /**
         * Limits of the conditional cache. Defaults to {@link ConditionalCacheConfiguration#defaults()}. The cache
         * cannot be switched off.
         *
         * @param conditionalCache cache limits
         * @return this builder
         * @throws NullPointerException if {@code conditionalCache} is {@code null}
         */
        public Builder conditionalCache(final ConditionalCacheConfiguration conditionalCache) {
            this.conditionalCache = requireNonNull(conditionalCache, "conditionalCache");
            return this;
        }

        /**
         * Listener that gets the rate-limit quota of every response; see {@link GitHubRateLimitListener}.
         *
         * @param rateLimitListener listener, or {@code null} for none
         * @return this builder
         */
        public Builder rateLimitListener(final @Nullable GitHubRateLimitListener rateLimitListener) {
            this.rateLimitListener = rateLimitListener;
            return this;
        }

        /**
         * Observer that gets every finished call; see {@link HttpCallObserver}.
         *
         * @param callObserver observer, or {@code null} for none
         * @return this builder
         */
        public Builder callObserver(final @Nullable HttpCallObserver callObserver) {
            this.callObserver = callObserver;
            return this;
        }

        /**
         * Allows a plain-{@code http} base URI on a host other than loopback. Refused by default, because every request
         * would send the bearer token unencrypted; use it only on a trusted network.
         *
         * @param allowInsecureHttp {@code true} to accept such a base URI
         * @return this builder
         */
        public Builder allowInsecureHttp(final boolean allowInsecureHttp) {
            this.isInsecureHttpAllowed = allowInsecureHttp;
            return this;
        }

        /**
         * Limits the client to the methods of one GitHub flavor: GitHub.com ({@link GitHubFlavor#CLOUD}), GitHub
         * Enterprise Cloud ({@link GitHubFlavor#GHEC}) or GitHub Enterprise Server ({@link GitHubFlavor#GHES}). A
         * method that the flavor's REST description does not carry then throws {@link UnsupportedOperationException}
         * before any request. The first two use {@code https://api.github.com} in their REST descriptions, so the
         * flavor never changes the base URI. GitHub Enterprise Cloud with data residency is served from
         * {@code https://api.SUBDOMAIN.ghe.com}: set that host with {@link #baseUri(URI)}, separately from the flavor.
         * A {@link GitHubFlavor#GHES} client also needs {@link #ghesVersion(GhesVersion)} and a base URI that has the
         * path {@code /api/v3/}. Defaults to none: every method is allowed.
         *
         * @param flavor flavor to enforce, or {@code null} to allow every method
         * @return this builder
         */
        public Builder flavor(final @Nullable GitHubFlavor flavor) {
            this.flavor = flavor;
            return this;
        }

        /**
         * The GitHub Enterprise Server release the client talks to. Required with {@link GitHubFlavor#GHES}, refused
         * with any other flavor, and never defaulted, so a client does not silently target a release that was not
         * chosen. Only the releases in {@link GhesVersion#supported()} are accepted: a server that is newer than the
         * library needs a library release first.
         *
         * @param ghesVersion the release, or {@code null} for none
         * @return this builder
         */
        public Builder ghesVersion(final @Nullable GhesVersion ghesVersion) {
            this.ghesVersion = ghesVersion;
            return this;
        }

        /**
         * Page size and page-follow limits for list endpoints. Defaults to {@link PaginationConfiguration#defaults()}.
         *
         * @param pagination pagination settings
         * @return this builder
         * @throws NullPointerException if {@code pagination} is {@code null}
         */
        public Builder pagination(final PaginationConfiguration pagination) {
            this.pagination = requireNonNull(pagination, "pagination");
            return this;
        }

        /**
         * The base that uploads are sent to, for a deployment whose uploads origin the base URI does not imply, such as
         * a proxy or a local stub. Uploads then go to this origin, and a POST to it passes the origin guard. Defaults
         * to none: the uploads origin follows from the base URI ({@code uploads.github.com},
         * {@code uploads.SUBDOMAIN.ghe.com}, or {@code /api/uploads/} of a GitHub Enterprise Server host). A plain
         * {@code http} uploads URI on a host other than loopback needs {@link #allowInsecureHttp(boolean)}; it is
         * refused when the client is created, not by {@link #build()}.
         *
         * @param uploadsUri absolute http or https base URI, or {@code null} to derive it from the base URI
         * @return this builder
         */
        public Builder uploadsUri(final @Nullable URI uploadsUri) {
            this.uploadsUri = uploadsUri;
            return this;
        }

        /**
         * Validates and builds the configuration.
         *
         * @return configuration
         * @throws IllegalArgumentException if the base URI is not absolute or has no host that Java can parse, the
         *     default headers set {@code User-Agent}, {@code Authorization} or {@code X-GitHub-Api-Version},
         *     {@code mutationInterval} is shorter than the minimum of the flavor (one second, zero for GitHub
         *     Enterprise Server), {@code retry} does not retry rate-limited responses, does not coordinate rate limits,
         *     or allows fewer than two rate-limit attempts; or if the {@link GitHubFlavor#GHES} flavor lacks a
         *     supported {@link #ghesVersion(GhesVersion)} or a base URI with the path {@code /api/v3/}, or a release is
         *     set for another flavor, or if the uploads URI is not an absolute http or https URI, or carries user info,
         *     a query or a fragment
         */
        public GitHubClientConfiguration build() {
            final URI base = HttpUris.withTrailingSlash(baseUri, "baseUri");
            requireOwnHeaders(defaultHeaders);
            RateLimitSettings.requireHandling(retry);
            final GitHubFlavor effectiveFlavor =
                    flavor == null ? GitHubApiBase.of(base).impliedFlavor() : flavor;
            requireAtLeast(mutationInterval, effectiveFlavor.minMutationInterval(), "mutationInterval");
            GitHubTargetChecks.requireGhesSettings(flavor, ghesVersion, base);
            GitHubTargetChecks.requireUploadsUri(uploadsUri);
            final URI uploads = uploadsUri == null ? null : HttpUris.withTrailingSlash(uploadsUri, "uploadsUri");
            return new GitHubClientConfiguration(this, base, uploads);
        }

        private static void requireOwnHeaders(final HttpHeaders defaultHeaders) {
            ClientSettings.requireNoHeader(
                    defaultHeaders,
                    GitHubHeaders.API_VERSION,
                    "the client always sends " + GitHubClient.API_VERSION
                            + ", the version its models and endpoints were written for");
            for (final String credentialHeader : CREDENTIAL_HEADERS) {
                ClientSettings.requireNoHeader(defaultHeaders, credentialHeader, CREDENTIAL_HEADER_REASON);
            }
            ClientSettings.requireNoUserAgent(defaultHeaders);
        }

        private static HttpTransportConfiguration.Builder transportDefaults() {
            return HttpTransportConfiguration.builder().maxConcurrentRequests(1);
        }
    }
}
