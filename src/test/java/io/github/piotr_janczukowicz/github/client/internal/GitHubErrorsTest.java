package io.github.piotr_janczukowicz.github.client.internal;

import static io.github.piotr_janczukowicz.github.GitHubHeaders.RATE_LIMIT_REMAINING;
import static io.github.piotr_janczukowicz.github.GitHubHeaders.RATE_LIMIT_RESET;
import static io.github.piotr_janczukowicz.github.GitHubHeaders.REQUEST_ID;
import static io.github.piotr_janczukowicz.github.GitHubHeaders.SSO;
import static io.github.piotr_janczukowicz.http.HttpHeaderNames.LOCATION;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.SoftAssertions.assertSoftly;

import io.github.piotr_janczukowicz.github.client.exception.GitHubApiException;
import io.github.piotr_janczukowicz.github.client.exception.GitHubForbiddenException;
import io.github.piotr_janczukowicz.github.client.exception.GitHubNotFoundException;
import io.github.piotr_janczukowicz.github.client.exception.GitHubRateLimitException;
import io.github.piotr_janczukowicz.github.client.exception.GitHubUnauthorizedException;
import io.github.piotr_janczukowicz.github.client.exception.GitHubValidationError;
import io.github.piotr_janczukowicz.github.client.exception.GitHubValidationException;
import io.github.piotr_janczukowicz.http.HttpBody;
import io.github.piotr_janczukowicz.http.HttpErrorBodies;
import io.github.piotr_janczukowicz.http.HttpHeaders;
import io.github.piotr_janczukowicz.http.HttpMethod;
import io.github.piotr_janczukowicz.http.HttpResponse;
import io.github.piotr_janczukowicz.http.HttpStatus;
import io.github.piotr_janczukowicz.http.client.HttpCall;
import io.github.piotr_janczukowicz.http.client.internal.ErrorBodyReader;
import io.github.piotr_janczukowicz.testsupport.UnitTest;
import io.github.piotr_janczukowicz.util.FileUtils;
import java.net.URI;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

@UnitTest
class GitHubErrorsTest {

    private static final URI REQUEST_URI = URI.create("https://api.github.com/search?q=e409");

    @Test
    void toException_shouldMapStatus_whenKnownError() {
        assertSoftly(softly -> {
            softly.assertThat(exception(401, HttpHeaders.empty(), "{}")).isInstanceOf(GitHubApiException.class);
            softly.assertThat(exception(403, HttpHeaders.empty(), "{}")).isInstanceOf(GitHubForbiddenException.class);
            softly.assertThat(exception(404, HttpHeaders.empty(), "{}")).isInstanceOf(GitHubApiException.class);
            softly.assertThat(exception(304, HttpHeaders.empty(), "{}")).isInstanceOf(GitHubApiException.class);
            softly.assertThat(exception(422, HttpHeaders.empty(), "{\"errors\":[{\"field\":\"title\"}]}"))
                    .isInstanceOf(GitHubValidationException.class);
            softly.assertThat(exception(400, HttpHeaders.empty(), "{}")).isInstanceOf(GitHubApiException.class);
        });
    }

    @Test
    void toException_shouldReplaceControlCharactersInTheMessageAndTheItems_whenTheBodyHoldsThem() {
        final String json = "{\"message\":\"Bad\\nWARN forged\\u001b[0m\","
                + "\"errors\":[{\"resource\":\"Issue\\r\",\"field\":\"ti\\ttle\",\"code\":\"invalid\\n\","
                + "\"message\":\"no\\u0085pe\"}]}";

        final Parsed parsed = parsed(json.getBytes(StandardCharsets.UTF_8), 422, StandardCharsets.UTF_8);

        assertSoftly(softly -> {
            softly.assertThat(parsed.message()).isEqualTo("Bad WARN forged [0m");
            softly.assertThat(parsed.errors())
                    .singleElement()
                    .extracting(
                            GitHubValidationError::resource,
                            GitHubValidationError::field,
                            GitHubValidationError::code,
                            GitHubValidationError::message)
                    .containsExactly("Issue ", "ti tle", "invalid ", "no pe");
            softly.assertThat(parsed.rawBody()).contains("\\n");
        });
    }

