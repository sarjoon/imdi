package com.pbi.imdi.transform;

import org.junit.jupiter.api.Test;

class LookupCsvTest {
    @Test void validatesCsvAndWorkbookExport() throws Exception {
        LookupCsvChecks.main(new String[]{"src/main/resources/mappings/bloomberg/catalog.json", "config/lookups.csv"});
    }
}
