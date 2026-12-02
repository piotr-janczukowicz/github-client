package io.github.piotr_janczukowicz.github.pagination;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/** The sets of page request kinds that GitHub's list endpoints accept besides {@link GitHubPageRequestKind#NONE}. */
public final class GitHubPageRequestKindValidators {

    public static final Set<GitHubPageRequestKind> PAGE = unmodifiable(GitHubPageRequestKind.PAGE);
    public static final Set<GitHubPageRequestKind> SINCE = unmodifiable(GitHubPageRequestKind.SINCE);
    public static final Set<GitHubPageRequestKind> CURSOR = unmodifiable(GitHubPageRequestKind.CURSOR);
    public static final Set<GitHubPageRequestKind> DELIVERY_CURSOR =
            unmodifiable(GitHubPageRequestKind.DELIVERY_CURSOR);
    public static final Set<GitHubPageRequestKind> START_INDEX = unmodifiable(GitHubPageRequestKind.START_INDEX);
    public static final Set<GitHubPageRequestKind> PAGE_OR_CURSOR =
            unmodifiable(GitHubPageRequestKind.PAGE, GitHubPageRequestKind.CURSOR);

    private GitHubPageRequestKindValidators() {
        throw new UnsupportedOperationException("Utility class");
    }

    private static Set<GitHubPageRequestKind> unmodifiable(final GitHubPageRequestKind kind) {
        return Collections.unmodifiableSet(EnumSet.of(kind));
    }

    private static Set<GitHubPageRequestKind> unmodifiable(
            final GitHubPageRequestKind first, final GitHubPageRequestKind second) {
        return Collections.unmodifiableSet(EnumSet.of(first, second));
    }
}
