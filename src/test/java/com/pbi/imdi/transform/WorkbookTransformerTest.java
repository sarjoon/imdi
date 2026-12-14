package com.pbi.imdi.transform;

import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class WorkbookTransformerTest {
    @Test void verifiesWorkbookBusinessRulesAndCatalogCoverage() throws Exception {
        TransformationChecks.run(Path.of("src/main/resources/mappings/bloomberg/catalog.json"));
    }
}
