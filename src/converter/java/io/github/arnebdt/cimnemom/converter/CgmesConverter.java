package io.github.arnebdt.cimnemom.converter;

import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;

/**
 * Converts single files between CGMES 2.4.15 and 3.0. An object of this class has no state, thus several threads can use
 * it at the same time. The caller supplies the index of each file that a conversion needs.
 *
 * <pre>
 * var converter = new CgmesConverter(Options.WORKING_DATA);
 * var equipment = converter.index(Source.of(eq));
 * var state = converter.index(Source.of(ssh));
 * var record = converter.convert(state, CgmesVersion.V3_0, Dependencies.of(equipment), output);
 * </pre>
 *
 * To version 2.4.15, the identifier of EQ also depends on SSH. Thus SSH and TP need it from the conversion of EQ:
 *
 * <pre>
 * var first = converter.convert(equipment, CgmesVersion.V2_4_15, Dependencies.of(state, topology, boundary), output);
 * var models = Map.of(first.source().model(), first.target().model());
 * converter.convert(state, CgmesVersion.V2_4_15, new Dependencies(List.of(equipment), List.of(), models), other);
 * </pre>
 */
// [impl->dsn~conversion-files~2]
public final class CgmesConverter {
    private final Options options;

    public CgmesConverter(Options options) {
        this.options = options;
    }

    /** Reads a file one time. All later conversions use the result, also in other threads. */
    public FileIndex index(Source source) throws IOException {
        return FileIndex.read(source);
    }

    /**
     * Converts one file.
     *
     * @param out gets the new file. The converter writes nothing for a TPBD of version 2.4.15, because 3.0 has no such file.
     *            After an exception, the content is not complete
     * @throws ConversionException if the converter cannot convert the file
     */
    public ConversionRecord convert(FileIndex file, CgmesVersion target, Dependencies dependencies, OutputStream out) throws IOException {
        if (file.version == target && !(target == CgmesVersion.V3_0 && options.connectivityNodes())) {
            throw new ConversionException(Rule.H9, file.name(), "the file already has the version " + target);
        }
        return new Conversion(file, file.kind, target, dependencies).run(out);
    }

    /**
     * Gives the identifier that a converted model gets, without the conversion. A caller that converts single files puts it into
     * {@link Dependencies#models()} for the files that refer to this one. It is important for EQ: its identifier also depends on
     * SSH (to version 2.4.15) or on TP (with connectivity nodes). If a record gives the original header, the identifier is different:
     * then use the one in the result of the conversion.
     *
     * @param dependencies the same as for the conversion of the file
     */
    public String targetModel(FileIndex file, CgmesVersion target, Dependencies dependencies) {
        return new HeaderRules(file, file.kind, target, dependencies, options, Recorder.NONE).identifier();
    }

    /**
     * Makes the TPBD of version 2.4.15.
     *
     * @param boundary     the EQBD of version 3.0
     * @param dependencies all TP files, and EQ for boundary points that no TP contains
     */
    public ConversionRecord boundaryTopology(FileIndex boundary, Dependencies dependencies, OutputStream out) throws IOException {
        if (boundary.kind != ModelKind.EQBD || boundary.version != CgmesVersion.V3_0) {
            throw new ConversionException(Rule.B5, boundary.name(), "a TPBD needs an EQBD of version 3.0");
        }
        return new Conversion(boundary, ModelKind.TPBD, CgmesVersion.V2_4_15, dependencies).run(out);
    }

    /** One conversion in one thread. */
    private final class Conversion {
        private final FileIndex file;
        private final ModelKind kind;
        private final CgmesVersion target;
        private final Dependencies dependencies;
        private final Recorder notes = new Recorder();
        private final Map<String, String> earlier = new HashMap<>();
        private final Map<String, String> mapped = new HashMap<>();
        private final Map<String, String> pairs = new LinkedHashMap<>();
        private final ConversionRecord record;
        private java.util.Set<String> changedStates;

        Conversion(FileIndex file, ModelKind kind, CgmesVersion target, Dependencies dependencies) {
            this.file = file;
            this.kind = kind;
            this.target = target;
            this.dependencies = dependencies;
            for (var record : dependencies.records()) {
                if (record.from().equals(target.toString()) && file.version != target) {
                    record.identifiers().forEach((id, original) -> earlier.put(id.toLowerCase(java.util.Locale.ROOT), original));
                }
            }
            this.record = file.version == target ? null : find();
        }

