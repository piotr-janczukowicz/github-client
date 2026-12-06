package io.github.piotr_janczukowicz.github.client.internal;

import static io.github.piotr_janczukowicz.http.HttpHeaderNames.ACCEPT;
import static io.github.piotr_janczukowicz.http.HttpHeaderNames.USER_AGENT;
import static io.github.piotr_janczukowicz.util.ValidationUtils.requireNonNull;

import io.github.piotr_janczukowicz.github.GitHubHeaders;
import io.github.piotr_janczukowicz.github.client.GhesVersion;
import io.github.piotr_janczukowicz.github.client.GitHubClient;
import io.github.piotr_janczukowicz.github.client.GitHubClientConfiguration;
import io.github.piotr_janczukowicz.github.client.GitHubClients;
import io.github.piotr_janczukowicz.github.client.GitHubFlavor;
import io.github.piotr_janczukowicz.github.client.ratelimit.GitHubRateLimitListener;
import io.github.piotr_janczukowicz.github.client.ratelimit.GitHubRateLimitSnapshot;
import io.github.piotr_janczukowicz.http.HttpHeaderNames;
import io.github.piotr_janczukowicz.http.HttpHeaders;
import io.github.piotr_janczukowicz.http.HttpUserAgents;
import io.github.piotr_janczukowicz.http.client.HttpClient;
import io.github.piotr_janczukowicz.http.client.authentication.AuthenticationProvider;
import io.github.piotr_janczukowicz.http.client.authentication.AuthenticationProviders;
import io.github.piotr_janczukowicz.http.client.internal.ClientBuilds;
import io.github.piotr_janczukowicz.http.client.internal.HttpOriginGuard;
import io.github.piotr_janczukowicz.http.client.internal.RateLimitTracker;
import io.github.piotr_janczukowicz.http.transport.HttpTransport;
import io.github.piotr_janczukowicz.http.uri.HttpUris;
import io.github.piotr_janczukowicz.pagination.PaginationConfiguration;
import java.net.URI;
import java.time.Clock;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import org.jspecify.annotations.Nullable;

public final class DefaultGitHubClient extends HttpClient implements GitHubClient {

    private static final String DEFAULT_ACCEPT = "application/vnd.github+json";
    private static final Set<String> CREDENTIAL_HEADERS = Set.of(HttpHeaderNames.AUTHORIZATION);

    private final PaginationConfiguration pagination;
    private final RateLimitTracker<GitHubRateLimitSnapshot> rateLimits;
    private final GitHubFlavor flavor;
    private final @Nullable GitHubFlavor enforcedFlavor;
    private final @Nullable GhesVersion ghesVersion;
    private final @Nullable GitHubClient management;
    private final @Nullable URI uploadsUri;

    /**
     * Client over the given parts; {@link Builder#build()} uses it.
     *
     * @param http builder of the underlying HTTP client, with its error mapper and observers
     * @param pagination page size and page-follow limits
     * @param rateLimits quota of this client, fed by the response headers observer of {@code http}
     * @param flavor the flavor the client reports
     * @param enforcedFlavor flavor to enforce, or {@code null} to allow every method
     * @param ghesVersion release of a {@link GitHubFlavor#GHES} client, or {@code null}
     * @param management console view of a GitHub Enterprise Server client, or {@code null}
     * @param uploadsUri configured uploads base, or {@code null} to derive it from the base URI
     * @throws NullPointerException if {@code http}, {@code pagination} or {@code rateLimits} is {@code null}
     */
    DefaultGitHubClient(
            final HttpClient.Builder http,
            final PaginationConfiguration pagination,
            final RateLimitTracker<GitHubRateLimitSnapshot> rateLimits,
            final GitHubFlavor flavor,
            final @Nullable GitHubFlavor enforcedFlavor,
            final @Nullable GhesVersion ghesVersion,
            final @Nullable GitHubClient management,
            final @Nullable URI uploadsUri) {
        super(http);
        this.pagination = requireNonNull(pagination, "pagination");
        this.rateLimits = requireNonNull(rateLimits, "rateLimits");
        this.flavor = requireNonNull(flavor, "flavor");
        this.enforcedFlavor = enforcedFlavor;
        this.ghesVersion = ghesVersion;
        this.management = management;
        this.uploadsUri = uploadsUri;
    }

    @Override
    public Optional<URI> uploadsUri() {
        return uploadsUri != null
                ? Optional.of(uploadsUri)
                : GitHubApiBase.of(baseUri()).uploadsUri();
    }

