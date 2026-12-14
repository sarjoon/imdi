package com.pbi.imdi;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobParameters;
import org.springframework.batch.core.JobParametersBuilder;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.batch.core.repository.JobInstanceAlreadyCompleteException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(properties = {
        "imdi.runner.enabled=false",
        "spring.datasource.url=jdbc:h2:mem:imdi-test;DB_CLOSE_DELAY=-1",
        "imdi.batch-size=1"
})
@ActiveProfiles("test")
class BatchIntegrationTest {
    @Autowired JobLauncher launcher;
    @Autowired @Qualifier("generateSoi") Job generate;
    @Autowired @Qualifier("loadResponse") Job load;
    @Autowired JdbcTemplate jdbc;
    @Autowired ImdiProperties properties;
    @TempDir Path temporary;

    @BeforeEach void clearTarget() {
        jdbc.update("DELETE FROM imdi_demo_target");
        jdbc.update("DELETE FROM imdi_demo_static");
        jdbc.update("DELETE FROM imdi_transformed_record");
        properties.setOutbound(temporary);
    }

    @Test void exportsConfiguredQueryAndRejectsCompletedRerun() throws Exception {
        JobParameters parameters = parameters("2026-12-14", null);
        assertThat(launcher.run(generate, parameters).getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(Files.readString(temporary.resolve("Bonds_Price_US_SOI_20261214.csv")))
                .isEqualTo("Type|Identifier\nISIN|SG7N95936343\n");
        assertThatThrownBy(() -> launcher.run(generate, parameters))
                .isInstanceOf(JobInstanceAlreadyCompleteException.class);
    }

    @Test void insertsConfiguredBindings() throws Exception {
        Path input = response("valid.out", "SG7N95936343|0|2|SGD|101.25|\n", true);
        assertThat(launcher.run(load, parameters("2026-12-15", input)).getStatus())
                .isEqualTo(BatchStatus.COMPLETED);
        assertThat(jdbc.queryForObject("SELECT price_text FROM imdi_demo_target", String.class))
                .isEqualTo("101.25");
    }

    @Test void rollsBackFlushedInsertOnTruncatedFileAndRestarts() throws Exception {
        Path input = response("truncated.out", "SG7N95936343|0|2|SGD|101.25|\n", false);
        var parameters = parameters("2026-12-16", input);
        assertThat(launcher.run(load, parameters).getStatus()).isEqualTo(BatchStatus.FAILED);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM imdi_demo_target", Integer.class)).isZero();
        // The operator replaces the incomplete file before manually restarting the failed instance.
        Files.writeString(input, Files.readString(input) + "END-OF-DATA\nEND-OF-FILE\n");
        assertThat(launcher.run(load, parameters).getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM imdi_demo_target", Integer.class)).isEqualTo(1);
    }

    @Test void rollsBackWholeFileOnDatabaseFailure() throws Exception {
        Path input = response("duplicates.out", "SG7N95936343|0|2|SGD|101.25|\n"
                + "SG7N95936343|0|2|SGD|102.25|\n", true);
        assertThat(launcher.run(load, parameters("2026-12-17", input)).getStatus()).isEqualTo(BatchStatus.FAILED);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM imdi_demo_target", Integer.class)).isZero();
    }

    @Test void selectsDifferentSourceTablesAndMarketsWithSameBusinessDate() throws Exception {
        String date = "2026-12-18";
        assertThat(launcher.run(generate, parameters("bonds-price-us", date, null)).getStatus())
                .isEqualTo(BatchStatus.COMPLETED);
        assertThat(launcher.run(generate, parameters("bonds-price-eu", date, null)).getStatus())
                .isEqualTo(BatchStatus.COMPLETED);
        assertThat(launcher.run(generate, parameters("equity-price-ap", date, null)).getStatus())
                .isEqualTo(BatchStatus.COMPLETED);
        assertThat(Files.readString(temporary.resolve("Bonds_Price_US_SOI_20261218.csv")))
                .contains("SG7N95936343").doesNotContain("EU0000000001");
        assertThat(Files.readString(temporary.resolve("Bonds_Price_EU_SOI_20261218.csv")))
                .contains("EU0000000001").doesNotContain("SG7N95936343");
        assertThat(Files.readString(temporary.resolve("Equity_Price_AP_SOI_20261218.csv")))
                .isEqualTo("Type|Identifier\nTICKER|AG SP Equity\n");
    }

    @Test void routesPriceAndStaticToIndependentTargetsAndMappings() throws Exception {
        var price = Path.of("samples/bonds-price.out");
        var instrument = Path.of("samples/bonds-static.out");
        var equity = Path.of("samples/equity-price.out");
        assertThat(launcher.run(load, parameters("bonds-price-us", "2026-12-19", price)).getStatus())
                .isEqualTo(BatchStatus.COMPLETED);
        assertThat(launcher.run(load, parameters("bonds-static-us", "2026-12-19", instrument)).getStatus())
                .isEqualTo(BatchStatus.COMPLETED);
        assertThat(launcher.run(load, parameters("equity-price-ap", "2026-12-19", equity)).getStatus())
                .isEqualTo(BatchStatus.COMPLETED);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM imdi_demo_target", Integer.class)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT instrument_name FROM imdi_demo_static", String.class))
                .isEqualTo("Example Bond");
        assertThat(jdbc.queryForObject("SELECT price_text FROM imdi_demo_target WHERE market='AP'", String.class))
                .isEqualTo("12.34");
    }

