package io.github.piotr_janczukowicz.github.pagination;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.SoftAssertions.assertSoftly;

import io.github.piotr_janczukowicz.testsupport.UnitTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@UnitTest
class GitHubPageNumberRequestTest {

    @Test
    void byPage_shouldAskForTheFirstPageWithTheConfiguredSize_whenCalled() {
        final GitHubPageRequest request = GitHubPageRequest.byPage();

        assertThat(request).isEqualTo(GitHubPageNumberRequest.of(1));
    }

    @Test
    void none_shouldBeTheNoneRequest_whenCalled() {
        assertThat(GitHubPageRequestKind.of(GitHubPageRequest.none())).isEqualTo(GitHubPageRequestKind.NONE);
    }

    @Test
    void pageSize_shouldBeTheSizeOfTheRequest_whenOneWasGiven() {
        final GitHubPageNumberRequest request = GitHubPageNumberRequest.of(2, 50);

        assertSoftly(softly -> {
            softly.assertThat(request.pageSize()).isEqualTo(50);
            softly.assertThat(request.page()).isEqualTo(2);
        });
    }

    @Test
    void pageSize_shouldBeNull_whenNoSizeWasGiven() {
        assertThat(GitHubPageNumberRequest.of(2).pageSize()).isNull();
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -1})
    void constructor_shouldRefuse_whenThePageIsBelowOne(final int page) {
        final Throwable viaFactory = catchThrowable(() -> GitHubPageNumberRequest.of(page, 10));
        final Throwable viaConstructor = catchThrowable(() -> new GitHubPageNumberRequest(page, null));

        assertSoftly(softly -> {
            softly.assertThat(viaFactory)
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("page");
            softly.assertThat(viaConstructor)
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("page");
        });
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -1})
    void constructor_shouldRefuse_whenThePageSizeIsBelowOne(final int perPage) {
        final Throwable viaFactory = catchThrowable(() -> GitHubPageNumberRequest.of(1, perPage));
        final Throwable viaConstructor = catchThrowable(() -> new GitHubPageNumberRequest(1, perPage));

        assertSoftly(softly -> {
            softly.assertThat(viaFactory)
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("pageSize");
            softly.assertThat(viaConstructor)
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("pageSize");
        });
    }

    @Test
    void kindOf_shouldNameTheKindOfEveryRequest_whenRequestsAreGiven() {
        assertSoftly(softly -> {
            softly.assertThat(GitHubPageRequestKind.of(GitHubPageRequest.none()))
                    .isEqualTo(GitHubPageRequestKind.NONE);
            softly.assertThat(GitHubPageRequestKind.of(GitHubPageRequest.byPage()))
                    .isEqualTo(GitHubPageRequestKind.PAGE);
        });
    }
}
