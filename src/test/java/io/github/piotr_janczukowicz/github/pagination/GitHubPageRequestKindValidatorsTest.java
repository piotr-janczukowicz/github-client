package io.github.piotr_janczukowicz.github.pagination;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import io.github.piotr_janczukowicz.testsupport.UnitTest;
import java.lang.reflect.Constructor;
import java.util.Set;
import org.junit.jupiter.api.Test;

@UnitTest
class GitHubPageRequestKindValidatorsTest {

    @Test
    void pageOrCursor_shouldHoldBothKinds_andNotChange() {
        final Set<GitHubPageRequestKind> kinds = GitHubPageRequestKindValidators.PAGE_OR_CURSOR;

        final Throwable thrown = catchThrowable(() -> kinds.add(GitHubPageRequestKind.SINCE));

        assertThat(kinds).containsExactlyInAnyOrder(GitHubPageRequestKind.PAGE, GitHubPageRequestKind.CURSOR);
        assertThat(thrown).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void constructor_shouldRejectInstantiation_whenCalledViaReflection() throws Exception {
        final Constructor<GitHubPageRequestKindValidators> constructor =
                GitHubPageRequestKindValidators.class.getDeclaredConstructor();
        constructor.setAccessible(true);

        final Throwable thrown = catchThrowable(constructor::newInstance);

        assertThat(thrown).hasCauseInstanceOf(UnsupportedOperationException.class);
    }
}