    @Test
    void toException_shouldReplaceControlCharactersInTheDocumentationUrl_whenTheBodyHoldsThem() {
        final String json = "{\"message\":\"Bad\",\"documentation_url\":\"https://docs.example.test/\\nforged\"}";

        final Parsed parsed = parsed(json.getBytes(StandardCharsets.UTF_8), 422, StandardCharsets.UTF_8);

        assertThat(parsed.documentationUrl()).isEqualTo("https://docs.example.test/ forged");
    }

    @Test
    void toException_shouldReplaceLineSeparatorsAndBidirectionalMarks_whenTheBodyHoldsThem() {
        final String json = "{\"message\":\"a\u2028b\u202ec\u200bd\ufeffe\","
                + "\"documentation_url\":\"https://docs.example.test/\u2029x\"}";

        final Parsed parsed = parsed(json.getBytes(StandardCharsets.UTF_8), 422, StandardCharsets.UTF_8);

        assertSoftly(softly -> {
            softly.assertThat(parsed.message()).isEqualTo("a b c d e");
            softly.assertThat(parsed.documentationUrl()).isEqualTo("https://docs.example.test/ x");
        });
    }

    @Test
    void toException_shouldIgnoreTheDocumentationUrl_whenItIsBlank() {
        final String json = "{\"message\":\"Bad\",\"documentation_url\":\"  \"}";

        final Parsed parsed = parsed(json.getBytes(StandardCharsets.UTF_8), 422, StandardCharsets.UTF_8);

        assertThat(parsed.documentationUrl()).isNull();
    }

    @Test
    void toException_shouldUseTheStatusMessage_whenTheMessageHoldsOnlyControlCharacters() {
        final String json = "{\"message\":\"\\u0001\\u0002\"}";

        final Parsed parsed = parsed(json.getBytes(StandardCharsets.UTF_8), 422, StandardCharsets.UTF_8);

        assertThat(parsed.message()).isEqualTo("GitHub API request failed with HTTP 422");
    }

    @ParameterizedTest
    @ValueSource(ints = {301, 302, 307})
    void toException_shouldDropLocationHeader_whenRedirectStatus(final int status) {
        final HttpHeaders headers = HttpHeaders.empty()
                .with(LOCATION, "https://objects.example.test/file?X-Amz-Signature=secret")
                .with("X-A", "b");

        final GitHubApiException exception = exception(status, headers, "{}");

        assertThat(exception.headers()).isEqualTo(HttpHeaders.of("X-A", "b"));
    }

    @ParameterizedTest
    @MethodSource("metadataCases")
    void toException_shouldExposeRequestMetadata_whenMapped(
            final int status, final HttpHeaders headers, final String body) {
        final GitHubApiException exception = exception(status, headers, body);

        assertSoftly(softly -> {
            softly.assertThat(exception.requestId()).contains("req-1");
            softly.assertThat(exception.method()).contains(HttpMethod.GET);
            softly.assertThat(exception.uri()).contains(REQUEST_URI);
        });
    }

    @Test
    void toException_shouldParseSsoUrl_whenHeaderPresent() {
        final GitHubForbiddenException exception = (GitHubForbiddenException) exception(
                403,
                HttpHeaders.of(SSO, "required; url=https://github.com/orgs/o/sso; extra", REQUEST_ID, "req-1"),
                "{}");

        assertThat(exception.ssoUrl()).contains("https://github.com/orgs/o/sso");
    }

    @Test
    void toException_shouldParseSsoUrl_whenHeaderHasNoSemicolon() {
        final GitHubForbiddenException exception = (GitHubForbiddenException)
                exception(403, HttpHeaders.of(SSO, "url=https://github.com/orgs/o/sso"), "{}");

        assertThat(exception.ssoUrl()).contains("https://github.com/orgs/o/sso");
    }

