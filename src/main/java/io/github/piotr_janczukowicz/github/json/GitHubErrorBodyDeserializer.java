package io.github.piotr_janczukowicz.github.json;

import io.github.piotr_janczukowicz.github.client.exception.GitHubValidationError;
import io.github.piotr_janczukowicz.github.client.internal.GitHubErrorBody;
import io.github.piotr_janczukowicz.http.HttpErrorBodies;
import io.github.piotr_janczukowicz.json.jackson.internal.JsonNodes;
import java.util.ArrayList;
import java.util.List;
import org.jspecify.annotations.Nullable;
import tools.jackson.core.JsonParser;
import tools.jackson.databind.DatabindException;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.deser.std.StdDeserializer;

final class GitHubErrorBodyDeserializer extends StdDeserializer<GitHubErrorBody> {

    GitHubErrorBodyDeserializer() {
        super(GitHubErrorBody.class);
    }

    @Override
    public GitHubErrorBody deserialize(final JsonParser parser, final DeserializationContext context) {
        final JsonNode tree = context.readValue(parser, JsonNode.class);
        if (!tree.isObject()) {
            throw DatabindException.from(parser, "GitHub error body must be a JSON object");
        }
        return new GitHubErrorBody(
                JsonNodes.text(tree, "message"),
                JsonNodes.text(tree, "documentation_url"),
                parseErrors(tree.get("errors")));
    }

    private static List<GitHubValidationError> parseErrors(final @Nullable JsonNode errors) {
        if (errors == null || !errors.isArray()) {
            return List.of();
        }
        final List<GitHubValidationError> items = new ArrayList<>();
        for (final JsonNode item : errors) {
            if (item.isString()) {
                items.add(new GitHubValidationError(null, null, null, HttpErrorBodies.scrubbed(item.asString())));
            } else if (item.isObject()) {
                items.add(new GitHubValidationError(
                        HttpErrorBodies.scrubbed(JsonNodes.text(item, "resource")),
                        HttpErrorBodies.scrubbed(JsonNodes.text(item, "field")),
                        HttpErrorBodies.scrubbed(JsonNodes.text(item, "code")),
                        HttpErrorBodies.scrubbed(JsonNodes.text(item, "message"))));
            }
        }
        return List.copyOf(items);
    }
}