    /**
     * The flavor that the operations of a client are checked against.
     *
     * @param client the client to inspect
     * @return the flavor that its configuration set, or empty if it set none and every operation is allowed
     */
    public static Optional<GitHubFlavor> enforcedFlavor(final GitHubClient client) {
        return Optional.ofNullable(((DefaultGitHubClient) client).enforcedFlavor);
    }

    @Override
    public GitHubFlavor flavor() {
        return flavor;
    }

    @Override
    public Optional<GhesVersion> ghesVersion() {
        return Optional.ofNullable(ghesVersion);
    }

    @Override
    public GitHubClient management() {
        if (management == null) {
            throw new UnsupportedOperationException(
                    "This client has no management console: only a client of a GitHub Enterprise Server API,"
                            + " https://HOST" + GitHubApiBase.GHES_API_PATH
                            + ", has one, and its console view has none of its own; the base URI is "
                            + HttpUris.describeSafe(baseUri()) + ", the flavor is " + flavor);
        }
        return management;
    }

    @Override
    public Optional<GitHubRateLimitSnapshot> lastRateLimit() {
        return rateLimits.last();
    }

    @Override
    public Optional<GitHubRateLimitSnapshot> lastRateLimit(final String name) {
        return rateLimits.last(name);
    }

    @Override
    public Map<String, GitHubRateLimitSnapshot> lastRateLimits() {
        return rateLimits.all();
    }

    @Override
    public PaginationConfiguration pagination() {
        return pagination;
    }

    /**
     * Builder over {@code transport}, which the client owns and closes. The caller composes the transport:
     * {@link GitHubClients} stacks the cache, retry, pacing and limits on it as decorators. A transport without a retry
     * layer that knows GitHub's rate limits (GitHub signals most of them as HTTP 403) returns them unretried, and they
     * surface as {@link io.github.piotr_janczukowicz.github.client.exception.GitHubRateLimitException}.
     *
     * @param transport transport the client sends requests through
     * @param configuration the client's settings; its default headers may set {@code Accept} but not
     *     {@code User-Agent}, which is set with {@link Builder#userAgent(String)}, nor {@code X-GitHub-Api-Version},
     *     which is always {@link GitHubClient#API_VERSION}
     * @param auth source of the credentials, read on every request
     * @return builder
     * @throws NullPointerException if an argument is {@code null}
     */
    public static Builder builder(
            final HttpTransport transport,
            final GitHubClientConfiguration configuration,
            final AuthenticationProvider auth) {
        return new Builder(transport, configuration, auth);
    }

    /** Builds a {@link DefaultGitHubClient} over a transport stack, with the settings of a configuration. */
    public static final class Builder {
        private final HttpTransport transport;
        private final GitHubClientConfiguration configuration;
        private final AuthenticationProvider auth;
        private @Nullable String userAgent;
        private Clock clock = Clock.systemUTC();

        private Builder(
                final HttpTransport transport,
                final GitHubClientConfiguration configuration,
                final AuthenticationProvider auth) {
            this.transport = requireNonNull(transport, "transport");
            this.configuration = requireNonNull(configuration, "configuration");
            this.auth = requireNonNull(auth, "auth");
        }

        /**
         * {@code User-Agent} of every request. Required. GitHub rejects requests without one and asks for the name of
         * the application, or the GitHub username of its owner, so that it can make contact when the client causes
         * problems; use something that identifies your application, such as {@code my-app/1.2.0}. It must be visible
         * ASCII. A {@code User-Agent} header set on a single call replaces it for that call.
         *
         * @param userAgent application name, optionally with a version
         * @return this builder
         * @throws NullPointerException if {@code userAgent} is {@code null}
         * @throws IllegalArgumentException if {@code userAgent} is blank or has characters other than visible ASCII
         */
        public Builder userAgent(final String userAgent) {
            this.userAgent = HttpUserAgents.requireValid(userAgent);
            return this;
        }

        /**
         * Builds the client. A failed build, whether a setting is refused or the client cannot be constructed, closes
         * the transport first, so a failed build of a root client leaves nothing open for the caller to release.
         *
         * @return client
         * @throws NullPointerException if {@link #userAgent(String)} was not called
         * @throws IllegalStateException if the base URI or the uploads URI is plain {@code http} on a non-loopback host
         *     and the configuration does not allow insecure http
         */
        public DefaultGitHubClient build() {
            return ClientBuilds.build(
                    transport,
                    "GitHub",
                    configuration.baseUri(),
                    configuration.allowInsecureHttp(),
                    userAgent,
                    this::describe,
                    this::construct);
        }