        /** @return the record of the earlier conversion that made this file, or an older version of it */
        private ConversionRecord find() {
            ConversionRecord best = null;
            int quality = 0;
            for (var candidate : dependencies.records()) {
                if (candidate.kind() != kind || !candidate.from().equals(target.toString())) {
                    continue;
                }
                int found;
                if (kind == ModelKind.TPBD) {
                    found = candidate.restore().stream().anyMatch(entry -> file.boundaryNodes.keySet().stream().map(this::identifier)
                            .anyMatch(entry.object()::equals)) ? 1 : 0;
                } else if (candidate.target() == null) {
                    found = 0;
                } else if (candidate.target().model().equals(file.model())) {
                    found = 3;
                } else if (file.header.values(Header.SUPERSEDES).contains(candidate.target().model())) {
                    found = 2;
                } else {
                    var header = new Header("", candidate.header());
                    // One grid can have several diagrams, thus their file names must also be equal.
                    boolean same = kind.isPicture() ? candidate.file().equals(file.name()) : kind != ModelKind.SV || !file.authority().isEmpty();
                    found = same && header.value(Header.AUTHORITY).equals(file.authority()) && (kind == ModelKind.EQ || kind == ModelKind.EQBD
                            || kind.isPicture() || HeaderRules.comparable(header.value(Header.SCENARIO_TIME)).equals(file.time())) ? 1 : 0;
                }
                if (found > quality) {
                    quality = found;
                    best = candidate;
                }
            }
            return best;
        }

        private Rules rules(FileIndex own, CgmesVersion to, Dependencies files, Recorder recorder, boolean check, Restorer restorer) {
            if (own.version == to) {
                return own.kind == ModelKind.EQ ? new NodesOnly.Equipment(own, files, options, recorder)
                        : own.kind == ModelKind.TP ? new NodesOnly.Topology(own, files, options, recorder) : new NodesOnly(own, files, options, recorder);
            }
            if (to == CgmesVersion.V3_0) {
                return switch (own.kind) {
                    case EQ -> new EquipmentTo3(own, files, options, recorder, check);
                    case SSH -> new StateTo3(own, files, options, recorder, check);
                    case TP -> new TopologyTo3(own, files, options, recorder, check);
                    case EQBD -> new BoundaryTo3(own, files, options, recorder, check);
                    case TPBD -> new NoOutput(own, files, options, recorder);
                    case SV -> new VariablesTo3(own, files, recorder, check, restorer);
                    case DL -> new Diagrams(own, to, files, recorder, check);
                    case GL -> new Locations(own, to, files, recorder, check);
                };
            }
            if (kind == ModelKind.TPBD) {
                return new BoundaryTopologyTo2(own, files, options, recorder, restorer);
            }
            return switch (own.kind) {
                case EQ -> new EquipmentTo2(own, files, options, recorder, check, restorer);
                case SSH -> new StateTo2(own, files, options, recorder, check);
                case TP -> new TopologyTo2(own, files, options, recorder, check);
                case EQBD -> new BoundaryTo2(own, files, options, recorder, check);
                case SV -> new VariablesTo2(own, files, recorder, check);
                case DL -> new Diagrams(own, to, files, recorder, check);
                case GL -> new Locations(own, to, files, recorder, check);
                case TPBD -> throw new ConversionException(Rule.H9, own.name(), "version 3.0 has no TPBD");
            };
        }

