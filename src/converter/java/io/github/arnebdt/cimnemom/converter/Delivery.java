package io.github.arnebdt.cimnemom.converter;

import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Converts all files of a delivery together: the boundary, one or more grids, and any number of hours. It finds the files
 * that belong together, and it makes more than one EQ if the hours need different ones.
 */
// [impl->dsn~conversion-delivery~2]
public final class Delivery {
    /** Gets the converted files. Several threads can call it at the same time. */
    public interface Target {
        OutputStream create(String name) throws IOException;
    }

    /**
     * @param records the record of each converted file, in a fixed sequence
     * @param outputs each converted file and its output
     * @param skipped the files without rules in the converter, with the reason. They have no output
     * @param copies  the files with the same content as an earlier one, with the name of that one. They have no output
     * @param same    the files that already have the target version. The output contains their unchanged bytes
     */
    public record Result(List<ConversionRecord> records, List<Output> outputs, Map<String, String> skipped, Map<String, String> copies, List<Output> same) {
    }

    /** @param output the name of the new file, or null if the content of the file is a part of other files */
    public record Output(String file, String output) {
    }

    /** One EQ of the output, and the hours that use it. */
    private record Variant(FileIndex equipment, List<FileIndex> states, List<FileIndex> topologies) {
    }

    private static final Comparator<FileIndex> SEQUENCE = Comparator.comparing(FileIndex::time).thenComparing(FileIndex::name)
            .thenComparing(FileIndex::model);

    private final CgmesConverter converter;
    private final Options options;
    private final CgmesVersion target;
    private final List<ConversionRecord> earlier;
    private final Target out;
    private final ExecutorService executor;
    private final List<Output> outputs = new ArrayList<>();
    private final Map<String, ConversionException> skipped = new LinkedHashMap<>();
    private final List<FileIndex> same = new ArrayList<>();
    private final Map<String, String> copies = new LinkedHashMap<>();
    private final Map<ModelKind, List<FileIndex>> files = new java.util.EnumMap<>(ModelKind.class);
    private final Map<String, String> models = new HashMap<>();
    private final Set<String> names = new HashSet<>();
    private final List<ConversionRecord> records = new ArrayList<>();

    private Delivery(CgmesVersion target, Options options, List<ConversionRecord> earlier, Target out, ExecutorService executor) {
        this.converter = new CgmesConverter(options);
        this.options = options;
        this.target = target;
        this.earlier = earlier;
        this.out = out;
        this.executor = executor;
    }

    /**
     * @param earlier the records of earlier conversions in the other direction, or an empty list
     * @throws ConversionException if the converter cannot convert a file. The output is then not complete
     */
    public static Result convert(List<Source> sources, CgmesVersion target, Options options, List<ConversionRecord> earlier, Target out,
            int threads) throws IOException {
        try (var executor = Executors.newFixedThreadPool(threads)) {
            try {
                var delivery = new Delivery(target, options, earlier, out, executor);
                delivery.read(sources);
                try {
                    delivery.convert();
                } catch (ConversionException e) {
                    // A file without rules can be the reason for the error.
                    delivery.skipped.values().forEach(e::addSuppressed);
                    throw e;
                }
                var skipped = new LinkedHashMap<String, String>();
                delivery.skipped.forEach((name, reason) -> skipped.put(name, reason.getMessage()));
                return new Result(List.copyOf(delivery.records), List.copyOf(delivery.outputs), java.util.Collections.unmodifiableMap(skipped),
                        java.util.Collections.unmodifiableMap(delivery.copies), delivery.copySame());
            } catch (IOException | RuntimeException e) {
                executor.shutdownNow();
                throw e;
            }
        }
    }

