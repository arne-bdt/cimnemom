package io.github.arnebdt.cimnemom.nmm.study;

import io.github.arnebdt.cimnemom.data.GraphCopies;
import io.github.arnebdt.cimnemom.nmm.access.DatasetSources;
import io.github.arnebdt.cimnemom.nmm.access.Users;
import io.github.arnebdt.cimnemom.nmm.cache.SchemaCache;
import io.github.arnebdt.cimnemom.nmm.cache.WorkingDataCache;
import io.github.arnebdt.cimnemom.nmm.context.Contexts;
import io.github.arnebdt.cimnemom.nmm.context.Roles;
import io.github.arnebdt.cimnemom.nmm.model.DatasetType;
import io.github.arnebdt.cimnemom.nmm.model.ExternalNames;
import io.github.arnebdt.cimnemom.nmm.model.Part;
import io.github.arnebdt.cimnemom.nmm.model.ProfileCatalog;
import io.github.arnebdt.cimnemom.nmm.model.ProfileDescription;
import io.github.arnebdt.cimnemom.nmm.model.ProfileTypes;
import io.github.arnebdt.cimnemom.nmm.model.RuleSets;
import io.github.arnebdt.cimnemom.nmm.model.Schemas;
import io.github.arnebdt.cimnemom.nmm.model.Study;
import io.github.arnebdt.cimnemom.nmm.model.TimeSlots;
import io.github.arnebdt.cimnemom.nmm.model.WorkflowTexts;
import io.github.arnebdt.cimnemom.nmm.model.WorkingData;
import io.github.arnebdt.cimnemom.nmm.register.Dependencies;
import io.github.arnebdt.cimnemom.nmm.register.ExchangeLog;
import io.github.arnebdt.cimnemom.nmm.register.LastExchanged;
import io.github.arnebdt.cimnemom.nmm.register.Register;
import io.github.arnebdt.cimnemom.nmm.saving.SavingImports;
import io.github.arnebdt.cimnemom.nmm.store.RemoteState;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.Commit;
import io.github.arnebdt.cimnemom.version.Operation;
import io.github.arnebdt.cimnemom.version.Selector;
import io.github.arnebdt.cimnemom.version.Uuid7;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.function.Consumer;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.sparql.graph.GraphFactory;
import org.springframework.stereotype.Component;

/** Copies the data of a period into a new dataset. It uses the permissions of the present user. */
// [impl->dsn~study-copy~8]
// [impl->dsn~study-permissions~2]
@Component
public class StudyCopy {

    /**
     * What a user selects for a study.
     *
     * @param name      the name of the new dataset
     * @param start     the start of the period
     * @param end       the end of the period. It is not a part of the period.
     * @param mas       the authorities, or null for all
     * @param omit      the short names of profiles that the study does not get, or null
     * @param operating the study with the operating data, or null. Then the operating data comes from the source, and master data has none.
     * @param projects  the projects in the selected version, if it is a future grid, or null
     * @param grid      the selected grid in the words of the user, or null
     */
    public record Request(String name, String start, String end, List<String> mas, List<String> omit, Operating operating, List<UUID> projects, Study.Grid grid) {
    }

    /**
     * The version of a study with operating data.
     *
     * @param branch the branch, or null for main
     * @param commit the commit, or null for the newest one of the branch
     */
    // [impl->dsn~study-operating-data~1]
    public record Operating(String study, String branch, UUID commit) {
    }

    /**
     * A copy that is ready. An error in the request thus leaves no empty dataset.
     *
     * @param id     the identifier of the first commit with data
     * @param entry  what the service remembers about the study, also if the copy fails
     */
    public record Prepared(Study study, UUID id, DatasetSources.Entry entry, GraphCopies content, List<Register.Entry> models) {
    }

    /** The shapes and their settings, and the workflows. */
    private static final List<String> COPIED = List.of(ProfileCatalog.SHAPES, ProfileDescription.START, RuleSets.GRAPH.getURI(), WorkflowTexts.GRAPH.getURI());

    private final Users users;
    private final StoreClient store;
    private final Contexts contexts;
    private final Register register;
    private final SchemaCache schemas;
    private final Datasets datasets;
    private final SavingImports imports;
    private final WorkingDataCache workingData;
    private final Roles roles;
    private final OperatingSource operatingData;

