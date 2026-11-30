package io.github.piotr_janczukowicz.github.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.SoftAssertions.assertSoftly;
import static org.mockito.Mockito.mock;

import io.github.piotr_janczukowicz.github.client.ratelimit.GitHubRateLimitListener;
import io.github.piotr_janczukowicz.http.HttpHeaders;
import io.github.piotr_janczukowicz.http.client.HttpCallObserver;
import io.github.piotr_janczukowicz.http.transport.ConditionalCacheConfiguration;
import io.github.piotr_janczukowicz.http.transport.HttpTransportConfiguration;
import io.github.piotr_janczukowicz.http.transport.RetryConfiguration;
import io.github.piotr_janczukowicz.pagination.PaginationConfiguration;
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
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

@UnitTest
@Isolated
class GitHubClientConfigurationTest {

    @Test
    void defaults_shouldUseOneConcurrentRequestAndOneSecondMutationInterval_whenCalled() {
        final GitHubClientConfiguration configuration = GitHubClientConfiguration.defaults();

        assertSoftly(softly -> {
            softly.assertThat(configuration.transport().maxConcurrentRequests()).isEqualTo(1);
            softly.assertThat(configuration.transport().maxIdleConnections()).isEqualTo(1);
            softly.assertThat(configuration.transport().maxSlotWait())
                    .isEqualTo(HttpTransportConfiguration.DEFAULT_MAX_SLOT_WAIT);
            softly.assertThat(configuration.mutationInterval()).isEqualTo(Duration.ofSeconds(1));
            softly.assertThat(configuration.baseUri()).isEqualTo(GitHubClientConfiguration.DEFAULT_BASE_URI);
            softly.assertThat(configuration.rateLimitListener()).isNull();
            softly.assertThat(configuration.callObserver()).isNull();
            softly.assertThat(configuration.allowInsecureHttp()).isFalse();
        });
    }

    @Test
    void builder_shouldKeepPagination_whenSet() {
        final PaginationConfiguration pagination =
                PaginationConfiguration.builder().maxPages(2).perPage(30).build();

        final GitHubClientConfiguration configuration =
                GitHubClientConfiguration.builder().pagination(pagination).build();

        assertThat(configuration.pagination()).isEqualTo(pagination);
    }

    @Test
    void builder_shouldRejectPagination_whenNull() {
        final GitHubClientConfiguration.Builder builder = GitHubClientConfiguration.builder();

        final Throwable thrown = catchThrowable(() -> builder.pagination(null));

        assertThat(thrown).isInstanceOf(NullPointerException.class).hasMessageContaining("pagination");
    }

    @Test
    void build_shouldRejectRetry_whenRateLimitedResponsesNotRetried() {
        final GitHubClientConfiguration.Builder builder = GitHubClientConfiguration.builder()
                .retry(RetryConfiguration.builder()
                        .retryRateLimitedResponses(false)
                        .build());

        final Throwable thrown = catchThrowable(builder::build);

        assertThat(thrown).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("rate-limited");
    }

    @Test
    void build_shouldRejectRetry_whenRateLimitsNotCoordinated() {
        final GitHubClientConfiguration.Builder builder = GitHubClientConfiguration.builder()
                .retry(RetryConfiguration.builder().coordinateRateLimits(false).build());

        final Throwable thrown = catchThrowable(builder::build);

        assertThat(thrown).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("coordinate");
    }

    @Test
    void build_shouldRejectRetry_whenFewerThanTwoRateLimitAttempts() {
        final GitHubClientConfiguration.Builder builder = GitHubClientConfiguration.builder()
                .retry(RetryConfiguration.builder().maxRateLimitAttempts(1).build());

        final Throwable thrown = catchThrowable(builder::build);

        assertThat(thrown).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("maxRateLimitAttempts");
    }

    @Test
    void retry_shouldAcceptDefaults_whenDefaultRetryGiven() {
        final RetryConfiguration retry = RetryConfiguration.defaults();

        final GitHubClientConfiguration configuration =
                GitHubClientConfiguration.builder().retry(retry).build();

        assertThat(configuration.retry()).isSameAs(retry);
    }

