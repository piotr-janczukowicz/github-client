package io.github.piotr_janczukowicz.github.pagination;

import static io.github.piotr_janczukowicz.util.ValidationUtils.requireNonNull;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import io.github.piotr_janczukowicz.util.EnumUtils;

/** Why GitHub answered a semantic issue search with a lexical one. */
public enum GitHubLexicalFallbackReason {
    NO_TEXT_TERMS("no_text_terms"),
    QUOTED_TEXT("quoted_text"),
    NON_ISSUE_TARGET("non_issue_target"),
    OR_BOOLEAN_NOT_SUPPORTED("or_boolean_not_supported"),
    NO_ACCESSIBLE_REPOS("no_accessible_repos"),
    SERVER_ERROR("server_error"),
    ONLY_NON_SEMANTIC_FIELDS_REQUESTED("only_non_semantic_fields_requested"),
    SERVICE_UNAVAILABLE("service_unavailable"),
    UNRECOGNIZED("unrecognized");

    private static final EnumUtils.ValueIndex<GitHubLexicalFallbackReason> VALUE_INDEX =
            EnumUtils.index(GitHubLexicalFallbackReason.class, GitHubLexicalFallbackReason::value);

    private final String value;

    GitHubLexicalFallbackReason(final String value) {
        this.value = value;
    }

    @JsonValue
    public String value() {
        return value;
    }

    /**
     * The reason for a wire value.
     *
     * @param value the wire value
     * @return the reason, or {@link #UNRECOGNIZED} if the value is not known
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @JsonCreator
    public static GitHubLexicalFallbackReason of(final String value) {
        requireNonNull(value, "value");

        return VALUE_INDEX.of(value, UNRECOGNIZED);
    }
}
