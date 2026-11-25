package io.github.piotr_janczukowicz.github;

/**
 * Header names that GitHub defines beyond the standard ones in
 * {@link io.github.piotr_janczukowicz.http.HttpHeaderNames}.
 */
public final class GitHubHeaders {

    public static final String API_VERSION = "X-GitHub-Api-Version";

    public static final String REQUEST_ID = "X-GitHub-Request-Id";

    public static final String SSO = "X-GitHub-SSO";

    public static final String RATE_LIMIT_LIMIT = "X-RateLimit-Limit";

    public static final String RATE_LIMIT_REMAINING = "X-RateLimit-Remaining";

    public static final String RATE_LIMIT_USED = "X-RateLimit-Used";

    public static final String RATE_LIMIT_RESET = "X-RateLimit-Reset";

    public static final String RATE_LIMIT_RESOURCE = "X-RateLimit-Resource";

    public static final String POLL_INTERVAL = "X-Poll-Interval";

    private GitHubHeaders() {
        throw new UnsupportedOperationException("Utility class");
    }
}
