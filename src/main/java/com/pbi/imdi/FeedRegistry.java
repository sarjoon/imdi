package com.pbi.imdi;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.config.YamlMapFactoryBean;
import org.springframework.core.io.ResourceLoader;
import org.springframework.stereotype.Component;

@Component
public class FeedRegistry {
    private static final Set<String> RESERVED = Set.of("feed", "product", "dataType", "market", "businessDate", "processingDate", "input");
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
    public List<String> inserts(ImdiProperties.Feed feed) throws IOException {
        return inserts(feed.getInsertSql(), feed.getInsertSqls());
    }
    public List<String> inserts(String insertSql, List<String> insertSqls) throws IOException {
        boolean single = insertSql != null && !insertSql.isBlank();
        if (single && !insertSqls.isEmpty())
            throw new IllegalArgumentException("Configure insert-sql OR insert-sqls, not both");
        var sources = single ? List.of(insertSql) : insertSqls;
        if (sources.isEmpty()) throw new IllegalArgumentException("Configure feed insert-sql or insert-sqls");
        var result = new java.util.ArrayList<String>();
        for (String source : sources) result.add(sql(source, "feed INSERT", "INSERT"));
        return result;
    }
    public List<ImdiProperties.Output> outputs(ImdiProperties.Feed feed) {
        var result = new java.util.ArrayList<>(feed.getOutputs());
        if (feed.getOutputsFile() != null && !feed.getOutputsFile().isBlank()) {
            if (!result.isEmpty()) throw new IllegalArgumentException("Configure outputs OR outputs-file");
            String location = feed.getOutputsFile();
            if (!location.startsWith("classpath:") && !location.startsWith("file:"))
                throw new IllegalArgumentException("outputs-file must use classpath: or file:");
            var yaml = new YamlMapFactoryBean();
            yaml.setResources(resources.getResource(location));
            var document = yaml.getObject();
            if (document == null || !(document.get("outputs") instanceof List<?> entries))
                throw new IllegalArgumentException("Output manifest must contain outputs list");
            for (Object entry : entries) {
                if (!(entry instanceof Map<?, ?> values)) throw new IllegalArgumentException("Invalid output definition");
                var output = new ImdiProperties.Output();
                for (Object key : values.keySet()) {
                    if (!Set.of("dataset", "enabled", "reason", "insert-sql", "insert-sqls").contains(key.toString()))
                        throw new IllegalArgumentException("Unknown output option: " + key);
                }
                if (values.get("dataset") != null) output.setDataset(values.get("dataset").toString());
                if (values.containsKey("enabled")) {
                    if (!(values.get("enabled") instanceof Boolean enabled)) throw new IllegalArgumentException("enabled must be boolean");
                    output.setEnabled(enabled);
                }
                if (values.get("reason") != null) output.setReason(values.get("reason").toString());
                if (values.get("insert-sql") != null) output.setInsertSql(values.get("insert-sql").toString());
                if (values.get("insert-sqls") instanceof List<?> statements)
                    output.setInsertSqls(statements.stream().map(Object::toString).toList());
                result.add(output);
            }
        }
        if (result.isEmpty()) throw new IllegalArgumentException("Configure workbook outputs or outputs-file");
        var seen = new java.util.HashSet<String>();
        for (var output : result) {
            if (output.getDataset() == null || !seen.add(output.getDataset()))
                throw new IllegalArgumentException("Missing or duplicate output dataset");
            if (!output.isEnabled() && (output.getReason() == null || output.getReason().isBlank()))
                throw new IllegalArgumentException("Disabled output requires reason: " + output.getDataset());
        }
        return result;
    }
    public Map<String, ImdiProperties.FieldMapping> mappings(ImdiProperties.Feed feed) {
        var result = new LinkedHashMap<>(feed.getFields());
        if (feed.getMapping() != null && !feed.getMapping().isBlank()) {
            if (!result.isEmpty()) throw new IllegalArgumentException("Configure mapping OR fields, not both");
            if (!feed.getMapping().startsWith("classpath:") && !feed.getMapping().startsWith("file:"))
                throw new IllegalArgumentException("Mapping must use classpath: or file:");
            var yaml = new YamlMapFactoryBean();
            yaml.setResources(resources.getResource(feed.getMapping()));
            var document = yaml.getObject();
            if (document == null || !(document.get("fields") instanceof Map<?, ?> fields))
                throw new IllegalArgumentException("Mapping YAML must contain fields");
            fields.forEach((key, definition) -> {
                var mapping = new ImdiProperties.FieldMapping();
                if (definition instanceof String source) mapping.setSource(source);
                else if (definition instanceof Map<?, ?> options) {
                    for (Object option : options.keySet()) {
                        if (!Set.of("source", "type", "date-format", "null-values").contains(option.toString()))
                            throw new IllegalArgumentException("Unknown mapping option: " + option);
                    }
                    if (options.get("source") != null) mapping.setSource(options.get("source").toString());
                    if (options.get("type") != null) mapping.setType(options.get("type").toString());
                    if (options.get("date-format") != null) mapping.setDateFormat(options.get("date-format").toString());
                    if (options.containsKey("null-values")) {
                        if (!(options.get("null-values") instanceof List<?> values))
                            throw new IllegalArgumentException("null-values must be a list of strings");
                        mapping.setNullValues(values.stream().map(v -> {
                            if (!(v instanceof String)) throw new IllegalArgumentException("Quote null-values entries");
                            return v.toString();
                        }).toList());
                    }
                } else throw new IllegalArgumentException("Invalid field mapping: " + key);
                result.put(key.toString(), mapping);
            });
        }
        if (result.isEmpty()) throw new IllegalArgumentException("Configure feed mapping or fields");
        result.forEach((parameter, mapping) -> {
            if (RESERVED.contains(parameter)) throw new IllegalArgumentException("Reserved parameter: " + parameter);
            if (!parameter.matches("[A-Za-z_][A-Za-z0-9_]*") || mapping.getSource() == null || mapping.getSource().isBlank())
                throw new IllegalArgumentException("Invalid mapping for parameter: " + parameter);
            FieldConverter.jdbcType(mapping);
        });
        return result;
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
