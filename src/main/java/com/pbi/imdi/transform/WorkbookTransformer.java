package com.pbi.imdi.transform;

import java.math.BigDecimal;
import java.math.MathContext;
import java.sql.Date;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.*;
import java.util.function.Consumer;

/** Evaluates the workbook's documented operations without executing spreadsheet formulas or code. */
public final class WorkbookTransformer {
    public static final class Context {
        public final String instrumentCode;
        public final LocalDate processingDate;
        public final Set<String> nullValues;
        public final Set<String> requestedFields;
        public Context(String instrumentCode, LocalDate processingDate, Collection<String> nullValues) {
            this(instrumentCode, processingDate, nullValues, null);
        }
        public Context(String instrumentCode, LocalDate processingDate, Collection<String> nullValues,
                       Set<String> requestedFields) {
            if (instrumentCode == null || instrumentCode.isBlank()) throw new IllegalArgumentException("Existing instrument code is required");
            this.instrumentCode = instrumentCode;
            this.processingDate = Objects.requireNonNull(processingDate);
            this.nullValues = new HashSet<>(nullValues);
            this.requestedFields = requestedFields == null ? null : Set.copyOf(requestedFields);
        }
    }
    private final WorkbookCatalog catalog;
    public WorkbookTransformer(WorkbookCatalog catalog) { this.catalog = catalog; }

    public void validate(String dataset) {
        boolean output = false;
        Set<String> parameters = new HashSet<>();
        for (WorkbookCatalog.Rule rule : catalog.rules(dataset)) {
            if (rule.status.equals("UNRESOLVED")) throw failure(rule, "Unresolved workbook rule", null);
            if (rule.mapped() && !parameters.add(parameter(rule.field)))
                throw failure(rule, "Conflicting normalized field parameter", null);
            output |= rule.mapped();
        }
        if (!output) throw new IllegalArgumentException("Dataset has no mapped output: " + dataset);
    }
    public void transform(String dataset, Map<String, String> source, Context context,
                          Consumer<Map<String, Object>> consumer) {
        validate(dataset);
        List<WorkbookCatalog.Rule> rules = catalog.rules(dataset);
        Map<String, List<List<String>>> bulk = new LinkedHashMap<>();
        for (WorkbookCatalog.Rule rule : rules) {
            if (rule.mapped() && rule.format.equals("F15")) {
                String value = raw(rule, source, context);
                if (!bulk.containsKey(rule.source)) {
                    try { bulk.put(rule.source, value == null ? List.of() : BloombergBulk.decode(value)); }
                    catch (RuntimeException e) { throw failure(rule, "Invalid Bloomberg bulk field", e); }
                }
            }
        }
        int records = bulk.isEmpty() ? 1 : bulk.values().iterator().next().size();
        for (List<List<String>> value : bulk.values()) {
            if (value.size() != records) throw new IllegalArgumentException("Bulk row count mismatch in " + dataset);
        }
        for (int index = 0; index < records; index++) {
            Evaluator evaluator = new Evaluator(rules, source, context, bulk, index);
            Map<String, Object> output = new LinkedHashMap<>();
            Map<String, Object> aliases = new LinkedHashMap<>();
            Set<String> ambiguous = new HashSet<>();
            for (WorkbookCatalog.Rule rule : rules) {
                if (!rule.mapped()) continue;
                Object result = evaluator.field(rule.field);
                output.put(parameter(rule.field), result);
                String alias = parameter(rule.attribute);
                if (aliases.containsKey(alias) && !Objects.equals(aliases.get(alias), result)) ambiguous.add(alias);
                else aliases.put(alias, result);
            }
            aliases.forEach((key, value) -> { if (!ambiguous.contains(key)) output.putIfAbsent(key, value); });
            // Conflicting target aliases are deliberately absent; consumers must choose explicit field names.
            consumer.accept(Collections.unmodifiableMap(output));
        }
    }
    public Object evaluateField(String dataset, String field, Map<String, String> source, Context context) {
        return new Evaluator(catalog.rules(dataset), source, context, Map.of(), 0).field(field);
    }
    /** File output evaluates only configured destination fields, including legacy helper rules. */
    public Object evaluateFileField(String dataset, String field, Map<String, String> source, Context context) {
        try { return new Evaluator(catalog.rules(dataset), source, context, Map.of(), 0, true).field(field); }
        catch (MissingSource e) { return "KEEP_DV"; }
    }
    /** Evaluate explicit file columns; TAP target metadata does not select or reject these fields. */
    public int transformFileFields(String dataset, Collection<String> fields, Map<String, String> source,
                                   Context context, boolean keepEmptyBulk, Consumer<Map<String, Object>> consumer) {
        List<WorkbookCatalog.Rule> definitions = catalog.rules(dataset);
        Map<String, WorkbookCatalog.Rule> byName = new LinkedHashMap<>();
        definitions.forEach(rule -> byName.put(rule.field, rule));
        Set<String> needed = new LinkedHashSet<>();
        for (String field : fields) dependencies(field, byName, needed, new HashSet<>());
        Map<String, List<List<String>>> bulk = new LinkedHashMap<>();
        for (String field : needed) {
            WorkbookCatalog.Rule rule = byName.get(field);
            if (!rule.format.equals("F15") || bulk.containsKey(rule.source)) continue;
            String value;
            try { value = raw(rule, source, context); } catch (MissingSource e) { value = null; }
            bulk.put(rule.source, value == null ? List.of() : BloombergBulk.decode(value));
        }
        int count = bulk.isEmpty() ? 1 : bulk.values().iterator().next().size();
        for (List<List<String>> rows : bulk.values())
            if (rows.size() != count) throw new IllegalArgumentException("Bulk row count mismatch in " + dataset);
        boolean empty = !bulk.isEmpty() && count == 0;
        if (empty && keepEmptyBulk) count = 1;
        for (int i = 0; i < count; i++) {
            Evaluator evaluator = new Evaluator(definitions, source, context, bulk, empty ? -1 : i, true);
            Map<String, Object> values = new LinkedHashMap<>();
            for (String field : fields) {
                try { values.put(field, evaluator.field(field)); }
                catch (MissingSource e) { values.put(field, "KEEP_DV"); }
            }
            consumer.accept(values);
        }
        return count;
    }
    private static void dependencies(String field, Map<String, WorkbookCatalog.Rule> definitions,
                                     Set<String> needed, Set<String> visiting) {
        if (needed.contains(field)) return;
        WorkbookCatalog.Rule rule = definitions.get(field);
        if (rule == null) throw new IllegalArgumentException("Unknown workbook field: " + field);
        if (!visiting.add(field)) throw failure(rule, "Cyclic workbook dependency", null);
        if (rule.format.equals("F22")) {
            List<String> operands = arguments(rule.defaultValue);
            for (int i = 0; i < operands.size(); i++) {
                if (rule.source.equals("IF") && i == 1) continue;
                String token = operands.get(i).trim();
                if (!(token.startsWith("\"") && token.endsWith("\""))) dependencies(token, definitions, needed, visiting);
            }
        }
        visiting.remove(field); needed.add(field);
    }
    private static final class MissingSource extends IllegalArgumentException { }
    public static String parameter(String value) { return value.replaceAll("[^A-Za-z0-9_]", "_"); }

