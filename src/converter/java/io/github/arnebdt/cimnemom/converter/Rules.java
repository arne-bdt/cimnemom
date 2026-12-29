package io.github.arnebdt.cimnemom.converter;

import java.math.BigDecimal;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;

/**
 * The rules for one kind of file in one direction. Each object is for one conversion and one thread.
 * The mechanical rules are here, and the subclasses contain the other ones. The table items.tsv tells the rule of each name.
 */
// [impl->dsn~conversion-rules~1]
abstract class Rules {
    static final String NAME = "cim:IdentifiedObject.name";
    static final String MRID = "cim:IdentifiedObject.mRID";
    static final String DESCRIPTION = "cim:IdentifiedObject.description";
    static final String SHORT_NAME = "eu:IdentifiedObject.shortName";
    static final String EIC = "eu:IdentifiedObject.energyIdentCodeEic";
    static final String CONTAINER = "cim:Equipment.EquipmentContainer";
    static final String NODE = "cim:Terminal.ConnectivityNode";
    static final String TOPOLOGICAL_NODE = "cim:Terminal.TopologicalNode";
    static final String NODE_LINK = "cim:ConnectivityNode.TopologicalNode";
    static final String CONNECTED = "cim:ACDCTerminal.connected";
    static final String IN_SERVICE = "cim:Equipment.inService";
    static final String OPEN = "cim:Switch.open";
    static final String LOCKED = "cim:Switch.locked";
    /** The values that together tell the state of one piece of equipment (rules E1 to E5). */
    static final Set<String> STATE = Set.of(CONNECTED, IN_SERVICE, OPEN, LOCKED);
    /** The six names of the two ends of a boundary point (rule B1). */
    static final List<String> END_VALUES = List.of("fromEndIsoCode", "fromEndName", "fromEndNameTso", "toEndIsoCode", "toEndName", "toEndNameTso");
    /** The values of an energy source that are in EQ or in SSH (rule P3). A list, because a set has a different sequence in each start of Java. */
    static final List<String> SOURCE = List.of("cim:EnergySource.voltageAngle", "cim:EnergySource.voltageMagnitude");

    final FileIndex own;
    final CgmesVersion target;
    final Recorder notes;
    /** true for the calculation of the way back. It then writes no value that needs other files, and it gives no error. */
    final boolean check;
    /** The identifiers of the output. The rules themselves always use the identifiers of the source. */
    UnaryOperator<String> identifiers = UnaryOperator.identity();
    /** The records of earlier conversions. */
    final List<ConversionRecord> records;
    final List<FileIndex> equipmentFiles;
    final List<FileIndex> stateFiles;
    final List<FileIndex> topologyFiles;
    final List<FileIndex> boundaryFiles;
    final List<FileIndex> boundaryTopologyFiles;
    private final Set<String> made = new HashSet<>();

    Rules(FileIndex own, CgmesVersion target, Dependencies dependencies, Recorder notes, boolean check) {
        this.own = own;
        this.target = target;
        this.notes = notes;
        this.check = check;
        this.records = dependencies.records();
        this.equipmentFiles = dependencies.all(ModelKind.EQ, own);
        this.stateFiles = dependencies.all(ModelKind.SSH, own);
        this.topologyFiles = dependencies.all(ModelKind.TP, own);
        this.boundaryFiles = dependencies.all(ModelKind.EQBD, own);
        this.boundaryTopologyFiles = dependencies.all(ModelKind.TPBD, own);
    }

    /** Examines the indexes before the first object. All errors that stop a conversion come from here. */
    void start() {
    }

    abstract void object(ModelObject object, Consumer<ModelObject> out);

    /** Writes the new objects that belong to no object of the source. */
    void end(Consumer<ModelObject> out) {
    }

    ConversionException error(Rule rule, String message) {
        return new ConversionException(rule, own.name(), message);
    }

    /** The rule H15: SSH and TP have a meaning only with their EQ. */
    final void needEquipment() {
        if (equipmentFiles.isEmpty()) {
            throw error(Rule.H15, "the conversion of " + own.kind + " to version " + target + " needs EQ");
        }
        if (!check && own.describesObjects() && java.util.stream.Stream.of(equipmentFiles, boundaryFiles, boundaryTopologyFiles).flatMap(List::stream)
                .noneMatch(file -> file.definesObjectOf(own))) {
            throw error(Rule.H15, "the given EQ contains no object of this file. It is probably from a different grid");
        }
    }

    /** Tells that the output contains an object that the source does not contain. */
    final String expect(String id) {
        made.add(id);
        return id;
    }

    /** @return a new object with an identifier from a different object */
    ModelObject create(String type, Rule rule, String origin) {
        return new ModelObject(type, expect(Identifiers.derived(rule, origin)), true);
    }

