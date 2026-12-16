package com.pbi.imdi.transform;

import org.junit.jupiter.api.Test;

class FileOutputTest {
    @Test void verifiesSampleLayoutAndMissingFields() throws Exception {
        FileOutputChecks.main(new String[]{"src/main/resources/mappings/bloomberg/catalog-main.json"});
    }
}
