package com.pbi.imdi.transform;

import java.io.*;
import java.math.BigDecimal;
import java.nio.file.*;
import java.sql.Date;
import java.time.LocalDate;
import java.util.*;
import com.pbi.imdi.BloombergParser;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

/** Framework-independent checks, also runnable on the available Java 11 toolchain. */
public final class TransformationChecks {
    private static int checks;
    public static void main(String[] arguments) throws Exception {
        run(Path.of(arguments[0]));
    }
    public static void run(Path path) throws Exception {
        checks = 0;
        verifyNativeParser();
        WorkbookCatalog catalog;
        try (InputStream stream = Files.newInputStream(path)) { catalog = WorkbookCatalog.load(stream); }
        WorkbookTransformer transformer = new WorkbookTransformer(catalog);
        WorkbookTransformer.Context context = new WorkbookTransformer.Context("EXISTING-TAP-CODE",
                LocalDate.of(2026, 12, 14), List.of("N.A.", "NA"));
        check(catalog.datasets().size() == 107, "All workbook datasets imported");
        check(catalog.datasets().stream().mapToInt(id -> catalog.rules(id).size()).sum() == 779, "All workbook rules imported");
        Map<String, String> price = map("CRNCY", "USD", "EXCH_CODE", "US", "PX_ASK", "101.2500", "LAST_UPDATE_DT", "20261214");
        Map<String, Object> result = transform(transformer, "BondPrice/Ask_Price", price, context).get(0);
        check(result.get("quote_n").equals(new BigDecimal("101.2500")), "Ask price decimal");
        check(result.get("quote_d").equals(Date.valueOf("2026-12-14")), "Quotation date");
        check(result.get("market_third").equals("XNYS"), "Exchange lookup");
        check(result.get("identifier").equals("EXISTING-TAP-CODE"), "Resolved identifier, not raw ISIN");
        check(result.get("provider").equals("BLOOMBERG"), "Provider default");
        check(!result.containsKey("priceCalculationRule"), "Discarded field not persisted");
        Map<String, String> bval = map("CRNCY", "USD", "EXCH_CODE", "US", "PRICING_SOURCE", "BVN3",
                "BVAL_MID_PRICE", "99.75", "BVAL_LAST_UPDATE_DT", "20261213");
        result = transform(transformer, "BondPrice/Bval_Last_Price", bval, context).get(0);
        check(result.get("quote_n").equals(new BigDecimal("99.75")), "BVAL conditional branch");
        check(result.get("quote_d").equals(Date.valueOf("2026-12-13")), "BVAL conditional date");
        bval = map("CRNCY", "USD", "EXCH_CODE", "US", "PRICING_SOURCE", "OTHER",
                "PX_YEST_CLOSE", "98.50", "PX_YEST_DT", "20261212");
        result = transform(transformer, "BondPrice/Bval_Last_Price", bval, context).get(0);
        check(result.get("quote_n").equals(new BigDecimal("98.50")), "Previous-close conditional branch");
        check(result.get("quote_d").equals(Date.valueOf("2026-12-12")), "Previous-close date");
        Object fallback = transformer.evaluateField("BondBasic/Basic_Fixed_Income", "issuedAmount",
                map("AMT_ISSUED", "N.A.", "MTG_ORIG_AMT", "2000.00"), context);
        check(fallback.equals(new BigDecimal("2000.00")), "OR fallback with configured NA");
        check(transformer.evaluateField("BondChrono/Chrono_AvgLife", "validity", Map.of(), context)
                .equals(Date.valueOf("2026-12-14")), "Captured processing date");
        check(catalog.lookup("HEPTType", "Option").equals("40") && catalog.lookup("HEPTType", "OPTION").equals("70"),
                "Lookup keys retain workbook case");
        List<Map<String, Object>> events = transform(transformer, "BondEvents/Rdm_Event_Call",
                map("CRNCY", "USD", "REDEMP_CRNCY", "", "CALL_SCHEDULE",
                        ";2;2;2;5;20270101;2;101.5;5;20280101;2;100.0"), context);
        check(events.size() == 2, "Bulk expands into multiple records");
        check(events.get(0).get("quote_n").equals(new BigDecimal("101.5")), "Bulk numeric column");
        check(events.get(1).get("validity_d").equals(Date.valueOf("2028-01-01")), "Bulk date column");
        check(events.get(0).get("currency").equals("USD"), "Bulk currency fallback");
        check(transform(transformer, "BondEvents/Rdm_Event_Call", map("CALL_SCHEDULE", "N.A."), context).isEmpty(),
                "Absent bulk does not create empty events");
        expectFailure(() -> transformer.validate("BondBasic/Interest_Schedule"), "Unresolved schedule rejected");
        expectFailure(() -> BloombergBulk.decode(";2;2;2;5;20261214"), "Truncated bulk rejected");
        price.put("EXCH_CODE", "__UNMAPPED_CODE__");
        expectFailure(() -> transform(transformer, "BondPrice/Ask_Price", price, context), "Unknown lookup rejected");
        price.put("EXCH_CODE", "US"); price.put("LAST_UPDATE_DT", "20260230");
        expectFailure(() -> transform(transformer, "BondPrice/Ask_Price", price, context), "Invalid date rejected");
        price.put("LAST_UPDATE_DT", "20261214"); price.put("PX_ASK", "N.A.");
        check(transform(transformer, "BondPrice/Ask_Price", price, context).get(0).get("quote_n") == null,
                "Explicit NA marker maps to typed null");
        price.remove("PX_ASK");
        expectFailure(() -> transform(transformer, "BondPrice/Ask_Price", price, context), "Missing field rejected");
        int datasets = sweep(path, catalog, transformer, context);
        System.out.println("PASS: " + checks + " transformation checks, including all " + datasets
                + " fully specified datasets; unresolved datasets rejected separately.");
    }
    private static void verifyNativeParser() throws Exception {
        Path temporary = Files.createTempFile("imdi-parser-check-", ".out");
        String valid = "START-OF-FILE\nRUNDATE=20261214\nSTART-OF-FIELDS\nCRNCY\nPX_ASK\nEND-OF-FIELDS\n"
                + "START-OF-DATA\nSG7N95936343|0|2|USD|101.25|\nEND-OF-DATA\nEND-OF-FILE\n";
        try {
            Files.writeString(temporary, valid);
            List<Map<String, String>> rows = new ArrayList<>();
            check(new BloombergParser().read(temporary, rows::add) == 1, "Native parser reads one security");
            check(rows.get(0).get("PX_ASK").equals("101.25"), "Native parser field position");
            check(rows.get(0).get("_identifier").equals("SG7N95936343"), "Native parser security identifier");
            Files.writeString(temporary, valid.replace("|0|2|", "|0|1|"));
            expectFailure(() -> parseNative(temporary), "Header/data count mismatch rejected");
            Files.writeString(temporary, valid.replace("|0|2|", "|10|2|"));
            expectFailure(() -> parseNative(temporary), "Nonzero Bloomberg security status rejected");
            Files.writeString(temporary, valid.replace("END-OF-FILE\n", ""));
            expectFailure(() -> parseNative(temporary), "Truncated native file rejected");
        } finally { Files.deleteIfExists(temporary); }
    }
    private static void parseNative(Path path) {
        try { new BloombergParser().read(path, row -> { }); }
        catch (IOException e) { throw new UncheckedIOException(e); }
    }
    private static int sweep(Path path, WorkbookCatalog catalog, WorkbookTransformer transformer,
                             WorkbookTransformer.Context context) throws Exception {
        Map<?, ?> document;
        try (InputStream input = Files.newInputStream(path)) {
            LoaderOptions options = new LoaderOptions(); options.setCodePointLimit(8 * 1024 * 1024);
            document = new Yaml(new SafeConstructor(options)).load(input);
        }
        Map<String, Set<String>> lookupInputs = new HashMap<>();
        for (Object raw : (List<?>) document.get("lookups")) {
            Map<?, ?> value = (Map<?, ?>) raw;
            lookupInputs.computeIfAbsent(value.get("table").toString(), key -> new LinkedHashSet<>()).add(value.get("input").toString());
        }
        int datasets = 0;
        for (String dataset : catalog.datasets()) {
            List<WorkbookCatalog.Rule> rules = catalog.rules(dataset);
            if (rules.stream().anyMatch(rule -> rule.status.equals("UNRESOLVED"))) continue;
            Map<String, String> source = new HashMap<>();
            Map<String, Set<String>> candidates = new HashMap<>();
            for (WorkbookCatalog.Rule rule : rules) {
                if (!rule.source.equals("1")) source.putIfAbsent(rule.source, "X");
                if (rule.format.equals("F0")) source.put(rule.source, "20261214");
                if (rule.format.equals("F2")) source.put(rule.source, "1.25");
                if (rule.format.equals("F14")) {
                    Set<String> values = candidates.computeIfAbsent(rule.source, key -> new LinkedHashSet<>(lookupInputs.get(rule.lookup)));
                    values.retainAll(lookupInputs.get(rule.lookup));
                }
            }
            candidates.forEach((key, values) -> source.put(key, values.stream().filter(v -> !v.isBlank()).findFirst().orElseThrow()));
            Map<String, List<WorkbookCatalog.Rule>> bulkFields = new HashMap<>();
            for (WorkbookCatalog.Rule rule : rules) if (rule.mapped() && rule.format.equals("F15"))
                bulkFields.computeIfAbsent(rule.source, key -> new ArrayList<>()).add(rule);
            bulkFields.forEach((key, definitions) -> {
                int columns = definitions.stream().mapToInt(rule -> Integer.parseInt(rule.bulkNumber)).max().orElseThrow();
                String[] values = new String[columns]; Arrays.fill(values, "X");
                for (WorkbookCatalog.Rule rule : definitions) values[Integer.parseInt(rule.bulkNumber) - 1]
                        = rule.bulkFormat.equals("0") ? "20261214" : "5.25";
                StringBuilder bulk = new StringBuilder(";2;2;").append(columns);
                for (int row = 0; row < 2; row++) for (String value : values) bulk.append(";1;").append(value);
                source.put(key, bulk.toString());
            });
            List<Map<String, Object>> outputs = transform(transformer, dataset, source, context);
            check(!outputs.isEmpty(), "Synthetic catalog coverage: " + dataset);
            datasets++;
        }
        return datasets;
    }
    private static List<Map<String, Object>> transform(WorkbookTransformer transformer, String dataset,
            Map<String, String> row, WorkbookTransformer.Context context) {
        List<Map<String, Object>> outputs = new ArrayList<>();
        transformer.transform(dataset, row, context, outputs::add); return outputs;
    }
    private static Map<String, String> map(String... values) {
        Map<String, String> result = new HashMap<>();
        for (int i = 0; i < values.length; i += 2) result.put(values[i], values[i + 1]); return result;
    }
    private static void check(boolean condition, String message) {
        checks++; if (!condition) throw new AssertionError(message);
    }
    private static void expectFailure(Runnable operation, String message) {
        checks++;
        try { operation.run(); } catch (IllegalArgumentException expected) { return; }
        throw new AssertionError(message);
    }
}
