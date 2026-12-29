package io.github.arnebdt.cimnemom.converter;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.LongStream;

/**
 * The values of one file that the conversion of other files needs. It has the same form for both versions, and it never
 * changes. Thus several conversions can use it at the same time, for example for all hours of a day.
 */
// [impl->dsn~conversion-files~2]
public final class FileIndex {
    /** @param unit the generating unit of a machine */
    record Equipment(String type, String container, String unit, String retained, String regulation, String normalOpen) {
        boolean retains() {
            return !ModelObject.isFalse(retained);
        }

        boolean regulating() {
            return Boolean.TRUE.equals(ModelObject.truth(regulation));
        }

        boolean isSwitch() {
            return Items.isA(type, "cim:Switch");
        }
    }

    record Terminal(String type, String equipment, String node, String number) {
    }

    /** @param value the value in EQ */
    record Limit(String type, String value, String set, String limitType) {
    }

    record LimitSet(String equipment, String terminal) {
    }

    /** @param setPoint the voltage in kV that only version 2.4.15 uses (rule R6) */
    record Compensator(String control, String setPoint) {
    }

    record TransformerEnd(String terminal, String number, String ratedU, String x) {
    }

    record Container(String type, String parent, String baseVoltage) {
    }

    /** @param target the target value, if the file is an SSH */
    record Control(String mode, String terminal, String target, String multiplier) {
    }

    private static final Pattern OTHER_VERSION = Pattern.compile(
            "\\{http://(iec\\.ch/TC57/(\\d{4}/CIM-schema-cim\\d+|CIM\\d+(-European)?)|entsoe\\.eu/CIM/SchemaExtension/[\\d/]+)#}");

    /** A list of hash values that needs only eight bytes for each object. */
    private static final class Hashes {
        private long[] values = new long[64];
        private int size;

        void add(long value) {
            if (size == values.length) {
                values = Arrays.copyOf(values, size * 2);
            }
            values[size++] = value;
        }

        /** @return each value one time, in ascending order */
        long[] sorted() {
            // Without a stream, because distinct() makes an object for each number.
            var result = Arrays.copyOf(values, size);
            Arrays.sort(result);
            int count = 0;
            for (long value : result) {
                if (count == 0 || result[count - 1] != value) {
                    result[count++] = value;
                }
            }
            return count == size ? result : Arrays.copyOf(result, count);
        }
    }

    final Source source;
    final CgmesVersion version;
    final ModelKind kind;
    final Header header;
    final String checksum;
    final Set<String> profileParts;
    final Map<String, String> prefixes;
    final Map<String, Integer> corrected;
    final int otherForms;
    /** The names of all classes and properties in the file, and of all enumeration values. */
    final Set<String> names;
    /** The hash values of the identifiers that the file defines, in ascending order. */
    private final long[] defined;
    /** The objects that the file defines, but only with rdf:about (rule I3). */
    private final long[] onlyDescribed;
    /** The objects of SSH and TP that a different file defines. */
    private final long[] described;

    /** The locations with one or more points. Only for GL. */
    private final long[] located;

    // EQ
    final Map<String, Equipment> equipment;
    final Map<String, Terminal> terminals;
    final Map<String, List<String>> terminalsOf;
    final Map<String, List<String>> machinesOf;
    final Map<String, Limit> limits;
    final Map<String, LimitSet> limitSets;
    final Map<String, String> limitKinds;
    final Map<String, TransformerEnd> ends;
    /** The number of the transformer end for each of its terminals. */
    final Map<String, String> endNumbers;
    final Map<String, Container> containers;
    final Map<String, String> baseVoltages;
    final Map<String, Control> controls;
    final Map<String, Compensator> compensators;
    final Map<String, String> controlAreas;
    /** The base voltage of each line segment. */
    final Map<String, String> segmentVoltages;
    /** Voltage angle and magnitude of the energy sources. In version 3.0, they are in SSH. */
    final Map<String, List<Property>> sources;
    final Set<String> connectivityNodes;
    /** The objects of EQ or EQBD whose class or fuel exists only in the version of the file. */
    final Set<String> oneVersion;
    /** The number of elements for an object that already has an element in the file. */
    final int repeated;
    // EQBD
    final Map<String, ModelObject> boundaryNodes;
    /** The objects of the class BoundaryPoint, for each connectivity node. */
    final Map<String, ModelObject> boundaryPoints;
    final Map<String, ModelObject> boundaryContainers;
    // TP and TPBD
    final Map<String, String> terminalNodes;
    final Map<String, String> nodeOf;
    final Map<String, ModelObject> topologicalNodes;
    // SSH
    final Set<String> disconnected;
    final Set<String> outOfService;
    final Map<String, String> powers;
    final Map<String, String> limitValues;
    final Map<String, String> open;

