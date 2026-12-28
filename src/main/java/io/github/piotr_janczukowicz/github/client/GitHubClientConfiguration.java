package io.github.piotr_janczukowicz.github.client;

import static io.github.piotr_janczukowicz.util.ValidationUtils.requireNonNull;

import io.github.piotr_janczukowicz.github.GitHubHeaders;
import io.github.piotr_janczukowicz.github.client.internal.GitHubApiBase;
import io.github.piotr_janczukowicz.github.client.internal.GitHubCredentialHeaders;
import io.github.piotr_janczukowicz.github.client.ratelimit.GitHubRateLimitListener;
import io.github.piotr_janczukowicz.http.client.ServiceClientSettings;
import io.github.piotr_janczukowicz.http.client.internal.ClientSettings;
import io.github.piotr_janczukowicz.http.transport.HttpTransportConfiguration;
import io.github.piotr_janczukowicz.http.uri.HttpUris;
import java.net.URI;
import java.time.Duration;
import java.util.Set;
import java.util.function.UnaryOperator;
import org.jspecify.annotations.Nullable;

/**
 * Settings of a {@link GitHubClient}: the settings every service client shares, and the rate-limit listener, flavor,
 * GitHub Enterprise Server release and uploads URI of a GitHub deployment. Build one with {@link #builder()};
 * {@link #defaults()} targets GitHub.com.
 *
 * <p>{@link GitHubClients} builds the same stack around the transport for every configuration: a conditional cache,
 * then retry (which waits out GitHub's rate limits), then mutation pacing, then a limit on concurrent requests, then
 * the OkHttp transport. No setting turns one of these layers off.
 *
 * <p>The base URI of the shared settings is the root of the REST API: {@code https://api.github.com/} for GitHub.com,
 * {@code https://api.SUBDOMAIN.ghe.com/} for GitHub Enterprise Cloud with data residency, and
 * {@code https://HOST/api/v3/} for GitHub Enterprise Server. A root without a trailing slash is read as if it had one
 * and is kept as given. Another base, such as a proxy or gateway with a path prefix, is accepted: requests, the GraphQL
 * endpoint ({@code graphql} below the base) and rate-limit buckets follow its path. It has no derived uploads origin,
 * so set {@link Builder#uploadsUri(URI)} for uploads.
 *
 * <p>Defaults: one request in flight at a time, as GitHub's best practices recommend for serial requests; and one
 * second between the starts of two mutations (POST, PATCH, PUT and DELETE requests, except read-only ones such as
 * GraphQL queries), or no pause for GitHub Enterprise Server, whether the GHES flavor is set or follows from a
 * {@code /api/v3/} base URI; the defaults of {@link ServiceClientSettings} for the rest. One request at a time
 * serializes calls, so the throughput of one client stays flat however many threads share it (a small GET took about
 * 170 microseconds in a local benchmark, roughly 5,800 calls per second). Raising
 * {@link HttpTransportConfiguration#maxConcurrentRequests()} raises throughput, and the risk of GitHub's secondary rate
 * limits.
 *
 * <p>The mutation interval is at least the minimum of the flavor, set or implied by the base URI (see
 * {@link GitHubFlavor#minMutationInterval()}): one second, which protects against the content-creation limits of
 * GitHub.com, and zero for GitHub Enterprise Server, which has limits of its own.
 *
 * <p>The constructor refuses a {@code null} {@code settings} with a {@link NullPointerException}. It then refuses, with
 * an {@link IllegalArgumentException} and in this order, a base URI that is not absolute or has no host that Java can
 * parse; default headers that set {@code X-GitHub-Api-Version}, which the client always sends, or
 * {@code Authorization}, which the authentication provider supplies; a mutation interval below the minimum of the
 * flavor; a {@link GitHubFlavor#GHES} flavor without a supported release or without a base URI with the path
 * {@code /api/v3/}, or a release with another flavor; and an uploads URI that is not an absolute http or https URI, or
 * that carries user info, a query or a fragment. A flavor other than GHES on a {@code /api/v3/} base URI is accepted
 * with a warning.
 *
 * @param settings the shared settings of the client
 * @param rateLimitListener listener of the rate-limit quota of every response, or {@code null} for none
 * @param flavor the flavor whose REST description the client is limited to, or {@code null} to allow every method; when
 *     set, a method that exists in other flavors only (see {@code @Flavors}) throws
 *     {@link UnsupportedOperationException} before any request is sent
 * @param ghesVersion the GitHub Enterprise Server release of a {@link GitHubFlavor#GHES} client, or {@code null} for
 *     any other flavor; a method that exists only in some releases (see {@code @GhesVersions}) throws
 *     {@link UnsupportedOperationException} before any request is sent when the release is not among them
 * @param uploadsUri the base that uploads are sent to, always with a trailing slash, or {@code null} if uploads go to
 *     the origin the base URI implies
 */