    @Test
    void toException_shouldOmitSsoUrl_whenHeaderHasNoUrl() {
        final GitHubForbiddenException exception =
                (GitHubForbiddenException) exception(403, HttpHeaders.of(SSO, "required"), "{}");

        assertThat(exception.ssoUrl()).isEmpty();
    }

    @Test
    void toException_shouldMapRateLimit_whenRemainingIsZero() {
        final GitHubApiException exception =
                exception(403, HttpHeaders.of(RATE_LIMIT_REMAINING, "0", RATE_LIMIT_RESET, "1"), "{}");

        assertThat(exception).isInstanceOf(GitHubRateLimitException.class);
    }

    @Test
    void toException_shouldMapForbidden_whenAuthenticationLockedOut() {
        final HttpHeaders headers = HttpHeaders.of(RATE_LIMIT_REMAINING, "4999", RATE_LIMIT_RESET, "1");
        final String body = "{\"message\":\"Forbidden\"}";

        final GitHubApiException exception = exception(403, headers, body);

        assertThat(exception).isInstanceOf(GitHubForbiddenException.class);
    }

    @Test
    void toException_shouldKeepAbsoluteQueryUri_whenProvided() {
        final HttpCall request = HttpCall.get("/search").withQuery(Map.of("q", "e409"));

        final GitHubApiException exception = GitHubErrors.toException(
                request.method(),
                new HttpResponse(400, HttpHeaders.empty(), HttpBody.of("{}".getBytes(StandardCharsets.UTF_8))),
                REQUEST_URI,
                Clock.systemUTC());

        assertSoftly(softly -> {
            softly.assertThat(exception.uri()).contains(REQUEST_URI);
            softly.assertThat(exception.uri().orElseThrow().isAbsolute()).isTrue();
            softly.assertThat(exception.uri().orElseThrow().getQuery()).isEqualTo("q=e409");
        });
    }

    @Test
    void toException_shouldUseAbsentBody_whenNoBytes() {
        final GitHubApiException exception = GitHubErrors.toException(
                HttpMethod.GET,
                new HttpResponse(400, HttpHeaders.empty(), HttpBody.absent()),
                REQUEST_URI,
                Clock.systemUTC());

        assertThat(exception).isInstanceOf(GitHubApiException.class);
    }

    @Test
    void toException_shouldScrubValidationFields_whenTheBodyCarriesControlCharacters() {
        final String json = "{\"message\":\"Bad\",\"errors\":[\"plain\\nforged\","
                + "{\"resource\":\"Is\\u001bsue\",\"field\":\"ti\\u2028tle\"}]}";

        final Parsed parsed = parsed(json.getBytes(StandardCharsets.UTF_8), 422, StandardCharsets.UTF_8);

        assertThat(parsed.errors())
                .containsExactly(
                        new GitHubValidationError(null, null, null, "plain forged"),
                        new GitHubValidationError("Is sue", "ti tle", null, null));
    }

    @Test
    void map_shouldReturnNotFoundWithGitHubMessage_whenDefaultCodecAndStatus404() {
        final GitHubErrors errors = new GitHubErrors(Clock.systemUTC());
        final HttpResponse response = new HttpResponse(
                HttpStatus.NOT_FOUND.code(),
                HttpHeaders.empty(),
                HttpBody.of("{\"message\":\"Not Found\"}".getBytes(StandardCharsets.UTF_8)));

        final RuntimeException exception = errors.map(HttpMethod.GET, response, REQUEST_URI);

        assertThat(exception).isInstanceOf(GitHubNotFoundException.class).hasMessageContaining("Not Found");
    }