    StudyCopy(StoreClient store, Contexts contexts, Register register, SchemaCache schemas, Datasets datasets, Users users, SavingImports imports, WorkingDataCache workingData,
              Roles roles, OperatingSource operatingData) {
        this.workingData = workingData;
        this.roles = roles;
        this.operatingData = operatingData;
        this.imports = imports;
        this.users = users;
        this.datasets = datasets;
        this.store = store;
        this.contexts = contexts;
        this.register = register;
        this.schemas = schemas;
    }

    /** Replace the branch with the operating data by its newest commit. Thus each later calculation of the copy gives the same study. */
    // [impl->dsn~study-operating-data~1]
    public Request resolved(String dataset, Request request) {
        var operating = request.operating();
        if (operating == null) {
            return request;
        }
        if (operating.study() == null || operating.branch() != null && operating.commit() != null) {
            throw new VersionException(Code.INVALID, "The member operating needs the member study, and it can have one of the members branch and commit.");
        }
        // Each study has the permissions of its first source. With a different one, the user could read more in the copy.
        var source = users.source(operating.study());
        if (source == null || !source.equalsIgnoreCase(users.source(dataset)) || operating.study().equalsIgnoreCase(dataset)) {
            throw new VersionException(Code.INVALID, "The operating data must come from a different study of the same master data. This is no such study: " + operating.study());
        }
        var commit = store.resolve(operating.study(), new Selector(operating.branch() == null && operating.commit() == null ? Selector.MAIN : operating.branch(), operating.commit(), null, null));
        return new Request(request.name(), request.start(), request.end(), request.mas(), request.omit(), new Operating(operating.study(), null, commit), request.projects(), request.grid());
    }

    /**
     * Examine the request, and calculate the complete selection.
     *
     * @param selector the version of the source
     * @param commit   the commit of this version
     * @param request  a request without the name of a branch, see {@link #resolved}
     * @param author   the name of the user who makes the study
     */
    public Prepared prepare(String dataset, Selector selector, UUID commit, Request request, String author) {
        return prepare(dataset, selector, commit, request, author, Uuid7.create(Instant.now()));
    }

    /** @param id the identifier of the first commit. With the same one, a second call gives the same copy. */
    public Prepared prepare(String dataset, Selector selector, UUID commit, Request request, String author, UUID id) {
        if (request.name() == null || request.start() == null || request.end() == null) {
            throw new VersionException(Code.INVALID, "The members name, start and end are mandatory.");
        }
        requireValues("mas", request.mas());
        requireValues("omit", request.omit());
        imports.requireSaved(commit);
        var from = request.operating();
        var study = new Study(request.name(), dataset, commit, Part.parseTime(request.start()), Part.parseTime(request.end()),
                request.mas() == null ? List.of() : request.mas().stream().map(String::strip).distinct().sorted().toList(),
                request.projects() == null ? List.of() : request.projects(), from == null ? null : new Study.Operating(from.study(), from.commit()), request.grid());
        if (!study.start().isBefore(study.end())) {
            throw new VersionException(Code.INVALID, "The end of the study must be after its start.");
        }
        var omit = request.omit() == null ? Set.<String>of() : Set.copyOf(request.omit());
        var known = schemas.of(new RemoteState(store, dataset, commit)).schemas();
        omit.stream().filter(profile -> !known.contains(profile)).findFirst().ifPresent(profile -> {
            throw known.missing("the profile " + profile);
        });

        var selected = contexts.between(dataset, selector, commit, study.mas(), study.start(), study.end());
        selected.data().values().removeIf(data -> omit.contains(data.part().profile()));
        OperatingSource.Selected operating = null;
        if (from != null) {
            var slots = workingData.slots(dataset, commit);
            selected.data().values().removeIf(data -> !slots.isStructure(data));
            operating = operatingData.select(study, selected, slots, omit, known, id);
        }
        var models = entries(register, imports, dataset, selected.data(), selector.asOf(), id);
        var content = copy(dataset, commit, selected, study.mas(), id, operating, models);
        put(content.changes(), Study.GRAPH, study.graph(author));
        var source = users.source(dataset);
        if (source == null) {
            throw new VersionException(Code.INVALID, "The source of the study " + dataset + " is not known.");
        }
        if (operating != null) {
            models.addAll(operating.models());
        }
        return new Prepared(study, id, new DatasetSources.Entry(source, DatasetType.STUDY, author), content, models.reversed());
    }

