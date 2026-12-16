package io.github.piotr_janczukowicz.github.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.SoftAssertions.assertSoftly;

import io.github.piotr_janczukowicz.http.HttpHeaders;
import io.github.piotr_janczukowicz.http.transport.RetryConfiguration;
import io.github.piotr_janczukowicz.test.TestHosts;
import io.github.piotr_janczukowicz.testsupport.UnitTest;
import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import nl.altindag.log.LogCaptor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

@UnitTest
@Isolated
class GitHubClientConfigurationTest {

    private static final URI GHES_WITHOUT_SLASH = URI.create("https://ghes.example.test/api/v3");
    private static final URI GHES_BASE = URI.create("https://ghes.example.test/api/v3/");
    private static final String MUTATION_INTERVAL = "mutationInterval";

    @Test
    void defaults_shouldTargetGitHubCom_whenNothingIsSet() {
        final GitHubClientConfiguration configuration = GitHubClientConfiguration.defaults();

        assertSoftly(softly -> {
            softly.assertThat(configuration.settings().baseUri()).isEqualTo(URI.create("https://api.github.com/"));
            softly.assertThat(configuration.settings().transport().maxConcurrentRequests())
                    .isEqualTo(1);
            softly.assertThat(configuration.settings().mutationInterval()).isEqualTo(Duration.ofSeconds(1));
            softly.assertThat(configuration.flavor()).isNull();
            softly.assertThat(configuration.ghesVersion()).isNull();
            softly.assertThat(configuration.uploadsUri()).isNull();
            softly.assertThat(configuration.rateLimitListener()).isNull();
        });
    }

    @Test
    void transport_shouldDeriveIdleConnections_whenTheCustomiserRaisesConcurrency() {
        final GitHubClientConfiguration.Builder builder =
                GitHubClientConfiguration.builder().settings(s -> s.transport(t -> t.maxConcurrentRequests(8)));

        final GitHubClientConfiguration configuration = builder.build();

        assertThat(configuration.settings().transport().maxIdleConnections()).isEqualTo(8);
    }

    @Test
    void builder_shouldKeepBothSettings_whenSettingsIsCalledTwice() {
        final RetryConfiguration retry =
                RetryConfiguration.builder().maxIoAttempts(5).build();

        final GitHubClientConfiguration configuration = GitHubClientConfiguration.builder()
                .settings(s -> s.baseUri(TestHosts.GHEC))
                .settings(s -> s.retry(retry))
                .build();

        assertSoftly(softly -> {
            softly.assertThat(configuration.settings().baseUri()).isEqualTo(TestHosts.GHEC);
            softly.assertThat(configuration.settings().retry()).isSameAs(retry);
        });
    }

    @Test
    void settings_shouldRefuse_whenTheCustomiserIsNull() {
        final GitHubClientConfiguration.Builder builder = GitHubClientConfiguration.builder();

        final Throwable thrown = catchThrowable(() -> builder.settings(null));

        assertThat(thrown).isInstanceOf(NullPointerException.class).hasMessageContaining("customiser");
    }

    @Test
    void settings_shouldRefuse_whenTheCustomiserReturnsNull() {
        final GitHubClientConfiguration.Builder builder = GitHubClientConfiguration.builder();

        final Throwable thrown = catchThrowable(() -> builder.settings(s -> null));

        assertThat(thrown).isInstanceOf(NullPointerException.class).hasMessageContaining("customised settings");
    }

    @Test
    void constructor_shouldRefuse_whenTheSettingsAreNull() {
        final Throwable thrown = catchThrowable(() -> new GitHubClientConfiguration(null, null, null, null, null));

        assertThat(thrown).isInstanceOf(NullPointerException.class).hasMessageContaining("settings");
    }

    @Test
    void builder_shouldKeepTheBaseUriAsGiven_whenItHasNoTrailingSlash() {
        final GitHubClientConfiguration.Builder builder =
                GitHubClientConfiguration.builder().settings(s -> s.baseUri(GHES_WITHOUT_SLASH));

        final GitHubClientConfiguration configuration = builder.build();

        assertThat(configuration.settings().baseUri()).isEqualTo(GHES_WITHOUT_SLASH);
    }

    @Test
    void mutationInterval_shouldDefaultToZero_whenTheBaseUriImpliesGhes() {
        final GitHubClientConfiguration.Builder builder =
                GitHubClientConfiguration.builder().settings(s -> s.baseUri(GHES_BASE));

        final GitHubClientConfiguration configuration = builder.build();

        assertThat(configuration.settings().mutationInterval()).isEqualTo(Duration.ZERO);
    }