    @Test
    void redirectFailure_shouldReturnAGitHubApiException_whenARedirectFails() {
        final GitHubErrors errors = new GitHubErrors(Clock.systemUTC());
        final HttpResponse response =
                new HttpResponse(302, HttpHeaders.of(LOCATION, "https://elsewhere.example/"), HttpBody.absent());

        final RuntimeException exception =
                errors.redirectFailure(response, "redirect refused", "raw", HttpMethod.GET, REQUEST_URI);

        assertThat(exception)
                .isExactlyInstanceOf(GitHubApiException.class)
                .hasMessage("redirect refused")
                .extracting(failure -> ((GitHubApiException) failure).statusCode())
                .isEqualTo(302);
    }

    @Test
    void constructor_shouldThrowNullPointerException_whenTheClockIsNull() {
        final Throwable thrown = catchThrowable(() -> new GitHubErrors(null));

        assertThat(thrown).isInstanceOf(NullPointerException.class).hasMessageContaining("clock");
    }

    private record Parsed(
            String message, String documentationUrl, List<GitHubValidationError> errors, String rawBody) {}

    private static Parsed parsed(final byte[] bytes, final int status, final Charset charset) {
        final HttpHeaders headers = HttpHeaders.of("Content-Type", "text/plain; charset=" + charset.name());
        return parsedOf(GitHubErrors.toException(
                HttpMethod.GET, new HttpResponse(status, headers, HttpBody.of(bytes)), REQUEST_URI, Clock.systemUTC()));
    }

    private static Parsed parsedAbsent(final int status) {
        return parsedOf(GitHubErrors.toException(
                HttpMethod.GET,
                new HttpResponse(status, HttpHeaders.empty(), HttpBody.absent()),
                REQUEST_URI,
                Clock.systemUTC()));
    }

    private static Parsed parsedOf(final GitHubApiException exception) {
        return new Parsed(
                exception.getMessage(),
                exception.documentationUrl().orElse(null),
                exception instanceof GitHubValidationException validation ? validation.errors() : List.of(),
                exception.body().orElse(null));
    }

    private static Stream<Arguments> metadataCases() {
        final HttpHeaders id = HttpHeaders.of(REQUEST_ID, "req-1");
        return Stream.of(
                Arguments.of(304, id, "{}"),
                Arguments.of(401, id, "{}"),
                Arguments.of(403, id, "{}"),
                Arguments.of(403, HttpHeaders.of(REQUEST_ID, "req-1", SSO, "url=https://github.com/orgs/o/sso"), "{}"),
                Arguments.of(404, id, "{}"),
                Arguments.of(422, id, "{\"errors\":[{\"field\":\"title\"}]}"),
                Arguments.of(429, id, "{}"),
                Arguments.of(500, id, "{}"));
    }

    private static GitHubApiException exception(final int status, final HttpHeaders headers, final String body) {
        return GitHubErrors.toException(
                HttpMethod.GET,
                new HttpResponse(status, headers, HttpBody.of(body.getBytes(StandardCharsets.UTF_8))),
                REQUEST_URI,
                Clock.systemUTC());
    }

    @Test
    void toException_shouldMapToDedicatedTypes_whenTheStatusIsUnauthorizedOrNotFound() {
        assertSoftly(softly -> {
            softly.assertThat(exception(401, HttpHeaders.empty(), "{}"))
                    .isInstanceOf(GitHubUnauthorizedException.class);
            softly.assertThat(exception(404, HttpHeaders.empty(), "{}")).isInstanceOf(GitHubNotFoundException.class);
        });
    }

    @Test
    void toException_shouldCapRawBody_whenBodyIsHuge() {
        final String body = "x".repeat(HttpErrorBodies.MAX_RAW_BODY_CHARS + 500);

        final GitHubApiException error = exception(500, HttpHeaders.empty(), body);

        assertThat(error.body()).hasValueSatisfying(raw -> assertThat(raw).hasSize(HttpErrorBodies.MAX_RAW_BODY_CHARS));
    }