    private static <T> T result(Future<T> future) throws IOException {
        try {
            return future.get();
        } catch (ExecutionException e) {
            switch (e.getCause()) {
                case IOException cause -> throw cause;
                case RuntimeException cause -> throw cause;
                case Error cause -> throw cause;
                default -> throw new IllegalStateException(e.getCause());
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("the conversion was stopped", e);
        }
    }

    private void read(List<Source> sources) throws IOException {
        var tasks = new ArrayList<Future<FileIndex>>();
        sources.forEach(source -> tasks.add(executor.submit(() -> converter.index(source))));
        var checksums = new HashMap<String, FileIndex>();
        for (int i = 0; i < tasks.size(); i++) {
            FileIndex file;
            try {
                file = result(tasks.get(i));
            } catch (ConversionException e) {
                if (!e.isWithoutRules()) {
                    throw e;
                }
                skipped.put(sources.get(i).name(), e);
                continue;
            }
            var first = checksums.putIfAbsent(file.model(), file);
            if (first == null && file.version == target && !(target == CgmesVersion.V3_0 && options.connectivityNodes())) {
                same.add(file);
                models.put(file.model(), file.model());
            } else if (first == null) {
                files.computeIfAbsent(file.kind(), key -> new ArrayList<>()).add(file);
            } else if (!first.checksum.equals(file.checksum)) {
                throw new ConversionException(Rule.H15, file.name(), "the file " + first.name() + " has the same model identifier, but a different content");
            } else {
                copies.put(file.name(), first.name());
            }
        }
        files.values().forEach(list -> list.sort(SEQUENCE));
        same.sort(SEQUENCE);
        if (files.isEmpty() && !same.isEmpty()) {
            throw new ConversionException(Rule.H9, same.getFirst().name(), "the file already has the version " + target + ", and no other file needs a conversion");
        }
    }

    /** Writes the files that already have the target version. */
    private List<Output> copySame() throws IOException {
        var result = new ArrayList<Output>();
        for (var file : same) {
            var name = unique(file.name());
            try (var in = file.open(); var stream = out.create(name)) {
                in.transferTo(stream);
            }
            result.add(new Output(file.name(), name));
        }
        return List.copyOf(result);
    }

    private List<FileIndex> all(ModelKind kind) {
        return files.getOrDefault(kind, List.of());
    }

    private void convert() throws IOException {
        var variants = new ArrayList<Variant>();
        for (var equipment : all(ModelKind.EQ)) {
            variants.addAll(variants(equipment));
        }
        for (var state : all(ModelKind.SSH)) {
            equipmentOf(state);
        }
        for (var topology : all(ModelKind.TP)) {
            equipmentOf(topology);
        }
        boundary();
        var equipment = new ArrayList<Future<ConversionRecord>>();
        for (var variant : variants) {
            equipment.add(submit(variant.equipment(), equipmentFiles(variant), Map.of()));
        }
        var given = new ArrayList<Map<String, String>>();
        for (int i = 0; i < variants.size(); i++) {
            var record = result(equipment.get(i));
            given.add(Map.of(record.source().model(), record.target().model()));
            records.add(hours(record, variants, variants.get(i)));
        }
        var states = new LinkedHashMap<FileIndex, Future<ConversionRecord>>();
        for (var state : all(ModelKind.SSH)) {
            var needed = new ArrayList<>(equipmentOf(state));
            // Some files of version 2.4.15 name their TP. Only the header needs it.
            all(ModelKind.TP).stream().filter(topology -> state.dependentOn().contains(topology.model())).forEach(needed::add);
            states.put(state, submit(state, needed, given(variants, given, state)));
        }
        for (var state : states.entrySet()) {
            var record = result(state.getValue());
            models.put(record.source().model(), record.target().model());
            records.add(record);
        }
        var topologies = new ArrayList<Future<ConversionRecord>>();
        for (var topology : all(ModelKind.TP)) {
            var files = new LinkedHashSet<>(equipmentOf(topology));
            for (var grid : equipmentOf(topology)) {
                var state = stateOf(topology, grid);
                if (state != null) {
                    files.add(state);
                }
                files.addAll(boundaryOf(grid));
            }
            files.addAll(boundaryTopologyOf(topology, List.copyOf(files)));
            var needed = new ArrayList<>(files);
            if (target == CgmesVersion.V2_4_15) {
                needed.addAll(all(ModelKind.TP));
            }
            topologies.add(submit(topology, needed, given(variants, given, topology)));
        }
        for (var topology : topologies) {
            var record = result(topology);
            models.put(record.source().model(), record.target().model());
            records.add(record);
        }
        additions(variants, given);
    }

    /** SV refers to TP and SSH, and a diagram to EQ, thus their new identifiers must be known. */
    private void additions(List<Variant> variants, List<Map<String, String>> given) throws IOException {
        var tasks = new ArrayList<Future<ConversionRecord>>();
        for (var variables : all(ModelKind.SV)) {
            tasks.add(submit(variables, variableFiles(variables), Map.of()));
        }
        // The files about places belong to no hour. They get all files, because a diagram can show more than one grid.
        var needed = java.util.stream.Stream.of(ModelKind.EQ, ModelKind.EQBD, ModelKind.SSH, ModelKind.TP, ModelKind.TPBD).flatMap(kind -> all(kind).stream()).toList();
        for (var kind : ModelKind.values()) {
            for (var picture : kind.isPicture() ? all(kind) : List.<FileIndex>of()) {
                tasks.add(submit(picture, needed, given(variants, given, picture)));
            }
        }
        for (var task : tasks) {
            records.add(result(task));
        }
    }

    private List<FileIndex> variableFiles(FileIndex variables) {
        var hour = new ArrayList<>(all(ModelKind.TP));
        hour.addAll(all(ModelKind.SSH));
        var states = HeaderRules.statesOf(variables, hour);
        var topologies = HeaderRules.topologiesOf(variables, hour);
        var needed = new LinkedHashSet<FileIndex>();
        states.forEach(state -> needed.addAll(equipmentOf(state)));
        topologies.forEach(topology -> needed.addAll(equipmentOf(topology)));
        for (var equipment : List.copyOf(needed)) {
            needed.addAll(boundaryOf(equipment));
        }
        needed.addAll(boundaryTopologyOf(topologies.isEmpty() ? variables : topologies.getFirst(), List.copyOf(needed)));
        needed.addAll(states);
        // To version 2.4.15, all TP files together decide about the node of a boundary point.
        needed.addAll(target == CgmesVersion.V2_4_15 ? all(ModelKind.TP) : topologies);
        return List.copyOf(needed);
    }

    private void boundary() throws IOException {
        var tasks = new ArrayList<Future<ConversionRecord>>();
        for (var boundary : all(ModelKind.EQBD)) {
            tasks.add(submit(boundary, boundaryTopologyOf(boundary, List.of(boundary)), Map.of()));
            if (target == CgmesVersion.V2_4_15) {
                var needed = new ArrayList<>(all(ModelKind.TP));
                needed.addAll(all(ModelKind.EQ));
                var name = earlier.stream().filter(record -> record.kind() == ModelKind.TPBD).map(ConversionRecord::file).findFirst()
                        .orElse(withSuffix(boundary.name(), "_TPBD"));
                var output = unique(name);
                outputs.add(new Output(boundary.name(), output));
                var dependencies = new Dependencies(needed, earlier, Map.of());
                tasks.add(executor.submit(() -> {
                    try (var stream = out.create(output)) {
                        return converter.boundaryTopology(boundary, dependencies, stream);
                    }
                }));
            }
        }
        for (var topology : all(ModelKind.TPBD)) {
            tasks.add(submit(topology, List.of(), Map.of()));
        }
        for (var task : tasks) {
            var record = result(task);
            records.add(record);
            if (record.target() != null) {
                models.put(record.kind() == ModelKind.TPBD ? HeaderRules.boundaryTopology(record.source().model()) : record.source().model(),
                        record.target().model());
            }
        }
    }

    private Future<ConversionRecord> submit(FileIndex file, List<FileIndex> needed, Map<String, String> given) {
        var all = new HashMap<>(models);
        all.putAll(given);
        all.remove(file.model());
        var dependencies = new Dependencies(needed, earlier, all);
        Callable<ConversionRecord> task;
        if (file.kind() == ModelKind.TPBD) {
            outputs.add(new Output(file.name(), null));
            task = () -> converter.convert(file, target, dependencies, OutputStream.nullOutputStream());
        } else {
            var name = unique(file.name());
            outputs.add(new Output(file.name(), name));
            task = () -> {
                try (var stream = out.create(name)) {
                    return converter.convert(file, target, dependencies, stream);
                }
            };
        }
        return executor.submit(task);
    }

    /** Some file systems do not see the difference between upper and lower case. */
    private String unique(String name) {
        var result = name;
        for (int i = 2; !names.add(result.toLowerCase(java.util.Locale.ROOT)); i++) {
            result = withSuffix(name, "_" + i);
        }
        return result;
    }

    private static String withSuffix(String name, String suffix) {
        int point = name.lastIndexOf('.');
        return point < 0 ? name + suffix : name.substring(0, point) + suffix + name.substring(point);
    }

    // Which files belong together?

    /** The header names EQ. A TP of version 3.0 names only its SSH. If the header names no given file, the authority decides. */
    private List<FileIndex> equipmentOf(FileIndex file) {
        var named = all(ModelKind.EQ).stream().filter(equipment -> file.dependentOn().contains(equipment.model())).toList();
        if (named.isEmpty() && file.kind() == ModelKind.TP) {
            // One TP can belong to several grids. It then names the SSH of each one.
            named = all(ModelKind.SSH).stream().filter(state -> file.dependentOn().contains(state.model())).flatMap(state -> equipmentOf(state).stream())
                    .distinct().toList();
        }
        if (named.isEmpty()) {
            named = all(ModelKind.EQ).stream().filter(equipment -> equipment.authority().equals(file.authority())).toList();
            if (named.size() > 1) {
                throw new ConversionException(Rule.H15, file.name(), "the header names no given EQ, and more than one EQ has the same authority: "
                        + String.join(", ", named.stream().map(FileIndex::name).toList()));
            }
        }
        if (named.isEmpty()) {
            throw new ConversionException(Rule.H15, file.name(), "the files contain no EQ for this file");
        }
        return named;
    }

    /** @return the SSH of a TP for one grid, or null */
    private FileIndex stateOf(FileIndex topology, FileIndex equipment) {
        var states = all(ModelKind.SSH).stream().filter(state -> equipmentOf(state).contains(equipment)).toList();
        return states.stream().filter(state -> topology.dependentOn().contains(state.model())).findFirst()
                .orElseGet(() -> states.stream().filter(state -> state.time().equals(topology.time())
                        && equipmentOf(topology).containsAll(equipmentOf(state))).findFirst().orElse(null));
    }

    private List<FileIndex> boundaryOf(FileIndex equipment) {
        var named = all(ModelKind.EQBD).stream().filter(boundary -> equipment.dependentOn().contains(boundary.model())).toList();
        return named.isEmpty() ? all(ModelKind.EQBD) : named;
    }

    /** The header names the TPBD. If not, the TPBD that names one of the given EQBD files belongs to the file. */
    private List<FileIndex> boundaryTopologyOf(FileIndex file, List<FileIndex> needed) {
        var named = all(ModelKind.TPBD).stream().filter(boundary -> file.dependentOn().contains(boundary.model())).toList();
        if (named.isEmpty()) {
            named = all(ModelKind.TPBD).stream().filter(boundary -> needed.stream().anyMatch(other -> boundary.dependentOn().contains(other.model()))).toList();
        }
        return named.isEmpty() ? all(ModelKind.TPBD) : named;
    }

    private List<FileIndex> equipmentFiles(Variant variant) {
        var needed = new ArrayList<>(boundaryOf(variant.equipment()));
        needed.addAll(boundaryTopologyOf(variant.topologies().isEmpty() ? variant.equipment() : variant.topologies().getFirst(), needed));
        if (target == CgmesVersion.V2_4_15) {
            needed.addAll(variant.topologies());
            variant.states().stream().findFirst().ifPresent(needed::add);
        } else if (options.connectivityNodes()) {
            variant.topologies().stream().findFirst().ifPresent(needed::add);
        }
        return needed;
    }

    /** The rule L6: hours with equal values use the same EQ. */
    private List<Variant> variants(FileIndex equipment) {
        var states = all(ModelKind.SSH).stream().filter(state -> equipmentOf(state).contains(equipment)).toList();
        var topologies = all(ModelKind.TP).stream().filter(topology -> equipmentOf(topology).contains(equipment)).toList();
        if (target == CgmesVersion.V2_4_15) {
            containers(equipment);
            if (topologies.isEmpty() && equipment.terminals.values().stream().anyMatch(terminal -> terminal.type().equals("cim:Terminal") && terminal.node() == null)) {
                throw new ConversionException(Rule.T1, equipment.name(), "some terminals have no connectivity node. Version 2.4.15 then needs TP");
            }
        }
        var groups = new LinkedHashMap<String, Variant>();
        if (target == CgmesVersion.V2_4_15) {
            for (var state : states) {
                groups.computeIfAbsent(movedValues(equipment, state), key -> new Variant(equipment, new ArrayList<>(), new ArrayList<>())).states().add(state);
            }
            for (var topology : topologies) {
                var state = stateOf(topology, equipment);
                var group = state == null ? null : groups.get(movedValues(equipment, state));
                (group == null ? groups.values().stream().findFirst().orElseGet(() -> groups.computeIfAbsent("", key ->
                        new Variant(equipment, new ArrayList<>(), new ArrayList<>()))) : group).topologies().add(topology);
            }
        } else if (options.connectivityNodes()) {
            if (topologies.isEmpty()) {
                throw new ConversionException(Rule.H15, equipment.name(), "connectivity nodes need TP");
            }
            for (var topology : topologies) {
                var group = groups.computeIfAbsent(nodeValues(equipment, topology), key -> new Variant(equipment, new ArrayList<>(), new ArrayList<>()));
                group.topologies().add(topology);
                var state = stateOf(topology, equipment);
                if (state != null) {
                    group.states().add(state);
                }
            }
        }
        return groups.isEmpty() ? List.of(new Variant(equipment, states, topologies)) : List.copyOf(groups.values());
    }

    /** The values that are in SSH in version 3.0 and in EQ in version 2.4.15. initialP is not one of them, because it needs no exact value. */
    private static String movedValues(FileIndex equipment, FileIndex state) {
        var hash = new Hash();
        equipment.limits.forEach((id, limit) -> {
            var value = state.limitValues.get(id);
            if (value != null && !Rules.sameNumber(value, limit.value())) {
                hash.add(new ModelObject("", id, false).text("", number(value)));
            }
        });
        equipment.equipment.forEach((id, item) -> {
            if (state.sources.containsKey(id)) {
                hash.add(new ModelObject("", id, false, state.sources.get(id).stream().map(value -> value.withValue(number(value.value()))).toList()));
            }
        });
        return hash.toString();
    }

    /** Two texts such as 600 and 600.0 are the same number. */
    private static String number(String text) {
        var number = Rules.number(text);
        return number == null ? text : Rules.plain(number);
    }

    private static String nodeValues(FileIndex equipment, FileIndex topology) {
        var hash = new Hash();
        equipment.terminals.forEach((id, terminal) -> {
            var node = terminal.node() == null ? topology.terminalNodes.get(id) : null;
            if (node != null) {
                hash.add(new ModelObject("", id, false).text("", node));
                var object = topology.topologicalNodes.get(node);
                if (object != null) {
                    hash.add(new ModelObject("", id, false).text(Rules.NAME, object.value(Rules.NAME)).text("container",
                            object.value("cim:TopologicalNode.ConnectivityNodeContainer")));
                }
            }
        });
        return hash.toString();
    }

    private final Map<String, FileIndex> containerUsers = new HashMap<>();

    /** The rule P5: a container of the boundary can move into only one EQ. */
    private void containers(FileIndex equipment) {
        for (var boundary : boundaryOf(equipment)) {
            for (var item : equipment.equipment.values()) {
                if (item.container() != null && boundary.boundaryContainers.containsKey(item.container())) {
                    var other = containerUsers.putIfAbsent(item.container(), equipment);
                    if (other != null && other != equipment) {
                        throw new ConversionException(Rule.P5, equipment.name(), "this file and " + other.name()
                                + " use the same container of the boundary: " + item.container());
                    }
                }
            }
        }
    }

    private static Map<String, String> given(List<Variant> variants, List<Map<String, String>> given, FileIndex file) {
        var result = new HashMap<String, String>();
        for (int i = 0; i < variants.size(); i++) {
            var variant = variants.get(i);
            if (variant.states().contains(file) || variant.topologies().contains(file)) {
                result.putAll(given.get(i));
            } else {
                given.get(i).forEach(result::putIfAbsent);
            }
        }
        return result;
    }

    private static ConversionRecord hours(ConversionRecord record, List<Variant> variants, Variant variant) {
        if (variants.stream().filter(other -> other.equipment() == variant.equipment()).count() < 2) {
            return record;
        }
        var items = (variant.states().isEmpty() ? variant.topologies() : variant.states()).stream()
                .map(file -> new ConversionRecord.Item(file.model(), Header.SCENARIO_TIME, file.scenarioTime(), file.scenarioTime())).toList();
        return record.with(new ConversionRecord.Entry(Rule.L6, EntryKind.WARNING,
                "The hours need different EQ files. This one is for the following hours", items.size(), items));
    }
}
