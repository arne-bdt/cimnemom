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

/**
 * The values of one file that the conversion of other files needs. It has the same form for both versions, and it never
 * changes. Thus several conversions can use it at the same time, for example for all hours of a day.
 */
// [impl->dsn~conversion-files~1]
public final class FileIndex {
    /** @param unit the generating unit of a machine */
    record Equipment(String type, String container, String unit, boolean retained, boolean regulating) {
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

    record TransformerEnd(String terminal, String number, String ratedU) {
    }

    record Container(String type, String parent, String baseVoltage) {
    }

    /** @param target the target value, if the file is an SSH */
    record Control(String mode, String terminal, String target, String multiplier) {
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
    final Map<String, String> controlAreas;
    /** The base voltage of each line segment. */
    final Map<String, String> segmentVoltages;
    /** Voltage angle and magnitude of the energy sources. In version 3.0, they are in SSH. */
    final Map<String, List<Property>> sources;
    final Set<String> connectivityNodes;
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
        this.defined = Arrays.copyOf(builder.defined, builder.count);
        Arrays.sort(this.defined);
        this.repeated = builder.repeated();
        this.equipment = builder.equipment;
        this.terminals = builder.terminals;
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
        this.controlAreas = builder.controlAreas;
        this.segmentVoltages = builder.segmentVoltages;
        this.sources = builder.sources;
        this.connectivityNodes = builder.connectivityNodes;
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
            var parts = new TreeSet<String>();
            profiles.forEach(profile -> parts.add(profile.part()));
            return new FileIndex(builder, source, version, profiles.iterator().next().kind(), parts,
                    HexFormat.of().formatHex(digest.digest()), Map.copyOf(reader.prefixes).isEmpty() ? Map.of() : new TreeMap<>(reader.prefixes),
                    reader.corrected, reader.otherForms);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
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
        private long[] defined = new long[64];
        private int count;
        private long[] described = new long[64];
        private int describedCount;
        private final Map<String, Equipment> equipment = new LinkedHashMap<>();
        private final Map<String, Terminal> terminals = new LinkedHashMap<>();
        private final Map<String, Limit> limits = new LinkedHashMap<>();
        private final Map<String, LimitSet> limitSets = new LinkedHashMap<>();
        private final Map<String, String> limitKinds = new HashMap<>();
        private final Map<String, TransformerEnd> ends = new LinkedHashMap<>();
        private final Map<String, Container> containers = new HashMap<>();
        private final Map<String, String> baseVoltages = new LinkedHashMap<>();
        private final Map<String, Control> controls = new HashMap<>();
        private final Map<String, String> controlAreas = new HashMap<>();
        private final Map<String, String> segmentVoltages = new HashMap<>();
        private final Map<String, List<Property>> sources = new LinkedHashMap<>();
        private final Set<String> connectivityNodes = new HashSet<>();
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
            boundary = header.values(Header.PROFILE).stream().anyMatch(iri -> iri.contains("EquipmentBoundary"));
            // An unknown profile gives an error before the program reads a large file.
            ModelKind.of(header, file);
        }

        private int repeated() {
            var all = Arrays.copyOf(defined, count + describedCount);
            System.arraycopy(described, 0, all, count, describedCount);
            Arrays.sort(all);
            int result = 0;
            for (int i = 1; i < all.length; i++) {
                if (all[i] == all[i - 1]) {
                    result++;
                }
            }
            return result;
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
            if (object.defined) {
                if (count == defined.length) {
                    defined = Arrays.copyOf(defined, count * 2);
                }
                defined[count++] = Hash.of(object.id);
            } else {
                if (describedCount == described.length) {
                    described = Arrays.copyOf(described, describedCount * 2);
                }
                described[describedCount++] = Hash.of(object.id);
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

        private void limit(ModelObject object) {
            var type = object.type;
            if (object.defined || object.has("cim:OperationalLimit.OperationalLimitSet")) {
                var value = object.value(type + ".normalValue");
                limits.put(object.id, new Limit(type, value == null ? object.value(type + ".value") : value,
                        object.value("cim:OperationalLimit.OperationalLimitSet"), object.value("cim:OperationalLimit.OperationalLimitType")));
            } else if (object.has(type + ".value")) {
                limitValues.put(object.id, object.value(type + ".value"));
            }
        }

        private void terminal(ModelObject object) {
            var equipment = object.value("cim:Terminal.ConductingEquipment");
            for (var name : List.of("cim:DCTerminal.DCConductingEquipment", "cim:ACDCConverterDCTerminal.DCConductingEquipment")) {
                equipment = equipment == null ? object.value(name) : equipment;
            }
            if (equipment != null) {
                terminals.put(object.id, new Terminal(object.type, equipment, object.value("cim:Terminal.ConnectivityNode"),
                        object.value("cim:ACDCTerminal.sequenceNumber")));
            }
            if ("false".equals(object.value("cim:ACDCTerminal.connected"))) {
                disconnected.add(object.id);
            }
            var node = object.value("cim:Terminal.TopologicalNode");
            if (node != null) {
                terminalNodes.put(object.id, node);
            }
        }

        private void equipment(ModelObject object) {
            if (object.defined) {
                equipment.put(object.id, new Equipment(object.type, object.value("cim:Equipment.EquipmentContainer"),
                        object.value("cim:RotatingMachine.GeneratingUnit"), !"false".equals(object.value("cim:Switch.retained")),
                        object.isTrue("cim:EquivalentInjection.regulationCapability")));
            }
            if (object.type.equals("cim:ACLineSegment") && object.has("cim:ConductingEquipment.BaseVoltage")) {
                segmentVoltages.put(object.id, object.value("cim:ConductingEquipment.BaseVoltage"));
            }
            if ("false".equals(object.value("cim:Equipment.inService"))) {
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

        private void other(ModelObject object) {
            switch (object.type) {
                case "cim:OperationalLimitSet" -> limitSets.put(object.id, new LimitSet(object.value("cim:OperationalLimitSet.Equipment"),
                        object.value("cim:OperationalLimitSet.Terminal")));
                case "cim:OperationalLimitType" -> {
                    var kind = object.value("eu:OperationalLimitType.kind");
                    kind = kind == null ? object.value("eu:OperationalLimitType.limitType") : kind;
                    if (kind != null) {
                        limitKinds.put(object.id, kind.substring(kind.lastIndexOf('.') + 1));
                    }
                }
                case "cim:PowerTransformerEnd" -> ends.put(object.id, new TransformerEnd(object.value("cim:TransformerEnd.Terminal"),
                        object.value("cim:TransformerEnd.endNumber"), object.value("cim:PowerTransformerEnd.ratedU")));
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
                case "cim:ControlArea" -> controlAreas.put(object.id, object.value("cim:IdentifiedObject.name"));
                case "cim:ConnectivityNode" -> {
                    if (boundary) {
                        boundaryNodes.put(object.id, object.copy());
                    } else if (object.defined) {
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