    /** Applies the rules for all classes and properties, and gives the object to the output. */
    final void finish(ModelObject object, Consumer<ModelObject> out) {
        if (!type(object)) {
            return;
        }
        for (int i = 0; i < object.properties.size(); i++) {
            var property = object.properties.get(i);
            if (!property(object, property)) {
                object.properties.remove(i--);
            } else {
                value(object, property);
            }
        }
        if (!check && !object.defined && (own.kind == ModelKind.SSH || own.kind == ModelKind.TP || own.kind == ModelKind.SV) && !exists(object.id)) {
            notes.item(Rule.I5, EntryKind.MISSING, own.kind + " describes an object that is not in the given files", object.id, null, object.type, object.type);
        }
        identifier(object);
        out.accept(object);
    }

    private boolean type(ModelObject object) {
        var item = Items.type(object.type);
        if (item == null) {
            if (object.type.startsWith("cim:") || object.type.startsWith("eu:")) {
                notes.fact(Rule.M1, EntryKind.UNKNOWN, "The class " + object.type + " is in no version. The converter copied it");
            } else {
                notes.fact(Rule.H3, EntryKind.UNKNOWN, "Object from a different namespace: " + object.type);
            }
            return true;
        }
        if (!item.existsIn(target)) {
            for (var property : object.properties) {
                notes.item(item.rule(), EntryKind.LOST, "The class " + object.type + " is not in version " + target,
                        object.id, property.name(), property.value(), null);
            }
            return false;
        }
        foreign(item);
        if (item.in(target).contains(Items.ABSTRACT)) {
            notes.fact(Rule.M6, EntryKind.UNKNOWN, "The class " + object.type + " permits no objects. The converter copied it");
        }
        if (item.rule() == Rule.D1) {
            notes.item(Rule.D1, EntryKind.UNSUPPORTED, "The rules for direct current are not complete: " + object.type, object.id, null, null, null);
        }
        return true;
    }

    private boolean property(ModelObject object, Property property) {
        var item = Items.property(property.name());
        if (item == null) {
            if (property.name().startsWith("cim:") || property.name().startsWith("eu:")) {
                notes.item(Rule.M1, EntryKind.UNKNOWN, "The property " + property.name() + " is in no version. The converter copied it",
                        object.id, property.name(), property.value(), property.value());
            } else {
                notes.fact(Rule.H3, EntryKind.UNKNOWN, "Statement from a different namespace: " + property.name());
            }
            return true;
        }
        if (!item.existsIn(target)) {
            notes.item(item.rule(), EntryKind.LOST, property.name() + " is not in version " + target, object.id, property.name(),
                    property.value(), null);
            return false;
        }
        foreign(item);
        return true;
    }

    /** Reports an item that belongs to a different profile. The other rules do not examine it. */
    private void foreign(Items.Item item) {
        var kind = own.kind.name();
        if (own.kind.isAddition() && !item.in24().contains(kind) && !item.in30().contains(kind)) {
            notes.fact(Rule.M1, EntryKind.UNKNOWN, item.name() + " is not a part of the profile " + kind + ". The converter copied it");
        }
    }

    private void value(ModelObject object, Property property) {
        if (property.kind() == Property.Kind.NAME) {
            var item = Items.value(property.value());
            if (item == null || !item.existsIn(target)) {
                notes.item(item == null ? Rule.U1 : item.rule(), item == null ? EntryKind.UNKNOWN : EntryKind.WARNING,
                        "The value " + property.value() + " is not in version " + target + ". The converter copied it", object.id,
                        property.name(), property.value(), property.value());
            }
        } else if (property.kind() == Property.Kind.OBJECT && !check && !exists(property.value())) {
            notes.fact(Rule.I5, EntryKind.MISSING, property.name() + " refers to an object that is not in the given files");
        } else if (property.kind() == Property.Kind.TEXT) {
            if (STATE.contains(property.name()) && ModelObject.truth(property.value()) == null) {
                notes.item(Rule.M9, EntryKind.WARNING, "The text is neither true nor false. The rules use it as a missing value", object.id, property.name(),
                        property.value(), property.value());
            }
            if (target == CgmesVersion.V2_4_15) {
                length(object, property);
            }
        }
    }

    /** Version 2.4.15 permits only short texts (rules M8 and B6). */
    private void length(ModelObject object, Property property) {
        int limit = switch (property.name()) {
            case NAME -> 32;
            case DESCRIPTION -> 256;
            case SHORT_NAME -> 12;
            case EIC -> 16;
            default -> property.name().startsWith("eu:") && property.name().contains("EndName") ? 32 : Integer.MAX_VALUE;
        };
        if (property.value().length() > limit) {
            notes.item(property.name().contains("EndName") ? Rule.B6 : Rule.M8, EntryKind.WARNING,
                    property.name() + " has more than " + limit + " characters", object.id, property.name(), property.value(), property.value());
        }
    }

