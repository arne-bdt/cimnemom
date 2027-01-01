package io.github.arnebdt.cimnemom.nmm.exchange;

import de.soptim.opencgmes.cimxml.graph.CimHeaderForm;
import io.github.arnebdt.cimnemom.data.Database.DatabaseException;
import io.github.arnebdt.cimnemom.nmm.access.DatasetTypes;
import io.github.arnebdt.cimnemom.nmm.access.InternalProfiles;
import io.github.arnebdt.cimnemom.nmm.context.Context.Chosen;
import io.github.arnebdt.cimnemom.nmm.context.Context;
import io.github.arnebdt.cimnemom.nmm.context.SharedVersions;
import io.github.arnebdt.cimnemom.nmm.model.ModelHeaders;
import io.github.arnebdt.cimnemom.nmm.model.Part;
import io.github.arnebdt.cimnemom.nmm.model.Schemas;
import io.github.arnebdt.cimnemom.nmm.model.WorkingData;
import io.github.arnebdt.cimnemom.nmm.register.Dependencies;
import io.github.arnebdt.cimnemom.nmm.register.ExchangeLog;
import io.github.arnebdt.cimnemom.nmm.register.LastExchanged;
import io.github.arnebdt.cimnemom.nmm.register.Register;
import io.github.arnebdt.cimnemom.nmm.saving.SavingImports;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.version.Uuid7;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.springframework.stereotype.Component;

/** Gives identifiers and headers to the working data of a context. */
// [impl->dsn~model-export~8]
@Component
class Exporter {

    private static final int MAX_ATTEMPTS = 10;

    /**
     * One model of an export.
     *
     * @param uses  the graphs of the other models in the context that this model depends on
     * @param isNew true if the register does not contain the model
     * @param before the model for an earlier time from which the difference starts, or null. Only a series of differences has it.
     */
    record Exported(Chosen item, Register.Entry entry, Set<Node> uses, boolean isNew, Exported before) {
    }

    /**
     * The scenario times for the headers of data without a time.
     *
     * @param wanted the time from the user, for the grids of master data, or null
     * @param start  the start of the period of a study, or null in master data
     */
    // [impl->dsn~master-data-export~3]
    // [impl->dsn~study-export~5]
    record Times(Instant wanted, Instant start) {
    }

    private final Register register;
    private final StoreClient store;
    private final SavingImports imports;
    private final InternalProfiles internal;
    private final DatasetTypes types;

    Exporter(Register register, StoreClient store, InternalProfiles internal, SavingImports imports, DatasetTypes types) {
        this.types = types;
        this.imports = imports;
        this.internal = internal;
        this.register = register;
        this.store = store;
    }

    /**
     * Select the models of an export, and register new models.
     *
     * @param schemas the schemas of the dataset. They supply the datatype of the version.
     * @param times   the scenario times for the headers of data without a time
     * @param graphs  the names of the graphs in the context that the client wants, or null for all
     * @param differences which model for an earlier time each model supersedes
     * @param check   examines the models. If it fails, the register does not change.
     */
    List<Exported> export(String dataset, Context context, Schemas schemas, Times times, Set<String> graphs, Differences differences, Consumer<List<Exported>> check) {
        for (int attempt = 1; ; attempt++) {
            var models = prepare(dataset, context, schemas, times, differences);
            var selected = select(models, graphs);
            check.accept(selected);
            var entries = selected.stream().filter(Exported::isNew).map(Exported::entry).toList();
            try {
                if (!entries.isEmpty()) {
                    register.add(dataset, entries);
                }
                return selected;
            } catch (DatabaseException e) {
                // A different server exported the same data at the same time. Use its identifier.
                if (!e.isDuplicate() || attempt == MAX_ATTEMPTS) {
                    throw e;
                }
            }
        }
    }

