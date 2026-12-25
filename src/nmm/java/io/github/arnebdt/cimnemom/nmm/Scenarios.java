package io.github.arnebdt.cimnemom.nmm;

import io.github.arnebdt.cimnemom.data.GraphCopies;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.Commit;
import io.github.arnebdt.cimnemom.version.Selector;
import io.github.arnebdt.cimnemom.version.Uuid7;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.apache.jena.datatypes.xsd.XSDDatatype;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.sparql.graph.GraphFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** Makes scenarios. A scenario is a new dataset with a copy of the data for a period. */
// [impl->dsn~scenario-copy~3]
// [impl->dsn~scenario-permissions~1]
@RestController
class Scenarios {

    /**
     * @param name  the name of the new dataset
     * @param start the start of the period
     * @param end   the end of the period. It is not a part of the period.
     * @param mas   the authorities, or null for all
     * @param omit  the short names of profiles that the scenario does not get, or null
     */
    record Request(String name, String start, String end, List<String> mas, List<String> omit) {
    }

    /** The origin of a scenario. */
    record Scenario(String name, String source, UUID sourceCommit, Instant start, Instant end, List<String> mas) {

        Graph graph() {
            var graph = GraphFactory.createDefaultGraph();
            graph.add(GRAPH, SOURCE, NodeFactory.createLiteralString(source));
            graph.add(GRAPH, SOURCE_COMMIT, WorkingData.commit(sourceCommit));
            graph.add(GRAPH, START, NodeFactory.createLiteralDT(start.toString(), XSDDatatype.XSDdateTime));
            graph.add(GRAPH, END, NodeFactory.createLiteralDT(end.toString(), XSDDatatype.XSDdateTime));
            mas.forEach(authority -> graph.add(GRAPH, AUTHORITY, NodeFactory.createLiteralString(authority)));
            return graph;
        }

        static Scenario of(String name, Graph graph) {
            if (List.of(SOURCE, SOURCE_COMMIT, START, END).stream().anyMatch(property -> WorkingData.value(graph, GRAPH, property) == null)) {
                throw new VersionException(Code.NOT_FOUND, "The dataset " + name + " is not a scenario.");
            }
            return new Scenario(name, WorkingData.value(graph, GRAPH, SOURCE),
                    Selector.parseId(WorkingData.value(graph, GRAPH, SOURCE_COMMIT).replaceFirst("^urn:uuid:", "")),
                    Part.parseTime(WorkingData.value(graph, GRAPH, START)), Part.parseTime(WorkingData.value(graph, GRAPH, END)),
                    WorkingData.values(graph, GRAPH, AUTHORITY));
        }
    }

    /** The shapes and their settings. */
    private static final List<String> COPIED = List.of(ProfileCatalog.SHAPES, ProfileDescription.START, RuleSets.GRAPH.getURI());
    static final Node GRAPH = NodeFactory.createURI("cgmes:scenario");
    private static final Node CREATOR = WorkingData.property("creator");
    private static final Node SOURCE = WorkingData.property("source");
    private static final Node SOURCE_COMMIT = WorkingData.property("sourceCommit");
    private static final Node START = WorkingData.property("start");
    private static final Node END = WorkingData.property("end");
    private static final Node AUTHORITY = WorkingData.property("authority");

    private final Users users;
    private final StoreClient store;
    private final Contexts contexts;
    private final Register register;
    private final SchemaCache schemas;
    private final DatasetController datasets;

    Scenarios(StoreClient store, Contexts contexts, Register register, SchemaCache schemas,
              DatasetController datasets, Users users) {
        this.users = users;
        this.datasets = datasets;
        this.store = store;
        this.contexts = contexts;
        this.register = register;
        this.schemas = schemas;
    }

    @Needs(Right.READ)
    @GetMapping("/{dataset}/scenario")
    ResponseEntity<Scenario> get(@PathVariable String dataset, HttpServletRequest request) {
        var commit = store.resolve(dataset, Version.of(request).selector());
        return ResponseEntity.ok().eTag("\"" + commit + "\"").body(Scenario.of(dataset, store.graphOrEmpty(dataset, commit, GRAPH)));
    }

