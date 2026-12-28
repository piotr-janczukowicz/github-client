package io.github.piotr_janczukowicz.github.pagination;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.SoftAssertions.assertSoftly;

import io.github.piotr_janczukowicz.testsupport.UnitTest;
import java.util.Optional;
import java.util.stream.Stream;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

@UnitTest
class GitHubPageRequestTest {

    @Test
    void none_shouldBeTheNoneRequest_whenCreated() {
        assertThat(GitHubPageRequestKind.of(GitHubPageRequest.none())).isEqualTo(GitHubPageRequestKind.NONE);
    }

    @ParameterizedTest
    @MethodSource("invalidPerPages")
    void factories_shouldThrow_whenPerPageBelowOne(final ThrowingCallable call) {
        final Throwable thrown = catchThrowable(call);

        assertThat(thrown).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("pageSize");
    }

    @Test
    void of_shouldCreateSinceRequest_whenSinceAndPerPageProvided() {
        final GitHubSinceRequest request = GitHubSinceRequest.of(100L, 20);

        assertSoftly(softly -> {
            softly.assertThat(request.since()).isEqualTo(100L);
            softly.assertThat(request.pageSize()).isEqualTo(20);
        });
    }

    @Test
    void first_shouldCreateSinceRequest_whenOnlyPerPageProvided() {
        final GitHubSinceRequest request = GitHubSinceRequest.first(15);

        assertSoftly(softly -> {
            softly.assertThat(request.since()).isNull();
            softly.assertThat(request.pageSize()).isEqualTo(15);
        });
    }

    @Test
    void bySince_shouldCreateEmptySince_whenNoArgs() {
        final GitHubSinceRequest request = (GitHubSinceRequest) GitHubPageRequest.bySince();

        assertSoftly(softly -> {
            softly.assertThat(request.since()).isNull();
            softly.assertThat(request.pageSize()).isNull();
        });
    }

    @Test
    void of_shouldCreateUnpositionedCursor_whenPerPageProvided() {
        final GitHubCursorRequest request = GitHubCursorRequest.of(10);

        assertSoftly(softly -> {
            softly.assertThat(request.before()).isNull();
            softly.assertThat(request.after()).isNull();
            softly.assertThat(request.pageSize()).isEqualTo(10);
        });
    }

    @Test
    void unpositioned_shouldOmitCursorsAndPerPage_whenCreated() {
        final GitHubCursorRequest request = GitHubCursorRequest.unpositioned();

        assertSoftly(softly -> {
            softly.assertThat(request.before()).isNull();
            softly.assertThat(request.after()).isNull();
            softly.assertThat(request.pageSize()).isNull();
        });
    }

    @Test
    void of_shouldCreateUnpositionedDeliveryCursor_whenPerPageProvided() {
        final GitHubDeliveryCursorRequest request = GitHubDeliveryCursorRequest.of(10);

        assertSoftly(softly -> {
            softly.assertThat(request.cursor()).isNull();
            softly.assertThat(request.pageSize()).isEqualTo(10);
        });
    }

    @Test
    void after_shouldCreateRequest_whenAfterAndPerPageProvided() {
        final GitHubCursorRequest request = GitHubCursorRequest.after("token", 20);

        assertSoftly(softly -> {
            softly.assertThat(request.after()).isEqualTo("token");
            softly.assertThat(request.before()).isNull();
            softly.assertThat(request.pageSize()).isEqualTo(20);
        });
    }

    @Test
    void of_shouldCreateRequest_whenDeliveryCursorAndPerPageProvided() {
        final GitHubDeliveryCursorRequest request = GitHubDeliveryCursorRequest.of("token", 25);

        assertSoftly(softly -> {
            softly.assertThat(request.cursor()).isEqualTo("token");
            softly.assertThat(request.pageSize()).isEqualTo(25);
        });
    }

    @Test
    void before_shouldCreateRequest_whenBeforeAndPerPageProvided() {
        final GitHubCursorRequest request = GitHubCursorRequest.before("token", 15);

        assertSoftly(softly -> {
            softly.assertThat(request.before()).isEqualTo("token");
            softly.assertThat(request.after()).isNull();
            softly.assertThat(request.pageSize()).isEqualTo(15);
        });
    }

    @Test
    void before_shouldLeavePageSizeUnset_whenOnlyBeforeProvided() {
        final GitHubCursorRequest request = GitHubCursorRequest.before("token");

        assertSoftly(softly -> {
            softly.assertThat(request.before()).isEqualTo("token");
            softly.assertThat(request.after()).isNull();
            softly.assertThat(request.pageSize()).isNull();
        });
    }

    @Test
    void constructor_shouldThrow_whenBeforeAndAfterBothPresent() {
        final Throwable thrown = catchThrowable(() -> new GitHubCursorRequest("b", "a", null));

        assertThat(thrown)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("before and after must have at most one value present");
    }

