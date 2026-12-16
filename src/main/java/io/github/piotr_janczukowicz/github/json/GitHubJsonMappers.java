package io.github.piotr_janczukowicz.github.json;

import io.github.piotr_janczukowicz.github.client.internal.GitHubErrorBody;
import io.github.piotr_janczukowicz.json.jackson.JsonMappers;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.module.SimpleModule;

final class GitHubJsonMappers {

    private static final JsonMapper DEFAULTS = JsonMappers.snakeCase()
            .addModule(new SimpleModule("GitHubCore")
                    .addDeserializer(GitHubErrorBody.class, new GitHubErrorBodyDeserializer()))
            .build();

    private GitHubJsonMappers() {
        throw new UnsupportedOperationException("Utility class");
    }

    static JsonMapper defaults() {
        return DEFAULTS;
    }
}
