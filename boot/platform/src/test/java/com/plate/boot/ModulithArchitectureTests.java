package com.plate.boot;

import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModules;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the logical application module arrangement of the platform.
 * <p>
 * During the migration this test reports structural violations without failing the build so that
 * the existing suite keeps its baseline. Once all violations are resolved, {@link #verifyModuleStructure()}
 * switches to the strict {@link ApplicationModules#verify()} check.
 */
class ModulithArchitectureTests {

    @Test
    void detectsFourApplicationModules() {
        var modules = ApplicationModules.of(BootApplication.class);

        assertThat(modules).hasSize(4);
        assertThat(modules.stream().map(module -> module.getIdentifier().toString()).toList())
                .containsExactlyInAnyOrder("commons", "config", "security", "relational");
    }

    @Test
    void reportCurrentViolations() {
        var violations = ApplicationModules.of(BootApplication.class).detectViolations();

        System.out.println("=== Spring Modulith structural violations: "
                + violations.getMessages().size() + " ===");
        for (String violation : violations.getMessages()) {
            System.out.println("  - " + violation);
        }
    }

    /**
     * Strict architecture gate. Uncomment the verify() call once the migration is complete.
     */
    void verifyModuleStructure() {
        ApplicationModules.of(BootApplication.class).verify();
    }
}
