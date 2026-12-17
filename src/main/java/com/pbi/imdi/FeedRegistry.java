package com.pbi.imdi;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.core.io.ResourceLoader;
import org.springframework.stereotype.Component;

@Component
public class FeedRegistry {
    private final ImdiProperties properties;
    private final ResourceLoader resources;
    public FeedRegistry(ImdiProperties properties, ResourceLoader resources) {
        this.properties = properties;
        this.resources = resources;
    }
    public ImdiProperties.Feed feed(String id) {
        var feed = properties.getFeeds().get(id);
        if (feed == null) throw new IllegalArgumentException("Unknown feed: " + id);
        for (String value : new String[]{feed.getProduct(), feed.getDataType(), feed.getMarket()}) {
            if (value == null || !value.matches("[A-Za-z0-9-]+"))
                throw new IllegalArgumentException("Configure product, data-type and market for feed " + id);
        }
        return feed;
    }
    public Map<String, Object> parameters(Map<String, Object> supplied) {
        String id = String.valueOf(supplied.get("feed"));
        var feed = feed(id);
        var result = new LinkedHashMap<>(supplied);
        // Feed configuration owns routing: caller-provided values cannot override it.
        result.put("product", feed.getProduct());
        result.put("dataType", feed.getDataType());
        result.put("market", feed.getMarket());
        return result;
    }
    public String sql(String value, String setting, String... starts) throws IOException {
        if (value == null || value.isBlank()) throw new IllegalArgumentException("Configure " + setting);
        String sql = value;
        if (value.startsWith("classpath:") || value.startsWith("file:")) {
            try (var stream = resources.getResource(value).getInputStream()) {
                sql = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            }
        }
        // Leading SQL comments are common in maintained SQL resources.
        String check = sql.replaceFirst("(?s)^(?:\\s|--[^\\r\\n]*(?:\\r?\\n|$)|/\\*.*?\\*/)*", "")
                .toUpperCase(java.util.Locale.ROOT);
        for (String start : starts) if (check.matches("(?s)^" + start + "\\b.*")) return sql;
        throw new IllegalArgumentException("Unexpected SQL statement for " + setting);
    }
    public Path input(String id, String businessDate) {
        var feed = feed(id);
        return feed.getInbound().resolve(filename(feed.getResponseFilename(), id, businessDate));
    }
    public String filename(String pattern, String id, String businessDate) {
        var feed = feed(id);
        String name = pattern.replace("{feed}", id).replace("{product}", feed.getProduct())
                .replace("{dataType}", feed.getDataType()).replace("{market}", feed.getMarket())
                .replace("{region}", feed.getMarket().equals("NA") ? "" : "_" + feed.getMarket())
                .replace("{businessDate}", LocalDate.parse(businessDate).toString())
                .replace("{date}", LocalDate.parse(businessDate).format(DateTimeFormatter.BASIC_ISO_DATE));
        if (!name.matches("[A-Za-z0-9_.-]+") || name.equals(".") || name.equals(".."))
            throw new IllegalArgumentException("Invalid feed filename pattern: " + pattern);
        return name;
    }
}