    @Test
    void toException_shouldReturnMessageAndDocs_whenBodyValid() {
        final byte[] bytes = FileUtils.readBytes(GitHubErrorsTest.class, "not-found.json");

        final Parsed parsed = parsed(bytes, 404, StandardCharsets.UTF_8);

        assertSoftly(softly -> {
            softly.assertThat(parsed.message()).isEqualTo("Not Found");
            softly.assertThat(parsed.documentationUrl()).isEqualTo("https://docs.github.com/rest");
            softly.assertThat(parsed.errors()).isEmpty();
            softly.assertThat(parsed.rawBody()).contains("Not Found");
        });
    }

    @Test
    void toException_shouldReturnErrorItems_whenValidationErrorsPresent() {
        final byte[] bytes = FileUtils.readBytes(GitHubErrorsTest.class, "validation-failed-title.json");

        final Parsed parsed = parsed(bytes, 422, StandardCharsets.UTF_8);

        assertSoftly(softly -> {
            softly.assertThat(parsed.message()).isEqualTo("Validation Failed");
            softly.assertThat(parsed.errors())
                    .containsExactly(
                            new GitHubValidationError(null, "title", "missing_field", "title cannot be empty"));
        });
    }

    @Test
    void toException_shouldReturnEmptyErrors_whenErrorsArrayEmpty() {
        final byte[] bytes = FileUtils.readBytes(GitHubErrorsTest.class, "validation-failed-empty-errors.json");

        final Parsed parsed = parsed(bytes, 422, StandardCharsets.UTF_8);

        assertThat(parsed.errors()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"blank-message.json", "not-an-object.json", "json-null.json", "message-number.json"})
    void toException_shouldUseFallbackMessage_whenMessageUnusable(final String resource) {
        final byte[] bytes = FileUtils.readBytes(GitHubErrorsTest.class, resource);

        final Parsed parsed = parsed(bytes, 400, StandardCharsets.UTF_8);

        assertThat(parsed.message()).isEqualTo("GitHub API request failed with HTTP 400");
    }

    @Test
    void toException_shouldMapStringErrorItems_whenErrorsAreStrings() {
        final byte[] bytes = FileUtils.readBytes(GitHubErrorsTest.class, "validation-failed-string-errors.json");

        final Parsed parsed = parsed(bytes, 422, StandardCharsets.UTF_8);

        assertThat(parsed.errors())
                .containsExactly(
                        new GitHubValidationError(null, null, null, "first"),
                        new GitHubValidationError(null, null, null, "second"));
    }

    @Test
    void toException_shouldKeepMessage_whenErrorsAreMixed() {
        final byte[] bytes = FileUtils.readBytes(GitHubErrorsTest.class, "validation-failed-mixed-errors.json");

        final Parsed parsed = parsed(bytes, 422, StandardCharsets.UTF_8);

        assertSoftly(softly -> {
            softly.assertThat(parsed.message()).isEqualTo("Validation Failed");
            softly.assertThat(parsed.errors())
                    .containsExactly(
                            new GitHubValidationError(null, null, null, "plain"),
                            new GitHubValidationError("Issue", "title", "missing_field", "needed"));
        });
    }

    @Test
    void toException_shouldSkipNonObjectErrorItems_whenErrorsAreMixedTypes() {
        final byte[] bytes = FileUtils.readBytes(GitHubErrorsTest.class, "validation-failed-skipped-errors.json");

        final Parsed parsed = parsed(bytes, 422, StandardCharsets.UTF_8);

        assertSoftly(softly -> {
            softly.assertThat(parsed.message()).isEqualTo("Validation Failed");
            softly.assertThat(parsed.errors()).containsExactly(new GitHubValidationError(null, "title", null, null));
        });
    }