    private FileIndex(Builder builder, Source source, CgmesVersion version, ModelKind kind, Set<String> parts, String checksum,
            Map<String, String> prefixes, Map<String, Integer> corrected, int otherForms) {
        this.source = source;
        this.version = version;
        this.kind = kind;
        this.header = builder.header;
        this.profileParts = parts;
        this.checksum = checksum;
        this.prefixes = prefixes;
        this.corrected = corrected;
        this.otherForms = otherForms;
        this.names = builder.names;
        var definitions = builder.defined.sorted();
        this.onlyDescribed = Arrays.stream(builder.definitions.sorted()).filter(hash -> Arrays.binarySearch(definitions, hash) < 0).toArray();
        this.defined = onlyDescribed.length == 0 ? definitions
                : LongStream.concat(Arrays.stream(definitions), Arrays.stream(onlyDescribed)).sorted().toArray();
        var describedObjects = builder.described.sorted();
        this.described = kind == ModelKind.SSH || kind == ModelKind.TP
                ? Arrays.stream(describedObjects).filter(hash -> Arrays.binarySearch(defined, hash) < 0).toArray() : new long[0];
        int both = (int) Arrays.stream(describedObjects).filter(hash -> Arrays.binarySearch(definitions, hash) >= 0).count();
        this.repeated = builder.defined.size + builder.described.size - (definitions.length + describedObjects.length - both);
        this.located = builder.located.sorted();
        this.equipment = builder.equipment;
        this.terminals = builder.terminals;
        terminals.values().removeIf(terminal -> terminal.equipment() == null);
        this.terminalsOf = new HashMap<>();
        terminals.forEach((id, terminal) -> {
            if (terminal.equipment() != null) {
                terminalsOf.computeIfAbsent(terminal.equipment(), key -> new ArrayList<>(2)).add(id);
            }
        });
        this.machinesOf = new HashMap<>();
        equipment.forEach((id, item) -> {
            if (item.unit() != null) {
                machinesOf.computeIfAbsent(item.unit(), key -> new ArrayList<>(2)).add(id);
            }
        });
        this.limits = builder.limits;
        this.limitSets = builder.limitSets;
        this.limitKinds = builder.limitKinds;
        this.ends = builder.ends;
        this.endNumbers = new HashMap<>();
        ends.values().forEach(end -> endNumbers.put(end.terminal(), end.number()));
        this.containers = builder.containers;
        this.baseVoltages = builder.baseVoltages;
        this.controls = builder.controls;
        this.compensators = builder.compensators;
        this.controlAreas = builder.controlAreas;
        this.segmentVoltages = builder.segmentVoltages;
        this.sources = builder.sources;
        this.connectivityNodes = builder.connectivityNodes;
        this.oneVersion = builder.oneVersion;
        this.boundaryNodes = builder.boundaryNodes;
        this.boundaryPoints = builder.boundaryPoints;
        this.boundaryContainers = builder.boundaryContainers;
        this.terminalNodes = builder.terminalNodes;
        this.nodeOf = builder.nodeOf;
        this.topologicalNodes = builder.topologicalNodes;
        this.disconnected = builder.disconnected;
        this.outOfService = builder.outOfService;
        this.powers = builder.powers;
        this.limitValues = builder.limitValues;
        this.open = builder.open;
    }

