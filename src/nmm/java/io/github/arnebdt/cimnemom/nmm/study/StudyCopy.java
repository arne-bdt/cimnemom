package io.github.arnebdt.cimnemom.nmm.study;

import io.github.arnebdt.cimnemom.data.GraphCopies;
import io.github.arnebdt.cimnemom.nmm.access.DatasetSources;
import io.github.arnebdt.cimnemom.nmm.access.DatasetType;
import io.github.arnebdt.cimnemom.nmm.access.Users;
import io.github.arnebdt.cimnemom.nmm.cache.SchemaCache;
import io.github.arnebdt.cimnemom.nmm.context.Contexts;
import io.github.arnebdt.cimnemom.nmm.model.ExternalNames;
import io.github.arnebdt.cimnemom.nmm.model.Part;
import io.github.arnebdt.cimnemom.nmm.model.ProfileCatalog;
import io.github.arnebdt.cimnemom.nmm.model.ProfileDescription;
import io.github.arnebdt.cimnemom.nmm.model.ProfileTypes;
import io.github.arnebdt.cimnemom.nmm.model.RuleSets;
import io.github.arnebdt.cimnemom.nmm.model.Study;
import io.github.arnebdt.cimnemom.nmm.model.Schemas;
import io.github.arnebdt.cimnemom.nmm.model.TimeSlots;
import io.github.arnebdt.cimnemom.nmm.model.WorkflowTexts;
import io.github.arnebdt.cimnemom.nmm.model.WorkingData;
import io.github.arnebdt.cimnemom.nmm.register.Dependencies;
import io.github.arnebdt.cimnemom.nmm.register.Register;
import io.github.arnebdt.cimnemom.nmm.store.RemoteState;
import io.github.arnebdt.cimnemom.nmm.saving.SavingImports;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.Commit;
import io.github.arnebdt.cimnemom.version.Operation;
import io.github.arnebdt.cimnemom.version.Selector;
import io.github.arnebdt.cimnemom.version.Uuid7;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.sparql.graph.GraphFactory;
import org.springframework.stereotype.Component;

/** Copies the data of a period into a new dataset. It uses the permissions of the present user. */
// [impl->dsn~study-copy~6]
// [impl->dsn~study-permissions~2]
@Component
public class StudyCopy {

    /**
     * What a user selects for a study.
     *
     * @param name  the name of the new dataset
     * @param start the start of the period
     * @param end   the end of the period. It is not a part of the period.
     * @param mas   the authorities, or null for all
     * @param omit  the short names of profiles that the study does not get, or null
     */
    public record Request(String name, String start, String end, List<String> mas, List<String> omit) {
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

    StudyCopy(StoreClient store, Contexts contexts, Register register, SchemaCache schemas, Datasets datasets, Users users, SavingImports imports) {
        this.imports = imports;
        this.users = users;
        this.datasets = datasets;
        this.store = store;
        this.contexts = contexts;
        this.register = register;
        this.schemas = schemas;
    }

    /**
     * Examine the request, and calculate the complete selection.
     *
     * @param selector the version of the source
     * @param commit   the commit of this version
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
        var study = new Study(request.name(), dataset, commit, Part.parseTime(request.start()), Part.parseTime(request.end()),
                request.mas() == null ? List.of() : request.mas().stream().map(String::strip).distinct().sorted().toList());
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
        var content = copy(dataset, commit, selected, study.mas(), id);
        put(content.changes(), Study.GRAPH, study.graph(author));
        var graphs = selected.data().keySet().stream().map(Node::getURI).toList();
        var models = register.graphs(dataset, graphs).stream()
                .filter(entry -> entry.revision().equals(selected.data().get(Dependencies.link(entry).graph()).revision()))
                .map(entry -> new Register.Entry(entry.model(), entry.graph(), id, entry.version(), entry.time(), entry.type(), entry.header()))
                .toList().reversed();
        var source = users.source(dataset);
        if (source == null) {
            throw new VersionException(Code.INVALID, "The source of the study " + dataset + " is not known. Load its branch main first.");
        }
        return new Prepared(study, id, new DatasetSources.Entry(source, DatasetType.STUDY, author), content, models);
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
    // [impl->dsn~study-copy~6]
    private GraphCopies copy(String dataset, UUID commit, Contexts.Selection selected, List<String> mas, UUID id) {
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
        selected.data().forEach((name, data) -> {
            if (!selected.isNewest(data)) {
                graphs.put(name, data.revision());
            } else if (newest.contains(name)) {
                // A model can contain only a header. Then its data has no graph.
                graphs.put(name, commit);
            }
            put(infos, data.part().info(), info(data, selected, id));
        });
        return new GraphCopies(dataset, graphs, infos);
    }

    /** The commits of the source do not exist in the study. Thus all links refer to the first commit of the study. */
    private static Graph info(WorkingData data, Contexts.Selection selected, UUID id) {
        var subject = data.part().model();
        var replaced = Set.of(WorkingData.REVISION, WorkingData.USES, WorkingData.INDIRECT, WorkingData.MISSING);
        var info = GraphFactory.createDefaultGraph();
        data.info().find().filterDrop(t -> t.getSubject().equals(subject) && replaced.contains(t.getPredicate())).forEach(info::add);
        info.add(subject, WorkingData.REVISION, WorkingData.commit(id));
        // Data that the study does not contain keeps its old commit. The contexts of the study show it as missing. A boundary with a new
        // content also keeps it. Thus the study can tell that somebody made the data for a different content.
        selected.dependencies().links(data).forEach(link -> {
            var used = selected.data().get(link.graph());
            boolean isOld = used == null || used.part().kind() != Part.Kind.GRID && !selected.dependencies().isForGrids(used) && !used.revision().equals(link.revision());
            info.add(subject, WorkingData.USES, (isOld ? link : new WorkingData.Link(link.graph(), id)).node());
        });
        selected.dependencies().unknown(data).forEach(model -> info.add(subject, WorkingData.MISSING, NodeFactory.createURI(model)));
        return info;
    }

    private static void put(Changes changes, Node name, Graph graph) {
        graph.find().forEach(changes.in(name)::add);
    }
}
