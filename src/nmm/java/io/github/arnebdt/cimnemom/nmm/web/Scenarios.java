package io.github.arnebdt.cimnemom.nmm.web;

import io.github.arnebdt.cimnemom.data.GraphCopies;
import io.github.arnebdt.cimnemom.nmm.access.Needs;
import io.github.arnebdt.cimnemom.nmm.access.Right;
import io.github.arnebdt.cimnemom.nmm.access.Users;
import io.github.arnebdt.cimnemom.nmm.cache.SchemaCache;
import io.github.arnebdt.cimnemom.nmm.context.Contexts;
import io.github.arnebdt.cimnemom.nmm.model.ExternalNames;
import io.github.arnebdt.cimnemom.nmm.model.Part;
import io.github.arnebdt.cimnemom.nmm.model.ProfileCatalog;
import io.github.arnebdt.cimnemom.nmm.model.ProfileDescription;
import io.github.arnebdt.cimnemom.nmm.model.RuleSets;
import io.github.arnebdt.cimnemom.nmm.model.Scenario;
import io.github.arnebdt.cimnemom.nmm.model.Schemas;
import io.github.arnebdt.cimnemom.nmm.model.TimeSlots;
import io.github.arnebdt.cimnemom.nmm.model.WorkingData;
import io.github.arnebdt.cimnemom.nmm.register.Dependencies;
import io.github.arnebdt.cimnemom.nmm.register.Register;
import io.github.arnebdt.cimnemom.nmm.store.RemoteState;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.nmm.store.Version;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.Selector;
import io.github.arnebdt.cimnemom.version.Uuid7;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import java.util.UUID;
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
// [impl->dsn~scenario-copy~4]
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

    /** The shapes and their settings. */
    private static final List<String> COPIED = List.of(ProfileCatalog.SHAPES, ProfileDescription.START, RuleSets.GRAPH.getURI());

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
        return ResponseEntity.ok().eTag("\"" + commit + "\"").body(Scenario.of(dataset, store.graphOrEmpty(dataset, commit, Scenario.GRAPH)));
    }

    /** Make a scenario from the data of the selected version. */
    @Needs(Right.EDIT)
    @PostMapping("/{dataset}/scenarios")
    ResponseEntity<Scenario> create(@PathVariable String dataset, @RequestBody Request body, HttpServletRequest request) {
        if (body.name() == null || body.start() == null || body.end() == null) {
            throw new VersionException(Code.INVALID, "The members name, start and end are mandatory.");
        }
        Requests.requireValues("mas", body.mas());
        Requests.requireValues("omit", body.omit());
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
        var content = copy(dataset, commit, selected, scenario.mas(), id);
        put(content.changes(), Scenario.GRAPH, scenario.graph(version.info().author()));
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
        var info = version.info("Make a scenario from " + dataset + " at the commit " + commit);
        store.copy(scenario.name(), Selector.MAIN, store.head(scenario.name(), Selector.MAIN), id, info, content);
        register.add(scenario.name(), models);
        return ResponseEntity.created(URI.create(StoreClient.path(scenario.name(), "/scenario"))).body(scenario);
    }

    /** The store copies the data. This service makes only the information about the data. */
    // [impl->dsn~scenario-copy~4]
    private GraphCopies copy(String dataset, UUID commit, Contexts.Selection selected, List<String> mas, UUID id) {
        var graphs = new LinkedHashMap<Node, UUID>();
        var newest = store.graphs(dataset, commit).keySet();
        newest.stream().filter(name -> name.equals(TimeSlots.GRAPH) || name.toString().startsWith(Schemas.START)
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
