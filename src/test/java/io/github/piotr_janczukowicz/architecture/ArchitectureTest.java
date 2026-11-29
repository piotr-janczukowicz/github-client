package io.github.piotr_janczukowicz.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;
import static org.assertj.core.api.Assertions.assertThat;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaModifier;
import com.tngtech.archunit.core.domain.JavaPackage;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import io.github.piotr_janczukowicz.testsupport.UnitTest;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

@UnitTest
class ArchitectureTest {

    private static final String ROOT = "io.github.piotr_janczukowicz";
    private static final String GITHUB = ROOT + ".github";

    private static JavaClasses production;
    private static JavaClasses all;

    @BeforeAll
    static void importClasses() {
        production = new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages(GITHUB);
        all = new ClassFileImporter().importPackages(ROOT);
    }

    @Test
    void clientPackages_shouldHaveNoCycles() {
        slices().matching(GITHUB + ".client.(*)..").should().beFreeOfCycles().check(production);
    }

    @Test
    void productionPackages_shouldBeNullMarked() {
        final Set<JavaPackage> packages = new LinkedHashSet<>();
        production.forEach(clazz -> packages.add(clazz.getPackage()));

        final List<String> unmarked = packages.stream()
                .filter(pkg -> !pkg.isAnnotatedWith(NullMarked.class))
                .map(JavaPackage::getName)
                .toList();

        assertThat(unmarked).as("packages without @NullMarked").isEmpty();
    }

    @Test
    void unitTests_shouldNotUseTheJsonCodecs() {
        noClasses()
                .that()
                .areAnnotatedWith("io.github.piotr_janczukowicz.testsupport.UnitTest")
                .and()
                .doNotHaveSimpleName("GitHubJsonCodecsTest")
                .should()
                .dependOnClassesThat()
                .haveFullyQualifiedName("io.github.piotr_janczukowicz.github.json.GitHubJsonCodecs")
                .as("a unit test calls the methods of its class; JSON is read in the mapping tests")
                .check(all);
    }

    @Test
    void testClasses_shouldCarryATagThatMavenRuns() {
        final List<String> untagged = all.stream()
                .filter(clazz -> !clazz.getModifiers().contains(JavaModifier.ABSTRACT))
                .filter(clazz -> clazz.getMethods().stream()
                        .anyMatch(method -> method.isAnnotatedWith("org.junit.jupiter.api.Test")))
                .filter(clazz -> !clazz.isAnnotatedWith("io.github.piotr_janczukowicz.testsupport.UnitTest")
                        && !clazz.isAnnotatedWith("io.github.piotr_janczukowicz.testsupport.IntegrationTest")
                        && !clazz.isAnnotatedWith("org.junit.jupiter.api.Tag"))
                .filter(clazz -> clazz.getAllRawSuperclasses().stream()
                        .noneMatch(type -> "io.github.piotr_janczukowicz.testsupport.mapping.AbstractMappingTest"
                                .equals(type.getName())))
                .map(JavaClass::getName)
                .toList();

        assertThat(untagged)
                .as("test classes without @UnitTest, @IntegrationTest, @Tag or the mapping test base")
                .isEmpty();
    }
}