    @Test
    void retry_shouldAcceptCustomSettings_whenAttemptsBackoffAndJitterSet() {
        final RetryConfiguration retry = RetryConfiguration.builder()
                .maxRateLimitAttempts(5)
                .defaultBackoff(Duration.ofMillis(250))
                .maxBackoff(Duration.ofSeconds(10))
                .rateLimitJitter(Duration.ZERO)
                .fullJitter(false)
                .build();

        final GitHubClientConfiguration configuration =
                GitHubClientConfiguration.builder().retry(retry).build();

        assertSoftly(softly -> {
            softly.assertThat(configuration.retry()).isSameAs(retry);
            softly.assertThat(configuration.retry().attempts().maxRateLimitAttempts())
                    .isEqualTo(5);
        });
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 101, Integer.MAX_VALUE})
    void transport_shouldRefuseConcurrency_whenOutsideOneToOneHundred(final int maxConcurrentRequests) {
        final HttpTransportConfiguration.Builder transport =
                HttpTransportConfiguration.builder().maxConcurrentRequests(maxConcurrentRequests);

        final Throwable thrown = catchThrowable(transport::build);

        assertThat(thrown).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("maxConcurrentRequests");
    }

    @Test
    void flavor_shouldBeEmpty_whenNotConfigured() {
        final GitHubClientConfiguration configuration = GitHubClientConfiguration.defaults();

        assertThat(configuration.flavor()).isEmpty();
    }

    @Test
    void flavor_shouldReturnFlavor_whenSetOnBuilder() {
        final GitHubClientConfiguration configuration =
                GitHubClientConfiguration.builder().flavor(GitHubFlavor.GHEC).build();

        assertThat(configuration.flavor()).contains(GitHubFlavor.GHEC);
    }

    @Test
    void ghesVersion_shouldBeEmpty_whenNotConfigured() {
        final GitHubClientConfiguration configuration = GitHubClientConfiguration.defaults();

        assertThat(configuration.ghesVersion()).isEmpty();
    }

    @Test
    void build_shouldKeepFlavorAndVersion_whenGhesClientHasApiV3BaseUri() {
        final GitHubClientConfiguration configuration =
                ghesBuilder(new GhesVersion(3, 22)).build();

        assertSoftly(softly -> {
            softly.assertThat(configuration.flavor()).contains(GitHubFlavor.GHES);
            softly.assertThat(configuration.ghesVersion()).contains(new GhesVersion(3, 22));
        });
    }

    @Test
    void build_shouldAcceptEverySupportedVersion_whenFlavorIsGhes() {
        final List<GhesVersion> supported = GhesVersion.supported();

        final List<GhesVersion> built = supported.stream()
                .map(version -> ghesBuilder(version).build().ghesVersion().orElseThrow())
                .toList();

        assertThat(built).isEqualTo(supported);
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
    void build_shouldThrow_whenGhesBaseUriPathIsNotApiV3(final String baseUri) {
        final GitHubClientConfiguration.Builder builder = GitHubClientConfiguration.builder()
                .baseUri(URI.create(baseUri))
                .flavor(GitHubFlavor.GHES)
                .ghesVersion(new GhesVersion(3, 22));

        final Throwable thrown = catchThrowable(builder::build);

        assertThat(thrown).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("/api/v3/");
    }

    @ParameterizedTest
    @ValueSource(strings = {"https://my_host.example/", "http://under_score:8080/api/v3/"})
    void build_shouldRefuseAHostJavaCannotParse_whenTheNameHasAnUnderscore(final String baseUri) {
        final GitHubClientConfiguration.Builder builder =
                GitHubClientConfiguration.builder().baseUri(URI.create(baseUri));

        final Throwable thrown = catchThrowable(builder::build);

        assertThat(thrown).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("host");
    }

    @Test
    void build_shouldAcceptGhesBaseUriWithoutTrailingSlash_whenPathEndsInApiV3() {
        final GitHubClientConfiguration.Builder builder = GitHubClientConfiguration.builder()
                .baseUri(URI.create("https://ghe.example/api/v3"))
                .flavor(GitHubFlavor.GHES)
                .ghesVersion(new GhesVersion(3, 21));

        final GitHubClientConfiguration configuration = builder.build();

        assertThat(configuration.ghesVersion()).contains(new GhesVersion(3, 21));
    }

    @ParameterizedTest
    @EnumSource(
            value = GitHubFlavor.class,
            names = {"CLOUD", "GHEC"})
    void build_shouldWarnAndSucceed_whenFlavorIsNotGhesButBaseUriIsAGhesApi(final GitHubFlavor flavor) {
        final URI ghesBase =
                URI.create("https://ghe-warning-" + flavor.name().toLowerCase(Locale.ROOT) + ".example/api/v3/");
        final GitHubClientConfiguration.Builder builder =
                GitHubClientConfiguration.builder().baseUri(ghesBase).flavor(flavor);

        final GitHubClientConfiguration configuration;
        try (final LogCaptor logs = LogCaptor.forClass(GitHubTargetChecks.class)) {
            configuration = builder.build();

            assertThat(logsAbout(logs, ghesBase.getHost()))
                    .singleElement()
                    .asString()
                    .contains(flavor.toString());
        }

        assertThat(configuration.flavor()).contains(flavor);
    }

    @Test
    void build_shouldNotWarn_whenFlavorMatchesTheHost() {
        final GitHubClientConfiguration.Builder builder =
                GitHubClientConfiguration.builder().baseUri(TestHosts.GITHUB).flavor(GitHubFlavor.CLOUD);

        try (final LogCaptor logs = LogCaptor.forClass(GitHubTargetChecks.class)) {
            builder.build();

            assertThat(logsAbout(logs, TestHosts.GITHUB.getHost())).isEmpty();
        }
    }

    private static List<String> logsAbout(final LogCaptor logs, final String host) {
        return logs.getWarnLogs().stream().filter(line -> line.contains(host)).toList();
    }

    private static GitHubClientConfiguration.Builder ghesBuilder(final GhesVersion version) {
        return GitHubClientConfiguration.builder()
                .baseUri(TestHosts.GHES)
                .flavor(GitHubFlavor.GHES)
                .ghesVersion(version);
    }

    @Test
    void defaults_shouldUseDefaultConditionalCacheLimits_whenCalled() {
        final GitHubClientConfiguration configuration = GitHubClientConfiguration.defaults();

        assertThat(configuration.conditionalCache()).isEqualTo(ConditionalCacheConfiguration.defaults());
    }

    @Test
    void build_shouldRejectMutationInterval_whenBelowOneSecond() {
        final GitHubClientConfiguration.Builder builder =
                GitHubClientConfiguration.builder().mutationInterval(Duration.ofMillis(999));

        final Throwable thrown = catchThrowable(builder::build);

        assertThat(thrown).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("mutationInterval");
    }

    @ParameterizedTest
    @ValueSource(longs = {0, 1, 250, 999})
    void build_shouldAcceptShorterMutationInterval_whenFlavorIsGhes(final long millis) {
        final GitHubClientConfiguration.Builder builder =
                ghesBuilder(new GhesVersion(3, 22)).mutationInterval(Duration.ofMillis(millis));

        final GitHubClientConfiguration configuration = builder.build();

        assertThat(configuration.mutationInterval()).isEqualTo(Duration.ofMillis(millis));
    }

    @Test
    void build_shouldRejectNegativeMutationInterval_whenFlavorIsGhes() {
        final GitHubClientConfiguration.Builder builder =
                ghesBuilder(new GhesVersion(3, 22)).mutationInterval(Duration.ofMillis(-1));

        final Throwable thrown = catchThrowable(builder::build);

        assertThat(thrown).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("mutationInterval");
    }

    @Test
    void build_shouldRejectMutationIntervalBelowOneSecond_whenFlavorIsGhec() {
        final GitHubClientConfiguration.Builder builder =
                GitHubClientConfiguration.builder().flavor(GitHubFlavor.GHEC).mutationInterval(Duration.ZERO);

        final Throwable thrown = catchThrowable(builder::build);

        assertThat(thrown).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("mutationInterval");
    }

    @Test
    void build_shouldAcceptMutationInterval_whenExactlyOneSecond() {
        final GitHubClientConfiguration.Builder builder =
                GitHubClientConfiguration.builder().mutationInterval(Duration.ofSeconds(1));

        final GitHubClientConfiguration configuration = builder.build();

        assertThat(configuration.mutationInterval()).isEqualTo(Duration.ofSeconds(1));
    }

    @Test
    void transport_shouldKeepOneRequestInFlight_whenOnlyATimeoutIsChanged() {
        final GitHubClientConfiguration.Builder builder = GitHubClientConfiguration.builder();

        final GitHubClientConfiguration configuration = builder.transport(
                        transport -> transport.connectTimeout(Duration.ofSeconds(3)))
                .build();

        assertSoftly(softly -> {
            softly.assertThat(configuration.transport().connectTimeout()).isEqualTo(Duration.ofSeconds(3));
            softly.assertThat(configuration.transport().maxConcurrentRequests()).isEqualTo(1);
            softly.assertThat(configuration.transport().maxIdleConnections()).isEqualTo(1);
        });
    }

    @Test
    void transport_shouldRefuse_whenTheCustomiserReturnsNull() {
        final GitHubClientConfiguration.Builder builder = GitHubClientConfiguration.builder();

        final Throwable thrown = catchThrowable(() -> builder.transport(transport -> null));

        assertThat(thrown).isInstanceOf(NullPointerException.class);
    }

    @Test
    void builder_shouldKeepEverySetting_whenAllSet() {
        final HttpHeaders headers = HttpHeaders.of("X-Team", "platform");
        final RetryConfiguration retry =
                RetryConfiguration.builder().maxRateLimitAttempts(3).build();
        final ConditionalCacheConfiguration cache =
                ConditionalCacheConfiguration.builder().maxEntries(8).build();
        final GitHubRateLimitListener listener = mock(GitHubRateLimitListener.class);
        final HttpCallObserver observer = mock(HttpCallObserver.class);
        final GitHubClientConfiguration.Builder builder = GitHubClientConfiguration.builder()
                .baseUri(TestHosts.GHES)
                .defaultHeaders(headers)
                .transport(transport -> transport
                        .maxResponseBytes(1024)
                        .maxConcurrentRequests(4)
                        .maxSlotWait(Duration.ofSeconds(5)))
                .retry(retry)
                .mutationInterval(Duration.ofSeconds(2))
                .conditionalCache(cache)
                .rateLimitListener(listener)
                .callObserver(observer)
                .allowInsecureHttp(true);

        final GitHubClientConfiguration settings = builder.build();

        assertSoftly(softly -> {
            softly.assertThat(settings.baseUri()).isEqualTo(TestHosts.GHES);
            softly.assertThat(settings.defaultHeaders()).isSameAs(headers);
            softly.assertThat(settings.transport().maxResponseBytes()).isEqualTo(1024);
            softly.assertThat(settings.transport().maxConcurrentRequests()).isEqualTo(4);
            softly.assertThat(settings.transport().maxSlotWait()).isEqualTo(Duration.ofSeconds(5));
            softly.assertThat(settings.retry()).isSameAs(retry);
            softly.assertThat(settings.mutationInterval()).isEqualTo(Duration.ofSeconds(2));
            softly.assertThat(settings.conditionalCache()).isSameAs(cache);
            softly.assertThat(settings.rateLimitListener()).isSameAs(listener);
            softly.assertThat(settings.callObserver()).isSameAs(observer);
            softly.assertThat(settings.allowInsecureHttp()).isTrue();
        });
    }

    @Test
    void builder_shouldRejectNull_whenSettingIsNull() {
        final GitHubClientConfiguration.Builder builder = GitHubClientConfiguration.builder();

        assertSoftly(softly -> {
            softly.assertThat(catchThrowable(() -> builder.baseUri(null))).isInstanceOf(NullPointerException.class);
            softly.assertThat(catchThrowable(() -> builder.defaultHeaders(null)))
                    .isInstanceOf(NullPointerException.class);
            softly.assertThat(catchThrowable(() -> builder.transport(null))).isInstanceOf(NullPointerException.class);
            softly.assertThat(catchThrowable(() -> builder.pagination(null))).isInstanceOf(NullPointerException.class);
            softly.assertThat(catchThrowable(() -> builder.conditionalCache(null)))
                    .isInstanceOf(NullPointerException.class);
            softly.assertThat(catchThrowable(() -> builder.retry(null))).isInstanceOf(NullPointerException.class);
            softly.assertThat(catchThrowable(() -> builder.mutationInterval(null)))
                    .isInstanceOf(NullPointerException.class);
        });
    }

    @ParameterizedTest
    @CsvSource({
        "x-github-api-version, X-GitHub-Api-Version",
        "user-agent, User-Agent",
        "authorization, Authorization",
        "AUTHORIZATION, Authorization"
    })
    void build_shouldRefuse_whenDefaultHeadersSetAHeaderOfTheClient(final String header, final String named) {
        final GitHubClientConfiguration.Builder builder =
                GitHubClientConfiguration.builder().defaultHeaders(HttpHeaders.of(header, "other"));

        final Throwable thrown = catchThrowable(builder::build);

        assertThat(thrown)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith("defaultHeaders must not set " + named);
    }

    @Test
    void build_shouldPointToTheAuthenticationProviders_whenDefaultHeadersSetAuthorization() {
        final GitHubClientConfiguration.Builder builder =
                GitHubClientConfiguration.builder().defaultHeaders(HttpHeaders.of("Authorization", "Bearer token"));

        final Throwable thrown = catchThrowable(builder::build);

        assertThat(thrown)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("authentication provider")
                .hasMessageNotContaining("Bearer token");
    }

    @Test
    void build_shouldAcceptZeroMutationInterval_whenTheBaseUriIsAGhesApiWithoutAFlavor() {
        final GitHubClientConfiguration configuration = GitHubClientConfiguration.builder()
                .baseUri(TestHosts.GHES)
                .mutationInterval(Duration.ZERO)
                .build();

        assertThat(configuration.mutationInterval()).isEqualTo(Duration.ZERO);
    }

    @Test
    void build_shouldRejectZeroMutationInterval_whenTheBaseUriIsGithubComWithoutAFlavor() {
        final GitHubClientConfiguration.Builder builder =
                GitHubClientConfiguration.builder().baseUri(TestHosts.GITHUB).mutationInterval(Duration.ZERO);

        final Throwable thrown = catchThrowable(builder::build);

        assertThat(thrown).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("mutationInterval");
    }

    @Test
    void build_shouldRejectZeroMutationInterval_whenTheFlavorIsCloudOnAGhesBase() {
        final GitHubClientConfiguration.Builder builder = GitHubClientConfiguration.builder()
                .baseUri(TestHosts.GHES)
                .flavor(GitHubFlavor.CLOUD)
                .mutationInterval(Duration.ZERO);

        final Throwable thrown = catchThrowable(builder::build);

        assertThat(thrown).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("mutationInterval");
    }

    @Test
    void build_shouldKeepTheBuilderBaseUri_whenTheBaseUriHasNoTrailingSlash() {
        final GitHubClientConfiguration.Builder builder =
                GitHubClientConfiguration.builder().baseUri(URI.create("https://ghe.example/api/v3"));

        final GitHubClientConfiguration first = builder.build();
        final GitHubClientConfiguration second = builder.build();

        assertSoftly(softly -> {
            softly.assertThat(first.baseUri()).isEqualTo(URI.create("https://ghe.example/api/v3/"));
            softly.assertThat(second.baseUri()).isEqualTo(first.baseUri());
        });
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
}
