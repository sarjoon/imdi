package com.pbi.imdi;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.pbi.imdi.transform.WorkbookCatalog;
import com.pbi.imdi.transform.WorkbookTransformer;
import java.io.IOException;
import java.nio.file.Path;
import java.sql.Date;
import java.sql.Types;
import java.time.LocalDate;
import java.util.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ResourceLoader;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import org.springframework.stereotype.Component;

@Component
public class WorkbookLoadService {
    private static final Logger log = LoggerFactory.getLogger(WorkbookLoadService.class);
    private final NamedParameterJdbcTemplate jdbc;
    private final FeedRegistry feeds;
    private final ResourceLoader resources;
    private final ImdiProperties properties;
    private final ObjectMapper json = new ObjectMapper().disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    public WorkbookLoadService(NamedParameterJdbcTemplate jdbc, FeedRegistry feeds,
                               ResourceLoader resources, ImdiProperties properties) {
        this.jdbc = jdbc; this.feeds = feeds; this.resources = resources; this.properties = properties;
    }
    public ProcessingResult load(Map<String, Object> parameters, ImdiProperties.Feed feed) throws IOException {
        if (feed.getTransformation().equalsIgnoreCase("FILE"))
            return new FileResponseLoader(jdbc, feeds, resources).load(parameters, feed);
        if (!feed.getFields().isEmpty() || feed.getMapping() != null || !feed.getInsertSql().isBlank()
                || !feed.getInsertSqls().isEmpty())
            throw new IllegalArgumentException("Workbook feeds use outputs, not direct fields/mapping/INSERT");
        if (properties.getBatchSize() < 1) throw new IllegalArgumentException("batch-size must be positive");
        if (!feed.getCatalog().startsWith("classpath:") && !feed.getCatalog().startsWith("file:"))
            throw new IllegalArgumentException("Catalog must use classpath: or file:");
        WorkbookCatalog catalog;
        try (var input = resources.getResource(feed.getCatalog()).getInputStream()) { catalog = WorkbookCatalog.load(input); }
        var transformer = new WorkbookTransformer(catalog);
        Map<String, List<String>> inserts = new LinkedHashMap<>();
        Map<String, List<SqlParameterSource>> pending = new LinkedHashMap<>();
        for (var output : feeds.outputs(feed)) {
            if (!output.isEnabled()) {
                log.warn("Output disabled feed={} dataset={} reason={}", parameters.get("feed"), output.getDataset(), output.getReason());
                continue;
            }
            transformer.validate(output.getDataset());
            inserts.put(output.getDataset(), feeds.inserts(output.getInsertSql(), output.getInsertSqls()));
            pending.put(output.getDataset(), new ArrayList<>());
        }
        if (inserts.isEmpty()) throw new IllegalArgumentException("No enabled workbook outputs");
        String lookup = feeds.sql(feed.getInstrumentLookupSql(), "instrument-lookup-sql", "SELECT", "WITH");
        LocalDate date = LocalDate.parse(parameters.get("businessDate").toString());
        LocalDate processingDate = LocalDate.parse(parameters.getOrDefault("processingDate", date.toString()).toString());
        Map<String, Object> base = new HashMap<>(parameters);
        base.put("businessDate", Date.valueOf(date));
        base.put("processingDate", Date.valueOf(processingDate));
        int[] written = {0};
        int securities = new BloombergParser().read(Path.of(parameters.get("input").toString()), row -> {
            var lookupParameters = new HashMap<>(base);
            lookupParameters.put("identifier", row.get("_identifier"));
            var matches = jdbc.query(lookup, lookupParameters, (rs, index) -> rs.getString("instrument_code"));
            if (matches.size() != 1 || matches.get(0) == null || matches.get(0).isBlank())
                throw new IllegalArgumentException("Expected exactly one existing instrument for feed " + parameters.get("feed"));
            String code = matches.get(0);
            var context = new WorkbookTransformer.Context(code, processingDate, feed.getNullValues());
            for (var destination : inserts.entrySet()) {
                String dataset = destination.getKey();
                int[] recordIndex = {0};
                transformer.transform(dataset, row, context, values -> {
                    var bindings = new MapSqlParameterSource(base);
                    values.forEach((key, value) -> {
                        if (base.containsKey(key) || Set.of("instrumentCode", "dataset", "payload", "recordIndex").contains(key))
                            throw new IllegalArgumentException("Workbook field conflicts with reserved parameter: " + key);
                        bindings.addValue(key, value);
                    });
                    bindings.addValue("instrumentCode", code);
                    bindings.addValue("dataset", dataset);
                    bindings.addValue("recordIndex", recordIndex[0]++);
                    try { bindings.addValue("payload", json.writeValueAsString(values), Types.CLOB); }
                    catch (JsonProcessingException e) { throw new IllegalStateException("Cannot serialize transformed output", e); }
                    var buffer = pending.get(dataset);
                    buffer.add(bindings);
                    if (buffer.size() >= properties.getBatchSize()) flush(destination.getValue(), buffer);
                    written[0]++;
                });
            }
        });
        inserts.forEach((dataset, sql) -> flush(sql, pending.get(dataset)));
        log.info("Workbook response prepared for commit feed={} securities={} outputRecords={}",
                parameters.get("feed"), securities, written[0]);
        return new ProcessingResult(securities, written[0]);
    }
    private void flush(List<String> statements, List<SqlParameterSource> buffer) {
        if (buffer.isEmpty()) return;
        for (String sql : statements) jdbc.batchUpdate(sql, buffer.toArray(SqlParameterSource[]::new));
        buffer.clear();
    }
}
