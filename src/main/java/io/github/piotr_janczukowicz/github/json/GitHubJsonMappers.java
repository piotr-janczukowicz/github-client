package io.github.piotr_janczukowicz.github.json;

import io.github.piotr_janczukowicz.json.jackson.JsonMappers;
import tools.jackson.databind.json.JsonMapper;

final class GitHubJsonMappers {

    private static final JsonMapper DEFAULTS =
            JsonMappers.snakeCase().addModule(GitHubCoreModule.create()).build();

    private GitHubJsonMappers() {
        throw new UnsupportedOperationException("Utility class");
    }

    static JsonMapper defaults() {
        return DEFAULTS;
    }
}
