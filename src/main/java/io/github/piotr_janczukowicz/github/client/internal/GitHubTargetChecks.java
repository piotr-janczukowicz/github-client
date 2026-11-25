package io.github.piotr_janczukowicz.github.client.internal;

import io.github.piotr_janczukowicz.github.client.GhesVersion;
import io.github.piotr_janczukowicz.github.client.GitHubFlavor;
import io.github.piotr_janczukowicz.http.uri.HttpUris;
import java.net.URI;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Checks that a GitHub client's flavor, GHES release, base URI and uploads URI describe one deployment. Exported only
 * to the modules that build clients; it is not part of the API.
 */
public final class GitHubTargetChecks {

    private static final Logger LOG = LoggerFactory.getLogger(GitHubTargetChecks.class);

    private GitHubTargetChecks() {
        throw new UnsupportedOperationException("Utility class");
    }

    /**
     * Checks the GHES settings against the flavor and the base URI. The {@link GitHubFlavor#GHES} flavor needs a
     * supported release and a base URI with the path {@code /api/v3/}; any other flavor refuses a release. A flavor
     * other than GHES on a GHES base URI is accepted with a warning, because the flavor, not the host, decides which
     * methods are available.
     *
     * @param flavor the flavor, or {@code null} if none was set
     * @param ghesVersion the GHES release, or {@code null} if none was set
     * @param baseUri the base URI of the client
     * @throws IllegalArgumentException if the GHES settings contradict each other or the base URI
     */
    public static void requireGhesSettings(
            final @Nullable GitHubFlavor flavor, final @Nullable GhesVersion ghesVersion, final URI baseUri) {
        if (flavor != GitHubFlavor.GHES) {
            if (ghesVersion != null) {
                throw new IllegalArgumentException("ghesVersion needs the GHES flavor, but the flavor is " + flavor);
            }
            warnIfGhesBase(flavor, baseUri);
            return;
        }
        final List<GhesVersion> supported = GhesVersion.supported();
        if (ghesVersion == null) {
            throw new IllegalArgumentException(
                    "ghesVersion is required for the GHES flavor; supported versions: " + supported);
        }
        if (!supported.contains(ghesVersion)) {
            throw new IllegalArgumentException(
                    "GitHub Enterprise Server " + ghesVersion + " is not supported; supported versions: " + supported);
        }
        if (!new GitHubApiBase(baseUri).isGhes()) {
            throw new IllegalArgumentException("the base URI of a GHES client must be https://host"
                    + GitHubApiBase.GHES_API_PATH + ", but its path is: " + baseUri.getPath());
        }
    }

    /**
     * Checks that the uploads URI, when there is one, is an absolute http or https URI with a host.
     *
     * @param uploadsUri the uploads URI, or {@code null} if uploads follow from the base URI
     * @throws IllegalArgumentException if {@code uploadsUri} is not an absolute http or https URI
     */
    public static void requireUploadsUri(final @Nullable URI uploadsUri) {
        if (uploadsUri == null) {
            return;
        }
        final String scheme = uploadsUri.getScheme();
        if (!("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme)) || uploadsUri.getHost() == null) {
            throw new IllegalArgumentException(
                    "uploadsUri must be an absolute http or https URI, but is: " + HttpUris.describeSafe(uploadsUri));
        }
    }

    private static void warnIfGhesBase(final @Nullable GitHubFlavor flavor, final URI baseUri) {
        if (flavor != null && new GitHubApiBase(baseUri).isGhes()) {
            LOG.atWarn()
                    .setMessage("The flavor is {} but the base URI is a GitHub Enterprise Server API ({}): the flavor,"
                            + " not the host, decides which methods are available")
                    .addArgument(flavor)
                    .addArgument(HttpUris.describeSafe(baseUri))
                    .log();
        }
    }
}
