package com.alonlerner.billing;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModules;

/** Fails the build when code crosses a module boundary or a domain class depends on a framework. */
class ModularityTest {

    private static final String BASE_PACKAGE = "com.alonlerner.billing";

    /**
     * Checks for cycles, use of another module's internal packages, and dependencies that a module's
     * {@code allowedDependencies} doesn't list.
     */
    @Test
    void modulesRespectTheirBoundaries() {
        ApplicationModules.of(BillingApplication.class).verify();
    }

    @Test
    void domainAndSharedDependOnNoFramework() {
        JavaClasses classes = new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages(BASE_PACKAGE);

        noClasses()
                .that().resideInAnyPackage("..domain..", BASE_PACKAGE + ".shared..")
                // package-info holds the Spring Modulith module declaration: metadata, not domain code.
                .and().doNotHaveSimpleName("package-info")
                .should().dependOnClassesThat()
                .resideInAnyPackage("org.springframework..", "jakarta.persistence..", "org.hibernate..")
                .because("the domain holds the business rules and stays free of framework code (see CLAUDE.md)")
                .check(classes);
    }
}
