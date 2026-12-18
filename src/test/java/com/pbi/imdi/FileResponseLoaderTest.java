package com.pbi.imdi;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

class FileResponseLoaderTest {
    @TempDir Path temporary;
    @Test void publishesFilesWithoutBusinessInsertsAndAcceptsIdenticalRetry() throws Exception {
        var jdbc = mock(NamedParameterJdbcTemplate.class);
        when(jdbc.query(anyString(), anyMap(), org.mockito.ArgumentMatchers.<RowMapper<String>>any()))
                .thenReturn(List.of("675022"));
        var resources = new DefaultResourceLoader();
        var properties = new ImdiProperties();
        var feed = feed(); properties.getFeeds().put("equity-price-eu", feed);
        var loader = new FileResponseLoader(jdbc, new FeedRegistry(properties, resources), resources, properties);
        Path input = response(true);
        Map<String, Object> params = parameters(input);
        assertThat(loader.load(params, feed).records()).isEqualTo(10);
        Path folder = temporary.resolve("results/equity-price-eu-20240202");
        assertThat(Files.readString(folder.resolve("stock-ask-price.output")))
                .contains("DAT EUR;675022;XETR;KEEP_DV;28/06/2021;213.85;KEEP_DV;BLOOMBERG;PX_ASK;;;");
        assertThat(Files.readString(folder.resolve("Chrono_Beta.output")))
                .contains("DAT EUR;675022;3;KEEP_DV;BLOOMBERG;02/02/2024;1.131;;;");
        assertThat(loader.load(params, feed).records()).isEqualTo(10);
        verify(jdbc, times(2)).query(anyString(), anyMap(), org.mockito.ArgumentMatchers.<RowMapper<String>>any());
        verifyNoMoreInteractions(jdbc);
        Files.writeString(folder.resolve("stock-ask-price.output"), "existing changed content");
        assertThatThrownBy(() -> loader.load(params, feed)).hasMessageContaining("refusing replacement");
    }
    @Test void truncatedInputPublishesNothing() throws Exception {
        var jdbc = mock(NamedParameterJdbcTemplate.class);
        when(jdbc.query(anyString(), anyMap(), org.mockito.ArgumentMatchers.<RowMapper<String>>any()))
                .thenReturn(List.of("675022"));
        var resources = new DefaultResourceLoader(); var properties = new ImdiProperties();
        var feed = feed(); properties.getFeeds().put("equity-price-eu", feed);
        var loader = new FileResponseLoader(jdbc, new FeedRegistry(properties, resources), resources, properties);
        assertThatThrownBy(() -> loader.load(parameters(response(false)), feed)).hasMessageContaining("Incomplete");
        try (var paths = Files.list(temporary.resolve("results"))) { assertThat(paths.count()).isZero(); }
    }
    @Test void reloadsGlobalCsvAndSupportsFeedOverride() throws Exception {
        var jdbc = mock(NamedParameterJdbcTemplate.class);
        when(jdbc.query(anyString(), anyMap(), org.mockito.ArgumentMatchers.<RowMapper<String>>any()))
                .thenReturn(List.of("675022"));
        var resources = new DefaultResourceLoader(); var properties = new ImdiProperties();
        var feed = feed(); properties.getFeeds().put("equity-price-eu", feed);
        Path csv = temporary.resolve("lookups.csv");
        Files.writeString(csv, "table,input,output\nBBExchange,GY,GLOBAL\n");
        properties.setLookupCsv(csv.toUri().toString());
        var loader = new FileResponseLoader(jdbc, new FeedRegistry(properties, resources), resources, properties);
        var params = parameters(response(true));
        loader.load(params, feed);
        assertThat(Files.readString(temporary.resolve("results/equity-price-eu-20240202/stock-ask-price.output")))
                .contains(";GLOBAL;");
        Files.writeString(csv, "table,input,output\nBBExchange,GY,CHANGED\n");
        feed.setResultFolder(temporary.resolve("next-run"));
        loader.load(params, feed);
        assertThat(Files.readString(temporary.resolve("next-run/equity-price-eu-20240202/stock-ask-price.output")))
                .contains(";CHANGED;");
        Path override = temporary.resolve("feed-lookups.csv");
        Files.writeString(override, "table,input,output\nBBExchange,GY,OVERRIDE\n");
        feed.setLookupCsv(override.toUri().toString());
        feed.setResultFolder(temporary.resolve("override-run"));
        loader.load(params, feed);
        assertThat(Files.readString(temporary.resolve("override-run/equity-price-eu-20240202/stock-ask-price.output")))
                .contains(";OVERRIDE;");
    }
    @Test void rejectsInvalidCsvBeforeDatabaseLookupOrPublication() throws Exception {
        var jdbc = mock(NamedParameterJdbcTemplate.class);
        var resources = new DefaultResourceLoader(); var properties = new ImdiProperties();
        var feed = feed(); properties.getFeeds().put("equity-price-eu", feed);
        Path csv = temporary.resolve("conflict.csv");
        Files.writeString(csv, "table,input,output\nBBExchange,GY,XETR\nBBExchange,GY,CONFLICT\n");
        properties.setLookupCsv(csv.toUri().toString());
        var loader = new FileResponseLoader(jdbc, new FeedRegistry(properties, resources), resources, properties);
        assertThatThrownBy(() -> loader.load(parameters(response(true)), feed)).hasMessageContaining("Conflicting duplicate");
        verifyNoInteractions(jdbc);
        assertThat(temporary.resolve("results")).doesNotExist();
    }
    private ImdiProperties.Feed feed() {
        var feed = new ImdiProperties.Feed();
        feed.setProduct("Equity"); feed.setDataType("Price"); feed.setMarket("EU");
        feed.setCatalog("classpath:mappings/bloomberg/catalog-main.json");
        feed.setFieldList("classpath:mappings/bloomberg/Data_Fields/DF_Equity_Price.csv");
        feed.setFileLayout("classpath:mappings/bloomberg/files/equity-price.yml");
        feed.setInstrumentLookupSql("SELECT instrument_id AS instrument_code FROM instruments WHERE bbg_id=:identifier");
        feed.setResultFolder(temporary.resolve("results")); return feed;
    }
    private Path response(boolean complete) throws Exception {
        List<String> fields = new ArrayList<>();
        try (var stream = getClass().getResourceAsStream("/mappings/bloomberg/Data_Fields/DF_Equity_Price.csv")) {
            String[] lines = new String(stream.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).split("[\\r\\n]+");
            for (int i=1; i<lines.length; i++) if (!lines[i].isBlank()) fields.add(lines[i].trim());
        }
        Map<String, String> values = Map.of("CRNCY", "EUR", "EXCH_CODE", "GY", "PX_ASK", "213.85", "LAST_UPDATE_DT", "20210628", "EQY_BETA", "1.131");
        List<String> row = new ArrayList<>(List.of("TEST", "0", String.valueOf(fields.size())));
        fields.forEach(field -> row.add(values.getOrDefault(field, "")));
        Path path = temporary.resolve("response.out");
        Files.writeString(path, "START-OF-FILE\nSTART-OF-FIELDS\n" + String.join("\n",fields)
                + "\nEND-OF-FIELDS\nSTART-OF-DATA\n" + String.join("|",row) + "|\n"
                + (complete ? "END-OF-DATA\nEND-OF-FILE\n" : ""));
        return path;
    }
    private Map<String, Object> parameters(Path input) {
        return Map.of("feed", "equity-price-eu", "product", "Equity", "dataType", "Price", "market", "EU",
                "businessDate", "2024-02-02", "processingDate", "2024-02-02", "input", input.toString());
    }
}
