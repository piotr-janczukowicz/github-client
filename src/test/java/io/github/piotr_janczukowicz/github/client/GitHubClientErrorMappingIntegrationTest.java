package io.github.piotr_janczukowicz.github.client;

import static io.github.piotr_janczukowicz.github.GitHubHeaders.RATE_LIMIT_REMAINING;
import static io.github.piotr_janczukowicz.http.HttpHeaderNames.CONTENT_TYPE;
import static io.github.piotr_janczukowicz.http.HttpStatus.FORBIDDEN;
import static io.github.piotr_janczukowicz.http.HttpStatus.INTERNAL_SERVER_ERROR;
import static io.github.piotr_janczukowicz.http.HttpStatus.NOT_FOUND;
import static io.github.piotr_janczukowicz.http.HttpStatus.UNAUTHORIZED;
import static io.github.piotr_janczukowicz.http.HttpStatus.UNPROCESSABLE_ENTITY;
import static io.github.piotr_janczukowicz.test.http.StubHttpServer.status;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.SoftAssertions.assertSoftly;

import io.github.piotr_janczukowicz.github.client.exception.GitHubApiException;
import io.github.piotr_janczukowicz.github.client.exception.GitHubForbiddenException;
import io.github.piotr_janczukowicz.github.client.exception.GitHubNotFoundException;
import io.github.piotr_janczukowicz.github.client.exception.GitHubRateLimitException;
import io.github.piotr_janczukowicz.github.client.exception.GitHubUnauthorizedException;
import io.github.piotr_janczukowicz.github.client.exception.GitHubValidationException;
import io.github.piotr_janczukowicz.github.json.GitHubJsonCodecs;
import io.github.piotr_janczukowicz.http.HttpBody;
import io.github.piotr_janczukowicz.http.HttpMethod;
import io.github.piotr_janczukowicz.http.HttpStatus;
import io.github.piotr_janczukowicz.test.http.StubHttpServer.StubResponse;
import io.github.piotr_janczukowicz.testsupport.client.AbstractErrorMappingIntegrationTest;
import io.github.piotr_janczukowicz.testsupport.client.WireVendor;
import io.github.piotr_janczukowicz.util.FileUtils;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class GitHubClientErrorMappingIntegrationTest extends AbstractErrorMappingIntegrationTest<GitHubClient> {

    private static final String PROBE_PATH = "/probe";

    @Override
    protected WireVendor<GitHubClient> vendor() {
        return GitHubWireVendor.INSTANCE;
    }

    @ParameterizedTest
    @EnumSource(HttpCall.class)
    void probe_shouldThrowAuthenticationException_whenUnauthorized(final HttpCall call) {
        stub(call.method(), PROBE_PATH, errorJson(UNAUTHORIZED, jsonBytes("bad-credentials.json")));

        final Throwable thrown = probe(client(), call);

        assertThat(thrown)
                .isExactlyInstanceOf(GitHubUnauthorizedException.class)
                .hasMessage("Bad credentials");
    }

    @ParameterizedTest
    @EnumSource(HttpCall.class)
    void probe_shouldThrowAuthorizationException_whenForbiddenWithoutRateLimit(final HttpCall call) {
        stub(call.method(), PROBE_PATH, errorJson(FORBIDDEN, jsonBytes("forbidden.json")));

        final Throwable thrown = probe(client(), call);

        assertThat(thrown).isInstanceOf(GitHubForbiddenException.class).hasMessage("Forbidden");
    }

    @ParameterizedTest
    @EnumSource(HttpCall.class)
    void probe_shouldThrowRateLimitException_whenForbiddenWithZeroRemaining(final HttpCall call) {
        stub(
                call.method(),
                PROBE_PATH,
                status(FORBIDDEN)
                        .header(CONTENT_TYPE, "application/json")
                        .header(RATE_LIMIT_REMAINING, "0")
                        .body(jsonBytes("rate-limit.json")));

        final Throwable thrown = probe(client(), call);

        assertThat(thrown)
                .isInstanceOf(GitHubRateLimitException.class)
                .isNotInstanceOf(GitHubForbiddenException.class)
                .hasMessageStartingWith("rate limit [primary rate limit; retry at ")
                .hasMessageEndingWith(" s]");
    }

    @ParameterizedTest
    @EnumSource(HttpCall.class)
    void probe_shouldThrowNotFoundException_whenNotFound(final HttpCall call) {
        stub(call.method(), PROBE_PATH, status(NOT_FOUND));

        final Throwable thrown = probe(client(), call);

        assertThat(thrown).isExactlyInstanceOf(GitHubNotFoundException.class);
    }

    @ParameterizedTest
    @EnumSource(HttpCall.class)
    void probe_shouldThrowValidationException_whenUnprocessableEntity(final HttpCall call) {
        stub(call.method(), PROBE_PATH, errorJson(UNPROCESSABLE_ENTITY, jsonBytes("validation-failed-login.json")));

        final Throwable thrown = probe(client(), call);

        assertSoftly(softly -> {
            softly.assertThat(thrown).isInstanceOf(GitHubValidationException.class);
            softly.assertThat(((GitHubValidationException) thrown).errors()).isNotEmpty();
        });
    }

    @ParameterizedTest
    @EnumSource(HttpCall.class)
    void probe_shouldThrowApiException_whenServerError(final HttpCall call) {
        stub(call.method(), PROBE_PATH, errorJson(INTERNAL_SERVER_ERROR, jsonBytes("server-error.json")));

        final Throwable thrown = probe(client(), call);

        assertThat(thrown).isExactlyInstanceOf(GitHubApiException.class).hasMessage("Server Error");
    }

    @Test
    void probe_shouldCarryTheSsoUrl_whenForbiddenAsksForSamlAuthorization() {
        stub(
                HttpMethod.GET,
                PROBE_PATH,
                errorJson(FORBIDDEN, jsonBytes("forbidden.json"))
                        .header(
                                "X-GitHub-SSO",
                                "required; url=https://github.com/orgs/octo/sso?authorization_request=abc"));

        final Throwable thrown = probe(client(), HttpCall.GET);

        assertThat(thrown)
                .isInstanceOfSatisfying(
                        GitHubForbiddenException.class,
                        forbidden -> assertThat(forbidden.ssoUrl())
                                .contains("https://github.com/orgs/octo/sso?authorization_request=abc"));
    }

    private static StubResponse errorJson(final HttpStatus status, final byte[] body) {
        return status(status).header(CONTENT_TYPE, "application/json").body(body);
    }

    private static byte[] jsonBytes(final String file) {
        return FileUtils.readBytes(GitHubClientErrorMappingIntegrationTest.class, file);
    }

    private Throwable probe(final GitHubClient client, final HttpCall call) {
        return catchThrowable(() -> {
            if (call == HttpCall.GET) {
                client.execute(io.github.piotr_janczukowicz.http.client.HttpCall.get(PROBE_PATH));
            } else {
                client.execute(io.github.piotr_janczukowicz.http.client.HttpCall.post(
                                PROBE_PATH,
                                HttpBody.of(GitHubJsonCodecs.defaults().encode(Map.of("ok", true))))
                        .withHeader(CONTENT_TYPE, "application/json"));
            }
        });
    }

    enum HttpCall {
        GET(HttpMethod.GET),
        POST(HttpMethod.POST);

        private final HttpMethod method;

        HttpCall(final HttpMethod method) {
            this.method = method;
        }

        HttpMethod method() {
            return method;
        }
    }
}
