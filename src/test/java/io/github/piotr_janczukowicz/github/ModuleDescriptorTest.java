package io.github.piotr_janczukowicz.github;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.SoftAssertions.assertSoftly;

import io.github.piotr_janczukowicz.testsupport.UnitTest;
import java.lang.module.ModuleDescriptor;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

@UnitTest
class ModuleDescriptorTest {

    private static final String ROOT = "io.github.piotr_janczukowicz.github";

    @Test
    void module_shouldBeNamedAfterTheGitHubClient() {
        final Module module = ModuleDescriptorTest.class.getModule();

        assertSoftly(softly -> {
            softly.assertThat(module.isNamed()).isTrue();
            softly.assertThat(module.getName()).isEqualTo("io.github.piotr_janczukowicz.githubclient");
        });
    }

    @Test
    void module_shouldExportTheInternalPackageOnlyToTheRestClient_whenExportsAreListed() {
        final ModuleDescriptor descriptor =
                ModuleDescriptorTest.class.getModule().getDescriptor();
        final Set<String> targets = descriptor.exports().stream()
                .filter(exports -> (ROOT + ".client.internal").equals(exports.source()))
                .flatMap(exports -> exports.targets().stream())
                .collect(Collectors.toSet());

        assertThat(targets).containsExactly("io.github.piotr_janczukowicz.githubrestclient");
    }

    @Test
    void module_shouldExportEveryClientPackage_whenExportsAreListed() {
        final ModuleDescriptor descriptor =
                ModuleDescriptorTest.class.getModule().getDescriptor();
        final Set<String> exported = descriptor.exports().stream()
                .filter(exports -> !exports.isQualified())
                .map(ModuleDescriptor.Exports::source)
                .collect(Collectors.toSet());

        assertThat(exported)
                .containsExactlyInAnyOrder(
                        ROOT,
                        ROOT + ".client",
                        ROOT + ".client.app",
                        ROOT + ".client.exception",
                        ROOT + ".client.pagination",
                        ROOT + ".client.ratelimit",
                        ROOT + ".json",
                        ROOT + ".pagination");
    }

    @Test
    void module_shouldOpenOnlyThePackageOfTheInstallationTokenToJackson_whenOpensAreListed() {
        final ModuleDescriptor descriptor =
                ModuleDescriptorTest.class.getModule().getDescriptor();

        assertThat(descriptor.opens())
                .singleElement()
                .satisfies(opens -> assertSoftly(softly -> {
                    softly.assertThat(opens.source()).isEqualTo(ROOT + ".client.app");
                    softly.assertThat(opens.targets()).containsExactly("tools.jackson.databind");
                }));
    }
}
