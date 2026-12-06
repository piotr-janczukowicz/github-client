package io.github.piotr_janczukowicz.github.client;

import io.github.piotr_janczukowicz.testsupport.client.AbstractGraphqlCallIntegrationTest;
import io.github.piotr_janczukowicz.testsupport.client.WireVendor;

class GitHubCallerGraphqlIntegrationTest extends AbstractGraphqlCallIntegrationTest<GitHubClient> {

    @Override
    protected WireVendor<GitHubClient> vendor() {
        return GitHubWireVendor.INSTANCE;
    }
}
