package com.pbi.imdi;

import com.pbi.imdi.transform.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.sql.Date;
import java.time.LocalDate;
import java.util.*;
import org.springframework.beans.factory.config.YamlMapFactoryBean;
import org.springframework.core.io.ResourceLoader;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

/** Local file adapter: database access is SELECT-only; publication is a whole-run directory. */
@org.springframework.stereotype.Component
public final class FileResponseLoader {
    private final NamedParameterJdbcTemplate jdbc;
    private final FeedRegistry feeds;
    private final ResourceLoader resources;
    private final ImdiProperties properties;
    public FileResponseLoader(NamedParameterJdbcTemplate jdbc, FeedRegistry feeds,
                              ResourceLoader resources, ImdiProperties properties) {
        this.jdbc = jdbc; this.feeds = feeds; this.resources = resources;
        this.properties = properties;
    }
    private InputStream open(String location) throws IOException {
        if (location == null || !(location.startsWith("file:") || location.startsWith("classpath:")))
            throw new IllegalArgumentException("File resources require file: or classpath:");
        return resources.getResource(location).getInputStream();
    }
    @SuppressWarnings("unchecked")
    public ProcessingResult load(Map<String, Object> parameters, ImdiProperties.Feed feed) throws IOException {
        WorkbookCatalog catalog;
        try (InputStream input = open(feed.getCatalog())) { catalog = WorkbookCatalog.load(input); }
        String csv = feed.getLookupCsv() == null ? properties.getLookupCsv() : feed.getLookupCsv();
        if (csv != null) {
            try (InputStream input = open(csv)) { catalog = catalog.withLookupCsv(input); }
        }
        Set<String> requested = new LinkedHashSet<>();
        try (InputStream input = open(feed.getFieldList())) {
            String[] lines = new String(input.readAllBytes(), StandardCharsets.UTF_8).replace("\uFEFF", "").split("[\\r\\n]+");
            if (lines.length < 2 || !lines[0].trim().equals("BBG Field names"))
                throw new IllegalArgumentException("Expected Data_Fields header");
            for (int i = 1; i < lines.length; i++) if (!lines[i].isBlank()) requested.add(lines[i].trim());
        }
        try (InputStream ignored = open(feed.getFileLayout())) { /* validate resource scheme */ }
        YamlMapFactoryBean yaml = new YamlMapFactoryBean();
        yaml.setResources(resources.getResource(feed.getFileLayout()));
        Map<String, Object> document = yaml.getObject();
        if (document == null || !(document.get("outputs") instanceof List))
            throw new IllegalArgumentException("File layout requires outputs");
        List<Map<String, Object>> outputs = (List<Map<String, Object>>) document.get("outputs");
        WorkbookTransformer transformer = new WorkbookTransformer(catalog);
        Set<String> filenames = new HashSet<>(), destinations = new HashSet<>();
        List<Map<String, Object>> enabled = new ArrayList<>();
        for (Map<String, Object> output : outputs) {
            if (Boolean.FALSE.equals(output.get("enabled"))) continue;
            String name = output.get("filename").toString();
            if (!name.matches("[A-Za-z0-9_.-]+") || name.equals(".") || name.equals("..") || !filenames.add(name))
                throw new IllegalArgumentException("Unsafe or duplicate output filename");
            String dataset = output.get("dataset").toString();
            Set<String> fields = new HashSet<>();
            catalog.rules(dataset).forEach(rule -> fields.add(rule.field));
            Map<String, String> attributes = (Map<String, String>) output.get("attributes");
            if (attributes == null || attributes.isEmpty()) throw new IllegalArgumentException("Missing attributes");
            for (String value : attributes.values())
                if (!value.startsWith("=") && !fields.contains(value))
                    throw new IllegalArgumentException("Unknown layout field: " + dataset + "/" + value);
            // Explicit collision keys protect aliases such as the two stock yield rules (nature 24).
            String key = (String) output.get("destination-key");
            if (key != null && !destinations.add(key)) throw new IllegalArgumentException("Conflicting destination-key: " + key);
            enabled.add(output);
        }
        if (enabled.isEmpty()) throw new IllegalArgumentException("No enabled file outputs");
        String lookup = feeds.sql(feed.getInstrumentLookupSql(), "instrument-lookup-sql", "SELECT", "WITH");
        LocalDate businessDate = LocalDate.parse(parameters.get("businessDate").toString());
        LocalDate processingDate = LocalDate.parse(parameters.getOrDefault("processingDate", businessDate.toString()).toString());
        String runName = feeds.filename("{feed}-{date}", parameters.get("feed").toString(), businessDate.toString());
        Path parent = feed.getResultFolder().toAbsolutePath();
        Files.createDirectories(parent);
        Path temporary = Files.createTempDirectory(parent, ".imdi-");
        List<TapImportFile> writers = new ArrayList<>();
        int[] records = {0};
        try {
            for (Map<String, Object> output : enabled) {
                Map<String, String> attributes = (Map<String, String>) output.get("attributes");
                writers.add(new TapImportFile(temporary.resolve(output.get("filename").toString()),
                        output.get("entity").toString(), new ArrayList<>(attributes.keySet()),
                        Boolean.TRUE.equals(output.get("exchange-codification"))));
            }
            int securities;
            try {
                securities = new BloombergParser().read(Path.of(parameters.get("input").toString()), row -> {
                    Map<String, Object> bindings = new HashMap<>(parameters);
                    bindings.put("businessDate", Date.valueOf(businessDate));
                    bindings.put("processingDate", Date.valueOf(processingDate));
                    bindings.put("identifier", row.get("_identifier"));
                    List<String> matches = jdbc.query(lookup, bindings, (rs, index) -> rs.getString("instrument_code"));
                    if (matches.size() != 1 || matches.get(0) == null || matches.get(0).isBlank())
                        throw new IllegalArgumentException("Expected exactly one destination instrument identifier");
                    WorkbookTransformer.Context context = new WorkbookTransformer.Context(matches.get(0), processingDate, feed.getNullValues(), requested);
                    for (int i = 0; i < enabled.size(); i++) {
                        Map<String, Object> output = enabled.get(i);
                        Map<String, String> attributes = (Map<String, String>) output.get("attributes");
                        Map<String, Object> values = new LinkedHashMap<>();
                        for (Map.Entry<String, String> attribute : attributes.entrySet()) {
                            String spec = attribute.getValue();
                            values.put(attribute.getKey(), spec.startsWith("=") ? spec.substring(1)
                                    : transformer.evaluateFileField(output.get("dataset").toString(), spec, row, context));
                        }
                        try { writers.get(i).write(values); }
                        catch (IOException e) { throw new UncheckedIOException(e); }
                        records[0]++;
                    }
                });
            } catch (UncheckedIOException e) { throw e.getCause(); }
            for (TapImportFile writer : writers) writer.close();
            writers.clear();
            publish(temporary, parent.resolve(runName));
            return new ProcessingResult(securities, records[0]);
        } finally {
            IOException failure = null;
            for (TapImportFile writer : writers) try { writer.close(); } catch (IOException e) { failure = e; }
            if (Files.exists(temporary)) {
                try (var files = Files.list(temporary)) {
                    for (Path path : (Iterable<Path>) files::iterator) Files.delete(path);
                }
                Files.delete(temporary);
            }
            if (failure != null) throw failure;
        }
    }
    private static void publish(Path temporary, Path destination) throws IOException {
        if (Files.exists(destination)) {
            List<Path> generated;
            try (var files = Files.list(temporary)) { generated = files.toList(); }
            try (var files = Files.list(destination)) {
                if (files.count() != generated.size()) throw new IOException("Existing output differs: " + destination);
            }
            for (Path path : generated) {
                Path previous = destination.resolve(path.getFileName());
                if (!Files.isRegularFile(previous) || Files.mismatch(path, previous) != -1)
                    throw new IOException("Existing output differs; refusing replacement: " + destination);
            }
            return; // identical restart after publication but before Batch metadata commit
        }
        Files.move(temporary, destination, StandardCopyOption.ATOMIC_MOVE);
    }
}
