package io.github.arnebdt.cimnemom.converter;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

/** The rules for the header, H4 to H14. */
// [impl->dsn~conversion-header~2]
final class HeaderRules {
    private static final Pattern TIME = Pattern.compile("(\\d{4}-\\d\\d-\\d\\dT\\d\\d:\\d\\d)(:\\d\\d(\\.\\d+)?)?(Z?)");
    private final FileIndex own;
    private final ModelKind kind;
    private final CgmesVersion target;
    private final Dependencies dependencies;
    private final Options options;
    private final Recorder notes;

    /** @param kind the kind of the output. It is only different from the source for a TPBD */
    HeaderRules(FileIndex own, ModelKind kind, CgmesVersion target, Dependencies dependencies, Options options, Recorder notes) {
        this.own = own;
        this.kind = kind;
        this.target = target;
        this.dependencies = dependencies;
        this.options = options;
        this.notes = notes;
    }

    /** @return the identifier of a model in version 3.0 if only the model itself decides its content */
    static String version3(String model, Options options) {
        return Identifiers.uuid("model 3.0 rules " + Rule.VERSION + " " + options.text() + " " + model);
    }

    /** @return the identifier of the TPBD for an EQBD of version 3.0 */
    static String boundaryTopology(String model) {
        return Identifiers.uuid("model 2.4.15 rules " + Rule.VERSION + " TPBD " + model);
    }

    /** @return the time in UTC with seconds, or null if the text is not a time. A time without a zone is in UTC */
    static String utc(String text) {
        var parts = TIME.matcher(text);
        if (parts.matches()) {
            return parts.group(1) + (parts.group(2) == null ? ":00" : parts.group(2)) + "Z";
        }
        try {
            return DateTimeFormatter.ISO_INSTANT.format(OffsetDateTime.parse(text));
        } catch (DateTimeException e) {
            return null;
        }
    }

    /** @return the same text for each form of one time */
    static String comparable(String text) {
        var utc = utc(text.strip());
        try {
            return utc == null ? text : Instant.parse(utc).toString();
        } catch (DateTimeException e) {
            return text;
        }
    }

    /** The rule H10: each value from a different file gives a different identifier. */
    String identifier() {
        var given = dependencies.models().get(own.model());
        if (given != null && kind == own.kind) {
            return given;
        }
        if (kind == ModelKind.TPBD) {
            return boundaryTopology(own.model());
        }
        var others = new TreeSet<String>();
        if (kind == ModelKind.EQ && (target == CgmesVersion.V2_4_15 || options.connectivityNodes())) {
            dependencies.all(target == CgmesVersion.V2_4_15 ? ModelKind.SSH : ModelKind.TP, null).forEach(file -> others.add(file.model()));
        }
        if (target == CgmesVersion.V3_0 && others.isEmpty()) {
            return version3(own.model(), options);
        }
        return Identifiers.uuid("model " + target + " rules " + Rule.VERSION + " " + options.text() + " " + own.model() + " with " + String.join(" ", others));
    }

    /** @return the identifier of a different model in the target version */
    private String reference(String model) {
        var given = dependencies.models().get(model);
        if (given != null) {
            return given;
        }
        for (var record : dependencies.records()) {
            if (record.target() != null && record.target().model().equals(model) && record.from().equals(target.toString())) {
                return record.source().model();
            }
        }
        return own.version == target ? model : target == CgmesVersion.V3_0 ? version3(model, options)
                : Identifiers.uuid("model 2.4.15 rules " + Rule.VERSION + " " + options.text() + " " + model + " with ");
    }

