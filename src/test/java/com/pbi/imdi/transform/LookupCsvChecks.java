package com.pbi.imdi.transform;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import org.yaml.snakeyaml.*;
import org.yaml.snakeyaml.constructor.SafeConstructor;

/** Standalone tests for operator-maintained CSV configuration. */
public final class LookupCsvChecks {
    private static int checks;
    private static void check(boolean condition, String message) { checks++; if (!condition) throw new AssertionError(message); }
    private static InputStream csv(String text) { return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)); }
    private static void reject(String text) throws Exception {
        boolean failed = false;
        try { LookupCsv.read(csv(text)); } catch (IllegalArgumentException e) { failed = e.getMessage().contains("record"); }
        check(failed, "Invalid CSV must fail with record context");
    }
    public static void main(String[] args) throws Exception {
        WorkbookCatalog original;
        try (var input = Files.newInputStream(Path.of(args[0]))) { original = WorkbookCatalog.load(input); }
        WorkbookCatalog changed = original.withLookupCsv(csv("table,input,output\nBBExchange,SP,CHANGED\nHEPTType,Option,40\nHEPTType,OPTION,70\n"));
        check(changed.lookup("BBExchange", "SP").equals("CHANGED"), "External value replaces embedded value");
        check(original.lookup("BBExchange", "SP").equals("XSES"), "Original snapshot stays immutable");
        check(changed.lookup("HEPTType", "Option").equals("40") && changed.lookup("HEPTType", "OPTION").equals("70"), "Case-sensitive keys");
        boolean failed = false;
        try { changed.lookup("BBExchange", "US"); } catch (IllegalArgumentException e) { failed = true; }
        check(failed, "No embedded fallback when CSV is configured");
        var reordered = LookupCsv.read(csv("\uFEFFoutput,table,input\r\n\"A, B\",Example,001\r\n\"A, B\",Example,001\r\n"));
        check(reordered.get("Example").get("001").equals("A, B"), "BOM, CRLF, reordered header, comma and leading zeros");
        check(reordered.get("Example").size() == 1, "Identical duplicate accepted");
        var quoted = LookupCsv.read(csv("table,input,output\nT,\"a\"\"b\",\"line1\nline2\"\nT, padded , value \n"));
        check(quoted.get("T").get("a\"b").equals("line1\nline2"), "Escaped quotes and multiline CSV");
        check(quoted.get("T").get(" padded ").equals(" value "), "Significant whitespace preserved");
        reject(""); reject("table,input\nT,a\n"); reject("table,input,input\nT,a,b\n");
        reject("table,input,output\n"); reject("table,input,output\nT,a\n");
        reject("table,input,output\nT,a,b,extra\n"); reject("table,input,output\nT,,b\n");
        reject("table,input,output\nT,a,\n"); reject("table,input,output\n,a,b\n");
        reject("table,input,output\nT,a,b\nT,a,c\n");
        reject("table,input,output\nT,a,\"unterminated"); reject("table,input,output\nT,a,\"b\"junk\n");
        reject("table,input,output\nT,a,b\"c\n");
        try (var input = Files.newInputStream(Path.of(args[1]))) {
            var exported = LookupCsv.read(input);
            Map<?, ?> document;
            try (var catalogInput = Files.newInputStream(Path.of(args[0]))) {
                var options = new LoaderOptions(); options.setCodePointLimit(8 * 1024 * 1024);
                document = new Yaml(new SafeConstructor(options)).load(catalogInput);
            }
            for (Object item : (List<?>) document.get("lookups")) {
                Map<?, ?> row = (Map<?, ?>) item;
                check(exported.get(row.get("table").toString()).get(row.get("input").toString()).equals(row.get("output").toString()),
                        "Exported lookup must match catalog");
            }
            check(exported.size() == 36, "All workbook lookup tables exported");
        }
        // Fresh snapshots pick up a changed external value without modifying an existing run's snapshot.
        var nextRun = original.withLookupCsv(csv("table,input,output\nBBExchange,SP,NEXT_RUN\n"));
        check(nextRun.lookup("BBExchange", "SP").equals("NEXT_RUN") && changed.lookup("BBExchange", "SP").equals("CHANGED"), "Per-run snapshot isolation");
        System.out.println("PASS: " + checks + " lookup CSV checks");
    }
}