    boolean exists(String id) {
        if (Identifiers.isIri(id) || own.defines(id) || made.contains(id)) {
            return true;
        }
        for (var files : List.of(equipmentFiles, boundaryFiles, topologyFiles, boundaryTopologyFiles)) {
            for (var file : files) {
                if (file.defines(id)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** The rule I4: only version 3.0 needs the mRID. */
    private void identifier(ModelObject object) {
        var old = object.value(MRID);
        if (target == CgmesVersion.V3_0) {
            // The SHACL rules of version 3.0 ask for the mRID in a description only for the class Equipment.
            if (!object.defined && !object.type.equals("cim:Equipment") || !Items.isIdentified(object.type, target)) {
                return;
            }
            var id = identifiers.apply(object.id);
            if (old == null) {
                notes.fact(Rule.I4, EntryKind.ASSUMED, "The mRID is equal to the identifier of the object");
            } else if (!same(old, object.id) && !same(old, id)) {
                notes.item(Rule.I4, EntryKind.CHANGED, "The mRID was not equal to the identifier of the object", object.id, MRID, old, id);
            }
            if (!id.equals(old)) {
                object.set(MRID, id);
            }
        } else if (old != null) {
            if (same(old, object.id) || same(old, Identifiers.forVersion3(object.id)) || same(old, identifiers.apply(object.id))) {
                object.remove(MRID);
            } else {
                notes.item(Rule.I4, EntryKind.WARNING, "The mRID is not equal to the identifier of the object", object.id, MRID, old, old);
            }
        }
    }

    private static boolean same(String mrid, String id) {
        return Identifiers.strip(mrid.strip()).equalsIgnoreCase(id);
    }

    // Values from the other files

    FileIndex.Equipment equipment(String id) {
        for (var file : equipmentFiles) {
            var equipment = file.equipment.get(id);
            if (equipment != null) {
                return equipment;
            }
        }
        return null;
    }

    FileIndex.Terminal terminal(String id) {
        for (var file : equipmentFiles) {
            var terminal = file.terminals.get(id);
            if (terminal != null) {
                return terminal;
            }
        }
        return null;
    }

    List<String> terminalsOf(String equipment) {
        for (var file : equipmentFiles) {
            var terminals = file.terminalsOf.get(equipment);
            if (terminals != null) {
                return terminals;
            }
        }
        return List.of();
    }

    List<String> machinesOf(String unit) {
        for (var file : equipmentFiles) {
            var machines = file.machinesOf.get(unit);
            if (machines != null) {
                return machines;
            }
        }
        return List.of();
    }

    FileIndex.Container container(String id) {
        if (id == null) {
            return null;
        }
        for (var files : List.of(equipmentFiles, boundaryFiles)) {
            for (var file : files) {
                var container = file.containers.get(id);
                if (container != null) {
                    return container;
                }
            }
        }
        return null;
    }

    /** @return the base voltage of a voltage level or of a bay, or null */
    String baseVoltage(String container) {
        var found = container(container);
        if (found != null && found.type().equals("cim:Bay")) {
            found = container(found.parent());
        }
        return found == null ? null : found.baseVoltage();
    }

    String nominalVoltage(String baseVoltage) {
        for (var files : List.of(equipmentFiles, boundaryFiles)) {
            for (var file : files) {
                var voltage = baseVoltage == null ? null : file.baseVoltages.get(baseVoltage);
                if (voltage != null) {
                    return voltage;
                }
            }
        }
        return null;
    }

    /** @return the identifiers of the connectivity nodes that are boundary points, in the sequence of the file */
    Set<String> boundaryNodes() {
        var nodes = new java.util.LinkedHashSet<String>();
        for (var file : boundaryFiles) {
            file.boundaryNodes.forEach((id, node) -> {
                if (file.version == CgmesVersion.V3_0 ? file.boundaryPoints.containsKey(id) : node.isTrue("eu:ConnectivityNode.boundaryPoint")) {
                    nodes.add(id);
                }
            });
        }
        // Only for the way back of a TP from version 2.4.15.
        boundaryTopologyFiles.forEach(file -> nodes.addAll(file.nodeOf.keySet()));
        return nodes;
    }

    /** @return the target of a voltage control in kV, or null */
    static String targetVoltage(FileIndex.Control control) {
        var value = control == null ? null : number(control.target());
        if (value == null) {
            return null;
        }
        var multiplier = control.multiplier();
        // Without a multiplier, the unit is volt.
        int power = switch (multiplier == null ? "none" : multiplier.substring(multiplier.lastIndexOf('.') + 1)) {
            case "k" -> 0;
            case "M" -> 3;
            case "G" -> 6;
            case "m" -> -6;
            default -> -3;
        };
        return plain(value.movePointRight(power));
    }

    static boolean isReactive(FileIndex.Control control) {
        return control != null && control.mode() != null && control.mode().endsWith(".reactivePower");
    }

    static String plain(BigDecimal value) {
        return value.signum() == 0 ? "0" : value.stripTrailingZeros().toPlainString();
    }

    static BigDecimal number(String text) {
        try {
            return text == null ? null : new BigDecimal(text.strip());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    static boolean isZero(String text) {
        var number = number(text);
        return number == null || number.signum() == 0;
    }

    static boolean isNegative(String text) {
        var number = number(text);
        return number != null && number.signum() < 0;
    }

    static boolean sameNumber(String one, String two) {
        var first = number(one);
        var second = number(two);
        return first == null || second == null ? java.util.Objects.equals(one, two) : first.compareTo(second) == 0;
    }
}
