package io.github.piotr_janczukowicz.github.client;

import io.github.piotr_janczukowicz.http.testsupport.AbstractConditionalCacheIntegrationTest;
import io.github.piotr_janczukowicz.http.testsupport.WireVendor;

class GitHubClientConditionalCacheIntegrationTest extends AbstractConditionalCacheIntegrationTest<GitHubClient> {

    @Override
    protected WireVendor<GitHubClient> vendor() {
        return GitHubWireVendor.INSTANCE;
    }
}