public record GitHubClientConfiguration(
        ServiceClientSettings settings,
        @Nullable GitHubRateLimitListener rateLimitListener,
        @Nullable GitHubFlavor flavor,
        @Nullable GhesVersion ghesVersion,
        @Nullable URI uploadsUri) {

    /** The API root of github.com, the base URI of a configuration unless it names another. */
    public static final URI DEFAULT_BASE_URI = URI.create("https://api.github.com/");

    private static final ServiceClientSettings.Defaults DEFAULTS = new ServiceClientSettings.Defaults(
            DEFAULT_BASE_URI, t -> t.maxConcurrentRequests(1), GitHubFlavor.CLOUD.minMutationInterval());

    private static final String CREDENTIAL_HEADER_REASON =
            "the credentials come from the authentication provider, such as AuthenticationProviders.bearer";

    private static final String API_VERSION_HEADER_REASON = "the client always sends " + GitHubClient.API_VERSION
            + ", the version its models and endpoints were written for";

    public GitHubClientConfiguration {
        requireNonNull(settings, "settings");
        final URI apiUri = GitHubApiBase.of(settings.baseUri()).apiUri();
        ClientSettings.requireNoHeaders(settings, Set.of(GitHubHeaders.API_VERSION), API_VERSION_HEADER_REASON);
        ClientSettings.requireNoHeaders(settings, GitHubCredentialHeaders.NAMES, CREDENTIAL_HEADER_REASON);
        ClientSettings.requireMinimum(settings, effectiveFlavor(flavor, apiUri).minMutationInterval());
        GitHubTargetChecks.requireGhesSettings(flavor, ghesVersion, apiUri);
        GitHubTargetChecks.requireUploadsUri(uploadsUri);
        if (uploadsUri != null) {
            uploadsUri = HttpUris.withTrailingSlash(uploadsUri, "uploadsUri");
        }
    }

    /**
     * A configuration with every default, targeting GitHub.com.
     *
     * @return the default configuration
     */
    public static GitHubClientConfiguration defaults() {
        return builder().build();
    }

    /**
     * Starts a configuration with every default, targeting GitHub.com.
     *
     * @return a new builder
     */
    public static Builder builder() {
        return new Builder();
    }

    private static GitHubFlavor effectiveFlavor(final @Nullable GitHubFlavor flavor, final URI baseUri) {
        return flavor != null ? flavor : GitHubApiBase.of(baseUri).impliedFlavor();
    }

    /** Collects the settings of a {@link GitHubClientConfiguration}; {@link #build()} checks them. */
    public static final class Builder {

        private ServiceClientSettings.Builder settings = ServiceClientSettings.builder(DEFAULTS);
        private @Nullable GitHubRateLimitListener rateLimitListener;
        private @Nullable GitHubFlavor flavor;
        private @Nullable GhesVersion ghesVersion;
        private @Nullable URI uploadsUri;

        private Builder() {}

        /**
         * Changes the shared settings, such as the API root, the default headers or the transport. The customiser is
         * applied at once to the settings builder this builder holds, so the changes of several calls add up. Its
         * transport starts with one request in flight at a time, and its mutation interval, when none is set, is the
         * minimum of the flavor. The customiser receives the builder that already holds these GitHub presets; a
         * customiser that returns a fresh builder drops them.
         *
         * @param customiser changes the builder it is given and returns the builder to keep
         * @return this builder
         * @throws NullPointerException if {@code customiser} or the builder it returns is {@code null}
         */
        public Builder settings(final UnaryOperator<ServiceClientSettings.Builder> customiser) {
            this.settings =
                    requireNonNull(requireNonNull(customiser, "customiser").apply(settings), "customised settings");
            return this;
        }

        /**
         * Listener that gets the rate-limit quota of every response; see {@link GitHubRateLimitListener}.
         *
         * @param listener the listener, or {@code null} for none
         * @return this builder
         */
        public Builder rateLimitListener(final @Nullable GitHubRateLimitListener listener) {
            this.rateLimitListener = listener;
            return this;
        }

        /**
         * Limits the client to the methods of one GitHub flavor: GitHub.com ({@link GitHubFlavor#CLOUD}), GitHub
         * Enterprise Cloud ({@link GitHubFlavor#GHEC}) or GitHub Enterprise Server ({@link GitHubFlavor#GHES}). A
         * method that the flavor's REST description does not carry then throws {@link UnsupportedOperationException}
         * before any request. The first two use {@code https://api.github.com} in their REST descriptions, so the
         * flavor never changes the base URI. GitHub Enterprise Cloud with data residency is served from
         * {@code https://api.SUBDOMAIN.ghe.com}: set that host with {@link ServiceClientSettings.Builder#baseUri(URI)},
         * separately from the flavor. A {@link GitHubFlavor#GHES} client also needs {@link #ghesVersion(GhesVersion)}
         * and a base URI that has the path {@code /api/v3/}. Defaults to none: every method is allowed.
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
         * The base that uploads are sent to, for a deployment whose uploads origin the base URI does not imply, such as
         * a proxy or a local stub. Uploads then go to this origin, and a POST to it passes the origin guard. Defaults
         * to none: the uploads origin follows from the base URI ({@code uploads.github.com},
         * {@code uploads.SUBDOMAIN.ghe.com}, or {@code /api/uploads/} of a GitHub Enterprise Server host). A plain
         * {@code http} uploads URI on a host other than loopback needs
         * {@link ServiceClientSettings.Builder#allowInsecureHttp(boolean)}; it is refused when the client is created,
         * not by {@link #build()}.
         *
         * @param uploadsUri absolute http or https base URI, or {@code null} to derive it from the base URI
         * @return this builder
         */
        public Builder uploadsUri(final @Nullable URI uploadsUri) {
            this.uploadsUri = uploadsUri;
            return this;
        }

        /**
         * Builds and checks the configuration. When no mutation interval was set, it is the minimum of the flavor, set
         * or implied by the base URI.
         *
         * @return the configuration
         * @throws NullPointerException if the transport customiser returns {@code null}
         * @throws IllegalArgumentException if a check of the shared settings fails (see {@link ServiceClientSettings}),
         *     or a check of the configuration fails (see {@link GitHubClientConfiguration})
         */
        public GitHubClientConfiguration build() {
            return new GitHubClientConfiguration(
                    ClientSettings.build(settings, this::defaultMutationInterval),
                    rateLimitListener,
                    flavor,
                    ghesVersion,
                    uploadsUri);
        }

        private Duration defaultMutationInterval(final URI baseUri) {
            return effectiveFlavor(flavor, baseUri).minMutationInterval();
        }
    }
}