        ConversionRecord run(OutputStream out) throws IOException {
            file.corrected.forEach((name, count) ->
                    notes.add(Rule.M7, EntryKind.CHANGED, "The name " + name + " is now in the European namespace", count, null));
            if (file.otherForms > 0) {
                notes.add(Rule.I3, EntryKind.CHANGED, "An identifier did not start with #_", file.otherForms, null);
            }
            if (file.onlyDescribed() > 0) {
                notes.add(Rule.I3, EntryKind.CHANGED, "The file defines an object with rdf:about. The output has rdf:ID", file.onlyDescribed(), null);
            }
            if (file.repeated > 0) {
                notes.add(Rule.I8, EntryKind.WARNING, "An object has more than one element in the file. The record for the way back can be incomplete",
                        file.repeated, null);
            }
            boolean noFile = kind == ModelKind.TPBD && target == CgmesVersion.V3_0;
            var headers = new HeaderRules(file, kind, target, dependencies, options, notes);
            var recorder = notes;
            Header header = noFile ? file.header : null;
            if (record != null) {
                // An unchanged model gets its original header. Thus the content must be known before the first byte.
                var content = new Hash();
                pass(recorder, content::add, null);
                recorder = Recorder.NONE;
                if (content.toString().equals(record.source().content()) && headers.sameDependencies()) {
                    header = new Header(record.source().model(), record.header());
                    notes.fact(Rule.H10, EntryKind.CHANGED, "The content and the dependencies are equal to the original file, thus the original header is in the output");
                }
            }
            if (header == null) {
                header = headers.header(headers.identifier(), names());
            }
            var content = new Hash();
            // The names decide the profiles. Thus the index of the output needs a header with the profiles.
            var index = new FileIndex.Builder(file.name(), header);
            if (noFile) {
                pass(recorder, content::add, index);
            } else {
                var writer = new ModelWriter(out, target, prefixes(header));
                writer.header(header);
                pass(recorder, object -> {
                    content.add(object);
                    try {
                        writer.object(object);
                    } catch (IOException e) {
                        throw new java.io.UncheckedIOException(e);
                    }
                }, index);
                writer.end();
            }
            if (noFile) {
                notes.fact(Rule.H6, EntryKind.CHANGED, "Version 3.0 has no TPBD. Its nodes are in TP, and the record contains the complete file");
            }
            if (file.version != target && !pairs.isEmpty()) {
                notes.add(Rule.I2, EntryKind.CHANGED, target == CgmesVersion.V3_0 ? "An identifier that is not a UUID got one"
                        : "An identifier is different, or it is not a UUID", pairs.size(), null);
            }
            var original = new Hash();
            var restore = kind == file.kind && file.version != target ? wayBack(index, original) : List.<ConversionRecord.Restore>of();
            var used = dependencies.files().stream().filter(other -> other != file)
                    .map(other -> new ConversionRecord.Model(other.kind, other.model(), other.checksum, null)).toList();
            return new ConversionRecord(file.name(), kind, file.version.toString(), target.toString(), options.text(), Rule.VERSION,
                    new ConversionRecord.Model(file.kind, file.model(), file.checksum, kind == file.kind && file.version != target ? original.toString() : null),
                    noFile ? null : new ConversionRecord.Model(kind, header.id(), null, content.toString()),
                    used, file.header.properties(), notes.entries(), java.util.Collections.unmodifiableMap(pairs), restore);
        }

        /** @return the prefixes of all namespaces that the output can contain. Some objects and values come from other files or from the record */
        private Map<String, String> prefixes(Header header) {
            var result = new java.util.TreeMap<>(file.prefixes);
            var names = new java.util.TreeSet<String>();
            header.properties().forEach(property -> names.add(property.name()));
            for (var other : kind.isAddition() ? List.<FileIndex>of() : dependencies.files()) {
                if (other.kind != ModelKind.SSH && other.kind != ModelKind.EQ) {
                    other.names.stream().filter(name -> name.startsWith("{")).forEach(name -> {
                        var namespace = name.substring(1, name.indexOf('}'));
                        result.putIfAbsent(namespace, other.prefixes.getOrDefault(namespace, ""));
                    });
                }
            }
            if (record != null) {
                for (var entry : record.restore()) {
                    entry.original().forEach(property -> names.add(property.name()));
                    if (entry.type() != null) {
                        names.add(entry.type());
                    }
                }
            }
            names.stream().filter(name -> name.startsWith("{")).forEach(name -> result.putIfAbsent(name.substring(1, name.indexOf('}')), ""));
            return result;
        }

        /** Without the nodes that the converter removes, a bus-branch grid has no data of the profile Operation. */
        private java.util.Set<String> names() {
            if (target == CgmesVersion.V3_0 || kind != ModelKind.EQ) {
                return file.names;
            }
            var names = new java.util.HashSet<>(file.names);
            boolean busBranch = file.connectivityNodes.stream().allMatch(node -> dependencies.all(ModelKind.TP, null).stream()
                    .map(topology -> topology.nodeOf.get(node)).anyMatch(other -> other != null && node.equals(Identifiers.derived(Rule.T3, other))));
            if (busBranch) {
                names.removeAll(List.of("cim:ConnectivityNode", "cim:ConnectivityNode.ConnectivityNodeContainer", Rules.NODE));
            }
            return names;
        }

