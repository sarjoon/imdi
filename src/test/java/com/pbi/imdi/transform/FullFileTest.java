package com.pbi.imdi.transform;

import org.junit.jupiter.api.Test;

class FullFileTest {
    @Test void generatesAllSampleFamiliesAndChecksRestartSafety() throws Exception {
        FullFileChecks.main(new String[]{"."});
    }
}
