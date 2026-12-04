package com.plate.boot;

import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModules;
import org.springframework.modulith.docs.Documenter;

/**
 * Generates module documentation (PlantUML component diagrams and module canvases) under the
 * build output directory. Run explicitly with:
 * <pre>
 * ./gradlew :platform:test --tests "com.plate.boot.ModulithDocumentationTests"
 * </pre>
 */
class ModulithDocumentationTests {

    @Test
    void writeDocumentationSnippets() {
        var modules = ApplicationModules.of(BootApplication.class).verify();

        new Documenter(modules)
                .writeModulesAsPlantUml()
                .writeIndividualModulesAsPlantUml();
    }
}
