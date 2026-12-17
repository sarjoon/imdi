package com.pbi.imdi;

import static org.assertj.core.api.Assertions.*;
import java.nio.file.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.batch.core.*;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.batch.core.repository.JobInstanceAlreadyCompleteException;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(properties = {"imdi.runner.enabled=false", "spring.datasource.url=jdbc:h2:mem:imdi-file-test;DB_CLOSE_DELAY=-1"})
@ActiveProfiles("test")
class BatchIntegrationTest {
    @Autowired JobLauncher launcher;
    @Autowired @Qualifier("generateSoi") Job generate;
    @Autowired @Qualifier("loadResponse") Job load;
    @Autowired ImdiProperties properties;
    @TempDir Path temporary;

    @Test void exportsConfiguredSourceAndRejectsCompletedRerun() throws Exception {
        properties.setOutbound(temporary);
        var parameters = parameters("2026-12-14", null);
        assertThat(launcher.run(generate, parameters).getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(Files.readString(temporary.resolve("Bonds_Price_US_SOI_20261214.csv")))
                .isEqualTo("Type|Identifier\nISIN|SG7N95936343\n");
        assertThatThrownBy(() -> launcher.run(generate, parameters)).isInstanceOf(JobInstanceAlreadyCompleteException.class);
    }

    @Test void generatesTapFileThroughBatchJob() throws Exception {
        var feed = properties.getFeeds().get("bonds-price-us");
        feed.setResultFolder(temporary.resolve("results"));
        Path input = response(true);
        assertThat(launcher.run(load, parameters("2026-12-15", input)).getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(Files.readString(temporary.resolve("results/bonds-price-us-20261215/price.output")))
                .contains("CMD INSUPD instr_price", "DAT SGD;675022;14/12/2026;101.25;BLOOMBERG;PX_ASK;;;");
    }

    @Test void truncatedResponsePublishesNothingThenRestarts() throws Exception {
        properties.getFeeds().get("bonds-price-us").setResultFolder(temporary.resolve("results"));
        Path input = response(false);
        var parameters = parameters("2026-12-16", input);
        assertThat(launcher.run(load, parameters).getStatus()).isEqualTo(BatchStatus.FAILED);
        try (var paths = Files.list(temporary.resolve("results"))) { assertThat(paths.count()).isZero(); }
        Files.writeString(input, Files.readString(input) + "END-OF-DATA\nEND-OF-FILE\n");
        assertThat(launcher.run(load, parameters).getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(temporary.resolve("results/bonds-price-us-20261216/price.output")).exists();
    }

    private Path response(boolean complete) throws Exception {
        Path input = temporary.resolve("response.out");
        Files.writeString(input, "START-OF-FILE\nSTART-OF-FIELDS\nCRNCY\nPX_ASK\nLAST_UPDATE_DT\nEND-OF-FIELDS\nSTART-OF-DATA\nSG7N95936343|0|3|SGD|101.25|20261214|\n"
                + (complete ? "END-OF-DATA\nEND-OF-FILE\n" : ""));
        return input;
    }
    private JobParameters parameters(String date, Path input) {
        var builder = new JobParametersBuilder().addString("feed", "bonds-price-us")
                .addString("businessDate", date).addString("processingDate", "2026-12-17", false);
        if (input != null) builder.addString("input", input.toString());
        return builder.toJobParameters();
    }
}