    private final class Evaluator {
        private final Map<String, WorkbookCatalog.Rule> rules = new LinkedHashMap<>();
        private final Map<String, String> source;
        private final Context context;
        private final Map<String, List<List<String>>> bulk;
        private final int bulkIndex;
        private final boolean fileMode;
        private final Map<String, Object> cache = new HashMap<>();
        private final Set<String> evaluating = new HashSet<>();
        Evaluator(List<WorkbookCatalog.Rule> definitions, Map<String, String> source, Context context,
                  Map<String, List<List<String>>> bulk, int bulkIndex) {
            this(definitions, source, context, bulk, bulkIndex, false);
        }
        Evaluator(List<WorkbookCatalog.Rule> definitions, Map<String, String> source, Context context,
                  Map<String, List<List<String>>> bulk, int bulkIndex, boolean fileMode) {
            for (WorkbookCatalog.Rule rule : definitions) rules.put(rule.field, rule);
            this.source = source; this.context = context; this.bulk = bulk; this.bulkIndex = bulkIndex;
            this.fileMode = fileMode;
        }
        Object field(String name) {
            if (cache.containsKey(name)) return cache.get(name);
            WorkbookCatalog.Rule rule = rules.get(name);
            if (rule == null) throw new IllegalArgumentException("Unknown workbook dependency: " + name);
            if (!evaluating.add(name)) throw failure(rule, "Cyclic workbook dependency", null);
            try {
                if (!fileMode && rule.status.equals("UNRESOLVED")) throw failure(rule, "Unresolved workbook rule", null);
                Object result = evaluate(rule);
                cache.put(name, result);
                return result;
            } catch (MissingSource e) { throw e; }
            catch (RuntimeException e) { throw failure(rule, "Transformation failed", e); }
            finally { evaluating.remove(name); }
        }
        Object evaluate(WorkbookCatalog.Rule rule) {
            switch (rule.format) {
                case "F13": return rule.defaultValue;
                case "F20": return Date.valueOf(context.processingDate);
                case "F22": return keyword(rule);
                case "F14": {
                    String value = raw(rule, source, context);
                    return value == null ? null : catalog.lookup(rule.lookup, value.trim());
                }
                case "F15": {
                    if (bulkIndex < 0) return null;
                    List<List<String>> rows = bulk.get(rule.source);
                    if (rows == null) throw new IllegalArgumentException("Bulk field requires dataset expansion");
                    int column = Integer.parseInt(rule.bulkNumber) - 1;
                    if (column < 0 || column >= rows.get(bulkIndex).size()) throw new IllegalArgumentException("Invalid bulk column");
                    return convert(rule.bulkFormat, clean(rows.get(bulkIndex).get(column), context));
                }
                default: return convert(rule.format, raw(rule, source, context));
            }
        }
        Object keyword(WorkbookCatalog.Rule rule) {
            List<String> arguments = arguments(rule.defaultValue);
            switch (rule.source) {
                case "OR":
                    for (String argument : arguments) {
                        Object value;
                        try { value = operand(argument); }
                        catch (MissingSource e) { continue; }
                        if (value != null && !value.toString().isBlank()) return value;
                    }
                    return null;
                case "CONCAT": {
                    StringBuilder result = new StringBuilder();
                    for (String argument : arguments) {
                        Object value = operand(argument); if (value != null) result.append(value);
                    }
                    return result.toString();
                }
                case "IF": {
                    if (arguments.size() != 5 || !arguments.get(1).equals("=="))
                        throw new IllegalArgumentException("Unsupported IF expression");
                    Object left = operand(arguments.get(0)), right = operand(arguments.get(2));
                    boolean equal = Objects.equals(left == null ? null : left.toString().trim(), right == null ? null : right.toString().trim());
                    return operand(arguments.get(equal ? 3 : 4));
                }
                default: throw new IllegalArgumentException("Unsupported keyword: " + rule.source);
            }
        }
        Object operand(String token) {
            String value = token.trim();
            if (value.startsWith("\"") && value.endsWith("\"")) {
                String literal = value.substring(1, value.length() - 1);
                return literal.equals("NULL") || literal.equals("ND") ? null : literal;
            }
            return field(value);
        }
    }
    private static List<String> arguments(String expression) {
        if (expression == null) throw new IllegalArgumentException("Missing keyword arguments");
        List<String> result = new ArrayList<>(); StringBuilder token = new StringBuilder(); boolean quoted = false;
        for (char character : expression.toCharArray()) {
            if (character == '"') quoted = !quoted;
            if (character == ';' && !quoted) { result.add(token.toString()); token.setLength(0); }
            else token.append(character);
        }
        if (quoted) throw new IllegalArgumentException("Unterminated keyword literal");
        result.add(token.toString()); return result;
    }
    private static String raw(WorkbookCatalog.Rule rule, Map<String, String> source, Context context) {
        if (rule.source.equals("1") && rule.field.equals("identifier")) return context.instrumentCode;
        if (context.requestedFields != null && !context.requestedFields.contains(rule.source)) throw new MissingSource();
        if (!source.containsKey(rule.source)) throw failure(rule, "Required Bloomberg field is missing: " + rule.source, null);
        return clean(source.get(rule.source), context);
    }
    private static String clean(String value, Context context) {
        if (value == null || value.isBlank() || context.nullValues.contains(value.trim())) return null;
        return value;
    }
    private static Object convert(String format, String value) {
        if (value == null) return null;
        switch (format) {
            case "F1": case "1": return value;
            case "F2": case "2": return new BigDecimal(value.trim());
            case "F3": case "3": return Long.valueOf(value.trim());
            case "F9": case "9": return new BigDecimal(value.trim()).movePointLeft(2);
            case "F6": case "6": {
                String[] parts = value.trim().split("\\s+for\\s+");
                if (parts.length != 2) throw new IllegalArgumentException("Expected 'a for b'");
                return new BigDecimal(parts[0]).divide(new BigDecimal(parts[1]), MathContext.DECIMAL128);
            }
            case "F0": case "0": {
                for (String pattern : List.of("uuuuMMdd", "uuuu-MM-dd")) {
                    try { return Date.valueOf(LocalDate.parse(value.trim(), DateTimeFormatter.ofPattern(pattern).withResolverStyle(ResolverStyle.STRICT))); }
                    catch (DateTimeParseException ignored) { }
                }
                throw new IllegalArgumentException("Expected a valid yyyyMMdd or yyyy-MM-dd date");
            }
            default: throw new IllegalArgumentException("Unsupported workbook format: " + format);
        }
    }
    private static IllegalArgumentException failure(WorkbookCatalog.Rule rule, String message, Throwable cause) {
        return new IllegalArgumentException(message + " at " + rule.location(), cause);
    }
}
