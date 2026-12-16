package com.pbi.imdi;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.sql.Date;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import org.springframework.stereotype.Component;

@Component
public class BatchOperations {
    private static final Logger log = LoggerFactory.getLogger(BatchOperations.class);
    private final NamedParameterJdbcTemplate jdbc;
    private final ImdiProperties properties;
    private final FeedRegistry feeds;
    private final WorkbookLoadService workbook;
    public BatchOperations(NamedParameterJdbcTemplate jdbc, ImdiProperties properties, FeedRegistry feeds,
                           WorkbookLoadService workbook) {
        this.jdbc = jdbc;
        this.properties = properties;
        this.feeds = feeds;
        this.workbook = workbook;
    }
    public int generateSoi(Map<String, Object> supplied) throws IOException {
        Map<String, Object> parameters = feeds.parameters(supplied);
        String id = parameters.get("feed").toString();
        var feed = feeds.feed(id);
        requireMode(feed);
        String select = feeds.sql(feed.getSelectSql(), "feed SELECT", "SELECT", "WITH");
        Path folder = (feed.getOutbound() == null ? properties.getOutbound() : feed.getOutbound()).toAbsolutePath();
        Files.createDirectories(folder);
        Path output = folder.resolve(feeds.filename(feed.getRequestFilename(), id, parameters.get("businessDate").toString()));
        Path temporary = Files.createTempFile(folder, ".soi-", ".tmp");
        int count = 0;
        try {
            try (var writer = Files.newBufferedWriter(temporary, StandardCharsets.UTF_8);
                 var rows = jdbc.queryForStream(select, sqlParameters(parameters),
                         (rs, rowNumber) -> new String[]{rs.getString("identifier_type"), rs.getString("identifier")})) {
                writer.write("Type|Identifier\n");
                var iterator = rows.iterator();
                while (iterator.hasNext()) {
                    String[] row = iterator.next();
                    for (String value : row) {
                        if (value == null || value.isBlank() || value.matches("(?s).*[|\\r\\n].*"))
                            throw new IllegalArgumentException("Invalid SOI identifier/type");
                    }
                    if (!row[0].equals("ISIN") && !row[0].equals("TICKER"))
                        throw new IllegalArgumentException("Identifier type must be ISIN or TICKER");
                    writer.write(row[0] + "|" + row[1] + "\n");
                    count++;
                }
            }
            try { Files.move(temporary, output, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
            catch (AtomicMoveNotSupportedException e) {
                throw new IOException("Outbound filesystem must support atomic publication", e);
            }
            log.info("SOI generated feed={} file={} records={}", id, output.getFileName(), count);
            return count;
        } finally { Files.deleteIfExists(temporary); }
    }
    public ProcessingResult loadResponse(Map<String, Object> supplied) throws IOException {
        Map<String, Object> parameters = feeds.parameters(supplied);
        String id = parameters.get("feed").toString();
        var feed = feeds.feed(id);
        requireMode(feed);
        if (feed.getTransformation().equalsIgnoreCase("FILE") || feed.getTransformation().equalsIgnoreCase("WORKBOOK"))
            return workbook.load(parameters, feed);
        List<String> inserts = feeds.inserts(feed);
        var mappings = feeds.mappings(feed);
        if (properties.getBatchSize() < 1) throw new IllegalArgumentException("batch-size must be positive");
        List<SqlParameterSource> pending = new ArrayList<>();
        int count = new BloombergParser().read(Path.of(parameters.get("input").toString()), row -> {
            var values = new MapSqlParameterSource(sqlParameters(parameters));
            for (var mapping : mappings.entrySet()) {
                var definition = mapping.getValue();
                if (!row.containsKey(definition.getSource()))
                    throw new IllegalArgumentException("Missing Bloomberg field: " + definition.getSource());
                try {
                    values.addValue(mapping.getKey(), FieldConverter.convert(row.get(definition.getSource()), definition),
                            FieldConverter.jdbcType(definition));
                } catch (RuntimeException e) {
                    throw new IllegalArgumentException("Conversion failed for feed " + id + ", parameter " + mapping.getKey(), e);
                }
            }
            pending.add(values);
            if (pending.size() >= properties.getBatchSize()) flush(inserts, pending);
        });
        flush(inserts, pending);
        log.info("Response prepared for commit feed={} file={} records={}",
                id, Path.of(parameters.get("input").toString()).getFileName(), count);
        return new ProcessingResult(count, count);
    }
    private void flush(List<String> inserts, List<SqlParameterSource> pending) {
        if (pending.isEmpty()) return;
        for (String insert : inserts) jdbc.batchUpdate(insert, pending.toArray(SqlParameterSource[]::new));
        pending.clear();
    }
    private static Map<String, Object> sqlParameters(Map<String, Object> parameters) {
        var result = new HashMap<>(parameters);
        result.put("businessDate", Date.valueOf(parameters.get("businessDate").toString()));
        if (parameters.containsKey("processingDate"))
            result.put("processingDate", Date.valueOf(parameters.get("processingDate").toString()));
        return result;
    }
    private static void requireMode(ImdiProperties.Feed feed) {
        if (!Set.of("DIRECT", "WORKBOOK", "FILE").contains(feed.getTransformation().toUpperCase(java.util.Locale.ROOT)))
            throw new IllegalArgumentException("transformation must be DIRECT, WORKBOOK or FILE");
    }
}
