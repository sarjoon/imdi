package com.pbi.imdi.transform;

import java.nio.file.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

/** Sample-layout and mismatch checks runnable without Spring on the approved Java 11 runtime. */
public final class FileOutputChecks {
    private static int count;
    private static void check(boolean value, String message) {
        count++; if (!value) throw new AssertionError(message);
    }
    public static void main(String[] args) throws Exception {
        WorkbookCatalog catalog;
        try (var input = Files.newInputStream(Path.of(args[0]))) { catalog = WorkbookCatalog.load(input); }
        WorkbookTransformer transformer = new WorkbookTransformer(catalog);
        Set<String> fields = Set.of("CRNCY", "EXCH_CODE", "PX_ASK", "LAST_UPDATE_DT", "EQY_BETA", "EQY_DVD_YLD_IND");
        var context = new WorkbookTransformer.Context("675022", LocalDate.of(2024, 2, 2), List.of("N.A."), fields);
        Map<String, String> source = Map.of("CRNCY", "EUR", "EXCH_CODE", "GY", "PX_ASK", "213.85",
                "LAST_UPDATE_DT", "20210628", "EQY_BETA", "1.131", "DIVIDEND_YIELD", "9.5");
        check(transformer.evaluateFileField("StockChrono/Chrono_DivYield", "value", source, context).equals("KEEP_DV"), "Unrequested source remains KEEP_DV even if response supplies it");
        check(transformer.evaluateFileField("StockChrono/Chrono_Beta", "value", source, context).equals(new BigDecimal("1.131")), "Beta source");
        check(transformer.evaluateFileField("BondPrice/Ask_Price", "stockExchange", source, context).equals("XETR"), "Exchange mapping");
        check(transformer.evaluateFileField("BondPrice/Ask_Price", "identifier", source, context).equals("675022"), "Instrument lookup result");
        check(TapImportFile.format(transformer.evaluateFileField("BondPrice/Ask_Price", "quotationDate", source, context)).equals("28/06/2021"), "Price date is source date");
        check(TapImportFile.format(transformer.evaluateFileField("StockChrono/Chrono_Beta", "validity", source, context)).equals("02/02/2024"), "Chrono date is processing date");
        check(TapImportFile.format(transformer.evaluateFileField("StockChrono/Chrono_Beta", "value", Map.of("EQY_BETA", "N.A."), context)).equals("KEEP_DV"), "NA response");
        boolean failed = false;
        try { transformer.evaluateFileField("StockChrono/Chrono_Beta", "value", Map.of(), context); }
        catch (IllegalArgumentException e) { failed = true; }
        check(failed, "Requested field absent from response fails instead of hiding schema error");
        failed = false;
        try { transformer.evaluateFileField("StockChrono/Chrono_Beta", "value", Map.of("EQY_BETA", "bad-number"), context); }
        catch (IllegalArgumentException e) { failed = true; }
        check(failed, "Malformed numeric fails");
        var bvalContext = new WorkbookTransformer.Context("675022", LocalDate.of(2024, 2, 2), List.of(),
                Set.of("PRICING_SOURCE", "PX_YEST_CLOSE", "PX_YEST_DT"));
        check(transformer.evaluateFileField("BondPrice/Bval_Last_Price", "value",
                Map.of("PRICING_SOURCE", "OTHER", "PX_YEST_CLOSE", "42.50"), bvalContext).equals(new BigDecimal("42.50")),
                "Missing unused BVAL branch does not override valid previous close");
        check(transformer.evaluateFileField("BondPrice/Bval_Last_Price", "value",
                Map.of("PRICING_SOURCE", "BVN3"), bvalContext).equals("KEEP_DV"), "Missing selected branch keeps destination");
        Path layout = Path.of(args[0]).getParent().resolve("files/equity-price.yml");
        try (var input = Files.newInputStream(layout)) {
            var options = new org.yaml.snakeyaml.LoaderOptions();
            Map<?, ?> config = new org.yaml.snakeyaml.Yaml(new org.yaml.snakeyaml.constructor.SafeConstructor(options)).load(input);
            Set<String> keys = new HashSet<>();
            int enabled = 0;
            for (Object item : (List<?>) config.get("outputs")) {
                Map<?, ?> output = (Map<?, ?>) item;
                if (Boolean.FALSE.equals(output.get("enabled"))) continue;
                enabled++;
                if (output.containsKey("destination-key")) check(keys.add(output.get("destination-key").toString()), "Unique destination nature");
                for (Object spec : ((Map<?, ?>) output.get("attributes")).values()) {
                    if (!spec.toString().startsWith("=")) {
                        // Empty requested set exercises all missing-source fallbacks without inventing response data.
                        var missingContext = new WorkbookTransformer.Context("675022", LocalDate.of(2024, 2, 2), List.of(), Set.of());
                        check(transformer.evaluateFileField(output.get("dataset").toString(), spec.toString(), Map.of(), missingContext) != null,
                                "Configured field resolves or keeps destination");
                    }
                }
            }
            check(enabled == 10, "All ten configured sample-based outputs checked");
        }
        Path file = Files.createTempDirectory("imdi-output-check-").resolve("price.output");
        try {
            List<String> attrs = List.of("currency", "instr", "market_third", "DISCARD", "quote_d", "quote_n", "term_type", "third", "type");
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("currency", "EUR"); row.put("instr", "675022"); row.put("market_third", "XETR");
            row.put("quote_d", java.sql.Date.valueOf("2021-06-28")); row.put("quote_n", new BigDecimal("213.85"));
            row.put("third", "BLOOMBERG"); row.put("type", "PX_ASK");
            try (TapImportFile writer = new TapImportFile(file, "instr_price", attrs, true)) { writer.write(row); }
            String text = Files.readString(file);
            check(text.contains("DAT EUR;675022;XETR;KEEP_DV;28/06/2021;213.85;KEEP_DV;BLOOMBERG;PX_ASK;;;\n"), "Sample price record reproduced");
            check(text.contains("SET CODIFICATION third_party BB_EXCH_CODE\nCMD INSUPD instr_price\n"), "Price commands");
            check(!text.contains("MSG "), "No runtime log content");
            failed = false; try { TapImportFile.format("bad;value"); } catch (IllegalArgumentException e) { failed = true; }
            check(failed, "Reject delimiter injection");
        } finally { Files.deleteIfExists(file); Files.deleteIfExists(file.getParent()); }
        System.out.println("PASS: " + count + " file-output checks");
    }
}