    /**
     * The entries of the register for the study, from new to old. Other data can name a version that the study does not contain. Without an entry, this
     * version would be a missing model.
     *
     * @param asOf the study contains no later knowledge, or null
     */
    // [impl->dsn~study-known-versions~2]
    static List<Register.Entry> entries(Register register, SavingImports imports, String dataset, Map<Node, WorkingData> selected, Instant asOf, UUID id) {
        var found = new ArrayList<Register.Entry>();
        for (var entry : register.graphs(dataset, selected.keySet().stream().map(Node::getURI).toList())) {
            if (entry.revision().equals(selected.get(Dependencies.link(entry).graph()).revision())) {
                found.add(entry.at(id, entry.type()));
            } else if (!imports.isUnsaved(entry.revision()) && !imports.isLost(entry.revision()) && (asOf == null || !entry.time().isAfter(asOf))) {
                found.add(onlyInSource(entry));
            }
        }
        return found;
    }

    static Register.Entry onlyInSource(Register.Entry entry) {
        return entry.at(entry.revision(), ExchangeLog.Type.SOURCE);
    }

    private static void requireValues(String member, List<String> values) {
        if (values != null && values.stream().anyMatch(Objects::isNull)) {
            throw new VersionException(Code.INVALID, "The member " + member + " must not contain null.");
        }
    }

    /**
     * Make the dataset with its data.
     *
     * @param operation the name of this change, if the store must save it only one time, or null
     * @param guard     does the changes of the tables of this service, or gives an error if they are too late
     */
    public void make(Prepared prepared, Commit.Info info, Operation operation, Consumer<Runnable> guard) {
        var name = prepared.study().name();
        datasets.create(name, prepared.entry(), operation, guard);
        store.copy(name, Selector.MAIN, store.head(name, Selector.MAIN), prepared.id(), info, prepared.content(), operation);
        guard.accept(() -> complete(prepared));
    }

    /** Do the actions that follow the commit in the store. This can occur two times. */
    public void complete(Prepared prepared) {
        register.add(prepared.study().name(), prepared.models());
    }

    /** The message of the commit, if the user gives none. */
    public static String message(String dataset, UUID commit) {
        return "Make a study from " + dataset + " at the commit " + commit;
    }

    /** The store copies the data. This service makes only the information about the data. */
    // [impl->dsn~study-copy~8]
    private GraphCopies copy(String dataset, UUID commit, Contexts.Selection selected, List<String> mas, UUID id, OperatingSource.Selected operating, List<Register.Entry> models) {
        var graphs = new LinkedHashMap<Node, UUID>();
        var newest = store.graphs(dataset, commit).keySet();
        newest.stream().filter(name -> name.equals(TimeSlots.GRAPH) || name.equals(ProfileTypes.GRAPH) || name.toString().startsWith(Schemas.START)
                || COPIED.stream().anyMatch(name.toString()::startsWith)).forEach(name -> graphs.put(name, commit));
        // The list of the graphs also contains graphs that the user cannot read.
        var access = users.forReading(dataset);
        var owners = mas.stream().map(Part::owner).toList();
        newest.stream().filter(name -> name.toString().startsWith(ExternalNames.START) && access.canRead(name)
                && (owners.isEmpty() || owners.stream().anyMatch(owner -> name.toString().endsWith(":" + owner))))
                .forEach(name -> graphs.put(name, commit));
        var infos = new Changes();
        var onlyInSource = onlyInSource(models);
        // The entries for the study contain new commits. The sequence of the versions needs the commits of the source.
        var known = models.stream().map(Register.Entry::model).collect(Collectors.toSet());
        var versions = register.graphs(dataset, selected.data().values().stream().filter(data -> data.start() == null).map(data -> data.part().model().getURI()).toList()).stream()
                .filter(entry -> known.contains(entry.model())).collect(Collectors.groupingBy(Register.Entry::graph));
        selected.data().forEach((name, data) -> {
            if (!selected.isNewest(data)) {
                graphs.put(name, data.revision());
            } else if (newest.contains(name)) {
                // A model can contain only a header. Then its data has no graph.
                graphs.put(name, commit);
            }
            var info = info(data, selected, id, roles.isResult(dataset, commit, data), onlyInSource);
            lastExchanged(dataset, commit, data, versions.getOrDefault(name.getURI(), List.of())).filter(model -> !model.equals(data.imported()))
                    .ifPresent(model -> {
                        info.remove(name, WorkingData.EXCHANGED_IN_SOURCE, Node.ANY);
                        info.add(name, WorkingData.EXCHANGED_IN_SOURCE, NodeFactory.createURI(model));
                    });
            put(infos, data.part().info(), info);
        });
        var sources = new ArrayList<>(List.of(new GraphCopies.Source(dataset, graphs)));
        if (operating != null) {
            sources.add(operating.graphs());
            operating.infos().forEach((name, info) -> put(infos, name, info));
        }
        return new GraphCopies(sources, infos);
    }

