package io.github.piotr_janczukowicz.github.client;

import static io.github.piotr_janczukowicz.http.HttpMethod.GET;

import io.github.piotr_janczukowicz.http.client.HttpCall;
import io.github.piotr_janczukowicz.http.client.authentication.AuthenticationProvider;
import io.github.piotr_janczukowicz.http.client.authentication.AuthenticationProviders;
import io.github.piotr_janczukowicz.test.http.StubHttpServer;
import io.github.piotr_janczukowicz.test.http.SwitchableAuthenticationProvider;
import io.github.piotr_janczukowicz.testsupport.IntegrationTest;
import java.io.IOException;
import java.net.URI;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

@IntegrationTest
class GitHubAuthIntegrationTest {

    private static final String AGENT = "github-test/1.0";
    private static final String PATH = "/user";

    @RegisterExtension
    static final StubHttpServer HTTP = new StubHttpServer();

    @Test
    void execute_shouldSendBearerToken_whenTheClientUsesAToken() throws IOException {
        HTTP.stub(GET, PATH, 200);

        send(AuthenticationProviders.bearer("pat-secret"));

        HTTP.verifyHeader(GET, PATH, "Authorization", "Bearer pat-secret");
    }

    @Test
    void execute_shouldSendTheNewToken_whenTheProviderSwitchesBetweenCalls() throws IOException {
        HTTP.stub(GET, PATH, 200);
        final SwitchableAuthenticationProvider auth =
                new SwitchableAuthenticationProvider(AuthenticationProviders.bearer("first"));

        try (GitHubClient client = client(auth)) {
            client.execute(HttpCall.get(PATH));
            auth.use(AuthenticationProviders.bearer("second"));
            client.execute(HttpCall.get(PATH));
        }

        HTTP.verifyHeader(GET, PATH, "Authorization", "Bearer first");
        HTTP.verifyHeader(GET, PATH, "Authorization", "Bearer second");
    }

    private static void send(final AuthenticationProvider auth) throws IOException {
        try (GitHubClient client = client(auth)) {
            client.execute(HttpCall.get(PATH));
        }
    }

    private static GitHubClient client(final AuthenticationProvider auth) {
        return GitHubClients.create(
                auth,
                AGENT,
                GitHubClientConfiguration.builder()
                        .settings(s -> s.baseUri(URI.create(HTTP.baseUri() + "/")))
                        .build());
    }
}
