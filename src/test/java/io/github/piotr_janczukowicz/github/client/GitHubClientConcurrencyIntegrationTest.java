package io.github.piotr_janczukowicz.github.client;

import static io.github.piotr_janczukowicz.http.HttpHeaderNames.CONTENT_TYPE;
import static io.github.piotr_janczukowicz.http.HttpMethod.POST;
import static io.github.piotr_janczukowicz.http.HttpStatus.OK;
import static io.github.piotr_janczukowicz.test.http.StubHttpServer.status;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.piotr_janczukowicz.http.client.HttpCall;
import io.github.piotr_janczukowicz.http.client.authentication.AuthenticationProviders;
import io.github.piotr_janczukowicz.http.testsupport.AbstractConcurrencyIntegrationTest;
import io.github.piotr_janczukowicz.http.testsupport.WireVendor;
import io.github.piotr_janczukowicz.test.TestClients;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import org.junit.jupiter.api.Test;

class GitHubClientConcurrencyIntegrationTest extends AbstractConcurrencyIntegrationTest<GitHubClient> {

    record Thing(String name) {}

    @Override
    protected WireVendor<GitHubClient> vendor() {
        return GitHubWireVendor.INSTANCE;
    }

    @Test
    void send_shouldSpaceEveryPostByTheCloudInterval_whenTheClientIsACloudClient() throws Exception {
        HTTP.stub(POST, "/items", status(201));
        HTTP.stub(
                POST,
                "/graphql",
                status(OK).header(CONTENT_TYPE, "application/json").body("{}".getBytes(StandardCharsets.UTF_8)));
        final GitHubClientConfiguration configuration = GitHubClientConfiguration.builder()
                .settings(s -> s.baseUri(URI.create(HTTP.baseUri() + "/")))
                .build();
        try (GitHubClient client =
                GitHubClients.create(AuthenticationProviders.bearer("t"), TestClients.USER_AGENT, configuration)) {
            final GitHubCaller caller = GitHubCaller.of(client);

            caller.send(HttpCall.post("/items"));
            caller.send(caller.json(caller.graphql(), Map.of("query", "mutation { x }")));
        }

        final var posts = requests();
        assertThat(Duration.between(posts.get(0).receivedAt(), posts.get(1).receivedAt()))
                .isGreaterThanOrEqualTo(Duration.ofMillis(950));
    }
}
