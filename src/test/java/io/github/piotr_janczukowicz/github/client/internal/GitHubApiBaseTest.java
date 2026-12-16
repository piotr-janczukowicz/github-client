package io.github.piotr_janczukowicz.github.client.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.SoftAssertions.assertSoftly;

import io.github.piotr_janczukowicz.http.HttpMethod;
import io.github.piotr_janczukowicz.http.client.HttpOriginViolationException;
import io.github.piotr_janczukowicz.http.client.internal.HttpOriginGuard;
import io.github.piotr_janczukowicz.http.uri.ParsedUrl;
import io.github.piotr_janczukowicz.test.TestHosts;
import io.github.piotr_janczukowicz.testsupport.UnitTest;
import java.net.URI;
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

@UnitTest
class GitHubApiBaseTest {

    private static final URI GITHUB_API = URI.create("https://api.github.com/");

    @Test
    void of_shouldThrow_whenUriNull() {
        final Throwable thrown = catchThrowable(() -> GitHubApiBase.of(null));

        assertThat(thrown).isInstanceOf(NullPointerException.class).hasMessageContaining("uri");
    }

    @Test
    void apiUri_shouldAddTheTrailingSlash_whenTheUriHasNone() {
        final GitHubApiBase base = GitHubApiBase.of(URI.create("https://ghes.example.test/api/v3"));

        final URI apiUri = base.apiUri();

        assertThat(apiUri).isEqualTo(URI.create("https://ghes.example.test/api/v3/"));
    }

    @ParameterizedTest
    @MethodSource("io.github.piotr_janczukowicz.test.TestHosts#apiBases")
    void isGhes_shouldBeTrueOnlyForTheGhesBase_whenHostIsAnyApiBase(final URI base) {
        final GitHubApiBase apiBase = GitHubApiBase.of(base);

        assertThat(apiBase.isGhes()).isEqualTo(base.equals(TestHosts.GHES));
    }

    @ParameterizedTest
    @MethodSource("io.github.piotr_janczukowicz.test.TestHosts#apiBases")
    void consoleUri_shouldBeTheManageRootOfTheGhesHost_whenHostIsAnyApiBase(final URI base) {
        final Optional<URI> console = GitHubApiBase.of(base).consoleUri();

        assertThat(console)
                .isEqualTo(
                        base.equals(TestHosts.GHES)
                                ? Optional.of(URI.create("https://ghe.example/manage/v1/"))
                                : Optional.empty());
    }

    @ParameterizedTest
    @ValueSource(strings = {"https://my_host.example/", "http://under_score:8080/api/v3/", "urn:example:api"})
    void constructor_shouldRefuseAHostJavaCannotParse_whenTheUriHasNoHost(final String baseUri) {
        final URI base = URI.create(baseUri);

        final Throwable thrown = catchThrowable(() -> GitHubApiBase.of(base));

        assertThat(thrown).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("baseUri");
    }

    @Test
    void uploadsHost_shouldNameTheUploadsHost_whenHostIsGithubOrDataResidency() {
        assertSoftly(softly -> {
            softly.assertThat(GitHubApiBase.of(TestHosts.GITHUB).uploadsHost()).isEqualTo("uploads.github.com");
            softly.assertThat(GitHubApiBase.of(TestHosts.GHEC).uploadsHost()).isEqualTo("uploads.octocorp.ghe.com");
            softly.assertThat(GitHubApiBase.of(TestHosts.GHES).uploadsHost()).isNull();
        });
    }

    @ParameterizedTest
    @CsvSource({
        "https://api.ghe.com/",
        "https://octocorp.ghe.com/",
        "https://api.octocorp.example.com/",
        "https://ghe.example/prefix/api/v3/"
    })
    void uploadsHost_shouldBeNull_whenHostIsNeitherGithubNorDataResidency(final URI base) {
        assertThat(GitHubApiBase.of(base).uploadsHost()).isNull();
    }

    @ParameterizedTest
    @CsvSource({
        "https://api.github.com/, https://uploads.github.com/",
        "https://api.octocorp.ghe.com/, https://uploads.octocorp.ghe.com/",
        "https://ghe.example/api/v3/, https://ghe.example/api/uploads/",
        "https://ghe.example:8443/api/v3/, https://ghe.example:8443/api/uploads/"
    })
    void uploadsUri_shouldBeTheKnownUploadsOrigin_whenTheBaseIsStandard(final URI base, final URI expected) {
        assertThat(GitHubApiBase.of(base).uploadsUri()).contains(expected);
    }

