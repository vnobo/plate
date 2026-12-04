package com.plate.boot;

import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModules;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the logical application module arrangement of the platform:
 * <ul>
 *   <li>exactly four modules (commons as OPEN shared kernel, config/security/relational as CLOSED),</li>
 *   <li>no dependency cycles and no access to internal packages,</li>
 *   <li>declared {@code allowedDependencies} are respected.</li>
 * </ul>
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
    void verifyModuleStructure() {
        ApplicationModules.of(BootApplication.class).verify();
    }
}
