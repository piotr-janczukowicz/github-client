package io.github.piotr_janczukowicz.github.client;

import io.github.piotr_janczukowicz.testsupport.client.AbstractConditionalCacheIntegrationTest;
import io.github.piotr_janczukowicz.testsupport.client.WireVendor;

class GitHubClientConditionalCacheIntegrationTest extends AbstractConditionalCacheIntegrationTest<GitHubClient> {

    @Override
    protected WireVendor<GitHubClient> vendor() {
        return GitHubWireVendor.INSTANCE;
    }
}