    @ParameterizedTest
    @CsvSource({
        "https://api.github.com:8443/",
        "http://api.octocorp.ghe.com/",
        "http://api.github.com/",
        "https://proxy.example/"
    })
    void uploadsUri_shouldBeEmpty_whenTheBaseIsAProxyOrPlainHttp(final URI base) {
        assertThat(GitHubApiBase.of(base).uploadsUri()).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({
        "https://api.github.com/, https://api.github.com/graphql",
        "https://api.octocorp.ghe.com/, https://api.octocorp.ghe.com/graphql",
        "https://ghe.example/api/v3/, https://ghe.example/api/graphql",
        "https://ghe.example:8443/api/v3/, https://ghe.example:8443/api/graphql",
        "http://localhost:8080/, http://localhost:8080/graphql"
    })
    void graphqlUri_shouldBeTheGraphqlEndpoint_whenTheBaseIsAnyInstance(final URI base, final URI graphql) {
        assertThat(GitHubApiBase.of(base).graphqlUri()).isEqualTo(graphql);
    }

    @Test
    void requireTarget_shouldAllowUploadsHostOnlyForPost_whenTargetIsParsedUrl() {
        final HttpOriginGuard guard = GitHubApiBase.of(GITHUB_API).originGuard(null);
        final ParsedUrl upload = ParsedUrl.of(URI.create("https://uploads.github.com/repos/o/r/releases/1/assets"));

        assertThat(guard.requireTarget(HttpMethod.POST, upload)).isSameAs(upload);
        final Throwable thrown = catchThrowable(() -> guard.requireTarget(HttpMethod.GET, upload));

        assertThat(thrown).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void requireTarget_shouldAllowApiTarget_whenTargetIsParsedUrl() {
        final HttpOriginGuard guard = GitHubApiBase.of(GITHUB_API).originGuard(null);
        final ParsedUrl api = ParsedUrl.of(URI.create("https://api.github.com/user"));

        assertThat(guard.requireTarget(HttpMethod.GET, api)).isSameAs(api);
        assertThat(guard.requireTarget(HttpMethod.POST, api)).isSameAs(api);
    }

    @Test
    void requireTarget_shouldRejectOtherHosts_whenTargetIsParsedUrl() {
        final HttpOriginGuard guard = GitHubApiBase.of(GITHUB_API).originGuard(null);

        final Throwable thrown = catchThrowable(
                () -> guard.requireTarget(HttpMethod.POST, ParsedUrl.of(URI.create("https://evil.test/x"))));

        assertThat(thrown).isInstanceOf(IllegalArgumentException.class);
        assertThat(catchThrowable(() ->
                        guard.requireTarget(HttpMethod.POST, ParsedUrl.of(URI.create("http://uploads.github.com/x")))))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void requireTarget_shouldAllowGhesUploadsPath_whenTargetIsParsedUrl() {
        final HttpOriginGuard guard =
                GitHubApiBase.of(URI.create("https://ghe.example.test/api/v3/")).originGuard(null);
        final ParsedUrl upload = ParsedUrl.of(URI.create("https://ghe.example.test/api/uploads/repos/o/r/assets"));

        assertThat(guard.requireTarget(HttpMethod.POST, upload)).isSameAs(upload);
        final Throwable thrown = catchThrowable(() -> guard.requireTarget(HttpMethod.GET, upload));

        assertThat(thrown).isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @EnumSource(HttpMethod.class)
    void requireTarget_shouldRejectGhesManagePath_whenSameOriginForAnyMethod(final HttpMethod method) {
        final HttpOriginGuard guard =
                GitHubApiBase.of(URI.create("https://ghe.example.test/api/v3/")).originGuard(null);
        final ParsedUrl manage = ParsedUrl.of(URI.create("https://ghe.example.test/manage/v1/version"));

        final Throwable thrown = catchThrowable(() -> guard.requireTarget(method, manage));

        assertThat(thrown).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void requireTarget_shouldRejectGhesManagePath_whenTargetIsUri() {
        final HttpOriginGuard guard =
                GitHubApiBase.of(URI.create("https://ghe.example.test/api/v3/")).originGuard(null);
        final URI uri = URI.create("https://ghe.example.test/manage/v1/config/nodes");
        final ParsedUrl parsed = ParsedUrl.parse(uri);

        final Throwable thrown = catchThrowable(() -> guard.requireTarget(HttpMethod.GET, uri, parsed));

        assertThat(thrown).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void requireTarget_shouldReject_whenParsedUrlNull() {
        final HttpOriginGuard guard = GitHubApiBase.of(GITHUB_API).originGuard(null);

        final Throwable thrown = catchThrowable(() -> guard.requireTarget(HttpMethod.POST, null));

        assertThat(thrown).isInstanceOf(NullPointerException.class).hasMessageContaining("url");
        assertThat(catchThrowable(() -> guard.requireTarget(HttpMethod.GET, null)))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("url");
    }

    @Test
    void requireTarget_shouldThrow_whenUriNull() {
        final HttpOriginGuard guard = GitHubApiBase.of(GITHUB_API).originGuard(null);

        final Throwable thrown = catchThrowable(() -> guard.requireTarget(HttpMethod.GET, null, null));

        assertThat(thrown).isInstanceOf(NullPointerException.class).hasMessageContaining("uri");
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "not-a-http-url",
                "https://evil.example/users",
                "http://api.github.com/users",
                "https://api.github.com:8443/users"
            })
    void requireApiTarget_shouldThrow_whenOriginDiffers(final String uri) {
        final HttpOriginGuard guard = GitHubApiBase.of(GITHUB_API).originGuard(null);
        final URI requestUri = URI.create(uri);
        final ParsedUrl parsed = ParsedUrl.parse(requestUri);

        final Throwable thrown = catchThrowable(() -> guard.requireTarget(HttpMethod.GET, requestUri, parsed));

        assertThat(thrown).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("API base URI");
    }

    @Test
    void requireApiTarget_shouldThrow_whenPathEscapesGhesBase() {
        final HttpOriginGuard guard =
                GitHubApiBase.of(URI.create("https://ghe.example/api/v3/")).originGuard(null);
        final URI requestUri = URI.create("https://ghe.example/admin");
        final ParsedUrl parsed = ParsedUrl.parse(requestUri);

        final Throwable thrown = catchThrowable(() -> guard.requireTarget(HttpMethod.GET, requestUri, parsed));

        assertThat(thrown).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("API base URI");
    }

    @Test
    void requireApiTarget_shouldReturnUri_whenPathUnderGhesBase() {
        final HttpOriginGuard guard =
                GitHubApiBase.of(URI.create("https://ghe.example/api/v3/")).originGuard(null);
        final URI uri = URI.create("https://ghe.example/api/v3/users");

        final ParsedUrl parsed = ParsedUrl.parse(uri);

        final URI allowed = guard.requireTarget(HttpMethod.GET, uri, parsed).toUri();

        assertThat(allowed).isEqualTo(uri);
    }

    @ParameterizedTest
    @MethodSource("matchingOrigins")
    void requireApiTarget_shouldReturnUri_whenOriginMatches(final String base, final String requestUri) {
        final HttpOriginGuard guard = GitHubApiBase.of(URI.create(base)).originGuard(null);
        final URI uri = URI.create(requestUri);

        final ParsedUrl parsed = ParsedUrl.parse(uri);

        final URI allowed = guard.requireTarget(HttpMethod.GET, uri, parsed).toUri();

        assertThat(allowed).isEqualTo(uri);
    }

    private static Stream<Arguments> matchingOrigins() {
        return Stream.of(
                Arguments.of("https://api.github.com/", "https://api.github.com/users?page=2"),
                Arguments.of("https://api.github.com:443/", "https://api.github.com/users"),
                Arguments.of("http://example.test:80/", "http://example.test/users"));
    }

    @ParameterizedTest
    @MethodSource("allowedUploadPosts")
    void requireTargetPost_shouldReturnUri_whenOriginAllowed(final String base, final String requestUri) {
        final HttpOriginGuard guard = GitHubApiBase.of(URI.create(base)).originGuard(null);
        final URI uri = URI.create(requestUri);

        final ParsedUrl parsed = ParsedUrl.parse(uri);

        final URI allowed = guard.requireTarget(HttpMethod.POST, uri, parsed).toUri();

        assertThat(allowed).isEqualTo(uri);
    }

    private static Stream<Arguments> allowedUploadPosts() {
        return Stream.of(
                Arguments.of("https://api.github.com/", "https://uploads.github.com/repos/o/r/releases/1/assets"),
                Arguments.of(
                        "https://api.octocorp.ghe.com/",
                        "https://uploads.octocorp.ghe.com/repos/o/r/releases/1/assets"),
                Arguments.of("https://github.example.com/api/v3/", "https://github.example.com/api/v3/uploads/assets"),
                Arguments.of("http://api.github.com/", "http://api.github.com/repos/o/r/releases/1/assets"),
                Arguments.of("https://api.github.com:8443/", "https://api.github.com:8443/repos/o/r/releases/1/assets"),
                Arguments.of("https://api.github.com/", "https://api.github.com/repos/o/r/releases/1/assets"),
                Arguments.of(
                        "https://ghe.example/api/v3/", "https://ghe.example/api/uploads/repos/o/r/releases/1/assets"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"https://evil.example/upload", "http://uploads.github.com/upload"})
    void requireTargetPost_shouldThrow_whenOriginNotAllowed(final String uri) {
        final HttpOriginGuard guard = GitHubApiBase.of(GITHUB_API).originGuard(null);
        final URI requestUri = URI.create(uri);
        final ParsedUrl parsed = ParsedUrl.parse(requestUri);

        final Throwable thrown = catchThrowable(() -> guard.requireTarget(HttpMethod.POST, requestUri, parsed));

        assertThat(thrown).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("API base URI");
    }

    @ParameterizedTest
    @MethodSource("rejectedUploadPosts")
    void requireTargetPost_shouldThrow_whenUploadsOriginNotAllowed(final String base, final String requestUri) {
        final HttpOriginGuard guard = GitHubApiBase.of(URI.create(base)).originGuard(null);
        final URI uri = URI.create(requestUri);
        final ParsedUrl parsed = ParsedUrl.parse(uri);

        final Throwable thrown = catchThrowable(() -> guard.requireTarget(HttpMethod.POST, uri, parsed));

        assertThat(thrown).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("API base URI");
    }

    private static Stream<Arguments> rejectedUploadPosts() {
        return Stream.of(
                Arguments.of("https://api.example.com/", "https://uploads.example.com/repos/o/r/releases/1/assets"),
                Arguments.of(
                        "https://octocorp.ghe.com/", "https://uploads.octocorp.ghe.com/repos/o/r/releases/1/assets"),
                Arguments.of(
                        "https://github.example.com/api/v3/", "https://uploads.github.com/repos/o/r/releases/1/assets"),
                Arguments.of("https://ghe.example/api/v3/", "https://ghe.example/other/"),
                Arguments.of("https://api.ghe.com/", "https://uploads.ghe.com/repos/o/r/releases/1/assets"));
    }

    @Test
    void requireTargetPost_shouldThrow_whenUriNull() {
        final HttpOriginGuard guard = GitHubApiBase.of(GITHUB_API).originGuard(null);

        final Throwable thrown = catchThrowable(() -> guard.requireTarget(HttpMethod.POST, null, null));

        assertThat(thrown).isInstanceOf(NullPointerException.class).hasMessageContaining("uri");
    }

    @Test
    void requireApiTarget_shouldReturnUri_whenHttpOriginMatchesOnDefaultPort() {
        final HttpOriginGuard guard =
                GitHubApiBase.of(URI.create("http://example.test/")).originGuard(null);
        final URI uri = URI.create("http://example.test/users");

        final ParsedUrl parsed = ParsedUrl.parse(uri);

        final URI allowed = guard.requireTarget(HttpMethod.GET, uri, parsed).toUri();

        assertThat(allowed).isEqualTo(uri);
    }

    @Test
    void requireTargetPost_shouldThrow_whenUploadsSchemeDiffersFromApiBase() {
        final HttpOriginGuard guard = GitHubApiBase.of(GITHUB_API).originGuard(null);
        final URI requestUri = URI.create("http://uploads.github.com/repos/o/r/releases/1/assets");
        final ParsedUrl parsed = ParsedUrl.parse(requestUri);

        final Throwable thrown = catchThrowable(() -> guard.requireTarget(HttpMethod.POST, requestUri, parsed));

        assertThat(thrown).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("API base URI");
    }

    @Test
    void requireTargetPost_shouldThrow_whenUploadsPortDiffersFromApiBase() {
        final HttpOriginGuard guard = GitHubApiBase.of(GITHUB_API).originGuard(null);
        final URI requestUri = URI.create("https://uploads.github.com:8443/repos/o/r/releases/1/assets");
        final ParsedUrl parsed = ParsedUrl.parse(requestUri);

        final Throwable thrown = catchThrowable(() -> guard.requireTarget(HttpMethod.POST, requestUri, parsed));

        assertThat(thrown).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("API base URI");
    }

    @Test
    void requireTargetPost_shouldThrow_whenGhesUploadsPathHasDotSegment() {
        final HttpOriginGuard guard =
                GitHubApiBase.of(URI.create("https://ghe.example/api/v3/")).originGuard(null);
        final URI uri = URI.create("https://ghe.example/api/uploads/%2e%2e/secret");
        final ParsedUrl parsed = ParsedUrl.parse(uri);

        final Throwable thrown = catchThrowable(() -> guard.requireTarget(HttpMethod.POST, uri, parsed));

        assertThat(thrown).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("API base URI");
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "https://ghe.example/api/uploads/../../secret",
                "https://ghe.example/api/uploads/%2e%2e/%2e%2e/secret"
            })
    void requireTarget_shouldThrow_whenGhesUploadsParsedUrlEscapesViaDotSegments(final String uri) {
        final HttpOriginGuard guard =
                GitHubApiBase.of(URI.create("https://ghe.example/api/v3/")).originGuard(null);
        final ParsedUrl url = ParsedUrl.of(URI.create(uri));

        final Throwable thrown = catchThrowable(() -> guard.requireTarget(HttpMethod.POST, url));

        assertThat(thrown).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("API base URI");
    }

    @Test
    void requireTargetPost_shouldThrow_whenGhesUploadsPathHasLiteralDotSegment() {
        final HttpOriginGuard guard =
                GitHubApiBase.of(URI.create("https://ghe.example/api/v3/")).originGuard(null);
        final URI uri = URI.create("https://ghe.example/api/uploads/../secret");
        final ParsedUrl parsed = ParsedUrl.parse(uri);

        final Throwable thrown = catchThrowable(() -> guard.requireTarget(HttpMethod.POST, uri, parsed));

        assertThat(thrown).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("API base URI");
    }

    @Test
    void requireTarget_shouldCheckLikeAnyOtherMethod_whenPostHasNoParsedUrl() {
        final HttpOriginGuard guard = GitHubApiBase.of(GITHUB_API).originGuard(null);
        final URI target = URI.create("https://uploads.github.com/repos/o/r/releases/1/assets");

        final Throwable thrown = catchThrowable(() -> guard.requireTarget(HttpMethod.POST, target, null));

        assertThat(thrown).isInstanceOf(HttpOriginViolationException.class);
    }

    @Test
    void requireTarget_shouldAllowPostToConfiguredUploads_whenOriginMatches() {
        final HttpOriginGuard guard = GitHubApiBase.of(URI.create("http://127.0.0.1:8080/"))
                .originGuard(URI.create("http://127.0.0.1:9090/up/"));
        final ParsedUrl upload = ParsedUrl.of(URI.create("http://127.0.0.1:9090/up/repos/o/r/releases/1/assets"));
        final ParsedUrl elsewhere = ParsedUrl.of(URI.create("http://127.0.0.1:9090/other"));

        assertThat(guard.requireTarget(HttpMethod.POST, upload)).isSameAs(upload);
        assertThat(catchThrowable(() -> guard.requireTarget(HttpMethod.GET, upload)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(catchThrowable(() -> guard.requireTarget(HttpMethod.POST, elsewhere)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void requireTarget_shouldRejectDotSegments_whenConfiguredUploadsTargetIsRawUri() {
        final HttpOriginGuard guard = GitHubApiBase.of(URI.create("http://127.0.0.1:8080/"))
                .originGuard(URI.create("http://127.0.0.1:9090/up/"));
        final URI raw = URI.create("http://127.0.0.1:9090/up/../x");

        assertThat(catchThrowable(() -> guard.requireTarget(HttpMethod.POST, raw, ParsedUrl.of(raw))))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"https://127.0.0.1:9090/up/x", "http://127.0.0.2:9090/up/x", "http://127.0.0.1:9091/up/x"})
    void requireTarget_shouldRejectPost_whenOriginDiffersFromConfiguredUploads(final String target) {
        final HttpOriginGuard guard = GitHubApiBase.of(URI.create("http://127.0.0.1:8080/"))
                .originGuard(URI.create("http://127.0.0.1:9090/up/"));

        assertThat(catchThrowable(() -> guard.requireTarget(HttpMethod.POST, ParsedUrl.of(URI.create(target)))))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void requireTarget_shouldAllowRawUriPost_whenConfiguredUploadsMatch() {
        final HttpOriginGuard guard = GitHubApiBase.of(URI.create("http://127.0.0.1:8080/"))
                .originGuard(URI.create("http://127.0.0.1:9090/up/"));
        final URI raw = URI.create("http://127.0.0.1:9090/up/x");
        final ParsedUrl parsed = ParsedUrl.of(raw);

        assertThat(guard.requireTarget(HttpMethod.POST, raw, parsed)).isSameAs(parsed);
    }

    @Test
    void requireTarget_shouldAllowAPostToTheGraphqlEndpoint_whenTheHostIsAnEnterpriseServer() {
        final HttpOriginGuard guard =
                GitHubApiBase.of(URI.create("https://ghe.example/api/v3/")).originGuard(null);
        final URI uri = URI.create("https://ghe.example/api/graphql");
        final ParsedUrl url = ParsedUrl.of(uri);

        assertThat(guard.requireTarget(HttpMethod.POST, url)).isSameAs(url);
        assertThat(guard.requireTarget(HttpMethod.POST, uri, url)).isSameAs(url);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "https://ghe.example/api/graphql/x",
                "https://other.example/api/graphql",
                "https://ghe.example/api/graphql2",
                "https://ghe.example:444/api/graphql"
            })
    void requireTarget_shouldRefuseAPost_whenThePathOrOriginIsNotTheGraphqlEndpoint(final String target) {
        final HttpOriginGuard guard =
                GitHubApiBase.of(URI.create("https://ghe.example/api/v3/")).originGuard(null);
        final ParsedUrl url = ParsedUrl.of(URI.create(target));

        final Throwable thrown = catchThrowable(() -> guard.requireTarget(HttpMethod.POST, url));

        assertThat(thrown).isInstanceOf(HttpOriginViolationException.class);
    }

    @Test
    void requireTarget_shouldRefuseAGet_whenTheTargetIsTheGraphqlEndpointOfAnEnterpriseServer() {
        final HttpOriginGuard guard =
                GitHubApiBase.of(URI.create("https://ghe.example/api/v3/")).originGuard(null);
        final ParsedUrl url = ParsedUrl.of(URI.create("https://ghe.example/api/graphql"));

        final Throwable thrown = catchThrowable(() -> guard.requireTarget(HttpMethod.GET, url));

        assertThat(thrown).isInstanceOf(HttpOriginViolationException.class);
    }

    @Test
    void requireTarget_shouldRefuseAPostToTheEnterprisePath_whenTheHostIsGithub() {
        final HttpOriginGuard guard =
                GitHubApiBase.of(URI.create("https://proxy.example/github/")).originGuard(null);
        final ParsedUrl url = ParsedUrl.of(URI.create("https://proxy.example/api/graphql"));

        final Throwable thrown = catchThrowable(() -> guard.requireTarget(HttpMethod.POST, url));

        assertThat(thrown).isInstanceOf(HttpOriginViolationException.class);
    }

    @Test
    void originGuard_shouldRefuseAPost_whenTheUploadsHostUriHasDotSegments() {
        final HttpOriginGuard guard = GitHubApiBase.of(GITHUB_API).originGuard(null);
        final URI uri = URI.create("https://uploads.github.com/repos/o/r/../../../x");

        final Throwable thrown = catchThrowable(() -> guard.requireTarget(HttpMethod.POST, uri, ParsedUrl.parse(uri)));

        assertThat(thrown).isInstanceOf(HttpOriginViolationException.class);
    }
}