        /** Reads the source and applies all rules. */
        private void pass(Recorder recorder, Consumer<ModelObject> sink, FileIndex.Builder index) throws IOException {
            var restorer = record == null ? null : new Restorer(record, this::identifier, kind == ModelKind.TPBD, removedPoints(), changedStates(), recorder);
            apply(recorder, restorer, sink, index);
        }

        /** The rule H16: finds the equipment whose state is not the same as at the time of the record. */
        private java.util.Set<String> changedStates() throws IOException {
            if (changedStates == null) {
                var groups = kind == ModelKind.SSH ? new StateGroups(record, dependencies.all(ModelKind.EQ, null), this::identifier) : null;
                if (groups == null || groups.isEmpty()) {
                    changedStates = java.util.Set.of();
                } else {
                    apply(Recorder.NONE, null, groups::compare, null);
                    changedStates = groups.changedObjects();
                }
            }
            return changedStates;
        }

        private void apply(Recorder recorder, Restorer restorer, Consumer<ModelObject> sink, FileIndex.Builder index) throws IOException {
            UnaryOperator<String> identifiers = this::identifier;
            var rules = rules(file, target, dependencies, recorder, false, restorer);
            rules.identifiers = identifiers;
            rules.start();
            Consumer<ModelObject> mapper = object -> {
                if (index != null) {
                    index.object(object);
                }
                var result = map(object, rules);
                if (restorer == null) {
                    sink.accept(result);
                } else {
                    restorer.object(result, sink);
                }
            };
            read(object -> rules.object(object, mapper));
            rules.end(mapper);
            if (restorer != null) {
                restorer.end(sink);
            }
        }

        /** @return the objects of the original TPBD whose boundary point is no longer in the EQBD */
        private java.util.Set<String> removedPoints() {
            var removed = new java.util.HashSet<String>();
            if (kind == ModelKind.TPBD) {
                var present = new java.util.HashSet<String>();
                file.boundaryNodes.keySet().forEach(id -> present.add(identifier(id)));
                for (var entry : record.restore()) {
                    if ("cim:ConnectivityNode".equals(entry.type()) && !present.contains(entry.object())) {
                        removed.add(entry.object());
                        entry.original().stream().filter(property -> property.name().equals(Rules.NODE_LINK)).forEach(property -> removed.add(property.value()));
                    }
                }
            }
            return removed;
        }

        private void read(Consumer<ModelObject> consumer) throws IOException {
            var defined = new java.util.HashSet<String>();
            try (var input = file.open()) {
                ModelReader.read(file.source, input, new ModelReader.Visitor() {
                    @Override
                    public void header(Header header) {
                        if (!header.id().equals(file.model())) {
                            throw new ConversionException(null, file.name(), "the file changed during the conversion");
                        }
                    }

                    @Override
                    public void object(ModelObject object) {
                        // The first element of an object that the file defines only with rdf:about.
                        boolean first = !object.defined && file.onlyDescribes(object.id)
                                && dependencies.files().stream().noneMatch(other -> other.kind != file.kind && other.defines(object.id)) && defined.add(object.id);
                        consumer.accept(first ? new ModelObject(object.type, object.id, true, object.properties) : object);
                    }
                });
            } catch (java.io.UncheckedIOException e) {
                throw e.getCause();
            }
        }

        /** The rules I1 and I2. A record of an earlier conversion gives the original identifiers. */
        private String identifier(String id) {
            if (Identifiers.isUuid(id)) {
                // Such an identifier stays, if no record has a different one. A large file must not fill the memory with them.
                var original = earlier.isEmpty() ? null : earlier.get(id.toLowerCase(java.util.Locale.ROOT));
                return original == null ? id : original;
            }
            var known = mapped.get(id);
            if (known == null) {
                known = earlier.isEmpty() ? null : earlier.get(id.toLowerCase(java.util.Locale.ROOT));
                known = known != null ? known : target == CgmesVersion.V3_0 && file.version != target ? Identifiers.forVersion3(id) : id;
                mapped.put(id, known);
            }
            return known;
        }

