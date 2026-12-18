package com.pbi.imdi.transform;

import com.pbi.imdi.BloombergParser;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.LocalDate;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.yaml.snakeyaml.*;
import org.yaml.snakeyaml.constructor.SafeConstructor;

/** Streams each logical dataset to a spool, then assembles complete sample-shaped files. */
public final class FileTransformationEngine {
    public static final class Result {
        public final int securities, records;
        Result(int securities, int records) { this.securities = securities; this.records = records; }
    }
    public static final class Column {
        public final String attribute, field, constant, deferred;
        public final boolean escape;
        Column(String attribute, String field, String constant, boolean escape, String deferred) {
            if (!attribute.matches("[A-Za-z_][A-Za-z0-9_.]*") || (field == null) == (constant == null))
                throw new IllegalArgumentException("Each column requires an attribute and exactly one field or constant");
            this.attribute = attribute; this.field = field; this.constant = constant; this.escape = escape; this.deferred = deferred;
        }
    }
    public static final class Route {
        public final String dataset, filename, command, reason, destinationKey;
        public final boolean enabled, keepEmptyBulk, exchange;
        public final int trailing;
        public final List<Column> columns;
        Route(Map<?, ?> value, WorkbookCatalog catalog) {
            dataset = required(value, "dataset"); filename = required(value, "filename");
            enabled = !Boolean.FALSE.equals(value.get("enabled")); reason = optional(value, "reason");
            destinationKey = optional(value, "destination-key");
            if (!filename.matches("[A-Za-z0-9_.-]+") || filename.equals(".") || filename.equals("..") || filename.equals("DEFERRED.txt"))
                throw new IllegalArgumentException("Unsafe output filename: " + filename);
            command = value.containsKey("command") ? required(value, "command") : "INSUPD " + required(value, "entity");
            if (!command.matches("INSUPD [A-Za-z_][A-Za-z0-9_]*(?: [A-Za-z_][A-Za-z0-9_]*)?"))
                throw new IllegalArgumentException("Unsupported output command");
            trailing = value.containsKey("trailing-separators") ? Integer.parseInt(value.get("trailing-separators").toString()) : 3;
            if (trailing < 0 || trailing > 20) throw new IllegalArgumentException("Invalid trailing separator count");
            exchange = Boolean.TRUE.equals(value.get("exchange-codification"));
            String empty = optional(value, "empty-bulk");
            if (empty != null && !empty.equals("keep") && !empty.equals("skip")) throw new IllegalArgumentException("empty-bulk must be keep or skip");
            keepEmptyBulk = "keep".equals(empty);
            columns = new ArrayList<>();
            if (value.get("columns") instanceof List) {
                for (Object raw : (List<?>) value.get("columns")) {
                    if (!(raw instanceof Map)) throw new IllegalArgumentException("Invalid column definition");
                    Map<?, ?> col = (Map<?, ?>) raw;
                    columns.add(new Column(required(col, "attribute"), optional(col, "field"), optional(col, "constant"),
                            Boolean.TRUE.equals(col.get("escape")), optional(col, "deferred")));
                }
            } else if (value.get("attributes") instanceof Map) {
                for (Map.Entry<?, ?> col : ((Map<?, ?>) value.get("attributes")).entrySet()) {
                    String spec = col.getValue().toString();
                    columns.add(new Column(col.getKey().toString(), spec.startsWith("=") ? null : spec,
                            spec.startsWith("=") ? spec.substring(1) : null, false, null));
                }
            }
            if (columns.isEmpty()) throw new IllegalArgumentException("Output has no columns: " + dataset);
            if (!enabled) {
                if (reason == null || reason.isBlank()) throw new IllegalArgumentException("Disabled route requires a reason");
                return;
            }
            Set<String> names = catalog.rules(dataset).stream().map(rule -> rule.field).collect(Collectors.toSet());
            for (Column col : columns)
                if (col.field != null && !names.contains(col.field)) throw new IllegalArgumentException("Unknown field: " + dataset + "/" + col.field);
        }
        public List<String> attributes() { return columns.stream().map(col -> col.attribute).collect(Collectors.toList()); }
        public List<String> fields() { return columns.stream().filter(col -> col.field != null).map(col -> col.field).distinct().collect(Collectors.toList()); }
        String signature() { return command + "|" + String.join("|", attributes()) + "|" + exchange; }
    }
    public static List<Route> readLayout(InputStream input, WorkbookCatalog catalog) {
        Object raw = new Yaml(new SafeConstructor(new LoaderOptions())).load(input);
        if (!(raw instanceof Map) || !(((Map<?, ?>) raw).get("outputs") instanceof List))
            throw new IllegalArgumentException("Layout requires outputs list");
        List<Route> routes = new ArrayList<>(); Set<String> destinations = new HashSet<>(), datasets = new HashSet<>();
        for (Object entry : (List<?>) ((Map<?, ?>) raw).get("outputs")) {
            if (!(entry instanceof Map)) throw new IllegalArgumentException("Invalid output definition");
            Route route = new Route((Map<?, ?>) entry, catalog);
            if (!datasets.add(route.dataset)) throw new IllegalArgumentException("Duplicate dataset route: " + route.dataset);
            if (route.enabled && route.destinationKey != null && !destinations.add(route.destinationKey))
                throw new IllegalArgumentException("Conflicting destination-key: " + route.destinationKey);
            routes.add(route);
        }
        if (routes.stream().noneMatch(route -> route.enabled)) throw new IllegalArgumentException("No enabled file outputs");
        return Collections.unmodifiableList(routes);
    }
    public Result run(Path input, Path parent, String runName, WorkbookCatalog catalog, List<Route> routes,
                      LocalDate processingDate, Collection<String> nullValues, Set<String> requested,
                      Function<Map<String, String>, String> resolve) throws IOException {
        if (!runName.matches("[A-Za-z0-9_.-]+") || runName.equals(".") || runName.equals(".."))
            throw new IllegalArgumentException("Invalid output directory name");
        Files.createDirectories(parent);
        Path staging = Files.createTempDirectory(parent, ".imdi-");
        Path spool = Files.createDirectory(staging.resolve(".spool"));
        List<Route> active = routes.stream().filter(route -> route.enabled).collect(Collectors.toList());
        List<TapImportFile> writers = new ArrayList<>(); List<Path> spools = new ArrayList<>();
        WorkbookTransformer transformer = new WorkbookTransformer(catalog);
        int[] recordCount = {0};
        try {
            for (int i = 0; i < active.size(); i++) {
                Route route = active.get(i); Path file = spool.resolve(i + ".part"); spools.add(file);
                writers.add(new TapImportFile(file, route.command, route.attributes(), route.exchange, route.trailing));
            }
            int securities;
            try {
                securities = new BloombergParser().read(input, source -> {
                    WorkbookTransformer.Context context = new WorkbookTransformer.Context(resolve.apply(source), processingDate, nullValues, requested);
                    for (int i = 0; i < active.size(); i++) {
                        Route route = active.get(i); TapImportFile writer = writers.get(i);
                        Set<Integer> escaped = new HashSet<>();
                        for (int col = 0; col < route.columns.size(); col++) if (route.columns.get(col).escape) escaped.add(col);
                        recordCount[0] += transformer.transformFileFields(route.dataset, route.fields(), source, context, route.keepEmptyBulk, values -> {
                            List<Object> row = new ArrayList<>();
                            for (Column col : route.columns) row.add(col.field == null ? col.constant : values.get(col.field));
                            try { writer.writeValues(row, escaped); } catch (IOException e) { throw new UncheckedIOException(e); }
                        });
                    }
                });
            } catch (UncheckedIOException e) { throw e.getCause(); }
            for (TapImportFile writer : writers) writer.close(); writers.clear();
            Map<String, List<Integer>> files = new LinkedHashMap<>();
            for (int i = 0; i < active.size(); i++) files.computeIfAbsent(active.get(i).filename, unused -> new ArrayList<>()).add(i);
            for (Map.Entry<String, List<Integer>> file : files.entrySet()) {
                try (BufferedWriter out = Files.newBufferedWriter(staging.resolve(file.getKey()), StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW)) {
                    out.write("SET DATEFORMAT DD-MM-YYYY:HH:II:SS\nSET DATAFORMAT DELIMITED\nSET SEPARATOR ;\nSET THOUSAND ,\n");
                    String previous = "";
                    for (int index : file.getValue()) {
                        Route route = active.get(index);
                        if (!route.signature().equals(previous)) {
                            if (route.exchange) out.write("SET CODIFICATION third_party BB_EXCH_CODE\n");
                            out.write("CMD " + route.command + "\nATT " + String.join(" ", route.attributes()) + " \n");
                            previous = route.signature();
                        }
                        try (BufferedReader reader = Files.newBufferedReader(spools.get(index), StandardCharsets.UTF_8)) {
                            String line; while ((line = reader.readLine()) != null) if (line.startsWith("DAT ")) { out.write(line); out.write('\n'); }
                        }
                    }
                }
            }
            List<String> deferred = new ArrayList<>();
            for (Route route : routes) {
                if (!route.enabled) deferred.add(route.dataset + ": " + route.reason);
                for (Column col : route.columns) if (col.deferred != null)
                    deferred.add(route.dataset + "/" + col.attribute + ": " + col.deferred);
            }
            if (!deferred.isEmpty()) Files.write(staging.resolve("DEFERRED.txt"), deferred, StandardCharsets.UTF_8);
            removeTree(spool);
            publish(staging, parent.resolve(runName));
            return new Result(securities, recordCount[0]);
        } finally {
            IOException closeFailure = null;
            for (TapImportFile writer : writers) try { writer.close(); } catch (IOException e) { closeFailure = e; }
            removeTree(staging);
            if (closeFailure != null) throw closeFailure;
        }
    }
    private static void publish(Path staging, Path destination) throws IOException {
        if (Files.exists(destination)) {
            List<Path> generated;
            try (var stream = Files.list(staging)) { generated = stream.collect(Collectors.toList()); }
            try (var stream = Files.list(destination)) {
                if (stream.count() != generated.size()) throw new IOException("Existing output differs: " + destination);
            }
            for (Path file : generated) if (!same(file, destination.resolve(file.getFileName())))
                throw new IOException("Existing output differs; refusing replacement: " + destination);
            return;
        }
        Files.move(staging, destination, StandardCopyOption.ATOMIC_MOVE);
    }
    private static boolean same(Path left, Path right) throws IOException {
        if (!Files.isRegularFile(right) || Files.size(left) != Files.size(right)) return false;
        try (InputStream a = new BufferedInputStream(Files.newInputStream(left)); InputStream b = new BufferedInputStream(Files.newInputStream(right))) {
            byte[] x = new byte[8192], y = new byte[8192]; int count;
            while ((count = a.readNBytes(x, 0, x.length)) != 0) {
                if (b.readNBytes(y, 0, count) != count) return false;
                for (int i = 0; i < count; i++) if (x[i] != y[i]) return false;
            }
        }
        return true;
    }
    private static void removeTree(Path root) throws IOException {
        if (!Files.exists(root)) return;
        // Only the engine-created staging directory is ever recursively cleaned up.
        try (var paths = Files.walk(root)) {
            for (Path path : paths.sorted(Comparator.reverseOrder()).collect(Collectors.toList())) Files.delete(path);
        }
    }
    private static String optional(Map<?, ?> value, String key) { return value.get(key) == null ? null : value.get(key).toString(); }
    private static String required(Map<?, ?> value, String key) {
        String text = optional(value, key); if (text == null || text.isBlank()) throw new IllegalArgumentException("Missing layout option: " + key); return text;
    }
}
