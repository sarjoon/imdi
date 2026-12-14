package com.pbi.imdi;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/** Strict native Bloomberg bulk response reader; field values remain strings. */
public final class BloombergParser {
    public int read(Path input, Consumer<Map<String, String>> consumer) throws IOException {
        try (BufferedReader reader = Files.newBufferedReader(input, StandardCharsets.UTF_8)) {
            List<String> fields = new ArrayList<>();
            boolean inFields = false, inData = false, fieldsEnded = false;
            boolean fileStarted = false, dataStarted = false, dataEnded = false, fileEnded = false;
            int count = 0, lineNumber = 0;
            String line;
            while ((line = reader.readLine()) != null) {
                lineNumber++;
                if (lineNumber == 1) line = line.replace("\uFEFF", "");
                if (line.isBlank()) continue;
                if (fileEnded) throw invalid(lineNumber, "Content after END-OF-FILE");
                switch (line) {
                    case "START-OF-FILE": {
                        if (fileStarted) throw invalid(lineNumber, "Duplicate file start");
                        fileStarted = true; continue;
                    }
                    case "START-OF-FIELDS": {
                        if (!fileStarted || inFields || fieldsEnded || dataStarted)
                            throw invalid(lineNumber, "Unexpected field section");
                        inFields = true; continue;
                    }
                    case "END-OF-FIELDS": {
                        if (!inFields || fields.isEmpty()) throw invalid(lineNumber, "Missing fields");
                        inFields = false; fieldsEnded = true; continue;
                    }
                    case "START-OF-DATA": {
                        if (!fieldsEnded || dataStarted) throw invalid(lineNumber, "Unexpected data section");
                        inData = true; dataStarted = true; continue;
                    }
                    case "END-OF-DATA": {
                        if (!inData) throw invalid(lineNumber, "Unexpected data end");
                        inData = false; dataEnded = true; continue;
                    }
                    case "END-OF-FILE": {
                        if (!dataEnded) throw invalid(lineNumber, "Missing data end");
                        fileEnded = true; continue;
                    }
                    default: break;
                }
                if (!fileStarted) throw invalid(lineNumber, "Expected START-OF-FILE");
                if (inFields) {
                    String field = line.trim();
                    if (fields.contains(field)) throw invalid(lineNumber, "Duplicate field " + field);
                    fields.add(field);
                } else if (inData) {
                    String[] values = line.split("\\|", -1);
                    // Bloomberg prefixes each row with security identifier, return code, field count.
                    if (values.length < 3 || !values[1].trim().equals("0"))
                        throw invalid(lineNumber, "Unsuccessful or malformed Bloomberg record");
                    int declared;
                    try { declared = Integer.parseInt(values[2].trim()); }
                    catch (NumberFormatException e) { throw invalid(lineNumber, "Invalid field count"); }
                    int expected = fields.size() + 3;
                    if (declared != fields.size() || !(values.length == expected
                            || (values.length == expected + 1 && values[expected].isEmpty())))
                        throw invalid(lineNumber, "Field count mismatch");
                    Map<String, String> row = new LinkedHashMap<>();
                    row.put("_identifier", values[0].trim());
                    for (int i = 0; i < fields.size(); i++) row.put(fields.get(i), values[i + 3]);
                    consumer.accept(row);
                    count++;
                } else if (!line.contains("=") && !line.startsWith("#")) {
                    throw invalid(lineNumber, "Unexpected Bloomberg file content");
                }
            }
            if (!fileEnded) throw invalid(lineNumber, "Incomplete Bloomberg file");
            return count;
        }
    }
    private static IllegalArgumentException invalid(int line, String message) {
        return new IllegalArgumentException(message + " at line " + line);
    }
}