    @ParameterizedTest
    @MethodSource("invalidCursorStrings")
    void factories_shouldThrow_whenCursorBlank(final ThrowingCallable call) {
        final Throwable thrown = catchThrowable(call);

        assertThat(thrown).isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @MethodSource("nullCursorStrings")
    void factories_shouldThrow_whenCursorNull(final ThrowingCallable call, final String message) {
        final Throwable thrown = catchThrowable(call);

        assertThat(thrown).isInstanceOf(NullPointerException.class).hasMessageContaining(message);
    }

    @Test
    void byStartIndex_shouldStartAtOneWithoutCount_whenCalled() {
        final GitHubPageRequest request = GitHubPageRequest.byStartIndex();

        assertThat(request).isEqualTo(GitHubStartIndexRequest.first());
    }

    @Test
    void of_shouldCreateIndexWithCount_whenStartIndexAndCountProvided() {
        final GitHubStartIndexRequest request = GitHubStartIndexRequest.of(21, 50);

        assertSoftly(softly -> {
            softly.assertThat(request.startIndex()).isEqualTo(21);
            softly.assertThat(request.count()).isEqualTo(50);
        });
    }

    @Test
    void next_shouldKeepCount_whenFollowingPageFound() {
        final Optional<GitHubStartIndexRequest> following =
                GitHubStartIndexRequest.of(1, 2).next(2, 5);

        assertThat(following).contains(GitHubStartIndexRequest.of(3, 2));
    }

    @ParameterizedTest
    @MethodSource("nextCases")
    void next_shouldReturnFollowingStartIndexOrEmpty_whenBodyDescribesResults(
            final GitHubStartIndexRequest current,
            final int itemsReceived,
            final Integer totalResults,
            final Optional<Integer> expectedStartIndex) {
        final Optional<Integer> actual =
                current.next(itemsReceived, totalResults).map(GitHubStartIndexRequest::startIndex);

        assertThat(actual).isEqualTo(expectedStartIndex);
    }

    @ParameterizedTest
    @MethodSource("invalidStartIndexRequests")
    void factories_shouldThrow_whenStartIndexOrCountOutOfRange(final ThrowingCallable call, final String parameter) {
        final Throwable thrown = catchThrowable(call);

        assertThat(thrown).isInstanceOf(IllegalArgumentException.class).hasMessageContaining(parameter);
    }

    private static Stream<Arguments> nextCases() {
        return Stream.of(
                Arguments.of(GitHubStartIndexRequest.of(1, 2), 2, 5, Optional.of(3)),
                Arguments.of(GitHubStartIndexRequest.of(1, 4), 4, 5, Optional.of(5)),
                Arguments.of(GitHubStartIndexRequest.first(), 5, 5, Optional.empty()),
                Arguments.of(GitHubStartIndexRequest.first(), 0, 5, Optional.empty()),
                Arguments.of(GitHubStartIndexRequest.first(), 2, null, Optional.empty()),
                Arguments.of(GitHubStartIndexRequest.of(1, 2), 5, 10, Optional.of(6)),
                Arguments.of(GitHubStartIndexRequest.of(1, 2), 1, 5, Optional.of(2)),
                Arguments.of(GitHubStartIndexRequest.first(), 1, -1, Optional.empty()),
                Arguments.of(GitHubStartIndexRequest.of(Integer.MAX_VALUE), 1, Integer.MAX_VALUE, Optional.empty()),
                Arguments.of(
                        GitHubStartIndexRequest.of(Integer.MAX_VALUE - 1),
                        1,
                        Integer.MAX_VALUE,
                        Optional.of(Integer.MAX_VALUE)));
    }

    private static Stream<Arguments> invalidStartIndexRequests() {
        return Stream.of(
                Arguments.of((ThrowingCallable) () -> new GitHubStartIndexRequest(0, null), "startIndex"),
                Arguments.of((ThrowingCallable) () -> GitHubStartIndexRequest.of(0), "startIndex"),
                Arguments.of((ThrowingCallable) () -> GitHubStartIndexRequest.of(0, 10), "startIndex"),
                Arguments.of((ThrowingCallable) () -> GitHubStartIndexRequest.of(1, 0), "count"),
                Arguments.of((ThrowingCallable) () -> GitHubStartIndexRequest.of(1, 101), "count"),
                Arguments.of((ThrowingCallable) () -> new GitHubStartIndexRequest(1, 101), "count"));
    }

    @Test
    void cursorFactories_shouldNameTheFieldOnce_whenCursorIsBlank() {
        final Throwable after = catchThrowable(() -> GitHubCursorRequest.after(" "));
        final Throwable before = catchThrowable(() -> GitHubCursorRequest.before(" "));
        final Throwable delivery = catchThrowable(() -> GitHubDeliveryCursorRequest.of(" "));

        assertSoftly(softly -> {
            softly.assertThat(after).hasMessage("after must not be blank");
            softly.assertThat(before).hasMessage("before must not be blank");
            softly.assertThat(delivery).hasMessage("cursor must not be blank");
        });
    }

    private static Stream<ThrowingCallable> invalidPerPages() {
        return Stream.of(
                () -> new GitHubSinceRequest(null, 0),
                () -> GitHubSinceRequest.first(0),
                () -> new GitHubCursorRequest(null, null, 0),
                () -> GitHubCursorRequest.of(0),
                () -> GitHubCursorRequest.after("a", 0),
                () -> GitHubCursorRequest.before("b", 0),
                () -> new GitHubDeliveryCursorRequest(null, 0),
                () -> GitHubDeliveryCursorRequest.of(0),
                () -> GitHubDeliveryCursorRequest.of("a", 0));
    }

    private static Stream<ThrowingCallable> invalidCursorStrings() {
        return Stream.of(
                () -> GitHubCursorRequest.after(""),
                () -> GitHubCursorRequest.after("  "),
                () -> GitHubCursorRequest.before(""),
                () -> GitHubCursorRequest.before("  "),
                () -> GitHubDeliveryCursorRequest.of(""),
                () -> GitHubDeliveryCursorRequest.of("  "));
    }

    private static Stream<Arguments> nullCursorStrings() {
        return Stream.of(
                Arguments.of((ThrowingCallable) () -> GitHubCursorRequest.after(null), "after"),
                Arguments.of((ThrowingCallable) () -> GitHubCursorRequest.before(null), "before"),
                Arguments.of((ThrowingCallable) () -> GitHubDeliveryCursorRequest.of(null), "cursor"));
    }
}
