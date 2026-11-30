package io.github.piotr_janczukowicz.github.client;

import static io.github.piotr_janczukowicz.github.GitHubHeaders.API_VERSION;
import static io.github.piotr_janczukowicz.http.HttpHeaderNames.ACCEPT;
import static io.github.piotr_janczukowicz.http.HttpHeaderNames.AUTHORIZATION;
import static io.github.piotr_janczukowicz.http.HttpHeaderNames.LOCATION;
import static io.github.piotr_janczukowicz.http.HttpMethod.GET;
import static io.github.piotr_janczukowicz.test.http.StubHttpServer.status;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.piotr_janczukowicz.http.client.HttpCall;
import io.github.piotr_janczukowicz.testsupport.client.AbstractRedirectIntegrationTest;
import io.github.piotr_janczukowicz.testsupport.client.WireVendor;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class GitHubClientRedirectIntegrationTest extends AbstractRedirectIntegrationTest<GitHubClient> {

    @Override
    protected WireVendor<GitHubClient> vendor() {
        return GitHubWireVendor.INSTANCE;
    }

    @Test
    void get_shouldDropTheApiVersion_whenRedirectIsCrossOrigin() throws Exception {
        OTHER.stub(GET, "/target", status(200).body(new byte[] {9}));
        HTTP.stubRedirect(onServer("/start"), OTHER.uri("/target").toString(), 301);
        final GitHubClient client = client();

        GitHubCaller.of(client).send(HttpCall.get("/start"));

        HTTP.verifyHeader(GET, onServer("/start"), API_VERSION, GitHubClient.API_VERSION);
        OTHER.verifyNoHeader(GET, "/target", API_VERSION);
    }

    @Test
    void get_shouldSendOnlyTheStandardHeaders_whenLaterHopReturnsToOriginalOrigin() throws Exception {
        HTTP.stubRedirect(onServer("/start"), OTHER.uri("/mid").toString(), 301);
        OTHER.stubRedirect("/mid", HTTP.uri(onServer("/end")).toString(), 301);
        stub(GET, "/end", status(200).body(new byte[] {1}));
        final GitHubClient client = client();

        GitHubCaller.of(client).send(HttpCall.get("/start"));

        HTTP.verifyNoHeader(GET, onServer("/end"), AUTHORIZATION);
        HTTP.verifyHeader(GET, onServer("/end"), ACCEPT, "application/vnd.github+json");
        HTTP.verifyNoHeader(GET, onServer("/end"), API_VERSION);
    }

    @Test
    void download_shouldDropTheCredentialsAndReadTheBytes_whenAReleaseAssetRedirectsToAnotherOrigin(
            @TempDir final Path directory) throws Exception {
        final byte[] asset = {5, 4, 3, 2, 1};
        OTHER.stub(GET, "/asset", status(200).body(asset));
        stub(
                GET,
                "/repos/octo/hello/releases/assets/7",
                status(302).header(LOCATION, OTHER.uri("/asset").toString()));
        final Path target = directory.resolve("asset.bin");
        final GitHubClient client = client();

        GitHubCaller.of(client)
                .download(
                        HttpCall.get("/repos/octo/hello/releases/assets/7")
                                .withHeader(ACCEPT, "application/octet-stream"),
                        target);

        assertThat(target).hasBinaryContent(asset);
        OTHER.verifyNoHeader(GET, "/asset", AUTHORIZATION);
        OTHER.verifyHeader(GET, "/asset", ACCEPT, "application/octet-stream");
    }
}