    @Test
    void toException_shouldIgnoreErrors_whenErrorsIsNotArray() {
        final byte[] bytes = FileUtils.readBytes(GitHubErrorsTest.class, "errors-not-array.json");

        final Parsed parsed = parsed(bytes, 422, StandardCharsets.UTF_8);

        assertSoftly(softly -> {
            softly.assertThat(parsed.message()).isEqualTo("Validation Failed");
            softly.assertThat(parsed.errors()).isEmpty();
        });
    }

    @Test
    void toException_shouldUseFallbackMessage_whenBodyEmpty() {
        final Parsed parsed = parsed(new byte[0], 400, StandardCharsets.UTF_8);

        assertSoftly(softly -> {
            softly.assertThat(parsed.message()).isEqualTo("GitHub API request failed with HTTP 400");
            softly.assertThat(parsed.errors()).isEmpty();
        });
    }

    @Test
    void toException_shouldUseFallbackMessage_whenBodyIsNotJson() {
        final byte[] bytes = FileUtils.readBytes(GitHubErrorsTest.class, "not-json.txt");

        final Parsed parsed = parsed(bytes, 400, StandardCharsets.UTF_8);

        assertSoftly(softly -> {
            softly.assertThat(parsed.message()).isEqualTo("GitHub API request failed with HTTP 400");
            softly.assertThat(parsed.documentationUrl()).isNull();
            softly.assertThat(parsed.errors()).isEmpty();
            softly.assertThat(parsed.rawBody()).startsWith("not json");
        });
    }

    @Test
    void toException_shouldUseTheFallbackWithoutRawBody_whenTheBodyIsAbsent() {
        final Parsed parsed = parsedAbsent(409);

        assertSoftly(softly -> {
            softly.assertThat(parsed.message()).isEqualTo("GitHub API request failed with HTTP 409");
            softly.assertThat(parsed.documentationUrl()).isNull();
            softly.assertThat(parsed.errors()).isEmpty();
            softly.assertThat(parsed.rawBody()).isNull();
        });
    }

    @Test
    void toException_shouldCapRawBodyAtTheLimit_whenTheBodyHasNoJson() {
        final byte[] bytes = "x".repeat(3 * HttpErrorBodies.MAX_RAW_BODY_CHARS).getBytes(StandardCharsets.UTF_8);

        final Parsed parsed = parsed(bytes, 502, StandardCharsets.UTF_8);

        assertThat(parsed.rawBody()).hasSize(HttpErrorBodies.MAX_RAW_BODY_CHARS);
    }

    @Test
    void toException_shouldParseJson_whenBodyIsExactlyTheLimit() {
        final String json = "{\"message\":\"parsed\"}";
        final byte[] bytes =
                (json + " ".repeat(ErrorBodyReader.MAX_JSON_BYTES - json.length())).getBytes(StandardCharsets.UTF_8);

        final Parsed parsed = parsed(bytes, 502, StandardCharsets.UTF_8);

        assertThat(bytes).hasSize(ErrorBodyReader.MAX_JSON_BYTES);
        assertThat(parsed.message()).isEqualTo("parsed");
    }

    @Test
    void toException_shouldNotParseJson_whenBodyIsLargerThanTheLimit() {
        final byte[] bytes = ("{\"message\":\"parsed\"}" + " ".repeat(ErrorBodyReader.MAX_JSON_BYTES))
                .getBytes(StandardCharsets.UTF_8);

        final Parsed parsed = parsed(bytes, 502, StandardCharsets.UTF_8);

        assertSoftly(softly -> {
            softly.assertThat(parsed.message()).isEqualTo("GitHub API request failed with HTTP 502");
            softly.assertThat(parsed.rawBody()).startsWith("{\"message\":\"parsed\"}");
        });
    }

    @Test
    void toException_shouldDecodeRawBody_whenCharsetGiven() {
        final byte[] bytes = "café".getBytes(StandardCharsets.ISO_8859_1);

        final Parsed parsed = parsed(bytes, 502, StandardCharsets.ISO_8859_1);

        assertThat(parsed.rawBody()).isEqualTo("café");
    }
}