    Header header(String identifier, Set<String> names) {
        var properties = new ArrayList<Property>();
        boolean profiles = false;
        for (var property : own.header.properties()) {
            switch (property.name()) {
                case Header.PROFILE -> {
                    if (!profiles) {
                        profiles(names).forEach(iri -> properties.add(Property.text(Header.PROFILE, iri)));
                        profiles = true;
                    }
                }
                case Header.DEPENDENT_ON, Header.SUPERSEDES -> {
                    // They follow at the end.
                }
                case Header.CREATED, Header.SCENARIO_TIME -> properties.add(target == CgmesVersion.V3_0 ? time(property) : property);
                default -> properties.add(property);
            }
        }
        if (own.authority().isEmpty()) {
            notes.fact(Rule.H13, EntryKind.MISSING, "The header has no modeling authority set");
        }
        references().forEach(model -> properties.add(Property.object(Header.DEPENDENT_ON, model)));
        var superseded = new LinkedHashSet<String>();
        if (kind == own.kind) {
            own.header.values(Header.SUPERSEDES).forEach(model -> superseded.add(reference(model)));
            if (target == CgmesVersion.V2_4_15) {
                dependencies.records().stream().filter(record -> record.target() != null && record.target().model().equals(own.model()))
                        .forEach(record -> superseded.add(record.source().model()));
            }
        }
        superseded.remove(identifier);
        superseded.forEach(model -> properties.add(Property.object(Header.SUPERSEDES, model)));
        return new Header(identifier, properties);
    }

    /** The rules H4 to H7: the data decides which profiles of EQ the header names. */
    private List<String> profiles(Set<String> names) {
        var parts = new LinkedHashSet<String>();
        if (kind == ModelKind.EQ) {
            parts.add("EQ");
            var found = new TreeSet<String>();
            for (var name : names) {
                var item = Items.property(name) == null ? Items.type(name) : Items.property(name);
                if (item != null && !item.in(target).contains("EQ")) {
                    if (item.in(target).contains("SC")) {
                        found.add("SC");
                    } else if (item.in(target).contains("OP")) {
                        found.add("OP");
                    }
                }
            }
            parts.addAll(found);
            if (!own.profileParts.equals(parts)) {
                notes.item(Rule.H4, EntryKind.CHANGED, "The profiles in the header come from the data", own.model(), Header.PROFILE,
                        String.join(" ", own.profileParts), String.join(" ", parts));
            }
        } else {
            parts.add(kind.name());
            if (kind == ModelKind.EQBD && target == CgmesVersion.V2_4_15) {
                parts.add("EQBDOP");
            }
        }
        return parts.stream().map(part -> ModelKind.iri(target, part)).toList();
    }

    /** The rule H12: a time without a zone is in UTC. */
    private Property time(Property property) {
        var text = property.value().strip();
        var result = utc(text);
        if (result == null) {
            notes.item(Rule.H12, EntryKind.WARNING, "A time in the header is not correct", own.model(), property.name(), text, text);
            return property;
        }
        if (result.equals(text)) {
            return property;
        }
        notes.item(Rule.H12, EntryKind.ASSUMED, "A time in the header is in UTC", own.model(), property.name(), text, result);
        return property.withValue(result);
    }

    /** @return true if the header of a picture names the file, or if both have the same authority */
    private boolean belongsTo(FileIndex equipment) {
        return own.dependentOn().contains(equipment.model()) || !own.authority().isEmpty() && own.authority().equals(equipment.authority());
    }

    /** @return the kinds of models that the header can name */
    private Set<ModelKind> allowed() {
        return switch (kind) {
            case EQ, EQBD, TPBD -> Set.of(ModelKind.EQBD);
            case SSH -> Set.of(ModelKind.EQ);
            case TP -> target == CgmesVersion.V2_4_15 ? Set.of(ModelKind.EQ)
                    : dependencies.all(ModelKind.SSH, null).isEmpty() ? Set.of(ModelKind.EQ, ModelKind.SSH) : Set.of(ModelKind.SSH);
            case SV -> target == CgmesVersion.V2_4_15 ? Set.of(ModelKind.TP, ModelKind.TPBD, ModelKind.SSH) : Set.of(ModelKind.TP);
            // The official rule for GL permits only two profiles, and one EQ can have two of them.
            case GL -> target == CgmesVersion.V3_0 && dependencies.files().stream().anyMatch(file -> file.kind == ModelKind.EQ && belongsTo(file))
                    ? Set.of(ModelKind.EQ) : Set.of(ModelKind.EQ, ModelKind.EQBD);
            case DL -> target == CgmesVersion.V2_4_15 ? Set.of(ModelKind.EQ, ModelKind.EQBD, ModelKind.TP, ModelKind.TPBD) : Set.of(ModelKind.EQ, ModelKind.TP);
        };
    }