    @Test
    void mutationInterval_shouldDefaultToZero_whenTheGhesFlavorIsSet() {
        final GitHubClientConfiguration.Builder builder =
                ghesBuilder(GhesVersion.supported().getLast());

        final GitHubClientConfiguration configuration = builder.build();

        assertThat(configuration.settings().mutationInterval()).isEqualTo(Duration.ZERO);
    }

    @Test
    void mutationInterval_shouldKeepOneSecond_whenItIsSetOnGhes() {
        final GitHubClientConfiguration.Builder builder =
                ghesBuilder(GhesVersion.supported().getLast()).settings(s -> s.mutationInterval(Duration.ofSeconds(1)));

        final GitHubClientConfiguration configuration = builder.build();

        assertThat(configuration.settings().mutationInterval()).isEqualTo(Duration.ofSeconds(1));
    }

    @Test
    void mutationInterval_shouldDefaultToOneSecond_whenCloudIsSetOnAGhesBase() {
        final GitHubClientConfiguration.Builder builder = GitHubClientConfiguration.builder()
                .settings(s -> s.baseUri(GHES_BASE))
                .flavor(GitHubFlavor.CLOUD);

        final GitHubClientConfiguration configuration = builder.build();

        assertThat(configuration.settings().mutationInterval()).isEqualTo(Duration.ofSeconds(1));
    }

    @ParameterizedTest
    @ValueSource(longs = {0, 1, 250, 999})
    void build_shouldAcceptAShorterInterval_whenTheFlavorIsGhes(final long millis) {
        final GitHubClientConfiguration.Builder builder =
                ghesBuilder(new GhesVersion(3, 22)).settings(s -> s.mutationInterval(Duration.ofMillis(millis)));

        final GitHubClientConfiguration configuration = builder.build();

        assertThat(configuration.settings().mutationInterval()).isEqualTo(Duration.ofMillis(millis));
    }

    @Test
    void build_shouldRefuseAShorterInterval_whenTheFlavorIsCloud() {
        final GitHubClientConfiguration.Builder builder = GitHubClientConfiguration.builder()
                .settings(s -> s.mutationInterval(Duration.ofMillis(500)))
                .flavor(GitHubFlavor.CLOUD);

        final Throwable thrown = catchThrowable(builder::build);

        assertThat(thrown).isInstanceOf(IllegalArgumentException.class).hasMessageContaining(MUTATION_INTERVAL);
    }

    @Test
    void build_shouldRefuseAShorterInterval_whenTheFlavorIsGhec() {
        final GitHubClientConfiguration.Builder builder = GitHubClientConfiguration.builder()
                .settings(s -> s.mutationInterval(Duration.ZERO))
                .flavor(GitHubFlavor.GHEC);

        final Throwable thrown = catchThrowable(builder::build);

        assertThat(thrown).isInstanceOf(IllegalArgumentException.class).hasMessageContaining(MUTATION_INTERVAL);
    }

    @Test
    void build_shouldRefuseAShorterInterval_whenTheBaseUriIsGithubComWithoutAFlavor() {
        final GitHubClientConfiguration.Builder builder =
                GitHubClientConfiguration.builder().settings(s -> s.mutationInterval(Duration.ZERO));

        final Throwable thrown = catchThrowable(builder::build);

        assertThat(thrown).isInstanceOf(IllegalArgumentException.class).hasMessageContaining(MUTATION_INTERVAL);
    }

    @Test
    void build_shouldRefuseAZeroInterval_whenCloudIsSetOnAGhesBase() {
        final GitHubClientConfiguration.Builder builder = GitHubClientConfiguration.builder()
                .settings(s -> s.baseUri(GHES_BASE).mutationInterval(Duration.ZERO))
                .flavor(GitHubFlavor.CLOUD);

        final Throwable thrown = catchThrowable(builder::build);

        assertThat(thrown).isInstanceOf(IllegalArgumentException.class).hasMessageContaining(MUTATION_INTERVAL);
    }

    @Test
    void build_shouldRefuseTheApiVersionHeader_whenDefaultHeadersSetIt() {
        final GitHubClientConfiguration.Builder builder = GitHubClientConfiguration.builder()
                .settings(s -> s.defaultHeaders(HttpHeaders.of("x-github-api-version", "2022-11-28")));

        final Throwable thrown = catchThrowable(builder::build);

        assertThat(thrown)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("defaultHeaders must not set X-GitHub-Api-Version: the client always sends "
                        + GitHubClient.API_VERSION + ", the version its models and endpoints were written for");
    }