    /**
     * The model that the receivers of the source have. An export of the study names it as the previous version, if somebody changed the data after it.
     *
     * @param versions the exchanged models of the data, from new to old
     */
    // [impl->dsn~study-known-versions~2]
    private Optional<String> lastExchanged(String dataset, UUID commit, WorkingData data, List<Register.Entry> versions) {
        var line = LastExchanged.of(data, versions, since -> store.changesOf(dataset, commit, data.part().info(), since));
        return line.isEmpty() ? Optional.empty() : Optional.of(line.getLast().model());
    }

    /**
     * The commits of the source do not exist in the study. Thus a link to copied data refers to the first commit of the study.
     *
     * @param isResult true for the result of a calculation. All data that it uses agrees with it, also if a link names an older commit with the same content.
     */
    private static Graph info(WorkingData data, Contexts.Selection selected, UUID id, boolean isResult, Map<WorkingData.Link, String> onlyInSource) {
        var exact = Dependencies.exact(data, Map.of());
        // Data that the study does not contain keeps its old commit. The contexts of the study show it as missing. The same applies to a link to a
        // different content. Thus the study can tell that somebody made the data for a different version.
        var links = selected.dependencies().links(data).stream().map(link -> {
            var used = selected.data().get(link.graph());
            boolean isSame = used != null && (isResult && used.part().kind() == Part.Kind.GRID || selected.dependencies().isForGrids(used)
                    || used.revision().equals(Dependencies.exact(link, exact).revision()));
            return isSame ? new WorkingData.Link(link.graph(), id) : Dependencies.exact(link, exact);
        }).toList();
        return info(data, id, links, selected.dependencies().unknown(data), onlyInSource);
    }

    /** The exchanged models that only the source has. If a commit has more than one, the oldest applies. */
    static Map<WorkingData.Link, String> onlyInSource(List<Register.Entry> models) {
        var found = new HashMap<WorkingData.Link, String>();
        models.stream().filter(Register.Entry::isOnlyInSource).forEach(entry -> found.put(Dependencies.link(entry), entry.model()));
        return found;
    }

    /**
     * The information about some data for the first commit of a study.
     *
     * @param onlyInSource the exchanged models that only the source has. The data names them by their identifiers, as after an import. If the study gets
     *                     such a model later, the data thus belongs to it.
     */
    static Graph info(WorkingData data, UUID id, List<WorkingData.Link> links, List<String> missing, Map<WorkingData.Link, String> onlyInSource) {
        var subject = data.part().model();
        var replaced = Set.of(WorkingData.REVISION, WorkingData.USES, WorkingData.INDIRECT, WorkingData.MISSING);
        var info = GraphFactory.createDefaultGraph();
        data.info().find().filterDrop(t -> t.getSubject().equals(subject) && replaced.contains(t.getPredicate())).forEach(info::add);
        info.add(subject, WorkingData.REVISION, WorkingData.commit(id));
        links.forEach(link -> {
            var model = onlyInSource.get(link);
            if (model == null) {
                info.add(subject, WorkingData.USES, link.node());
            } else {
                info.add(subject, WorkingData.MISSING, NodeFactory.createURI(model));
            }
        });
        missing.forEach(model -> info.add(subject, WorkingData.MISSING, NodeFactory.createURI(model)));
        return info;
    }

    private static void put(Changes changes, Node name, Graph graph) {
        graph.find().forEach(changes.in(name)::add);
    }
}
