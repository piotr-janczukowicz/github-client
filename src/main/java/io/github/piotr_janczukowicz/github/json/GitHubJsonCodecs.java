package io.github.piotr_janczukowicz.github.json;

import io.github.piotr_janczukowicz.json.JsonCodec;
import io.github.piotr_janczukowicz.json.jackson.JacksonJsonCodec;

/** The JSON codec of the GitHub client. */
public final class GitHubJsonCodecs {

    private static final JsonCodec DEFAULTS = new JacksonJsonCodec(GitHubJsonMappers.defaults());

    private GitHubJsonCodecs() {
        throw new UnsupportedOperationException("Utility class");
    }

    /**
     * The shared codec of the GitHub client: the
     * {@link io.github.piotr_janczukowicz.json.jackson.JsonMappers#snakeCase() snake_case mapper} of the common core,
     * with the reader of GitHub's error body added.
     *
     * @return the shared, thread-safe codec; the same instance on every call
     */
    public static JsonCodec defaults() {
        return DEFAULTS;
    }
}