        /**
         * Clock that stamps the rate-limit quota of each response, see {@link GitHubClient#lastRateLimit(String)}.
         * Defaults to {@link Clock#systemUTC()}.
         *
         * @param clock clock that stamps each observed quota
         * @return this builder
         * @throws NullPointerException if {@code clock} is {@code null}
         */
        Builder clock(final Clock clock) {
            this.clock = requireNonNull(clock, "clock");
            return this;
        }

        private String describe() {
            return "flavor " + flavorOf(configuration) + ", GHES version "
                    + configuration.ghesVersion().map(GhesVersion::toString).orElse("none") + ", API version "
                    + API_VERSION;
        }

        private DefaultGitHubClient construct(final String agent) {
            configuration
                    .uploadsUri()
                    .ifPresent(uploads -> HttpUris.requireSecureOrAllowed(
                            uploads, "GitHub uploads", configuration.allowInsecureHttp()));
            final GitHubRateLimitListener listener = configuration.rateLimitListener();
            final RateLimitTracker<GitHubRateLimitSnapshot> tracker = new RateLimitTracker<>(
                    GitHubRateLimitReading.INSTANCE,
                    GitHubRateLimitReading::read,
                    clock,
                    listener == null ? null : listener::onRateLimit);
            final URI uploadsUri = configuration.uploadsUri().orElse(null);
            return new DefaultGitHubClient(
                    httpBuilder(
                            tracker,
                            configuration.baseUri(),
                            GitHubApiBase.of(configuration.baseUri()).originGuard(uploadsUri),
                            auth,
                            agent),
                    configuration.pagination(),
                    tracker,
                    flavorOf(configuration),
                    configuration.flavor().orElse(null),
                    configuration.ghesVersion().orElse(null),
                    managementView(tracker, agent),
                    uploadsUri);
        }

        private static GitHubFlavor flavorOf(final GitHubClientConfiguration configuration) {
            return configuration
                    .flavor()
                    .orElseGet(() -> GitHubApiBase.of(configuration.baseUri()).impliedFlavor());
        }

        // The console of a GHES host, https://HOST/manage/v1/: the same stack, an origin guard of its own and no auth.
        private @Nullable GitHubClient managementView(
                final RateLimitTracker<GitHubRateLimitSnapshot> tracker, final String agent) {
            final GitHubFlavor flavor = configuration.flavor().orElse(null);
            final boolean isGhesFlavor = flavor == null || flavor == GitHubFlavor.GHES;
            final Optional<URI> console =
                    GitHubApiBase.of(configuration.baseUri()).consoleUri();
            if (!isGhesFlavor || console.isEmpty()) {
                return null;
            }
            final URI consoleUri = console.get();
            return new DefaultGitHubClient(
                    httpBuilder(
                            tracker,
                            consoleUri,
                            new HttpOriginGuard(consoleUri),
                            AuthenticationProviders.none(),
                            agent),
                    configuration.pagination(),
                    tracker,
                    GitHubFlavor.GHES,
                    flavor,
                    configuration.ghesVersion().orElse(null),
                    null,
                    null);
        }

        private HttpClient.Builder httpBuilder(
                final RateLimitTracker<GitHubRateLimitSnapshot> tracker,
                final URI baseUri,
                final HttpOriginGuard originGuard,
                final AuthenticationProvider authentication,
                final String agent) {
            return ClientBuilds.http(
                    transport,
                    baseUri,
                    githubHeaders(configuration.defaultHeaders(), agent),
                    originGuard,
                    new GitHubErrorMapper(clock),
                    authentication,
                    CREDENTIAL_HEADERS,
                    responseHeadersObserver(tracker),
                    configuration.callObserver());
        }

        private static Consumer<HttpHeaders> responseHeadersObserver(
                final RateLimitTracker<GitHubRateLimitSnapshot> tracker) {
            return headers -> {
                tracker.observe(headers);
                GitHubSsoHeaders.logPartialResults(headers);
            };
        }

        private static HttpHeaders githubHeaders(final HttpHeaders defaultHeaders, final String userAgent) {
            return HttpHeaders.of(ACCEPT, DEFAULT_ACCEPT, USER_AGENT, userAgent, GitHubHeaders.API_VERSION, API_VERSION)
                    .merge(defaultHeaders);
        }
    }
}
