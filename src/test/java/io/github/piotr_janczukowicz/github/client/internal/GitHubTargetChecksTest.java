package io.github.piotr_janczukowicz.github.client.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import io.github.piotr_janczukowicz.github.client.GhesVersion;
import io.github.piotr_janczukowicz.github.client.GitHubFlavor;
import io.github.piotr_janczukowicz.test.TestHosts;
import io.github.piotr_janczukowicz.testsupport.UnitTest;
import java.lang.reflect.Constructor;
import java.net.URI;
import org.junit.jupiter.api.Test;

@UnitTest
class GitHubTargetChecksTest {

    private static final URI CLOUD = URI.create("https://api.github.com/");

    @Test
    void requireGhesSettings_shouldAccept_whenGhesFlavorHasSupportedVersionAndGhesBase() {
        final GhesVersion version = GhesVersion.supported().getFirst();

        final Throwable thrown = catchThrowable(
                () -> GitHubTargetChecks.requireGhesSettings(GitHubFlavor.GHES, version, TestHosts.GHES));

        assertThat(thrown).isNull();
    }

    @Test
    void requireGhesSettings_shouldThrow_whenGhesFlavorHasNoVersion() {
        final Throwable thrown =
                catchThrowable(() -> GitHubTargetChecks.requireGhesSettings(GitHubFlavor.GHES, null, TestHosts.GHES));

        assertThat(thrown).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("ghesVersion is required");
    }

    @Test
    void requireGhesSettings_shouldThrow_whenVersionIsNotSupported() {
        final GhesVersion unsupported = new GhesVersion(1, 1);

        final Throwable thrown = catchThrowable(
                () -> GitHubTargetChecks.requireGhesSettings(GitHubFlavor.GHES, unsupported, TestHosts.GHES));

        assertThat(thrown).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("is not supported");
    }

    @Test
    void requireGhesSettings_shouldThrow_whenGhesFlavorHasACloudBase() {
        final GhesVersion version = GhesVersion.supported().getFirst();

        final Throwable thrown =
                catchThrowable(() -> GitHubTargetChecks.requireGhesSettings(GitHubFlavor.GHES, version, CLOUD));

        assertThat(thrown).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("/api/v3/");
    }

    @Test
    void requireGhesSettings_shouldThrow_whenAVersionComesWithAnotherFlavor() {
        final GhesVersion version = GhesVersion.supported().getFirst();

        final Throwable thrown =
                catchThrowable(() -> GitHubTargetChecks.requireGhesSettings(GitHubFlavor.CLOUD, version, CLOUD));

        assertThat(thrown).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("needs the GHES flavor");
    }

    @Test
    void requireGhesSettings_shouldAccept_whenAnotherFlavorMeetsAGhesBase() {
        final Throwable thrown =
                catchThrowable(() -> GitHubTargetChecks.requireGhesSettings(GitHubFlavor.CLOUD, null, TestHosts.GHES));

        assertThat(thrown).isNull();
    }

    @Test
    void requireGhesSettings_shouldAccept_whenNoFlavorIsSet() {
        final Throwable thrown = catchThrowable(() -> GitHubTargetChecks.requireGhesSettings(null, null, CLOUD));

        assertThat(thrown).isNull();
    }

    @Test
    void requireUploadsUri_shouldAccept_whenThereIsNone() {
        final Throwable thrown = catchThrowable(() -> GitHubTargetChecks.requireUploadsUri(null));

        assertThat(thrown).isNull();
    }

    @Test
    void requireUploadsUri_shouldAccept_whenAbsoluteHttps() {
        final URI uploads = URI.create("https://uploads.example.test/");

        final Throwable thrown = catchThrowable(() -> GitHubTargetChecks.requireUploadsUri(uploads));

        assertThat(thrown).isNull();
    }

    @Test
    void requireUploadsUri_shouldThrow_whenSchemeIsNotHttp() {
        final URI uploads = URI.create("ftp://uploads.example.test/");

        final Throwable thrown = catchThrowable(() -> GitHubTargetChecks.requireUploadsUri(uploads));

        assertThat(thrown).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("uploadsUri");
    }

    @Test
    void requireUploadsUri_shouldThrow_whenThereIsNoHost() {
        final URI uploads = URI.create("https:///uploads");

        final Throwable thrown = catchThrowable(() -> GitHubTargetChecks.requireUploadsUri(uploads));

        assertThat(thrown).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("uploadsUri");
    }

    @Test
    void constructor_shouldRejectInstantiation_whenCalledViaReflection() throws Exception {
        final Constructor<GitHubTargetChecks> constructor = GitHubTargetChecks.class.getDeclaredConstructor();
        constructor.setAccessible(true);

        final Throwable thrown = catchThrowable(constructor::newInstance);

        assertThat(thrown).hasCauseInstanceOf(UnsupportedOperationException.class);
    }
}