    /** Make a scenario from the data of the selected version. */
    @Needs(Right.EDIT)
    @PostMapping("/{dataset}/scenarios")
    ResponseEntity<Scenario> create(@PathVariable String dataset, @RequestBody Request body, HttpServletRequest request) {
        if (body.name() == null || body.start() == null || body.end() == null) {
            throw new VersionException(Code.INVALID, "The members name, start and end are mandatory.");
        }
        var version = Version.of(request).checkSaved();
        var commit = store.resolve(dataset, version.selector());
        var scenario = new Scenario(body.name(), dataset, commit, Part.parseTime(body.start()), Part.parseTime(body.end()),
                body.mas() == null ? List.of() : body.mas().stream().map(String::strip).distinct().sorted().toList());
        if (!scenario.start().isBefore(scenario.end())) {
            throw new VersionException(Code.INVALID, "The end of the scenario must be after its start.");
        }
        var omit = body.omit() == null ? Set.<String>of() : Set.copyOf(body.omit());
        var known = schemas.of(new RemoteState(store, dataset, commit)).schemas();
        omit.stream().filter(profile -> !known.contains(profile)).findFirst().ifPresent(profile -> {
            throw known.missing("the profile " + profile);
        });

        var id = Uuid7.create(Instant.now());
        var selected = contexts.between(dataset, version.selector(), commit, scenario.mas(), scenario.start(), scenario.end());
        selected.data().values().removeIf(data -> omit.contains(data.part().profile()));
        var content = copy(dataset, commit, selected, id);
        var origin = scenario.graph();
        origin.add(GRAPH, CREATOR, NodeFactory.createLiteralString(version.info().author()));
        put(content.changes(), GRAPH, origin);
        var graphs = selected.data().keySet().stream().map(Node::getURI).toList();
        var models = register.graphs(dataset, graphs).stream()
                .filter(entry -> entry.revision().equals(selected.data().get(Dependencies.link(entry).graph()).revision()))
                .map(entry -> new Register.Entry(entry.model(), entry.graph(), id, entry.version(), entry.time(), entry.type(), entry.header()))
                .toList().reversed();

        // All data is ready now. An error in the request thus leaves no empty dataset.
        var source = users.source(dataset);
        if (source == null) {
            throw new VersionException(Code.INVALID, "The source of the scenario " + dataset + " is not known. Load its branch main first.");
        }
        datasets.create(scenario.name(), source);
        var info = version.info().message().isEmpty()
                ? new Commit.Info(version.info().author(), "Make a scenario from " + dataset + " at the commit " + commit) : version.info();
        store.copy(scenario.name(), Selector.MAIN, store.head(scenario.name(), Selector.MAIN), id, info, content);
        register.add(scenario.name(), models);
        return ResponseEntity.created(URI.create(StoreClient.path(scenario.name(), "/scenario"))).body(scenario);
    }

    /** The dataset that a scenario comes from, or null if the graph describes no scenario. */
    static String source(Graph graph) {
        return graph.isEmpty() ? null : WorkingData.value(graph, GRAPH, SOURCE);
    }

    /** Tell if a user made this dataset as a scenario. */
    static boolean isCreator(Graph graph, String user) {
        return !graph.isEmpty() && user.equals(WorkingData.value(graph, GRAPH, CREATOR));
    }

    /** The store copies the data. This service makes only the information about the data. */
    // [impl->dsn~scenario-copy~3]
    private GraphCopies copy(String dataset, UUID commit, Contexts.Selection selected, UUID id) {
        var graphs = new LinkedHashMap<Node, UUID>();
        var newest = store.graphs(dataset, commit).keySet();
        newest.stream().filter(name -> name.equals(TimeSlots.GRAPH) || name.toString().startsWith(Schemas.START)
                || COPIED.stream().anyMatch(name.toString()::startsWith)).forEach(name -> graphs.put(name, commit));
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

    /** The commits of the source do not exist in the scenario. Thus all links refer to the first commit of the scenario. */
    private static Graph info(WorkingData data, Contexts.Selection selected, UUID id) {
        var subject = data.part().model();
        var replaced = Set.of(WorkingData.REVISION, WorkingData.USES, WorkingData.INDIRECT, WorkingData.MISSING);
        var info = GraphFactory.createDefaultGraph();
        data.info().find().filterDrop(t -> t.getSubject().equals(subject) && replaced.contains(t.getPredicate())).forEach(info::add);
        info.add(subject, WorkingData.REVISION, WorkingData.commit(id));
        // Data that the scenario does not contain keeps its old commit. The contexts of the scenario show it as missing.
        selected.dependencies().links(data).forEach(link -> info.add(subject, WorkingData.USES,
                (selected.data().containsKey(link.graph()) ? new WorkingData.Link(link.graph(), id) : link).node()));
        selected.dependencies().unknown(data).forEach(model -> info.add(subject, WorkingData.MISSING, NodeFactory.createURI(model)));
        return info;
    }

    private static void put(Changes changes, Node name, Graph graph) {
        graph.find().forEach(changes.in(name)::add);
    }
}
