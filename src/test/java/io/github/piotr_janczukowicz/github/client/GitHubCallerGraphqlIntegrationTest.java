package io.github.piotr_janczukowicz.github.client;

import io.github.piotr_janczukowicz.http.testsupport.AbstractGraphqlCallIntegrationTest;
import io.github.piotr_janczukowicz.http.testsupport.WireVendor;

class GitHubCallerGraphqlIntegrationTest extends AbstractGraphqlCallIntegrationTest<GitHubClient> {

    @Override
    protected WireVendor<GitHubClient> vendor() {
        return GitHubWireVendor.INSTANCE;
    }
}
