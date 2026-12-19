package tech.bprr.iam;

import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModules;
import org.springframework.modulith.docs.Documenter;

/** Verifies module boundaries (no cycles, no access to other modules' internals) and renders C4/PlantUML docs. */
class ModularityTests {

    static final ApplicationModules MODULES = ApplicationModules.of(IamApplication.class);

    @Test
    void verifiesModularStructure() {
        MODULES.verify();
    }

    @Test
    void writesDocumentation() {
        new Documenter(MODULES).writeModulesAsPlantUml().writeIndividualModulesAsPlantUml().writeModuleCanvases();
    }
}
