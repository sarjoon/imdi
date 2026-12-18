package com.pbi.imdi.transform;

import java.io.*;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Strict UTF-8 CSV reader. Lookup keys and values retain their original case and whitespace. */
public final class LookupCsv {
    private LookupCsv() { }
    public static Map<String, Map<String, String>> read(InputStream input) throws IOException {
        List<List<String>> records = records(input);
        if (records.isEmpty()) throw invalid(1, "Missing header");
        List<String> header = new ArrayList<>();
        for (String field : records.get(0)) header.add(field.trim());
        if (header.size() != 3 || !new HashSet<>(header).equals(Set.of("table", "input", "output")))
            throw invalid(1, "Header must contain exactly table,input,output");
        Map<String, Map<String, String>> tables = new LinkedHashMap<>();
        for (int i = 1; i < records.size(); i++) {
            List<String> record = records.get(i);
            if (record.size() != 3) throw invalid(i + 1, "Expected three columns");
            String table = record.get(header.indexOf("table"));
            String key = record.get(header.indexOf("input"));
            String result = record.get(header.indexOf("output"));
            if (table.isBlank() || key.isBlank() || result.isBlank()) throw invalid(i + 1, "Empty table, input or output");
            Map<String, String> values = tables.computeIfAbsent(table, unused -> new LinkedHashMap<>());
            String previous = values.putIfAbsent(key, result);
            if (previous != null && !previous.equals(result)) throw invalid(i + 1, "Conflicting duplicate lookup key");
        }
        if (tables.isEmpty()) throw invalid(2, "No lookup entries");
        tables.replaceAll((table, values) -> Collections.unmodifiableMap(values));
        return Collections.unmodifiableMap(tables);
    }
    private static List<List<String>> records(InputStream input) throws IOException {
        List<List<String>> result = new ArrayList<>();
        List<String> cells = new ArrayList<>(); StringBuilder field = new StringBuilder();
        boolean quoted = false, closed = false, first = true;
        PushbackReader reader = new PushbackReader(new InputStreamReader(input, StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)), 1);
        int character;
        while ((character = reader.read()) != -1) {
            char c = (char) character;
            if (first) { first = false; if (c == '\uFEFF') continue; }
            if (quoted) {
                if (c == '"') {
                    int next = reader.read();
                    if (next == '"') field.append('"');
                    else { quoted = false; closed = true; if (next != -1) reader.unread(next); }
                } else field.append(c);
            } else if (c == ',' || c == '\r' || c == '\n') {
                cells.add(field.toString()); field.setLength(0); closed = false;
                if (c != ',') {
                    if (!(cells.size() == 1 && cells.get(0).isEmpty())) result.add(cells);
                    cells = new ArrayList<>();
                    if (c == '\r') { int next = reader.read(); if (next != '\n' && next != -1) reader.unread(next); }
                }
            } else if (c == '"' && field.length() == 0 && !closed) quoted = true;
            else {
                if (closed || c == '"') throw invalid(result.size() + 1, "Invalid CSV quoting");
                field.append(c);
            }
        }
        if (quoted) throw invalid(result.size() + 1, "Unterminated quoted field");
        if (!cells.isEmpty() || field.length() > 0 || closed) { cells.add(field.toString()); result.add(cells); }
        return result;
    }
    private static IllegalArgumentException invalid(int record, String message) {
        return new IllegalArgumentException(message + " in lookup CSV record " + record);
    }
}
