package com.pbi.imdi.transform;

import java.io.*;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.sql.Date;
import java.time.format.DateTimeFormatter;
import java.util.*;

/** Writes the observed aaa_imp command format, without execution-log MSG lines. */
public final class TapImportFile implements AutoCloseable {
    private final BufferedWriter writer;
    private final List<String> attributes;
    public TapImportFile(Path path, String entity, List<String> attributes, boolean exchangeCodification) throws IOException {
        if (!entity.matches("[A-Za-z_][A-Za-z0-9_]*") || attributes.isEmpty()
                || new HashSet<>(attributes).size() != attributes.size())
            throw new IllegalArgumentException("Invalid TAP entity or duplicate/empty attributes");
        for (String attribute : attributes)
            if (!attribute.matches("[A-Za-z_][A-Za-z0-9_]*")) throw new IllegalArgumentException("Invalid TAP attribute");
        this.attributes = List.copyOf(attributes);
        writer = Files.newBufferedWriter(path, StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW);
        try {
            writer.write("SET DATEFORMAT DD-MM-YYYY:HH:II:SS\nSET DATAFORMAT DELIMITED\nSET SEPARATOR ;\nSET THOUSAND ,\n");
            if (exchangeCodification) writer.write("SET CODIFICATION third_party BB_EXCH_CODE\n");
            writer.write("CMD INSUPD " + entity + "\nATT " + String.join(" ", attributes) + " \n");
        } catch (IOException e) { writer.close(); throw e; }
    }
    public void write(Map<String, Object> values) throws IOException {
        List<String> row = new ArrayList<>();
        for (String attribute : attributes) row.add(format(values.get(attribute)));
        // Three trailing empty sample fields are retained as part of the observed layout.
        writer.write("DAT " + String.join(";", row) + ";;;\n");
    }
    public static String format(Object value) {
        if (value == null) return "KEEP_DV";
        String result;
        if (value instanceof Date) result = ((Date) value).toLocalDate().format(DateTimeFormatter.ofPattern("dd/MM/uuuu"));
        else if (value instanceof BigDecimal) result = ((BigDecimal) value).toPlainString();
        else result = value.toString();
        if (result.isBlank()) return "KEEP_DV";
        if (result.indexOf(';') >= 0 || result.indexOf('\r') >= 0 || result.indexOf('\n') >= 0)
            throw new IllegalArgumentException("TAP value contains an unsupported record delimiter");
        return result;
    }
    public void close() throws IOException { writer.close(); }
}
