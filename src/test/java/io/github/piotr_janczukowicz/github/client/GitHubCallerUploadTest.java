package io.github.piotr_janczukowicz.github.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.SoftAssertions.assertSoftly;

import io.github.piotr_janczukowicz.http.HttpBody;
import io.github.piotr_janczukowicz.http.HttpMethod;
import io.github.piotr_janczukowicz.http.client.HttpCall;
import io.github.piotr_janczukowicz.http.client.HttpOriginViolationException;
import io.github.piotr_janczukowicz.http.transport.HttpTransport;
import io.github.piotr_janczukowicz.test.TestClients;
import io.github.piotr_janczukowicz.test.TestHosts;
import io.github.piotr_janczukowicz.test.http.HttpTransportMocks;
import io.github.piotr_janczukowicz.testsupport.UnitTest;
import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

@UnitTest
class GitHubCallerUploadTest {

    private static final String ASSETS = "/repos/octo/hello/releases/1/assets";

    @ParameterizedTest
    @CsvSource({
        "https://api.github.com/,https://uploads.github.com/repos/octo/hello/releases/1/assets",
        "https://api.octocorp.ghe.com/,https://uploads.octocorp.ghe.com/repos/octo/hello/releases/1/assets",
        "https://ghe.example/api/v3/,https://ghe.example/api/uploads/repos/octo/hello/releases/1/assets"
    })
    void uploadCall_shouldAimAtTheUploadsOrigin_whenBaseKnown(final String base, final String expected) {
        final GitHubCaller caller = caller(URI.create(base));
        final HttpBody body = HttpBody.of(new byte[] {1});
        final HttpCall call = HttpCall.of(HttpMethod.POST, ASSETS)
                .withQuery(Map.of("name", "a.zip"))
                .withHeader("X-Test", "1")
                .withBody(body);

        final HttpCall uploads = caller.uploadCall(call);

        assertSoftly(softly -> {
            softly.assertThat(uploads.target()).isEqualTo(new HttpCall.AbsoluteUri(URI.create(expected)));
            softly.assertThat(uploads.method()).isEqualTo(HttpMethod.POST);
            softly.assertThat(uploads.query()).containsEntry("name", List.of("a.zip"));
            softly.assertThat(uploads.headers().get("X-Test")).contains("1");
            softly.assertThat(uploads.body()).isEqualTo(body);
        });
    }

    @Test
    void uploadCall_shouldAimAtTheConfiguredUploadsBase_whenSet() {
        final GitHubClientConfiguration configuration = GitHubClientConfiguration.builder()
                .settings(s -> s.baseUri(URI.create("http://localhost:8080/")))
                .uploadsUri(URI.create("http://localhost:9090/"))
                .build();
        final GitHubCaller caller =
                GitHubCaller.of(TestGitHubClients.defaultStack(HttpTransportMocks.mock(), configuration));

        final HttpCall uploads = caller.uploadCall(HttpCall.of(HttpMethod.POST, ASSETS));

        assertThat(uploads.target()).isEqualTo(new HttpCall.AbsoluteUri(URI.create("http://localhost:9090" + ASSETS)));
    }

    @Test
    void build_shouldThrow_whenUploadsUriIsNotAnHttpUri() {
        final GitHubClientConfiguration.Builder builder =
                GitHubClientConfiguration.builder().uploadsUri(URI.create("ftp://host/"));

        assertThat(catchThrowable(builder::build)).isInstanceOf(IllegalArgumentException.class);
        assertThat(GitHubClientConfiguration.defaults().uploadsUri()).isNull();
    }