    /** @return the TP files of an SV: those in its header, or those with its SSH, or those of the same time and authority */
    static List<FileIndex> topologiesOf(FileIndex variables, List<FileIndex> files) {
        var all = files.stream().filter(file -> file.kind == ModelKind.TP).toList();
        var found = all.stream().filter(file -> variables.dependentOn().contains(file.model())).toList();
        if (found.isEmpty()) {
            var states = files.stream().filter(file -> file.kind == ModelKind.SSH && variables.dependentOn().contains(file.model())).map(FileIndex::model).toList();
            found = all.stream().filter(file -> file.dependentOn().stream().anyMatch(states::contains)).toList();
        }
        return found.isEmpty() ? all.stream().filter(file -> isSameHour(variables, file)).toList() : found;
    }

    /** @return the SSH files of an SV: those in its header, and for each other TP file those in its header or those of its time and authority */
    static List<FileIndex> statesOf(FileIndex variables, List<FileIndex> files) {
        var all = files.stream().filter(file -> file.kind == ModelKind.SSH).toList();
        var found = all.stream().filter(file -> variables.dependentOn().contains(file.model())).toList();
        var result = new LinkedHashSet<>(found);
        for (var topology : topologiesOf(variables, files)) {
            // The header can name the SSH of only some grids.
            if (result.stream().noneMatch(file -> topology.dependentOn().contains(file.model()) || isSameHour(topology, file))) {
                var named = all.stream().filter(file -> topology.dependentOn().contains(file.model())).toList();
                result.addAll(named.isEmpty() ? all.stream().filter(file -> isSameHour(topology, file)).toList() : named);
            }
        }
        return result.isEmpty() ? all.stream().filter(file -> isSameHour(variables, file)).toList() : List.copyOf(result);
    }

    /** An SV without an authority can be for several grids. */
    private static boolean isSameHour(FileIndex file, FileIndex other) {
        return file.time().equals(other.time()) && (file.authority().isEmpty() || file.authority().equals(other.authority()));
    }

    /** @return the given files that the header names. An SV gets more TP files for its rules than it names */
    private List<FileIndex> named() {
        var allowed = allowed();
        var files = dependencies.files().stream().filter(file -> file != own && allowed.contains(file.kind)).toList();
        if (kind.isPicture()) {
            var found = files.stream().filter(file -> own.dependentOn().contains(file.model())).toList();
            // One grid has the same picture for all hours, thus only EQ is necessary.
            return found.stream().anyMatch(file -> file.kind == ModelKind.EQ) || own.authority().isEmpty() ? found
                    : java.util.stream.Stream.concat(found.stream(), files.stream().filter(file -> file.kind == ModelKind.EQ
                            && file.authority().equals(own.authority()))).toList();
        }
        if (kind != ModelKind.SV) {
            return files;
        }
        var used = new LinkedHashSet<>(topologiesOf(own, files));
        used.addAll(statesOf(own, files));
        return files.stream().filter(used::contains).toList();
    }

    /** @return false if a model that the header names got a new identifier. The original header is then not correct any more */
    boolean sameDependencies() {
        var files = new LinkedHashSet<>(named());
        if (kind.isPicture()) {
            // In version 3.0, the header of a diagram does not name the boundary.
            files.addAll(dependencies.all(ModelKind.EQBD, null));
        }
        return files.stream().allMatch(file -> {
            var given = dependencies.models().get(file.model());
            var records = dependencies.records().stream().filter(record -> record.target() != null && record.target().model().equals(file.model())).toList();
            return given == null || records.isEmpty() || records.stream().anyMatch(record -> record.source().model().equals(given));
        });
    }

