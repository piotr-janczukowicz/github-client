package io.github.piotr_janczukowicz.github.pagination;

import static io.github.piotr_janczukowicz.util.ValidationUtils.requireNonNull;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import io.github.piotr_janczukowicz.util.EnumUtils;

/** How GitHub answered an issue search. */
public enum GitHubIssueSearchType {
    /** Matched on the words of the query. */
    LEXICAL("lexical"),
    /** Matched on the meaning of the query. */
    SEMANTIC("semantic"),
    /** Matched on both. */
    HYBRID("hybrid"),
    /** A search type that this client does not know. */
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

    /**
     * The search type for a wire value.
     *
     * @param value the wire value
     * @return the search type, or {@link #UNRECOGNIZED} if the value is not known
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @JsonCreator
    public static GitHubIssueSearchType of(final String value) {
        requireNonNull(value, "value");

        return VALUE_INDEX.of(value, UNRECOGNIZED);
    }
}