    /** The context contains the data that others use first. Thus the identifiers of the dependencies are always known. */
    private Map<Node, Exported> prepare(String dataset, Context context, Schemas schemas, Times times, Differences differences) {
        var now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        var history = new HashMap<String, List<Register.Entry>>();
        register.graphs(dataset, context.chosen().stream().map(item -> item.data().part().model().getURI()).toList())
                .forEach(entry -> history.computeIfAbsent(entry.graph(), graph -> new ArrayList<>()).add(entry));
        var inSeries = inSeries(dataset, history);
        boolean hasNoTimes = types.hasNoTimes(dataset);
        var starts = new HashMap<String, Exported>();
        var models = new LinkedHashMap<Node, Exported>();
        var register = new Dependencies(ids -> this.register.models(dataset, ids), internal::contains);
        // One request for all headers is much faster than one for each model.
        register.models(history.values().stream().flatMap(List::stream).flatMap(entry -> entry.values(form -> form.dependency()).stream()).distinct().toList());
        for (var item : context.chosen()) {
            var data = item.data();
            var graph = data.part().model();
            var dependencies = new TreeSet<String>();
            var uses = new LinkedHashSet<Node>();
            // A model that was missing during the import is possibly a part of the context now.
            var links = register.links(data);
            var replaced = context.notes().stream().filter(note -> note.user() == data && note.revision() == null).collect(Collectors.toMap(Context.Note::named, Context.Note::used, (one, other) -> one));
            // A new model names the version of a boundary and of common data that its context contains.
            links.stream().map(link -> used(link, data, models, register)).filter(Objects::nonNull).forEach(uses::add);
            replaced.values().stream().flatMap(List::stream).map(other -> valid(other.part(), data, models)).filter(Objects::nonNull).forEach(uses::add);
            uses.forEach(other -> dependencies.add(models.get(other).entry().model()));
            data.missing().stream().filter(id -> !register.isHidden(data, id) && !replaced.containsKey(id))
                    .filter(id -> register.model(id) == null || used(Dependencies.link(register.model(id)), data, models, register) == null).forEach(dependencies::add);
            // The register does not contain the new models of this export now. In the next export it does, and the result must be the same.
            var withoutVersion = new HashSet<>(replaced.keySet());
            uses.stream().filter(other -> !isGrid(other)).forEach(other -> withoutVersion.add(models.get(other).entry().model()));
            var exact = exact(dependencies, register, withoutVersion);
            var old = history.getOrDefault(graph.getURI(), List.of());
            boolean isFromFirst = differences == Differences.FROM_FIRST;
            // A difference cannot change the form of the header. Thus each form has its own first model.
            var series = isFromFirst ? data.part().series() + " " + data.form() : data.part().series();
            var before = differences == Differences.NONE ? null : starts.get(series);
            var base = before == null || before.item().data().form() != data.form() ? null : before;
            // A different organization is responsible for the time of a boundary and of common data. An independent profile has no time.
            boolean hasTime = data.start() == null && !schemas.isIndependent(data.part().profile());
            var wanted = hasTime && data.part().kind() == Part.Kind.GRID ? times.wanted() : null;
            // An export with a time of a user must not change the exports without one.
            var same = old.reversed().stream().filter(entry -> entry.revision().equals(data.revision())).filter(entry -> wanted == null ? !entry.hasUserTime() : wanted.equals(entry.scenarioTime()))
                    .filter(entry -> base == null ? !inSeries.contains(entry.model())
                            : entry.values(form -> form.previous()).equals(List.of(base.entry().model())))
                    .filter(entry -> exact(entry.values(form -> form.dependency()), register, withoutVersion).equals(exact)).findFirst();
            // The receiver gets a new boundary only if the header names it.
            same.map(entry -> entry.values(form -> form.dependency())).ifPresent(named -> uses.removeIf(other -> !isGrid(other) && !named.contains(models.get(other).entry().model())));
            models.put(graph, same.map(entry -> new Exported(item, entry, uses, false, base))
                    .orElseGet(() -> {
                        var line = hasNoTimes ? last(dataset, context.commit(), data, old) : null;
                        var validity = !hasTime ? null : wanted != null ? wanted : times.start() != null ? times.start()
                                : timeOf(data, line == null ? List.of() : last(dataset, context.commit(), data, old.stream().filter(entry -> !entry.hasUserTime()).toList()));
                        var entry = create(data, schemas, dependencies, old, inSeries, base, line, validity, other -> exists(dataset, other), now);
                        return new Exported(item, wanted == null ? entry : entry.withUserTime(), uses, true, base);
                    }));
            if (!isFromFirst || before == null) {
                starts.put(series, models.get(graph));
            }
        }
        return models;
    }