    @Test
    void uploadCall_shouldThrow_whenBaseHasNoUploadsOrigin() {
        final GitHubCaller caller = caller(URI.create("http://localhost:8080/"));
        final HttpCall call = HttpCall.of(HttpMethod.POST, ASSETS);

        assertThat(catchThrowable(() -> caller.uploadCall(call))).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void uploadCall_shouldThrow_whenCallTargetsAbsoluteUri() {
        final GitHubCaller caller = caller(TestHosts.GITHUB);
        final HttpCall call = HttpCall.of(HttpMethod.POST, URI.create("https://uploads.github.com/x"));

        assertThat(catchThrowable(() -> caller.uploadCall(call))).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void uploadCall_shouldThrow_whenCallNull() {
        final GitHubCaller caller = caller(TestHosts.GITHUB);

        assertThat(catchThrowable(() -> caller.uploadCall(null)))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("call");
    }

    private static GitHubCaller caller(final URI base) {
        return GitHubCaller.of(TestClients.client(base, HttpTransportMocks.mock()));
    }

    @Test
    void uploadCall_shouldKeepReadOnly_whenTheCallIsReadOnly() {
        final GitHubCaller caller = caller(URI.create("https://api.github.com/"));
        final HttpCall post = HttpCall.of(HttpMethod.POST, ASSETS);
        final HttpCall call =
                new HttpCall(post.method(), post.target(), post.query(), post.headers(), post.body(), true);

        assertSoftly(softly -> {
            softly.assertThat(caller.uploadCall(call).readOnly()).isTrue();
            softly.assertThat(caller.uploadCall(HttpCall.of(HttpMethod.POST, ASSETS))
                            .readOnly())
                    .isFalse();
        });
    }

    @Test
    void uploadCall_shouldResolveBelowTheConfiguredPath_whenUploadsUriHasNoTrailingSlash() {
        final GitHubCaller caller = proxiedCaller("http://localhost:9090/uploads");

        final HttpCall uploads = caller.uploadCall(HttpCall.of(HttpMethod.POST, ASSETS));

        assertThat(uploads.target())
                .isEqualTo(new HttpCall.AbsoluteUri(URI.create("http://localhost:9090/uploads" + ASSETS)));
    }

    @Test
    void execute_shouldAcceptThePost_whenItTargetsBelowTheConfiguredUploadsPath() {
        final HttpTransport transport = HttpTransportMocks.mock();
        final GitHubClient client = proxiedClient("http://localhost:9090/uploads", transport);
        final HttpCall call = HttpCall.of(HttpMethod.POST, URI.create("http://localhost:9090/uploads/a.zip"));

        final Throwable thrown = catchThrowable(() -> client.execute(call, Set.of(200), false));

        assertThat(thrown).isNotInstanceOf(HttpOriginViolationException.class);
    }

    @Test
    void execute_shouldRefuseThePost_whenItsPathOnlySharesAPrefixWithTheConfiguredUploadsPath() {
        final GitHubClient client = proxiedClient("http://localhost:9090/uploads", HttpTransportMocks.mock());
        final HttpCall call = HttpCall.of(HttpMethod.POST, URI.create("http://localhost:9090/uploadsX/a.zip"));

        final Throwable thrown = catchThrowable(() -> client.execute(call, Set.of(200), false));

        assertThat(thrown).isInstanceOf(HttpOriginViolationException.class);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "http://localhost:9090/uploads?x=1",
                "http://localhost:9090/uploads#f",
                "http://user@localhost:9090/uploads"
            })
    void build_shouldThrow_whenUploadsUriCarriesUserInfoAQueryOrAFragment(final String uploads) {
        final GitHubClientConfiguration.Builder builder =
                GitHubClientConfiguration.builder().uploadsUri(URI.create(uploads));

        final Throwable thrown = catchThrowable(builder::build);

        assertThat(thrown).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("uploadsUri");
    }

    private static GitHubCaller proxiedCaller(final String uploads) {
        return GitHubCaller.of(proxiedClient(uploads, HttpTransportMocks.mock()));
    }

    private static GitHubClient proxiedClient(final String uploads, final HttpTransport transport) {
        final GitHubClientConfiguration configuration = GitHubClientConfiguration.builder()
                .settings(s -> s.baseUri(URI.create("http://localhost:8080/")))
                .uploadsUri(URI.create(uploads))
                .build();
        return TestGitHubClients.defaultStack(transport, configuration);
    }
}
