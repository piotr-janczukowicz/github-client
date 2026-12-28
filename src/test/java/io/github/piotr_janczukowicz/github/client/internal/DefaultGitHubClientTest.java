package io.github.piotr_janczukowicz.github.client.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.SoftAssertions.assertSoftly;

import io.github.piotr_janczukowicz.github.client.GhesVersion;
import io.github.piotr_janczukowicz.github.client.GitHubClient;
import io.github.piotr_janczukowicz.github.client.GitHubClientConfiguration;
import io.github.piotr_janczukowicz.github.client.GitHubFlavor;
import io.github.piotr_janczukowicz.http.client.HttpCall;
import io.github.piotr_janczukowicz.http.client.authentication.AuthenticationProviders;
import io.github.piotr_janczukowicz.http.client.internal.ClientBuilds;
import io.github.piotr_janczukowicz.test.TestClients;
import io.github.piotr_janczukowicz.test.http.ScriptedTransport;
import io.github.piotr_janczukowicz.testsupport.UnitTest;
import java.net.URI;
import java.util.List;
import java.util.Optional;
import nl.altindag.log.LogCaptor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;

@UnitTest
@Isolated
class DefaultGitHubClientTest {

    private static final String LOGGED_HOST = "build-log.github.example.test";

    @Test
    void build_shouldLogTheBuildAtDebugLevel_whenTheClientIsBuilt() {
        final ScriptedTransport scripted = ScriptedTransport.replying();

        final List<String> logs;
        try (LogCaptor captor = LogCaptor.forClass(ClientBuilds.class)) {
            captor.setLogLevelToDebug();
            builder(scripted).build().close();
            logs = captor.getDebugLogs().stream()
                    .filter(line -> line.contains(LOGGED_HOST))
                    .toList();
        }

        assertThat(logs).singleElement().asString().contains("GitHub");
    }

    @Test
    void build_shouldLogTheFlavorTheGhesVersionAndTheApiVersion_whenTheClientIsBuilt() {
        final ScriptedTransport scripted = ScriptedTransport.replying();
        final GitHubClientConfiguration configuration = TestClients.configurationBuilder(
                        URI.create("https://" + LOGGED_HOST + "/api/v3/"))
                .flavor(GitHubFlavor.GHES)
                .ghesVersion(GhesVersion.supported().getLast())
                .build();

        final List<String> logs;
        try (LogCaptor captor = LogCaptor.forClass(ClientBuilds.class)) {
            captor.setLogLevelToDebug();
            DefaultGitHubClient.builder(scripted.transport(), configuration, AuthenticationProviders.bearer("t"))
                    .userAgent(TestClients.USER_AGENT)
                    .build()
                    .close();
            logs = captor.getDebugLogs().stream()
                    .filter(line -> line.contains(LOGGED_HOST))
                    .toList();
        }

        assertThat(logs)
                .singleElement()
                .asString()
                .contains("flavor GHES")
                .contains("GHES version " + GhesVersion.supported().getLast())
                .contains("API version " + GitHubClient.API_VERSION);
    }

    @Test
    void build_shouldSendToTheApiRoot_whenTheBaseUriHasNoTrailingSlash() throws Exception {
        final ScriptedTransport scripted = ScriptedTransport.replying();
        final GitHubClientConfiguration configuration = GitHubClientConfiguration.builder()
                .settings(s -> s.baseUri(URI.create("http://127.0.0.1:8080/api/v3")))
                .flavor(GitHubFlavor.GHES)
                .ghesVersion(GhesVersion.supported().getLast())
                .build();

        try (GitHubClient client = DefaultGitHubClient.builder(
                        scripted.transport(), configuration, AuthenticationProviders.bearer("t"))
                .userAgent(TestClients.USER_AGENT)
                .build()) {
            client.execute(HttpCall.get("/repos/o/r"));
        }

        assertThat(scripted.request(0).uri().getPath()).isEqualTo("/api/v3/repos/o/r");
    }

    @Test
    void build_shouldDeriveConsoleAndUploads_whenTheGhesBaseHasNoTrailingSlash() {
        final GitHubClientConfiguration configuration = GitHubClientConfiguration.builder()
                .settings(s -> s.baseUri(URI.create("https://ghes.example.test/api/v3")))
                .build();

        final URI console;
        final Optional<URI> uploads;
        try (GitHubClient client = DefaultGitHubClient.builder(
                        ScriptedTransport.replying().transport(), configuration, AuthenticationProviders.bearer("t"))
                .userAgent(TestClients.USER_AGENT)
                .build()) {
            console = client.management().baseUri();
            uploads = client.uploadsUri();
        }

        assertSoftly(softly -> {
            softly.assertThat(console).isEqualTo(URI.create("https://ghes.example.test/manage/v1/"));
            softly.assertThat(uploads).contains(URI.create("https://ghes.example.test/api/uploads/"));
        });
    }