    /** The last exchanged version of this branch. A project or a different branch can have a newer one, but the receiver must not get it as the previous version. */
    // [impl->dsn~master-data-export~3]
    private List<Register.Entry> last(String dataset, UUID commit, WorkingData data, List<Register.Entry> old) {
        return LastExchanged.of(data, old, since -> store.changesOf(dataset, commit, data.part().info(), since));
    }

    /**
     * The time of the content. It is not before the time of the previous version, because each receiver must see a newer version.
     *
     * @param line the last exchanged version without the exports with a time of a user
     */
    // [impl->dsn~master-data-export~3]
    private static Instant timeOf(WorkingData data, List<Register.Entry> line) {
        var time = Uuid7.time(data.revision()).truncatedTo(ChronoUnit.SECONDS);
        var before = line.isEmpty() ? null : line.getLast().scenarioTime();
        return before != null && before.isAfter(time) ? before : time;
    }

    private static boolean isGrid(Node graph) {
        return Part.of(graph).filter(part -> part.kind() == Part.Kind.GRID).isPresent();
    }

    /** The version of a boundary or of common data in an export. An export of a period can contain more than one. Then the start of the user decides. */
    // [impl->dsn~shared-versions~1]
    private static Node valid(Part named, WorkingData user, Map<Node, Exported> models) {
        var versions = models.values().stream().map(model -> model.item().data()).filter(data -> data.part().series().equals(named.series())).toList();
        return (versions.size() < 2 ? versions.stream().findFirst() : SharedVersions.valid(versions, user.start())).map(data -> data.part().model()).orElse(null);
    }

    /** The data in the export for a link, or null. A link to a boundary does not select its version, also if the export contains the named one. */
    // [impl->dsn~shared-versions~1]
    private static Node used(WorkingData.Link link, WorkingData user, Map<Node, Exported> models, Dependencies register) {
        var named = models.get(link.graph());
        return link.part().kind() == Part.Kind.GRID || named != null && register.isForGrids(named.item().data()) ? named == null ? null : link.graph() : valid(link.part(), user, models);
    }

    /**
     * The dependencies without boundaries and common data. A different version of them does not change a model. Thus each model keeps its
     * identifier and its header after a new boundary.
     *
     * @param withoutVersion the models that the register does not contain, but that are boundaries or common data of the context
     */
    private static Set<String> exact(Collection<String> dependencies, Dependencies register, Set<String> withoutVersion) {
        var known = register.models(dependencies);
        return dependencies.stream().filter(id -> !withoutVersion.contains(id)).filter(id -> !known.containsKey(id) || isGrid(Dependencies.link(known.get(id)).graph())).collect(Collectors.toSet());
    }

    /** The exported models that supersede a model for a different time. Only a series of differences can use them again. */
    // [impl->dsn~study-export~5]
    private Set<String> inSeries(String dataset, Map<String, List<Register.Entry>> history) {
        var previous = new HashMap<Register.Entry, List<String>>();
        history.values().stream().flatMap(List::stream).filter(entry -> entry.type() == ExchangeLog.Type.EXPORT)
                .forEach(entry -> previous.put(entry, entry.values(form -> form.previous())));
        var known = register.models(dataset, previous.values().stream().flatMap(List::stream).distinct().toList());
        return previous.entrySet().stream().filter(item -> item.getValue().stream().map(known::get)
                .anyMatch(other -> other != null && !other.graph().equals(item.getKey().graph()))).map(item -> item.getKey().model()).collect(Collectors.toSet());
    }

