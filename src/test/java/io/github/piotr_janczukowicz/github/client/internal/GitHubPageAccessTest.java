package io.github.piotr_janczukowicz.github.client.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.SoftAssertions.assertSoftly;

import io.github.piotr_janczukowicz.github.pagination.GitHubPage;
import io.github.piotr_janczukowicz.github.pagination.GitHubSearchEnvelope;
import io.github.piotr_janczukowicz.github.pagination.GitHubTaskCounts;
import io.github.piotr_janczukowicz.pagination.PageWalk;
import io.github.piotr_janczukowicz.testsupport.UnitTest;
import java.lang.reflect.Constructor;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

@UnitTest
class GitHubPageAccessTest {

    @Test
    void constructor_shouldThrow_whenCalledReflectively() throws Exception {
        final Constructor<GitHubPageAccess> constructor = GitHubPageAccess.class.getDeclaredConstructor();
        constructor.setAccessible(true);

        final Throwable thrown = catchThrowable(constructor::newInstance);

        assertThat(thrown).hasCauseInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void register_shouldThrowNullPointerException_whenTheFactoryIsNull() {
        final Throwable thrown = catchThrowable(() -> GitHubPageAccess.register(null));

        assertThat(thrown).isInstanceOf(NullPointerException.class).hasMessageContaining("factory");
    }

    @Test
    void list_shouldBuildAPageWithTheGivenParts_whenCalled() {
        final GitHubPage<String> page = GitHubPageAccess.list(List.of("a", "b"), walk(), 3, 7);

        assertSoftly(softly -> {
            softly.assertThat(page.items()).containsExactly("a", "b");
            softly.assertThat(page.pageCount()).isEqualTo(3);
            softly.assertThat(page.totalCount()).isEqualTo(7);
            softly.assertThat(page.searchResponse()).isNull();
            softly.assertThat(page.totalActiveCount()).isNull();
        });
    }

    @Test
    void list_shouldThrowIllegalArgument_whenThePageCountIsBelowOne() {
        final Throwable thrown = catchThrowable(() -> GitHubPageAccess.list(List.of(), walk(), 0, null));

        assertThat(thrown).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void tasks_shouldCarryTheTaskCounts_whenCalled() {
        final GitHubPage<String> page =
                GitHubPageAccess.tasks(List.of("a"), walk(), 1, null, new GitHubTaskCounts(4, 2));

        assertSoftly(softly -> {
            softly.assertThat(page.totalActiveCount()).isEqualTo(4);
            softly.assertThat(page.totalArchivedCount()).isEqualTo(2);
        });
    }

    @Test
    void search_shouldCarryTheEnvelope_whenCalled() {
        final GitHubSearchEnvelope<String> envelope = new GitHubSearchEnvelope<>(5, true, List.of("a"), null, null);

        final GitHubPage<String> page = GitHubPageAccess.search(envelope, walk(), 1);

        assertSoftly(softly -> {
            softly.assertThat(page.searchResponse()).isSameAs(envelope);
            softly.assertThat(page.items()).containsExactly("a");
            softly.assertThat(page.isIncomplete()).isTrue();
        });
    }

    @Test
    void initialize_shouldInitializeTheType_whenItIsAccessible() {
        final Throwable thrown = catchThrowable(() -> GitHubPageAccess.initialize(GitHubPage.class));

        assertThat(thrown).isNull();
    }

    @Test
    void initialize_shouldThrowIllegalState_whenTheTypeIsNotAccessible() throws Exception {
        final Class<?> inaccessible = Class.forName("jdk.internal.misc.Unsafe");

        final Throwable thrown = catchThrowable(() -> GitHubPageAccess.initialize(inaccessible));

        assertThat(thrown).isInstanceOf(IllegalStateException.class).hasMessageContaining("jdk.internal.misc.Unsafe");
    }

    private static <T> PageWalk<GitHubPage<T>> walk() {
        return new PageWalk<>() {
            @Override
            public Optional<GitHubPage<T>> loadNext(final GitHubPage<T> current) {
                return Optional.empty();
            }

            @Override
            public void requireLatest(final GitHubPage<T> page) {
                // Every page is the latest one.
            }
        };
    }
}