    /** The rule H15: tells that EQ is not the one that the header names. The rule H10: tells that its new identifier is not known. */
    private void equipment() {
        if (kind != ModelKind.SSH && kind != ModelKind.TP && !kind.isPicture()) {
            return;
        }
        var equipment = named().stream().filter(file -> file.kind == ModelKind.EQ).toList();
        equipment = kind.isPicture() ? equipment : dependencies.all(ModelKind.EQ, null);
        var given = dependencies.files().stream().map(FileIndex::model).toList();
        boolean named = dependencies.files().stream().filter(file -> file.kind == ModelKind.EQ || kind == ModelKind.TP && file.kind == ModelKind.SSH)
                .anyMatch(file -> own.dependentOn().contains(file.model()));
        if (!named && !kind.isPicture() && !equipment.isEmpty() && own.dependentOn().stream().anyMatch(model -> !given.contains(model))) {
            notes.item(Rule.H15, EntryKind.WARNING, "The header names an EQ that is not in the given files. The conversion used a different EQ, "
                    + "thus the values of the equipment and of the limits can be incorrect", own.model(), Header.DEPENDENT_ON,
                    own.dependentOn().stream().filter(model -> !given.contains(model)).findFirst().orElseThrow(), equipment.getFirst().model());
        }
        if (!(target == CgmesVersion.V2_4_15 || options.connectivityNodes()) || !allowed().contains(ModelKind.EQ)) {
            return;
        }
        for (var file : equipment) {
            boolean known = dependencies.models().containsKey(file.model()) || dependencies.records().stream().anyMatch(record -> record.target() != null
                    && record.target().model().equals(file.model()) && record.from().equals(target.toString()));
            if (!known) {
                notes.item(Rule.H10, EntryKind.MISSING, "The identifier of the converted EQ also depends on other files, and the caller did not give it",
                        own.model(), Header.DEPENDENT_ON, file.model(), reference(file.model()));
            }
        }
    }

    /** The rule H11: which kinds of models each kind names. */
    private Set<String> references() {
        var result = new LinkedHashSet<String>();
        if (kind == ModelKind.TPBD) {
            result.add(reference(own.model()));
            return result;
        }
        boolean old = target == CgmesVersion.V2_4_15;
        var states = dependencies.all(ModelKind.SSH, null);
        var allowed = allowed();
        for (var model : own.dependentOn()) {
            var file = dependencies.files().stream().filter(candidate -> candidate.model().equals(model)).findFirst().orElse(null);
            if (file == null) {
                result.add(reference(model));
                notes.item(Rule.H11, EntryKind.MISSING, "The header names a model that is not in the given files", own.model(), Header.DEPENDENT_ON, model,
                        reference(model));
            } else if (allowed.contains(file.kind)) {
                result.add(reference(model));
            } else if (!(kind == ModelKind.TP && old)) {
                notes.item(Rule.H11, EntryKind.CHANGED, "Version " + target + " permits no reference from " + kind + " to " + file.kind, own.model(),
                        Header.DEPENDENT_ON, model, null);
            }
        }
        equipment();
        if (kind != ModelKind.EQBD) {
            // For version 2.4.15, a TP can get more than one TP and SSH, but only its own EQ.
            for (var file : named()) {
                if (result.add(reference(file.model()))) {
                    notes.item(Rule.H11, EntryKind.ADDED, "The header names a file that the conversion used", own.model(), Header.DEPENDENT_ON, null,
                            reference(file.model()));
                }
            }
        }
        if ((kind == ModelKind.TP || kind == ModelKind.SV) && old) {
            for (var file : dependencies.all(ModelKind.EQBD, null)) {
                var model = boundaryTopology(file.model());
                result.add(dependencies.models().getOrDefault(model, model));
            }
        }
        if (kind == ModelKind.TP && !old && states.isEmpty()) {
            notes.fact(Rule.H11, EntryKind.MISSING, "No SSH is given. The TP must name its SSH in version 3.0");
        }
        return result;
    }
}
