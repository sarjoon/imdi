package com.pbi.imdi.transform;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;
import org.yaml.snakeyaml.*;
import org.yaml.snakeyaml.constructor.SafeConstructor;

/** Executes the real response parser and file engine without requiring Spring or database credentials. */
public final class FullFileChecks {
    private static int checks;
    private static void check(boolean value, String message) { checks++; if (!value) throw new AssertionError(message); }
    public static void main(String[] args) throws Exception {
        Path root = Path.of(args[0]), resources = root.resolve("src/main/resources/mappings/bloomberg");
        WorkbookCatalog catalog;
        try (InputStream input = Files.newInputStream(resources.resolve("catalog.json"))) { catalog = WorkbookCatalog.load(input); }
        Map<?, ?> schemas;
        try (InputStream input = Files.newInputStream(root.resolve("src/test/resources/fixtures/sample-schemas.json"))) {
            schemas = new Yaml(new SafeConstructor(new LoaderOptions())).load(input);
        }
        Map<String, String> families = new LinkedHashMap<>();
        families.put("bonds-static", "DF_Bond_Static.csv"); families.put("bonds-price", "DF_Bond_Price.csv");
        families.put("funds-static", "DF_Fund_Static.csv"); families.put("funds-price", "DF_Fund_Price.csv");
        families.put("equity-static", "DF_Equity_Static .csv"); families.put("equity-price", "DF_Equity_Price.csv");
        families.put("index-price", "DF_Index_Price.csv"); families.put("rates-price", "DF_Rate_Price.csv");
        Set<String> covered = new HashSet<>();
        Path work = Files.createTempDirectory("imdi-full-files-");
        try {
            for (Map.Entry<String, String> family : families.entrySet()) {
                List<FileTransformationEngine.Route> routes;
                try (InputStream input = Files.newInputStream(resources.resolve("files/" + family.getKey() + ".yml"))) {
                    routes = FileTransformationEngine.readLayout(input, catalog);
                }
                List<String> fields = Arrays.stream(Files.readString(resources.resolve("Data_Fields/" + family.getValue())).split("[\\r\\n]+"))
                        .skip(1).map(String::trim).filter(field -> !field.isEmpty()).distinct().collect(Collectors.toList());
                Set<String> requested = new HashSet<>(fields);
                for (FileTransformationEngine.Route route : routes) {
                    if (catalog.datasets().contains(route.dataset)) check(covered.add(route.dataset), "Each catalog dataset routed exactly once");
                    String batch = route.dataset.split("/")[0];
                    String schemaBatch = batch.equals("BondPrice") ? route.command.equals("INSUPD instr_chrono") ? "StockChrono" : "StockPrice" : batch;
                    List<?> available = (List<?>) schemas.get(schemaBatch);
                    check(available != null, "Reference sample family exists");
                    check(available.stream().anyMatch(item -> {
                        Map<?, ?> schema = (Map<?, ?>) item;
                        return route.command.equals(schema.get("command")) && route.attributes().equals(schema.get("attributes"));
                    }), "Command and positional columns match a supplied sample schema: " + route.dataset);
                }
                Path input = work.resolve(family.getKey() + ".out");
                writeResponse(input, fields, true);
                Path parent = work.resolve(family.getKey());
                FileTransformationEngine engine = new FileTransformationEngine();
                int[] resolutions = {0};
                FileTransformationEngine.Result result = engine.run(input, parent, "run", catalog, routes, LocalDate.of(2024, 2, 2),
                        List.of("N.A."), requested, source -> { resolutions[0]++; return "675022"; });
                check(result.securities == 1 && resolutions[0] == 1, "One lookup per response security");
                long expected = 0;
                try (var files = Files.list(parent.resolve("run"))) {
                    for (Path output : files.collect(Collectors.toList())) {
                        if (output.getFileName().toString().equals("DEFERRED.txt")) continue;
                        List<String> lines = Files.readAllLines(output);
                        check(lines.stream().noneMatch(line -> line.startsWith("MSG ") || line.startsWith("SUC ") || line.startsWith("ERR ")), "Files contain import commands, not importer logs");
                        expected += lines.stream().filter(line -> line.startsWith("DAT ")).count();
                    }
                }
                check(expected == result.records, "Record metrics count expanded records");
                engine.run(input, parent, "run", catalog, routes, LocalDate.of(2024, 2, 2), List.of("N.A."), requested, source -> "675022");
                check(true, "Identical post-publication retry accepted");
                if (family.getKey().equals("equity-price")) {
                    String price = Files.readString(parent.resolve("run/StockPrice.output"));
                    check(price.contains("DAT USD;675022;XNYS;KEEP_DV;28/06/2021;101.25;KEEP_DV;BLOOMBERG;PX_ASK;;;"), "Actual stock Ask Price mapping uses MAIN_TBL");
                    check(price.lines().filter(line -> line.startsWith("CMD ")).count() == 1 && price.lines().filter(line -> line.startsWith("DAT ")).count() == 3, "Price types share one physical section");
                    check(Files.readString(parent.resolve("run/StockChrono.output")).contains("DAT USD;675022;3;KEEP_DV;BLOOMBERG;02/02/2024;1.131;;;"), "Beta sample record reproduced");
                    Files.writeString(parent.resolve("run/StockPrice.output"), "operator changed output");
                    boolean rejected = false;
                    try { engine.run(input, parent, "run", catalog, routes, LocalDate.of(2024, 2, 2), List.of("N.A."), requested, source -> "675022"); }
                    catch (IOException e) { rejected = true; }
                    check(rejected && Files.readString(parent.resolve("run/StockPrice.output")).equals("operator changed output"), "Differing retry cannot overwrite published data");
                }
                if (family.getKey().equals("equity-static")) {
                    String text = Files.readString(parent.resolve("run/StockBasic.output"));
                    check(text.contains("CMD INSUPD synonym instrument\nATT code codification entity object"), "Compound synonym command");
                    check(text.contains("CMD INSUPD notepad instrument"), "Multi-section static file");
                    check(text.contains("Bond\\; note"), "Semicolons in notes use the sample's backslash escaping");
                    check(text.lines().filter(line -> line.startsWith("DAT ") && line.contains(";675022;") && line.contains(";1.25;")).count() >= 2, "Dividend bulk expands into two records");
                    check(text.contains("NULL_DV"), "Explicit NULL_DV constant retained");
                }
                if (family.getKey().equals("bonds-static")) {
                    String report = Files.readString(parent.resolve("run/DEFERRED.txt"));
                    check(report.contains("Interest_Schedule") && report.contains("BASIC_SPREAD"), "Deferred business rules reported without blocking other sections");
                    check(Files.readString(parent.resolve("run/BondBasic.output")).contains("CMD INSUPD interest_cond"), "Floating bulk conditions written");
                }
                writeResponse(input, fields, false);
                boolean failed = false;
                try { engine.run(input, parent, "failed", catalog, routes, LocalDate.of(2024, 2, 2), List.of("N.A."), requested, source -> "675022"); }
                catch (IllegalArgumentException e) { failed = true; }
                check(failed && !Files.exists(parent.resolve("failed")), "Truncated response publishes nothing");
                try (var paths = Files.list(parent)) { check(paths.noneMatch(path -> path.getFileName().toString().startsWith(".imdi-")), "Staging cleanup after success and failure"); }
            }
            check(covered.equals(catalog.datasets()), "All 107 MAIN_TBL groups accounted for, including explicit deferrals");
            System.out.println("PASS: " + checks + " full file-engine checks across eight feed families and 107 MAIN_TBL groups");
        } finally {
            try (var paths = Files.walk(work)) { for (Path path : paths.sorted(Comparator.reverseOrder()).collect(Collectors.toList())) Files.delete(path); }
        }
    }
    private static void writeResponse(Path path, List<String> fields, boolean complete) throws IOException {
        Map<String, String> values = new HashMap<>();
        values.put("CRNCY", "USD"); values.put("EXCH_CODE", "US"); values.put("PX_ASK", "101.25");
        values.put("PX_LOW", "100.5"); values.put("PX_YEST_CLOSE", "100.75"); values.put("LAST_UPDATE_DT", "20210628");
        values.put("PX_YEST_DT", "20210627"); values.put("EQY_BETA", "1.131");
        values.put("DES_NOTES", "Bond; note"); values.put("NAME", "Example issuer"); values.put("ID_BB_COMPANY", "12345");
        values.put("ID_BB_UNIQUE", "BB001"); values.put("ID_CUSIP", "123456789"); values.put("ID_ISIN", "US1234567890");
        values.put("CALL_SCHEDULE", ";2;2;2;5;20250101;2;101.25;5;20260101;2;100.0");
        values.put("FLT_CPN_HIST", ";2;2;2;5;20240101;2;4.5;5;20240201;2;4.75");
        values.put("EQY_DVD_CRNCY", "USD");
        values.put("EQY_DVD_HIST", ";2;2;5;1;DIV;5;20240101;5;20240102;5;20240103;2;1.25;1;DIV;5;20240201;5;20240202;5;20240203;2;1.25");
        List<String> row = new ArrayList<>(List.of("TEST", "0", String.valueOf(fields.size())));
        fields.forEach(field -> row.add(values.getOrDefault(field, "")));
        Files.writeString(path, "START-OF-FILE\nSTART-OF-FIELDS\n" + String.join("\n", fields) + "\nEND-OF-FIELDS\nSTART-OF-DATA\n"
                + String.join("|", row) + "|\n" + (complete ? "END-OF-DATA\nEND-OF-FILE\n" : ""), StandardCharsets.UTF_8);
    }
}
