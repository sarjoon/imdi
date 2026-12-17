package com.pbi.imdi;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.sql.Date;
import java.util.HashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

@Component
public class BatchOperations {
    private static final Logger log = LoggerFactory.getLogger(BatchOperations.class);
    private final NamedParameterJdbcTemplate jdbc;
    private final ImdiProperties properties;
    private final FeedRegistry feeds;
    private final FileResponseLoader files;
    public BatchOperations(NamedParameterJdbcTemplate jdbc, ImdiProperties properties, FeedRegistry feeds,
                           FileResponseLoader files) {
        this.jdbc = jdbc;
        this.properties = properties;
        this.feeds = feeds;
        this.files = files;
    }
    public int generateSoi(Map<String, Object> supplied) throws IOException {
        Map<String, Object> parameters = feeds.parameters(supplied);
        String id = parameters.get("feed").toString();
        var feed = feeds.feed(id);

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
        return files.load(parameters, feeds.feed(parameters.get("feed").toString()));
    }
    private static Map<String, Object> sqlParameters(Map<String, Object> parameters) {
        var result = new HashMap<>(parameters);
        result.put("businessDate", Date.valueOf(parameters.get("businessDate").toString()));
        if (parameters.containsKey("processingDate"))
            result.put("processingDate", Date.valueOf(parameters.get("processingDate").toString()));
        return result;
    }
}