    /** Reads the complete file one time. A damaged or unknown file gives an error here, before a conversion writes data. */
    static FileIndex read(Source source) throws IOException {
        try (var input = source.open()) {
            var digest = MessageDigest.getInstance("SHA-256");
            // The parser closes its stream, but the checksum needs all bytes.
            var stream = new DigestInputStream(input, digest) {
                @Override
                public void close() {
                    // The caller closes the input.
                }
            };
            var builder = new Builder(source.name());
            var reader = ModelReader.read(source, stream, builder);
            stream.transferTo(OutputStream.nullOutputStream());
            var profiles = ModelKind.of(builder.header, source.name());
            var version = profiles.iterator().next().version();
            if (reader.versions.contains(version.other())) {
                throw new ConversionException(Rule.H9, source.name(),
                        "the profile is from version " + version + ", but the data uses the namespace of version " + version.other());
            }
            version(builder.names, version, source.name());
            var parts = new TreeSet<String>();
            profiles.forEach(profile -> parts.add(profile.part()));
            return new FileIndex(builder, source, version, profiles.iterator().next().kind(), parts,
                    HexFormat.of().formatHex(digest.digest()), Map.copyOf(reader.prefixes).isEmpty() ? Map.of() : new TreeMap<>(reader.prefixes),
                    reader.corrected, reader.otherForms);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Data of a different version of CIM would otherwise be unknown data, and the output would be almost empty. */
    private static void version(Set<String> names, CgmesVersion version, String file) {
        for (var name : names) {
            if (name.startsWith("{") && OTHER_VERSION.matcher(name).lookingAt()) {
                throw new ConversionException(Rule.H9, file, "the profile is from version " + version + ", but the data uses the namespace "
                        + name.substring(1, name.indexOf('}')));
            }
        }
    }

    /** Makes the index of an output that nobody wrote into a file. */
    static FileIndex of(Builder builder, FileIndex origin, ModelKind kind) {
        return new FileIndex(builder, origin.source, origin.version.other(), kind, origin.profileParts, "", origin.prefixes, Map.of(), 0);
    }

    /** @return true if the file defines an object with this identifier */
    boolean defines(String id) {
        return Arrays.binarySearch(defined, Hash.of(id)) >= 0;
    }

    /** @return true if the file defines the object, but does not contain it with rdf:ID */
    boolean onlyDescribes(String id) {
        return onlyDescribed.length > 0 && Arrays.binarySearch(onlyDescribed, Hash.of(id)) >= 0;
    }

    /** @return true if a point of a GL belongs to the location */
    boolean hasPoint(String location) {
        return Arrays.binarySearch(located, Hash.of(location)) >= 0;
    }

    int onlyDescribed() {
        return onlyDescribed.length;
    }

    boolean describesObjects() {
        return described.length > 0;
    }

    /** @return true if one or more objects that the other file describes are in this file */
    boolean definesObjectOf(FileIndex other) {
        return Arrays.stream(other.described).anyMatch(hash -> Arrays.binarySearch(defined, hash) >= 0);
    }

    public String name() {
        return source.name();
    }

    public CgmesVersion version() {
        return version;
    }

    public ModelKind kind() {
        return kind;
    }

    /** @return the identifier of the model, without urn:uuid: */
    public String model() {
        return header.id();
    }

    public String authority() {
        return header.value(Header.AUTHORITY);
    }

    public String scenarioTime() {
        return header.value(Header.SCENARIO_TIME);
    }

    /** @return the scenario time in one form, so that two files are comparable */
    String time() {
        return HeaderRules.comparable(scenarioTime());
    }

    /** @return the identifiers of the models that this model names in Model.DependentOn */
    public List<String> dependentOn() {
        return header.values(Header.DEPENDENT_ON);
    }

    InputStream open() throws IOException {
        return source.open();
    }

    /** Collects the values while a program reads or writes the objects. */
    static final class Builder implements ModelReader.Visitor {
        private final String file;
        private Header header;
        private final Set<String> names = new HashSet<>();
        /** The objects with rdf:ID, all objects with rdf:about, and those of them that this kind of file defines. */
        private final Hashes defined = new Hashes();
        private final Hashes described = new Hashes();
        private final Hashes definitions = new Hashes();
        private final Hashes located = new Hashes();
        private final Map<String, Equipment> equipment = new LinkedHashMap<>();
        private final Map<String, Terminal> terminals = new LinkedHashMap<>();
        private final Map<String, Limit> limits = new LinkedHashMap<>();
        private final Map<String, LimitSet> limitSets = new LinkedHashMap<>();
        private final Map<String, String> limitKinds = new HashMap<>();
        private final Map<String, TransformerEnd> ends = new LinkedHashMap<>();
        private final Map<String, Container> containers = new HashMap<>();
        private final Map<String, String> baseVoltages = new LinkedHashMap<>();
        private final Map<String, Control> controls = new HashMap<>();
        private final Map<String, Compensator> compensators = new LinkedHashMap<>();
        private final Map<String, String> controlAreas = new HashMap<>();
        private final Map<String, String> segmentVoltages = new HashMap<>();
        private final Map<String, List<Property>> sources = new LinkedHashMap<>();
        private final Set<String> connectivityNodes = new HashSet<>();
        private final Set<String> oneVersion = new HashSet<>();
        private final Map<String, ModelObject> boundaryNodes = new LinkedHashMap<>();
        private final Map<String, ModelObject> boundaryPoints = new LinkedHashMap<>();
        private final Map<String, ModelObject> boundaryContainers = new LinkedHashMap<>();
        private final Map<String, String> terminalNodes = new LinkedHashMap<>();
        private final Map<String, String> nodeOf = new LinkedHashMap<>();
        private final Map<String, ModelObject> topologicalNodes = new LinkedHashMap<>();
        private final Set<String> disconnected = new HashSet<>();
        private final Set<String> outOfService = new HashSet<>();
        private final Map<String, String> powers = new HashMap<>();
        private final Map<String, String> limitValues = new LinkedHashMap<>();
        private final Map<String, String> open = new HashMap<>();
        private boolean boundary;
        /** true for EQ and EQBD. They define all their objects. */
        private boolean equipmentFile;
        private ModelKind kind;
        private CgmesVersion version;

        Builder(String file) {
            this.file = file;
        }

        Builder(String file, Header header) {
            this.file = file;
            header(header);
        }

        @Override
        public void header(Header header) {
            this.header = header;
            // An unknown profile gives an error before the program reads a large file.
            var profile = ModelKind.of(header, file).iterator().next();
            kind = profile.kind();
            version = profile.version();
            boundary = kind == ModelKind.EQBD;
            equipmentFile = boundary || kind == ModelKind.EQ;
        }

        @Override
        public void object(ModelObject object) {
            var type = object.type;
            names.add(type);
            for (var property : object.properties) {
                names.add(property.name());
                if (property.kind() == Property.Kind.NAME) {
                    names.add(property.value());
                }
            }
            long hash = Hash.of(object.id);
            if (object.defined) {
                defined.add(hash);
            } else {
                described.add(hash);
                if (equipmentFile || isAddition(type) || type.equals("cim:TopologicalNode") || type.equals("cim:DCTopologicalNode")) {
                    definitions.add(hash);
                }
            }
            if (equipmentFile && (EquipmentTo2.isRemoved(type, version)
                    || version == CgmesVersion.V3_0 && type.equals("cim:FossilFuel") && EquipmentTo2.isUnknownFuel(object))) {
                oneVersion.add(object.id);
            }
            if (Items.isA(type, "cim:OperationalLimit")) {
                limit(object);
            } else if (Items.isA(type, "cim:ACDCTerminal")) {
                terminal(object);
            } else if (Items.isA(type, "cim:Equipment")) {
                equipment(object);
            } else {
                other(object);
            }
        }

        /** SV and similar files define all objects of their profile. But SV describes the converters of direct current. */
        private boolean isAddition(String type) {
            var item = kind.isAddition() ? Items.type(type) : null;
            return item != null && item.in(version).contains(kind.name()) && !Items.isA(type, "cim:Equipment");
        }

        private void limit(ModelObject object) {
            var type = object.type;
            if (equipmentFile || object.defined || object.has("cim:OperationalLimit.OperationalLimitSet")) {
                var value = object.value(type + ".normalValue");
                limits.merge(object.id, new Limit(type, value == null ? object.value(type + ".value") : value,
                        object.value("cim:OperationalLimit.OperationalLimitSet"), object.value("cim:OperationalLimit.OperationalLimitType")),
                        (one, two) -> new Limit(one.type(), either(one.value(), two.value()), either(one.set(), two.set()),
                                either(one.limitType(), two.limitType())));
            } else if (object.has(type + ".value")) {
                limitValues.put(object.id, object.value(type + ".value"));
            }
        }

        private void terminal(ModelObject object) {
            var equipment = object.value("cim:Terminal.ConductingEquipment");
            for (var name : List.of("cim:DCTerminal.DCConductingEquipment", "cim:ACDCConverterDCTerminal.DCConductingEquipment")) {
                equipment = equipment == null ? object.value(name) : equipment;
            }
            if (equipmentFile || equipment != null) {
                terminals.merge(object.id, new Terminal(object.type, equipment, object.value("cim:Terminal.ConnectivityNode"),
                        object.value("cim:ACDCTerminal.sequenceNumber")), (one, two) -> new Terminal(one.type(), either(one.equipment(), two.equipment()),
                        either(one.node(), two.node()), either(one.number(), two.number())));
            }
            if (object.isFalseValue(Rules.CONNECTED)) {
                disconnected.add(object.id);
            }
            var node = object.value("cim:Terminal.TopologicalNode");
            if (node != null) {
                terminalNodes.put(object.id, node);
            }
        }

        private void equipment(ModelObject object) {
            if (equipmentFile) {
                equipment.merge(object.id, new Equipment(object.type, object.value("cim:Equipment.EquipmentContainer"),
                        object.value("cim:RotatingMachine.GeneratingUnit"), object.value("cim:Switch.retained"),
                        object.value("cim:EquivalentInjection.regulationCapability"), object.value("cim:Switch.normalOpen")),
                        (one, two) -> new Equipment(one.type(), either(one.container(), two.container()), either(one.unit(), two.unit()),
                                either(one.retained(), two.retained()), either(one.regulation(), two.regulation()), either(one.normalOpen(), two.normalOpen())));
                if (object.type.equals("cim:StaticVarCompensator")) {
                    compensators.merge(object.id, new Compensator(object.value("cim:RegulatingCondEq.RegulatingControl"),
                            object.value("cim:StaticVarCompensator.voltageSetPoint")),
                            (one, two) -> new Compensator(either(one.control(), two.control()), either(one.setPoint(), two.setPoint())));
                }
            }
            if (object.type.equals("cim:ACLineSegment") && object.has("cim:ConductingEquipment.BaseVoltage")) {
                segmentVoltages.put(object.id, object.value("cim:ConductingEquipment.BaseVoltage"));
            }
            if (object.isFalseValue(Rules.IN_SERVICE)) {
                outOfService.add(object.id);
            }
            var power = object.value("cim:RotatingMachine.p");
            if (power != null) {
                powers.put(object.id, power);
            }
            var state = object.value("cim:Switch.open");
            if (state != null) {
                open.put(object.id, state);
            }
            if (object.type.equals("cim:EnergySource")) {
                var values = object.properties.stream().filter(property -> Rules.SOURCE.contains(property.name())).toList();
                if (!values.isEmpty()) {
                    sources.put(object.id, values);
                }
            }
        }

        private static String either(String one, String two) {
            return one == null ? two : one;
        }

        private void other(ModelObject object) {
            switch (object.type) {
                case "cim:OperationalLimitSet" -> limitSets.merge(object.id, new LimitSet(object.value("cim:OperationalLimitSet.Equipment"),
                        object.value("cim:OperationalLimitSet.Terminal")),
                        (one, two) -> new LimitSet(either(one.equipment(), two.equipment()), either(one.terminal(), two.terminal())));
                case "cim:OperationalLimitType" -> {
                    var kind = object.value("eu:OperationalLimitType.kind");
                    kind = kind == null ? object.value("eu:OperationalLimitType.limitType") : kind;
                    if (kind != null) {
                        limitKinds.put(object.id, kind.substring(kind.lastIndexOf('.') + 1));
                    }
                }
                case "cim:PowerTransformerEnd" -> ends.put(object.id, new TransformerEnd(object.value("cim:TransformerEnd.Terminal"),
                        object.value("cim:TransformerEnd.endNumber"), object.value("cim:PowerTransformerEnd.ratedU"),
                        object.value("cim:PowerTransformerEnd.x")));
                case "cim:VoltageLevel", "cim:Bay", "cim:Substation" -> {
                    containers.put(object.id, new Container(object.type, switch (object.type) {
                        case "cim:Bay" -> object.value("cim:Bay.VoltageLevel");
                        case "cim:VoltageLevel" -> object.value("cim:VoltageLevel.Substation");
                        default -> null;
                    }, object.value("cim:VoltageLevel.BaseVoltage")));
                    if (boundary) {
                        boundaryContainers.put(object.id, object.copy());
                    }
                }
                case "cim:BaseVoltage" -> baseVoltages.put(object.id, object.value("cim:BaseVoltage.nominalVoltage"));
                case "cim:RegulatingControl", "cim:TapChangerControl" -> controls.put(object.id, new Control(
                        object.value("cim:RegulatingControl.mode"), object.value("cim:RegulatingControl.Terminal"),
                        object.value("cim:RegulatingControl.targetValue"),
                        object.value("cim:RegulatingControl.targetValueUnitMultiplier")));
                case "cim:PositionPoint" -> {
                    if (object.has("cim:PositionPoint.Location")) {
                        located.add(Hash.of(object.value("cim:PositionPoint.Location")));
                    }
                }
                case "cim:ControlArea" -> controlAreas.put(object.id, object.value("cim:IdentifiedObject.name"));
                case "cim:ConnectivityNode" -> {
                    if (boundary) {
                        boundaryNodes.put(object.id, object.copy());
                    } else if (equipmentFile) {
                        connectivityNodes.add(object.id);
                    }
                    var node = object.value("cim:ConnectivityNode.TopologicalNode");
                    if (node != null) {
                        nodeOf.put(object.id, node);
                    }
                }
                case "eu:BoundaryPoint" -> {
                    if (object.has("eu:BoundaryPoint.ConnectivityNode")) {
                        boundaryPoints.put(object.value("eu:BoundaryPoint.ConnectivityNode"), object.copy());
                    }
                }
                case "cim:TopologicalNode" -> topologicalNodes.put(object.id, object.copy());
                default -> {
                    // No other file needs the values of this object.
                }
            }
        }
    }
}
