package com.pbi.imdi;

import static org.assertj.core.api.Assertions.*;
import java.nio.file.*;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.DefaultResourceLoader;

class FeedRegistryTest {
    @TempDir Path temporary;
    private final ImdiProperties properties = new ImdiProperties();
    private final FeedRegistry registry = new FeedRegistry(properties, new DefaultResourceLoader());
    @Test void readsExternalSelectWithLeadingComments() throws Exception {
        Path sql = temporary.resolve("select.sql");
        Files.writeString(sql, "-- maintained query\nSELECT identifier FROM custom_source WHERE region=:market");
        assertThat(registry.sql(sql.toUri().toString(), "SELECT", "SELECT", "WITH")).contains("custom_source");
        assertThatThrownBy(() -> registry.sql("DELETE FROM custom_source", "SELECT", "SELECT", "WITH"))
                .hasMessageContaining("Unexpected SQL statement");
    }
    @Test void refusesUnknownFeed() {
        assertThatThrownBy(() -> registry.feed("unknown")).hasMessageContaining("Unknown feed");
    }
    @Test void feedOwnsRoutingAndFilenamePatterns() {
        var feed = new ImdiProperties.Feed();
        feed.setProduct("Index"); feed.setDataType("Price"); feed.setMarket("NA");
        properties.getFeeds().put("index-price", feed);
        assertThat(registry.parameters(Map.of("feed", "index-price", "market", "US"))).containsEntry("market", "NA");
        assertThat(registry.filename(feed.getRequestFilename(), "index-price", "2026-12-14"))
                .isEqualTo("Index_Price_SOI_20261214.csv");
        assertThatThrownBy(() -> registry.filename("../escape.csv", "index-price", "2026-12-14"))
                .hasMessageContaining("Invalid feed filename");
    }
}
