package io.github.arnebdt.cimnemom.converter;

import java.time.DateTimeException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

/** The rules for the header, H4 to H14. */
// [impl->dsn~conversion-header~1]
final class HeaderRules {
    private static final Pattern LOCAL_TIME = Pattern.compile("\\d{4}-\\d\\d-\\d\\dT\\d\\d:\\d\\d(:\\d\\d(\\.\\d+)?)?");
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
        String result;
        if (text.endsWith("Z")) {
            return property;
        }
        if (LOCAL_TIME.matcher(text).matches()) {
            result = text + "Z";
        } else {
            try {
                result = OffsetDateTime.parse(text).withOffsetSameInstant(ZoneOffset.UTC).toString();
            } catch (DateTimeException e) {
                notes.item(Rule.H12, EntryKind.WARNING, "A time in the header is not correct", own.model(), property.name(), text, text);
                return property;
            }
        }
        notes.item(Rule.H12, EntryKind.ASSUMED, "A time in the header is in UTC", own.model(), property.name(), text, result);
        return property.withValue(result);
    }

    /** @return the kinds of models that the header can name */
    private Set<ModelKind> allowed() {
        return switch (kind) {
            case EQ, EQBD, TPBD -> Set.of(ModelKind.EQBD);
            case SSH -> Set.of(ModelKind.EQ);
            case TP -> target == CgmesVersion.V2_4_15 ? Set.of(ModelKind.EQ)
                    : dependencies.all(ModelKind.SSH, null).isEmpty() ? Set.of(ModelKind.EQ, ModelKind.SSH) : Set.of(ModelKind.SSH);
        };
    }

    /** @return false if a model that the header names got a new identifier. The original header is then not correct any more */
    boolean sameDependencies() {
        return dependencies.files().stream().filter(file -> file != own && allowed().contains(file.kind)).allMatch(file -> {
            var given = dependencies.models().get(file.model());
            var records = dependencies.records().stream().filter(record -> record.target() != null && record.target().model().equals(file.model())).toList();
            return given == null || records.isEmpty() || records.stream().anyMatch(record -> record.source().model().equals(given));
        });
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
        if (kind != ModelKind.EQBD) {
            for (var file : dependencies.files()) {
                // For version 2.4.15, a TP can get more than one TP and SSH, but only its own EQ.
                if (allowed.contains(file.kind) && result.add(reference(file.model()))) {
                    notes.item(Rule.H11, EntryKind.ADDED, "The header names a file that the conversion used", own.model(), Header.DEPENDENT_ON, null,
                            reference(file.model()));
                }
            }
        }
        if (kind == ModelKind.TP && old) {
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
