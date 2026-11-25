package io.github.piotr_janczukowicz.github.pagination;

import static io.github.piotr_janczukowicz.util.ValidationUtils.requireNonNull;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import io.github.piotr_janczukowicz.util.EnumUtils;

public enum GitHubIssueSearchType {
    LEXICAL("lexical"),
    SEMANTIC("semantic"),
    HYBRID("hybrid"),
    UNRECOGNIZED("unrecognized");

    private static final EnumUtils.ValueIndex<GitHubIssueSearchType> VALUE_INDEX =
            EnumUtils.index(GitHubIssueSearchType.class, GitHubIssueSearchType::value);

    private final String value;

    GitHubIssueSearchType(final String value) {
        this.value = value;
    }

    @JsonValue
    public String value() {
        return value;
    }

    @JsonCreator
    public static GitHubIssueSearchType of(final String value) {
        requireNonNull(value, "value");

        return VALUE_INDEX.of(value, UNRECOGNIZED);
    }
}
