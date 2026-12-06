package io.github.piotr_janczukowicz.github;

/**
 * Header names that GitHub defines beyond the standard ones in
 * {@link io.github.piotr_janczukowicz.http.HttpHeaderNames}.
 */
public final class GitHubHeaders {

    /** Names the REST API version of a request. */
    public static final String API_VERSION = "X-GitHub-Api-Version";

    /** Identifies the request on GitHub's side, for support. */
    public static final String REQUEST_ID = "X-GitHub-Request-Id";

    /** Tells that the token needs SAML single sign-on authorization, and for which organizations. */
    public static final String SSO = "X-GitHub-SSO";

    /** Requests allowed in the current rate-limit window. */
    public static final String RATE_LIMIT_LIMIT = "X-RateLimit-Limit";

    /** Requests left in the current rate-limit window. */
    public static final String RATE_LIMIT_REMAINING = "X-RateLimit-Remaining";

    /** Requests spent in the current rate-limit window. */
    public static final String RATE_LIMIT_USED = "X-RateLimit-Used";

    /** Epoch second at which the rate-limit window resets. */
    public static final String RATE_LIMIT_RESET = "X-RateLimit-Reset";

    /** The rate-limit resource that the quota headers describe, such as {@code core}. */
    public static final String RATE_LIMIT_RESOURCE = "X-RateLimit-Resource";

    /** Seconds that GitHub asks a poller to wait before the next request. */
    public static final String POLL_INTERVAL = "X-Poll-Interval";

    private GitHubHeaders() {
        throw new UnsupportedOperationException("Utility class");
    }
}
