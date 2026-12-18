package com.pbi.imdi.transform;

import java.io.InputStream;
import java.util.*;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

/** Immutable snapshot of workbook values, retaining source rows for diagnostics. */
public final class WorkbookCatalog {
    public static final class Rule {
        public final int row;
        public final String batch, dataset, field, source, format, defaultValue, lookup;
        public final String bulkNumber, bulkFormat, entity, attribute, status, description;
        private final String sheet;
        Rule(Map<?, ?> value, String sheet) {
            this.sheet = sheet;
            row = Integer.parseInt(text(value, "row"));
            batch = text(value, "batch"); dataset = text(value, "dataset");
            field = text(value, "field"); source = text(value, "source");
            format = text(value, "format"); defaultValue = nullable(value, "default");
            lookup = text(value, "lookup"); bulkNumber = text(value, "bulkNumber");
            bulkFormat = text(value, "bulkFormat"); entity = text(value, "entity");
            attribute = text(value, "attribute"); status = text(value, "status");
            description = text(value, "rule");
        }
        public boolean mapped() { return status.equals("MAPPED"); }
        public String location() { return sheet + " row " + row + " (" + batch + "/" + dataset + "/" + field + ")"; }
    }
    private final Map<String, List<Rule>> datasets;
    private final Map<String, Map<String, String>> lookups;
    private WorkbookCatalog(Map<String, List<Rule>> datasets, Map<String, Map<String, String>> lookups) {
        this.datasets = datasets; this.lookups = lookups;
    }
    public static WorkbookCatalog load(InputStream input) {
        LoaderOptions options = new LoaderOptions();
        options.setCodePointLimit(8 * 1024 * 1024);
        Object loaded = new Yaml(new SafeConstructor(options)).load(input);
        if (!(loaded instanceof Map)) throw new IllegalArgumentException("Invalid workbook catalog");
        Map<?, ?> document = (Map<?, ?>) loaded;
        String sheet = document.get("source") instanceof Map
                ? text((Map<?, ?>) document.get("source"), "rulesSheet") : "MAIN_TBL";
        Map<String, List<Rule>> groups = new LinkedHashMap<>();
        for (Object raw : (List<?>) document.get("rules")) {
            Rule rule = new Rule((Map<?, ?>) raw, sheet);
            groups.computeIfAbsent(rule.batch + "/" + rule.dataset, key -> new ArrayList<>()).add(rule);
        }
        Map<String, Map<String, String>> lookups = new LinkedHashMap<>();
        for (Object raw : (List<?>) document.get("lookups")) {
            Map<?, ?> value = (Map<?, ?>) raw;
            Map<String, String> table = lookups.computeIfAbsent(text(value, "table"), key -> new LinkedHashMap<>());
            String key = text(value, "input"), result = text(value, "output");
            String previous = table.putIfAbsent(key, result);
            if (previous != null && !previous.equals(result))
                throw new IllegalArgumentException("Conflicting lookup at row " + text(value, "row") + ": " + key);
        }
        groups.replaceAll((key, value) -> Collections.unmodifiableList(value));
        lookups.replaceAll((key, value) -> Collections.unmodifiableMap(value));
        return new WorkbookCatalog(Collections.unmodifiableMap(groups), Collections.unmodifiableMap(lookups));
    }
    public Set<String> datasets() { return datasets.keySet(); }
    /** An explicitly configured CSV replaces the embedded lookup snapshot in full. */
    public WorkbookCatalog withLookupCsv(InputStream input) throws java.io.IOException {
        return new WorkbookCatalog(datasets, LookupCsv.read(input));
    }
    public List<Rule> rules(String dataset) {
        List<Rule> result = datasets.get(dataset);
        if (result == null) throw new IllegalArgumentException("Unknown workbook dataset: " + dataset);
        return result;
    }
    public String lookup(String table, String input) {
        Map<String, String> values = lookups.get(table);
        if (values == null || !values.containsKey(input))
            throw new IllegalArgumentException("No exact lookup match in " + table + " for supplied code");
        return values.get(input);
    }
    static String text(Map<?, ?> value, String key) {
        Object item = value.get(key); return item == null ? "" : item.toString();
    }
    private static String nullable(Map<?, ?> value, String key) {
        return value.get(key) == null ? null : value.get(key).toString();
    }
}