        private ModelObject map(ModelObject object, Rules rules) {
            var properties = new ArrayList<Property>(object.properties.size());
            for (var property : object.properties) {
                if (property.kind() == Property.Kind.OBJECT) {
                    var id = identifier(property.value());
                    if (isPair(id, property.value()) && !pairs.containsKey(id) && !rules.exists(property.value())) {
                        pairs.put(id, property.value());
                    }
                    property = id.equals(property.value()) ? property : property.withValue(id);
                }
                properties.add(property);
            }
            var id = identifier(object.id);
            if (object.defined && isPair(id, object.id)) {
                pairs.put(id, object.id);
            }
            return new ModelObject(object.type, id, object.defined, properties);
        }

        /** In version 2.4.15, an identifier that is not a UUID stays. Without the pair, the way back gives a different one. */
        private static boolean isPair(String id, String original) {
            return !id.equals(original) || !Identifiers.isUuid(id) && !Identifiers.isIri(id);
        }

        /** Converts the output back in the memory and keeps the differences. */
        private List<ConversionRecord.Restore> wayBack(FileIndex.Builder builder, Hash original) throws IOException {
            var result = new WayBack();
            var forward = rules(file, target, dependencies, Recorder.NONE, false, null);
            forward.start();
            Rules backward;
            if (kind == ModelKind.TPBD) {
                backward = null;
            } else {
                var files = new ArrayList<>(dependencies.files());
                // SSH is different in each hour. Thus the record of EQ must not depend on it.
                files.removeIf(other -> kind == ModelKind.EQ && other.kind == ModelKind.SSH);
                if (kind == ModelKind.TP && target == CgmesVersion.V2_4_15) {
                    files.addAll(boundaryTopologies());
                }
                backward = rules(FileIndex.of(builder, file, kind), file.version, new Dependencies(files, List.of(), Map.of()), Recorder.NONE, true, null);
                backward.start();
            }
            var back = new ArrayList<ModelObject>();
            Consumer<ModelObject> reverse = object -> {
                if (backward != null) {
                    backward.object(object, back::add);
                }
            };
            read(object -> {
                original.add(object);
                back.clear();
                forward.object(object.copy(), reverse);
                result.compare(object, back);
            });
            back.clear();
            forward.end(reverse);
            if (backward != null) {
                backward.end(back::add);
            }
            back.forEach(result::extra);
            var differences = result.result();
            var groups = new java.util.HashSet<String>();
            var equipment = dependencies.all(ModelKind.EQ, null);
            if (kind == ModelKind.SSH) {
                result.differentStates().forEach(id -> equipment.forEach(other -> groups.add(StateGroups.group(other, id))));
                groups.remove(null);
            }
            if (groups.isEmpty()) {
                return differences;
            }
            read(object -> {
                if (equipment.stream().anyMatch(other -> groups.contains(StateGroups.group(other, object.id)))) {
                    result.addState(object);
                }
            });
            return result.result();
        }

        /** The nodes that leave the TP. The rules for the way back expect them in a TPBD. */
        private List<FileIndex> boundaryTopologies() {
            var result = new ArrayList<FileIndex>();
            var files = new ArrayList<>(dependencies.files());
            files.remove(file);
            files.addFirst(file);
            for (var boundary : dependencies.all(ModelKind.EQBD, null)) {
                var builder = new FileIndex.Builder(boundary.name(), boundary.header);
                var rules = new BoundaryTopologyTo2(boundary, new Dependencies(files, List.of(), Map.of()), options, Recorder.NONE, null);
                rules.end(builder::object);
                result.add(FileIndex.of(builder, boundary, ModelKind.TPBD));
            }
            return result;
        }
    }

    /** The rule H6: the content of a TPBD goes into the TP files. */
    private static final class NoOutput extends Rules {
        NoOutput(FileIndex own, Dependencies dependencies, Options options, Recorder notes) {
            super(own, CgmesVersion.V3_0, dependencies, notes, false);
        }

        @Override
        void object(ModelObject object, Consumer<ModelObject> out) {
            // The record contains the object.
        }
    }
}