    /**
     * @param line the last exchanged version of the branch, or null in a study. There, all exports of the same time are one sequence.
     * @param time the scenario time for the header of data without a time, or null
     */
    // [impl->dsn~header-forms~1]
    private static Register.Entry create(WorkingData data, Schemas schemas, Collection<String> dependencies, List<Register.Entry> old, Set<String> inSeries,
                                         Exported base, List<Register.Entry> line, Instant time, Predicate<Register.Entry> exists, Instant now) {
        var form = data.form();
        var identifier = Uuid7.create(now).toString();
        var model = NodeFactory.createURI("urn:uuid:" + identifier);
        var header = data.newHeader(model);
        var versions = old.stream().map(Register.Entry::version).filter(Objects::nonNull).collect(Collectors.toSet());
        // The version with the highest number is the newest one, also if a different branch exported it.
        // A model of a temporary branch that disappeared was never a version of this data.
        var ordered = Stream.of(old.stream().filter(entry -> ModelHeaders.isNumber(entry.version())).sorted((one, other) -> ModelHeaders.compareVersions(other.version(), one.version())),
                old.stream().filter(entry -> entry.version() != null), old.stream()).flatMap(Function.identity()).distinct().toList();
        var newest = ordered.stream().filter(exists).findFirst().orElse(null);
        // A study can contain changed data whose last exchanged version is only in the source. The receiver possibly has this version.
        var inSource = old.stream().filter(entry -> entry.isOnlyInSource() && entry.model().equals(data.exchangedInSource())).findFirst().orElse(null);
        // Only a receiver of an archive with differences between times knows a model of a series.
        var previous = line != null ? line.isEmpty() ? null : line.getLast() : newest == null ? inSource : !inSeries.contains(newest.model()) ? newest
                : ordered.stream().filter(entry -> !inSeries.contains(entry.model())).filter(exists).findFirst().orElse(null);
        boolean isDataset = form == CimHeaderForm.DATASET;
        var last = newest == null ? inSource : newest;
        var version = last == null || last.version() == null ? isDataset ? "1.0.0" : "1" : ModelHeaders.nextVersion(last.version());
        while (versions.contains(version)) {
            version = ModelHeaders.nextVersion(version);
        }
        header.add(CimHeaderForm.withDatatype(Triple.create(model, form.version(), NodeFactory.createLiteralString(version)), schemas.datatype(form.version())));
        header.add(model, form.created(), form.createdAt(now.truncatedTo(ChronoUnit.SECONDS).toString()));
        if (time != null) {
            header.add(model, form.start(), form.createdAt(time.toString()));
        }
        if (isDataset) {
            header.add(model, CimHeaderForm.PREDICATE_IDENTIFIER, NodeFactory.createLiteralString(identifier));
        }
        if (base != null) {
            header.add(model, form.previous(), base.entry().node());
        } else if (previous != null) {
            header.add(model, form.previous(), previous.node());
        }
        dependencies.forEach(id -> header.add(model, form.dependency(), NodeFactory.createURI(id)));
        return Register.Entry.of(model, data.part(), data.revision(), now, ExchangeLog.Type.EXPORT, header);
    }

    /** A selected model can need new models. The receiver does not know them, thus the export contains them also. */
    private static List<Exported> select(Map<Node, Exported> models, Set<String> graphs) {
        if (graphs == null) {
            return List.copyOf(models.values());
        }
        var selected = new LinkedHashSet<Node>();
        var next = new ArrayDeque<Node>();
        models.forEach((graph, model) -> {
            if (graphs.contains(model.item().data().part().modelInContext().getURI())) {
                selected.add(graph);
                next.add(graph);
            }
        });
        while (!next.isEmpty()) {
            for (var other : models.get(next.pop()).uses()) {
                if (models.get(other).isNew() && selected.add(other)) {
                    next.add(other);
                }
            }
        }
        return models.entrySet().stream().filter(entry -> selected.contains(entry.getKey())).map(Map.Entry::getValue).toList();
    }

    /**
     * A temporary branch can disappear with its commits, for example when the store stops. The register then still contains its models. An unsaved
     * import can also disappear.
     */
    // [impl->dsn~import-saving~3]
    private boolean exists(String dataset, Register.Entry entry) {
        return !entry.isOnlyInSource() && !imports.isUnsaved(entry.revision()) && store.contains(dataset, entry.revision(), entry.revision());
    }

    /** All exchanged versions of some working data. */
    List<Register.Entry> versions(String dataset, Collection<String> graphs) {
        return register.graphs(dataset, graphs);
    }

    /** The exchanged models with these identifiers whose content the server knows. */
    Map<String, Register.Entry> models(String dataset, Collection<String> ids) {
        var known = new HashMap<>(register.models(dataset, ids));
        known.values().removeIf(entry -> !exists(dataset, entry));
        return known;
    }

    /** The previous exchanged model, if the server knows its content. */
    Register.Entry previous(String dataset, Register.Entry entry) {
        return models(dataset, entry.values(form -> form.previous())).values().stream()
                .filter(other -> other.graph().equals(entry.graph())).findFirst().orElse(null);
    }
}
