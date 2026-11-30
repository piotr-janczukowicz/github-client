package io.github.piotr_janczukowicz.architecture;

import io.github.piotr_janczukowicz.testsupport.UnitTest;
import io.github.piotr_janczukowicz.testsupport.architecture.AbstractClientArchitectureTest;

@UnitTest
class ArchitectureTest extends AbstractClientArchitectureTest {

    @Override
    protected String servicePackage() {
        return ROOT + ".github";
    }

    @Override
    protected String jsonCodecsClass() {
        return ROOT + ".github.json.GitHubJsonCodecs";
    }
}
