package io.github.piotr_janczukowicz.github.client.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import io.github.piotr_janczukowicz.github.client.GitHubClientConfiguration;
import io.github.piotr_janczukowicz.http.HttpHeaders;
import io.github.piotr_janczukowicz.http.HttpMethod;
import io.github.piotr_janczukowicz.http.HttpRequest;
import io.github.piotr_janczukowicz.http.client.authentication.AuthenticationProviders;
import io.github.piotr_janczukowicz.http.transport.RateLimitDetector;
import io.github.piotr_janczukowicz.test.TestClients;
import io.github.piotr_janczukowicz.test.http.ScriptedTransport;
import io.github.piotr_janczukowicz.testsupport.UnitTest;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.net.URI;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

@UnitTest
class ClientStacksTest {

    @Test
    void assemble_shouldBucketByPath_whenTheBaseUriHasNoTrailingSlash() {
        final AtomicReference<RateLimitDetector> installed = new AtomicReference<>();
        final GitHubClientConfiguration configuration = GitHubClientConfiguration.builder()
                .settings(s -> s.baseUri(URI.create("https://gateway.example/github")))
                .build();
        final HttpRequest search = new HttpRequest(
                HttpMethod.GET, URI.create("https://gateway.example/github/search/code"), HttpHeaders.empty(), null);

        final DefaultGitHubClient client = ClientStacks.assemble(
                        ScriptedTransport.replying().transport(),
                        AuthenticationProviders.bearer("token"),
                        TestClients.USER_AGENT,
                        configuration,
                        (transport, retry, detector) -> {
                            installed.set(detector);
                            return transport;
                        })
                .build();

        final String bucket;
        try (client) {
            bucket = installed.get().bucketOf(search);
        }

        assertThat(bucket).isEqualTo("code_search");
    }

    @Test
    void constructor_shouldThrowUnsupportedOperationException_whenInvoked() throws NoSuchMethodException {
        final Constructor<ClientStacks> constructor = ClientStacks.class.getDeclaredConstructor();
        constructor.setAccessible(true);

        final Throwable thrown = catchThrowable(constructor::newInstance);

        assertThat(thrown)
                .isInstanceOf(InvocationTargetException.class)
                .hasCauseInstanceOf(UnsupportedOperationException.class)
                .hasRootCauseMessage("Utility class");
    }
}
