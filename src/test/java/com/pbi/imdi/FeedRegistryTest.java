package com.pbi.imdi;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.DefaultResourceLoader;

class FeedRegistryTest {
    @TempDir Path temporary;
    private final ImdiProperties properties = new ImdiProperties();
    private final FeedRegistry registry = new FeedRegistry(properties, new DefaultResourceLoader());

    @Test void readsExternalSqlAndMappingWithTypedNulls() throws Exception {
        Path select = temporary.resolve("select.sql");
        Path mapping = temporary.resolve("mapping.yml");
        Files.writeString(select, "-- maintained query\nSELECT identifier FROM custom_source WHERE region=:market");
        Files.writeString(mapping, "fields:\n  price:\n    source: PX_ASK\n    type: DECIMAL\n    null-values: [\"NA\", \"\"]\n");
        var feed = new ImdiProperties.Feed();
        feed.setMapping(mapping.toUri().toString());
        var fields = registry.mappings(feed);
        assertThat(registry.sql(select.toUri().toString(), "SELECT", "SELECT"))
                .contains("custom_source");
        assertThat(FieldConverter.convert("101.25", fields.get("price"))).isEqualTo(new BigDecimal("101.25"));
        assertThat(FieldConverter.convert("NA", fields.get("price"))).isNull();
        assertThatThrownBy(() -> FieldConverter.convert("bad-number", fields.get("price")))
                .isInstanceOf(NumberFormatException.class);
    }

    @Test void refusesUnknownFeedAndConflictingInsertDefinitions() {
        assertThatThrownBy(() -> registry.feed("unknown")).hasMessageContaining("Unknown feed");
        var feed = new ImdiProperties.Feed();
        feed.setInsertSql("INSERT INTO first_table VALUES (:id)");
        feed.setInsertSqls(List.of("INSERT INTO second_table VALUES (:id)"));
        assertThatThrownBy(() -> registry.inserts(feed)).hasMessageContaining("not both");
    }

    @Test void feedOwnsRoutingAndFilenamePatterns() {
        var feed = new ImdiProperties.Feed();
        feed.setProduct("Index"); feed.setDataType("Price"); feed.setMarket("NA");
        properties.getFeeds().put("index-price", feed);
        assertThat(registry.parameters(Map.of("feed", "index-price", "market", "US")))
                .containsEntry("market", "NA");
        assertThat(registry.filename(feed.getRequestFilename(), "index-price", "2026-12-14"))
                .isEqualTo("Index_Price_SOI_20261214.csv");
        assertThatThrownBy(() -> registry.filename("../escape.csv", "index-price", "2026-12-14"))
                .hasMessageContaining("Invalid feed filename");
    }

    @Test void parsesStrictDatesAndRejectsReservedParameters() {
        var date = new ImdiProperties.FieldMapping();
        date.setSource("LAST_UPDATE_DT"); date.setType("DATE"); date.setDateFormat("yyyyMMdd");
        assertThat(FieldConverter.convert("20261214", date)).isEqualTo(java.sql.Date.valueOf("2026-12-14"));
        assertThatThrownBy(() -> FieldConverter.convert("20260230", date))
                .isInstanceOf(java.time.format.DateTimeParseException.class);
        var feed = new ImdiProperties.Feed();
        feed.setFields(Map.of("market", date));
        assertThatThrownBy(() -> registry.mappings(feed)).hasMessageContaining("Reserved parameter");
    }
}