    @Test void rollsBackAllTargetsWhenSecondInsertFails() throws Exception {
        var feed = properties.getFeeds().get("bonds-price-us");
        String original = feed.getInsertSql();
        jdbc.update("INSERT INTO imdi_demo_static VALUES ('SG7N95936343', 'Existing', 'SGD', DATE '2026-12-20', 'US')");
        try {
            feed.setInsertSql("");
            feed.setInsertSqls(java.util.List.of(original,
                    "INSERT INTO imdi_demo_static VALUES (:identifier, 'Example', :currency, :businessDate, :market)"));
            var execution = launcher.run(load, parameters("2026-12-20", Path.of("samples/bonds-price.out")));
            assertThat(execution.getStatus()).isEqualTo(BatchStatus.FAILED);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM imdi_demo_target", Integer.class)).isZero();
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM imdi_demo_static", Integer.class)).isEqualTo(1);
        } finally {
            feed.setInsertSql(original);
            feed.setInsertSqls(java.util.List.of());
        }
    }

    @Test void transformsWorkbookDatasetsAndResolvesExistingInstrument() throws Exception {
        Path input = Path.of("src/test/resources/fixtures/workbook-bond-price.out");
        var execution = launcher.run(load, parameters("workbook-bonds-price-us", "2026-12-21", input));
        assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM imdi_transformed_record", Integer.class)).isEqualTo(4);
        assertThat(jdbc.queryForList("SELECT DISTINCT instrument_code FROM imdi_transformed_record", String.class))
                .containsExactly("TAP-BOND-001");
        String payload = jdbc.queryForObject("SELECT payload FROM imdi_transformed_record WHERE dataset='BondPrice/Ask_Price'", String.class);
        var result = new com.fasterxml.jackson.databind.ObjectMapper().readTree(payload);
        assertThat(result.get("quote_n").decimalValue()).isEqualByComparingTo("101.25");
        assertThat(result.get("market_third").asText()).isEqualTo("XNYS");
        assertThat(result.get("quote_d").asText()).isEqualTo("2026-12-14");
        var step = execution.getStepExecutions().iterator().next();
        assertThat(step.getReadCount()).isEqualTo(1);
        assertThat(step.getWriteCount()).isEqualTo(4);
    }

    @Test void rejectsUnmatchedInstrumentWithoutWritingTargets() throws Exception {
        Path input = temporary.resolve("unmatched.out");
        Files.writeString(input, Files.readString(Path.of("src/test/resources/fixtures/workbook-bond-price.out"))
                .replace("SG7N95936343", "UNMATCHED"));
        assertThat(launcher.run(load, parameters("workbook-bonds-price-us", "2026-12-22", input)).getStatus())
                .isEqualTo(BatchStatus.FAILED);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM imdi_transformed_record", Integer.class)).isZero();
    }

    @Test void rollsBackAllWorkbookOutputsAfterLaterTransformationFailure() throws Exception {
        Path input = temporary.resolve("bad-workbook.out");
        String first = Files.readString(Path.of("src/test/resources/fixtures/workbook-bond-price.out"));
        String invalid = "SG7N95936343|0|7|USD|US|101.25|20260230|5.75||N.A.|\n";
        Files.writeString(input, first.replace("END-OF-DATA", invalid + "END-OF-DATA"));
        assertThat(launcher.run(load, parameters("workbook-bonds-price-us", "2026-12-23", input)).getStatus())
                .isEqualTo(BatchStatus.FAILED);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM imdi_transformed_record", Integer.class)).isZero();
    }

    private Path response(String name, String data, boolean complete) throws Exception {
        Path input = temporary.resolve(name);
        Files.writeString(input, "START-OF-FILE\nRUNDATE=20261214\nSTART-OF-FIELDS\nCRNCY\nPX_ASK\n"
                + "END-OF-FIELDS\nSTART-OF-DATA\n" + data
                + (complete ? "END-OF-DATA\nEND-OF-FILE\n" : ""));
        return input;
    }
    private JobParameters parameters(String date, Path input) {
        return parameters("bonds-price-us", date, input);
    }
    private JobParameters parameters(String feed, String date, Path input) {
        var builder = new JobParametersBuilder().addString("feed", feed).addString("businessDate", date);
        if (input != null) builder.addString("input", input.toAbsolutePath().toString());
        return builder.toJobParameters();
    }
}