    @Test
    void build_shouldRefuseAuthorization_whenDefaultHeadersSetIt() {
        final GitHubClientConfiguration.Builder builder = GitHubClientConfiguration.builder()
                .settings(s -> s.defaultHeaders(HttpHeaders.of("Authorization", "Bearer secret-token")));

        final Throwable thrown = catchThrowable(builder::build);

        assertThat(thrown)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("defaultHeaders must not set Authorization: the credentials come from the authentication "
                        + "provider, such as AuthenticationProviders.bearer");
    }

    @Test
    void build_shouldRefuseUserAgentFirst_whenUserAgentAndApiVersionAreBothSet() {
        final GitHubClientConfiguration.Builder builder = GitHubClientConfiguration.builder()
                .settings(s -> s.defaultHeaders(
                        HttpHeaders.of("User-Agent", "other/1.0", "X-GitHub-Api-Version", "2022-11-28")));

        final Throwable thrown = catchThrowable(builder::build);

        assertThat(thrown)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith("defaultHeaders must not set User-Agent");
    }

    @Test
    void build_shouldNormalizeTheUploadsUri_whenItHasNoTrailingSlash() {
        final GitHubClientConfiguration.Builder builder =
                GitHubClientConfiguration.builder().uploadsUri(URI.create("https://uploads.example.test/up"));

        final GitHubClientConfiguration configuration = builder.build();

        assertThat(configuration.uploadsUri()).isEqualTo(URI.create("https://uploads.example.test/up/"));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "https://uploads.example/up?x=1",
                "https://uploads.example/up#fragment",
                "https://user@uploads.example/up"
            })
    void build_shouldRefuse_whenTheUploadsUriCarriesAQueryAFragmentOrUserInfo(final String uploads) {
        final GitHubClientConfiguration.Builder builder =
                GitHubClientConfiguration.builder().uploadsUri(URI.create(uploads));

        final Throwable thrown = catchThrowable(builder::build);

        assertThat(thrown).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("uploadsUri");
    }

    @Test
    void build_shouldKeepFlavorAndVersion_whenGhesClientHasApiV3BaseUri() {
        final GitHubClientConfiguration configuration =
                ghesBuilder(new GhesVersion(3, 22)).build();

        assertSoftly(softly -> {
            softly.assertThat(configuration.flavor()).isEqualTo(GitHubFlavor.GHES);
            softly.assertThat(configuration.ghesVersion()).isEqualTo(new GhesVersion(3, 22));
        });
    }

    @Test
    void build_shouldAcceptEverySupportedVersion_whenFlavorIsGhes() {
        final List<GhesVersion> supported = GhesVersion.supported();

        final List<GhesVersion> built = supported.stream()
                .map(version -> ghesBuilder(version).build().ghesVersion())
                .toList();

        assertThat(built).isEqualTo(supported);
    }

    @Test
    void build_shouldAcceptAGhesBaseUriWithoutTrailingSlash_whenTheFlavorIsGhes() {
        final GitHubClientConfiguration.Builder builder = GitHubClientConfiguration.builder()
                .settings(s -> s.baseUri(GHES_WITHOUT_SLASH))
                .flavor(GitHubFlavor.GHES)
                .ghesVersion(new GhesVersion(3, 21));

        final GitHubClientConfiguration configuration = builder.build();

        assertThat(configuration.ghesVersion()).isEqualTo(new GhesVersion(3, 21));
    }

    @Test
    void build_shouldThrowAndListSupportedVersions_whenGhesHasNoVersion() {
        final GitHubClientConfiguration.Builder builder = ghesBuilder(null);

        final Throwable thrown = catchThrowable(builder::build);

        assertThat(thrown)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("ghesVersion is required")
                .hasMessageContaining(GhesVersion.supported().toString());
    }

    @Test
    void build_shouldThrowAndListSupportedVersions_whenGhesVersionIsNewerThanSupported() {
        final GitHubClientConfiguration.Builder builder = ghesBuilder(new GhesVersion(3, 99));

        final Throwable thrown = catchThrowable(builder::build);

        assertThat(thrown)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("3.99 is not supported")
                .hasMessageContaining(GhesVersion.supported().toString());
    }

    @Test
    void build_shouldThrow_whenGhesVersionIsOlderThanSupported() {
        final GitHubClientConfiguration.Builder builder = ghesBuilder(new GhesVersion(3, 19));

        final Throwable thrown = catchThrowable(builder::build);

        assertThat(thrown).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("3.19 is not supported");
    }

    @Test
    void build_shouldThrow_whenVersionIsSetWithoutGhesFlavor() {
        final GitHubClientConfiguration.Builder builder =
                GitHubClientConfiguration.builder().flavor(GitHubFlavor.GHEC).ghesVersion(new GhesVersion(3, 22));

        final Throwable thrown = catchThrowable(builder::build);

        assertThat(thrown).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("needs the GHES flavor");
    }

    @Test
    void build_shouldThrow_whenVersionIsSetWithoutAnyFlavor() {
        final GitHubClientConfiguration.Builder builder =
                GitHubClientConfiguration.builder().ghesVersion(new GhesVersion(3, 22));

        final Throwable thrown = catchThrowable(builder::build);

        assertThat(thrown).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("needs the GHES flavor");
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "https://api.github.com/",
                "https://ghe.example/",
                "https://ghe.example/api/v4/",
                "https://ghe.example/prefix/api/v3/"
            })
    void build_shouldRefuseGhesSettings_whenTheyContradictTheBaseUri(final String baseUri) {
        final GitHubClientConfiguration.Builder builder = GitHubClientConfiguration.builder()
                .settings(s -> s.baseUri(URI.create(baseUri)))
                .flavor(GitHubFlavor.GHES)
                .ghesVersion(new GhesVersion(3, 22));

        final Throwable thrown = catchThrowable(builder::build);

        assertThat(thrown).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("/api/v3/");
    }

    @ParameterizedTest
    @ValueSource(strings = {"https://my_host.example/", "http://under_score:8080/api/v3/"})
    void build_shouldRefuseAHostJavaCannotParse_whenTheNameHasAnUnderscore(final String baseUri) {
        final GitHubClientConfiguration.Builder builder =
                GitHubClientConfiguration.builder().settings(s -> s.baseUri(URI.create(baseUri)));

        final Throwable thrown = catchThrowable(builder::build);

        assertThat(thrown).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("host");
    }

    @ParameterizedTest
    @EnumSource(
            value = GitHubFlavor.class,
            names = {"CLOUD", "GHEC"})
    void build_shouldWarnAndSucceed_whenFlavorIsNotGhesButBaseUriIsAGhesApi(final GitHubFlavor flavor) {
        final URI ghesBase =
                URI.create("https://ghe-warning-" + flavor.name().toLowerCase(Locale.ROOT) + ".example/api/v3/");
        final GitHubClientConfiguration.Builder builder = GitHubClientConfiguration.builder()
                .settings(s -> s.baseUri(ghesBase))
                .flavor(flavor);

        final GitHubClientConfiguration configuration;
        final List<String> warnings;
        try (LogCaptor logs = LogCaptor.forClass(GitHubTargetChecks.class)) {
            configuration = builder.build();
            warnings = logsAbout(logs, ghesBase.getHost());
        }

        assertSoftly(softly -> {
            softly.assertThat(warnings).singleElement().asString().contains(flavor.toString());
            softly.assertThat(configuration.flavor()).isEqualTo(flavor);
        });
    }

    @Test
    void build_shouldNotWarn_whenFlavorMatchesTheHost() {
        final GitHubClientConfiguration.Builder builder = GitHubClientConfiguration.builder()
                .settings(s -> s.baseUri(TestHosts.GITHUB))
                .flavor(GitHubFlavor.CLOUD);

        final List<String> warnings;
        try (LogCaptor logs = LogCaptor.forClass(GitHubTargetChecks.class)) {
            builder.build();
            warnings = logsAbout(logs, TestHosts.GITHUB.getHost());
        }

        assertThat(warnings).isEmpty();
    }

    private static List<String> logsAbout(final LogCaptor logs, final String host) {
        return logs.getWarnLogs().stream().filter(line -> line.contains(host)).toList();
    }

    private static GitHubClientConfiguration.Builder ghesBuilder(final GhesVersion version) {
        return GitHubClientConfiguration.builder()
                .settings(s -> s.baseUri(TestHosts.GHES))
                .flavor(GitHubFlavor.GHES)
                .ghesVersion(version);
    }
}
