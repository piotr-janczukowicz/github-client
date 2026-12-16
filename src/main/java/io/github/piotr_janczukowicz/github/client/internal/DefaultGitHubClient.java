package io.github.piotr_janczukowicz.github.client.internal;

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
import io.github.piotr_janczukowicz.http.client.ServiceClientSettings;
import io.github.piotr_janczukowicz.http.client.authentication.AuthenticationProvider;
import io.github.piotr_janczukowicz.http.client.authentication.AuthenticationProviders;
import io.github.piotr_janczukowicz.http.client.internal.ClientBuilds;
import io.github.piotr_janczukowicz.http.client.internal.HttpOriginGuard;
import io.github.piotr_janczukowicz.http.client.internal.RateLimitTracker;
import io.github.piotr_janczukowicz.http.client.internal.ServiceClient;
import io.github.piotr_janczukowicz.http.transport.HttpTransport;
import io.github.piotr_janczukowicz.http.uri.HttpUris;
import io.github.piotr_janczukowicz.pagination.PaginationConfiguration;
import java.net.URI;
import java.time.Clock;
import java.util.Optional;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * The {@link GitHubClient} over a {@link HttpClient}: it resolves request paths against the API root, lets a
 * {@code POST} reach the GraphQL endpoint and the uploads origin, sends {@code Accept}, {@code User-Agent} and
 * {@code X-GitHub-Api-Version} with every request, and gives a GitHub Enterprise Server client a view of its management
 * console. Create it through {@link GitHubClients}; this type is not part of the supported API.
 */
public final class DefaultGitHubClient extends ServiceClient<GitHubRateLimitSnapshot> implements GitHubClient {

    // The representation of a GitHub response depends on Accept and on the REST API version, so both key the cache.
    static final Profile<GitHubRateLimitSnapshot> PROFILE = new Profile<>(
            "GitHub",
            GitHubCredentialHeaders.NAMES,
            Set.of(HttpHeaderNames.ACCEPT, GitHubHeaders.API_VERSION),
            GitHubRateLimitReading.INSTANCE,
            GitHubRateLimitReading::read,
            GitHubSsoHeaders::logPartialResults);

    private static final String DEFAULT_ACCEPT = "application/vnd.github+json";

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
     * @throws NullPointerException if {@code http}, {@code pagination}, {@code rateLimits} or {@code flavor} is
     *     {@code null}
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
        super(http, pagination, rateLimits);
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
            final ServiceClientSettings settings = configuration.settings();
            return ClientBuilds.build(
                    transport,
                    PROFILE.vendor(),
                    settings.baseUri(),
                    settings.allowInsecureHttp(),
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
            final GhesVersion ghesVersion = configuration.ghesVersion();
            return "flavor " + flavorOf(configuration) + ", GHES version "
                    + (ghesVersion != null ? ghesVersion.toString() : "none") + ", API version " + API_VERSION;
        }

        private DefaultGitHubClient construct(final String agent) {
            final ServiceClientSettings settings = configuration.settings();
            final URI uploadsUri = configuration.uploadsUri();
            if (uploadsUri != null) {
                HttpUris.requireSecureOrAllowed(uploadsUri, "GitHub uploads", settings.allowInsecureHttp());
            }
            final GitHubApiBase apiBase = GitHubApiBase.of(settings.baseUri());
            final GitHubRateLimitListener listener = configuration.rateLimitListener();
            final RateLimitTracker<GitHubRateLimitSnapshot> tracker =
                    tracker(PROFILE, clock, listener == null ? null : listener::onRateLimit);
            return new DefaultGitHubClient(
                    httpBuilder(tracker, apiBase.apiUri(), apiBase.originGuard(uploadsUri), auth, agent),
                    settings.pagination(),
                    tracker,
                    flavorOf(configuration),
                    configuration.flavor(),
                    configuration.ghesVersion(),
                    managementView(apiBase, tracker, agent),
                    uploadsUri);
        }

        private static GitHubFlavor flavorOf(final GitHubClientConfiguration configuration) {
            final GitHubFlavor configured = configuration.flavor();
            return configured != null
                    ? configured
                    : GitHubApiBase.of(configuration.settings().baseUri()).impliedFlavor();
        }

        // The console of a GHES host, https://HOST/manage/v1/: the same stack, an origin guard of its own and no auth.
        private @Nullable GitHubClient managementView(
                final GitHubApiBase apiBase,
                final RateLimitTracker<GitHubRateLimitSnapshot> tracker,
                final String agent) {
            final GitHubFlavor flavor = configuration.flavor();
            final boolean isGhesFlavor = flavor == null || flavor == GitHubFlavor.GHES;
            final Optional<URI> console = apiBase.consoleUri();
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
                    configuration.settings().pagination(),
                    tracker,
                    GitHubFlavor.GHES,
                    flavor,
                    configuration.ghesVersion(),
                    null,
                    null);
        }

        private HttpClient.Builder httpBuilder(
                final RateLimitTracker<GitHubRateLimitSnapshot> tracker,
                final URI baseUri,
                final HttpOriginGuard originGuard,
                final AuthenticationProvider authentication,
                final String agent) {
            final ServiceClientSettings settings = configuration.settings();
            return http(
                    transport,
                    baseUri,
                    defaultHeaders(
                            DEFAULT_ACCEPT,
                            agent,
                            HttpHeaders.of(GitHubHeaders.API_VERSION, API_VERSION),
                            settings.defaultHeaders()),
                    originGuard,
                    new GitHubErrors(clock),
                    authentication,
                    PROFILE,
                    tracker,
                    settings.callObserver());
        }
    }
}