    @Test
    void build_shouldImplyGhes_whenTheBaseUriHasNoTrailingSlash() {
        final GitHubClientConfiguration configuration = GitHubClientConfiguration.builder()
                .settings(s -> s.baseUri(URI.create("https://ghes.example.test/api/v3")))
                .build();

        final GitHubFlavor flavor;
        try (GitHubClient client = DefaultGitHubClient.builder(
                        ScriptedTransport.replying().transport(), configuration, AuthenticationProviders.bearer("t"))
                .userAgent(TestClients.USER_AGENT)
                .build()) {
            flavor = client.flavor();
        }

        assertThat(flavor).isEqualTo(GitHubFlavor.GHES);
    }

    @Test
    void flavor_shouldBeTheConfiguredOne_whenTheConfigurationSetsIt() {
        final GitHubClientConfiguration configuration =
                GitHubClientConfiguration.builder().flavor(GitHubFlavor.GHEC).build();

        try (GitHubClient client = DefaultGitHubClient.builder(
                        ScriptedTransport.replying().transport(), configuration, AuthenticationProviders.bearer("t"))
                .userAgent(TestClients.USER_AGENT)
                .build()) {
            assertThat(client.flavor()).isEqualTo(GitHubFlavor.GHEC);
        }
    }

    @Test
    void flavor_shouldBeGhec_whenNoneIsSetAndTheBaseIsADataResidencyHost() {
        final GitHubClientConfiguration configuration = GitHubClientConfiguration.builder()
                .settings(s -> s.baseUri(URI.create("https://api.octocorp.ghe.com/")))
                .build();

        try (GitHubClient client = DefaultGitHubClient.builder(
                        ScriptedTransport.replying().transport(), configuration, AuthenticationProviders.bearer("t"))
                .userAgent(TestClients.USER_AGENT)
                .build()) {
            assertThat(client.flavor()).isEqualTo(GitHubFlavor.GHEC);
        }
    }

    @Test
    void flavor_shouldBeGhes_whenNoneIsSetAndTheBaseIsAGhesApi() {
        final GitHubClientConfiguration configuration = GitHubClientConfiguration.builder()
                .settings(s -> s.baseUri(URI.create("https://ghe.example.test/api/v3/")))
                .build();

        try (GitHubClient client = DefaultGitHubClient.builder(
                        ScriptedTransport.replying().transport(), configuration, AuthenticationProviders.bearer("t"))
                .userAgent(TestClients.USER_AGENT)
                .build()) {
            assertThat(client.flavor()).isEqualTo(GitHubFlavor.GHES);
        }
    }

    @Test
    void flavor_shouldBeCloud_whenNoneIsSetAndTheBaseIsAnyOtherHost() {
        final GitHubClientConfiguration configuration =
                TestClients.configuration(URI.create("https://" + LOGGED_HOST + "/"));

        try (GitHubClient client = DefaultGitHubClient.builder(
                        ScriptedTransport.replying().transport(), configuration, AuthenticationProviders.bearer("t"))
                .userAgent(TestClients.USER_AGENT)
                .build()) {
            assertThat(client.flavor()).isEqualTo(GitHubFlavor.CLOUD);
        }
    }

    @Test
    void build_shouldCloseTheTransportAndThrowNullPointerException_whenNoUserAgentWasSet() {
        final ScriptedTransport scripted = ScriptedTransport.replying();
        final DefaultGitHubClient.Builder builder = DefaultGitHubClient.builder(
                scripted.transport(), GitHubClientConfiguration.defaults(), AuthenticationProviders.bearer("token"));

        final Throwable thrown = catchThrowable(builder::build);

        assertSoftly(softly -> {
            softly.assertThat(thrown).isInstanceOf(NullPointerException.class).hasMessageContaining("userAgent");
            softly.assertThat(scripted.isClosed()).isTrue();
        });
    }

    private static DefaultGitHubClient.Builder builder(final ScriptedTransport scripted) {
        return DefaultGitHubClient.builder(
                        scripted.transport(),
                        TestClients.configuration(URI.create("https://" + LOGGED_HOST + "/")),
                        AuthenticationProviders.bearer("t"))
                .userAgent(TestClients.USER_AGENT);
    }
}
