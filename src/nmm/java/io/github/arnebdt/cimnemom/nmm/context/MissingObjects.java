package io.github.arnebdt.cimnemom.nmm.context;

import io.github.arnebdt.cimnemom.nmm.cache.SchemaCache;
import io.github.arnebdt.cimnemom.nmm.config.NmmSettings;
import io.github.arnebdt.cimnemom.nmm.context.Context.Chosen;
import io.github.arnebdt.cimnemom.nmm.model.Part.Kind;
import io.github.arnebdt.cimnemom.nmm.model.Part;
import io.github.arnebdt.cimnemom.nmm.model.Schemas;
import io.github.arnebdt.cimnemom.nmm.model.WorkingData.Link;
import io.github.arnebdt.cimnemom.nmm.model.WorkingData;
import io.github.arnebdt.cimnemom.nmm.store.ObjectReader;
import io.github.arnebdt.cimnemom.nmm.store.RemoteState;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import java.util.ArrayDeque;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.springframework.stereotype.Component;

/**
 * Finds the objects that the selected data uses, and that the valid version of a boundary or of common data does not contain. Data has such
 * objects only if somebody made it, or the data that it uses, for a different version.
 */
// [impl->dsn~missing-shared-objects~2]
@Component
public class MissingObjects {

    /**
     * An object that a model uses, and that the context does not contain.
     *
     * @param neededBy the name of the data that uses the object
     * @param model    the identifier of the exchanged model with this data, or null
     * @param named    the name of the data that contained the object, or the identifier of the unknown model
     */
    public record Item(String object, String neededBy, String model, String named) {
    }

    /** Which objects of a version does the context not contain? The content of all versions in a question never changes. */
    private record Lost(String dataset, SchemaCache.Key schemas, Link named, List<Link> places) {
    }

    /** Which of these objects does some data use? */
    private record Uses(Link user, Lost lost) {
    }

    /** Which objects that some data uses does the context not contain? */
    private record Unknown(String dataset, SchemaCache.Key schemas, Link user, List<Link> places) {
    }

    /** One search in a context. */
    private record Search(String dataset, Context context, SchemaCache.Key schemas) {
    }

    /** The key of the schemas at the last commit. An answer about many contexts of one commit asks the store only one time. */
    private record Known(String dataset, UUID commit, SchemaCache.Key key) {
    }

    private static final String CIMS = "http://iec.ch/TC57/1999/rdf-schema-extensions-19990926#";
    /** The property of a schema that only a link to a different object has. */
    private static final Node INVERSE = NodeFactory.createURI(CIMS + "inverseRoleName");
    private static final Node STEREOTYPE = NodeFactory.createURI(CIMS + "stereotype");
    /** The stereotype of a class whose objects a different profile creates. */
    private static final String DESCRIPTION = "Description";

    private final StoreClient store;
    private final SchemaCache schemas;
    private final int maximum;
    /** The value is null if the store does not have the version. */
    private final Map<Record, List<String>> answers;
    private volatile Known last;

    MissingObjects(StoreClient store, SchemaCache schemas, NmmSettings settings) {
        this.store = store;
        this.schemas = schemas;
        this.maximum = settings.missingObjects();
        this.answers = new LinkedHashMap<>(16, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<Record, List<String>> eldest) {
                return size() > settings.cache().missingObjects();
            }
        };
    }

    /**
     * Examine all data of a context. If the user cannot read all data, the service does not examine data for an unknown version, because the
     * answer is then not certain.
     *
     * @return for each data and version not more objects than the setting permits
     */
    public List<Item> find(String dataset, Context context) {
        if (context.bases().isEmpty()) {
            return List.of();
        }
        var search = new Search(dataset, context, key(dataset, context.commit()));
        var items = new LinkedHashMap<List<String>, Item>();
        var unknown = new LinkedHashMap<WorkingData, String>();
        var done = new LinkedHashSet<Link>();
        for (var basis : context.bases()) {
            var named = new Link(NodeFactory.createURI(basis.named()), basis.revision());
            var question = new Lost(dataset, search.schemas(), named, links(places(context, Set.of(basis.revision() == null ? "" : named.part().profile()))));
            var lost = basis.revision() == null ? null : answer(question, () -> lost(search, question));
            if (lost == null) {
                unknown.putIfAbsent(basis.user(), basis.named());
            } else if (!lost.isEmpty() && done.add(named)) {
                // Each use is an error, also in data that reaches the boundary only through other data.
                context.chosen().forEach(item -> add(items, item, basis.named(), answer(new Uses(link(item.data()), question), () -> uses(search, item, lost))));
            }
        }
        // A hidden model can contain the object.
        if (!unknown.isEmpty() && !context.isLimited()) {
            var below = below(context);
            for (var item : context.chosen()) {
                var used = below.get(item.data());
                var named = used.stream().filter(unknown::containsKey).findFirst();
                if (named.isPresent()) {
                    var places = places(context, used.stream().map(data -> data.part().profile()).collect(Collectors.toSet()));
                    add(items, item, unknown.get(named.get()), answer(new Unknown(dataset, search.schemas(), link(item.data()), links(places)), () -> unknown(search, item, places)));
                }
            }
        }
        return List.copyOf(items.values());
    }

    private static void add(Map<List<String>, Item> items, Chosen user, String named, List<String> objects) {
        var name = user.data().part().model().getURI();
        objects.forEach(object -> items.putIfAbsent(List.of(object, name), new Item(object, name, user.model() == null ? null : user.model().model(), named)));
    }

    private SchemaCache.Key key(String dataset, UUID commit) {
        var known = last;
        if (known == null || !known.dataset().equals(dataset) || !known.commit().equals(commit)) {
            known = new Known(dataset, commit, schemas.key(new RemoteState(store, dataset, commit)));
            last = known;
        }
        return known.key();
    }

    private List<String> answer(Record question, Supplier<List<String>> search) {
        synchronized (answers) {
            if (answers.containsKey(question)) {
                return answers.get(question);
            }
        }
        var answer = search.get();
        synchronized (answers) {
            answers.put(question, answer);
        }
        return answer;
    }

    private static Link link(WorkingData data) {
        return new Link(data.part().model(), data.revision());
    }

    private static List<Link> links(List<WorkingData> places) {
        return places.stream().map(MissingObjects::link).toList();
    }

    /** The data that can create the objects: the boundaries, the common data, and the grids with these profiles. */
    private static List<WorkingData> places(Context context, Set<String> profiles) {
        return context.chosen().stream().map(Chosen::data).filter(data -> data.part().kind() != Kind.GRID || profiles.contains(data.part().profile())).toList();
    }

    /**
     * Each selected data, and the selected data that it uses directly or indirectly. The data itself is the first item. A link of a topology can
     * name the operating data of a different time. Thus the series counts, and not the time.
     */
    private static Map<WorkingData, Set<WorkingData>> below(Context context) {
        var series = context.chosen().stream().collect(Collectors.toMap(item -> item.data().part().series(), item -> item));
        var below = new HashMap<WorkingData, Set<WorkingData>>();
        for (var item : context.chosen()) {
            var found = new LinkedHashSet<WorkingData>();
            var next = new ArrayDeque<>(List.of(item));
            while (!next.isEmpty()) {
                var user = next.pop();
                if (found.add(user.data())) {
                    user.links().uses().stream().map(use -> series.get(Part.of(use.graph()).orElseThrow().series())).filter(Objects::nonNull).forEach(next::add);
                }
            }
            below.put(item.data(), found);
        }
        return below;
    }

    /** The objects of the named version that the context does not contain, or null if the store does not have this version. */
    private List<String> lost(Search search, Lost question) {
        var named = question.named();
        if (!store.contains(search.dataset(), search.context().commit(), named.revision())) {
            return null;
        }
        var lost = store.construct(search.dataset(), named.revision(), "CONSTRUCT { ?s a ?t } { GRAPH <" + named.graph() + "> { ?s a ?t } }").stream().map(Triple::getSubject)
                .filter(Node::isURI).collect(Collectors.toSet());
        for (var place : created(search, places(search.context(), Set.of(named.part().profile())))) {
            reader(search).construct(lost, "CONSTRUCT { ?o a ?t } { VALUES ?o { %s } " + place + " }").forEach(t -> lost.remove(t.getSubject()));
        }
        return lost.stream().map(Node::getURI).sorted().toList();
    }

    /** The lost objects that some data has a link to, or a statement about. */
    private List<String> uses(Search search, Chosen user, List<String> lost) {
        var graph = "GRAPH <" + user.data().part().file() + ">";
        return reader(search).construct(lost.stream().map(NodeFactory::createURI).toList(), "CONSTRUCT { ?o a ?o } { { VALUES ?o { %s } " + graph + " { ?s ?p ?o } } UNION { VALUES ?o { %s } "
                + graph + " { ?o ?p ?x } } }").stream().map(t -> t.getSubject().getURI()).distinct().sorted().limit(maximum).toList();
    }

    private ObjectReader reader(Search search) {
        return new ObjectReader(store, search.dataset(), search.context().commit(), search.context().modelView());
    }

    /**
     * Nobody can read the named version. Thus each link to an object that nothing contains counts. A statement about an object counts if a
     * different profile creates the object, and if the valid boundaries contain objects of the same class.
     */
    private List<String> unknown(Search search, Chosen user, List<WorkingData> places) {
        var links = schemas(search).profiles().stream().flatMap(profile -> profile.find(Node.ANY, INVERSE, Node.ANY).mapWith(Triple::getSubject).toList().stream()).distinct().toList();
        if (links.isEmpty()) {
            return List.of();
        }
        var graph = "GRAPH <" + user.data().part().file() + ">";
        var shared = files(places.stream().filter(data -> data.part().kind() != Kind.GRID));
        var found = "{ SELECT DISTINCT ?o { VALUES ?p { " + ObjectReader.values(links) + " } " + graph + " { ?s ?p ?o } } }";
        var described = described(schemas(search), user.data().part().profile());
        if (!described.isEmpty()) {
            found = "{ " + found + " UNION { SELECT DISTINCT ?o { { SELECT DISTINCT ?c { VALUES ?c { " + ObjectReader.values(described) + " } VALUES ?b { " + shared + " } GRAPH ?b { ?x a ?c } } } "
                    + graph + " { ?o a ?c } } } }";
        }
        var filters = created(search, places).stream().map(place -> " FILTER NOT EXISTS { " + place + " }").collect(Collectors.joining());
        return store.construct(search.dataset(), search.context().commit(), search.context().modelView(), "CONSTRUCT { ?o a ?o } { " + found + " FILTER(isIRI(?o))" + filters + " } LIMIT " + maximum)
                .stream().map(t -> t.getSubject().getURI()).sorted().toList();
    }

    /** Patterns for the places that create an object ?o. A place that only describes the object, for example a topology a connectivity node, does not count. */
    private List<String> created(Search search, List<WorkingData> places) {
        var all = schemas(search);
        return places.stream().collect(Collectors.groupingBy(data -> described(all, data.part().profile()), LinkedHashMap::new, Collectors.toList())).entrySet().stream()
                .map(group -> "VALUES ?g { " + files(group.getValue().stream()) + " } GRAPH ?g { ?o a ?t }" + (group.getKey().isEmpty() ? ""
                        : " FILTER(?t NOT IN (" + group.getKey().stream().map(type -> "<" + type + ">").collect(Collectors.joining(", ")) + "))")).toList();
    }

    private static String files(Stream<WorkingData> places) {
        return ObjectReader.values(places.map(data -> data.part().file()).toList());
    }

    private Schemas schemas(Search search) {
        return schemas.of(new RemoteState(store, search.dataset(), search.context().commit())).schemas();
    }

    /** The classes that a profile only describes. A different profile creates their objects. */
    private static List<Node> described(Schemas schemas, String name) {
        var profile = schemas.profile(name);
        return profile == null ? List.of() : profile.find(Node.ANY, STEREOTYPE, Node.ANY).filterKeep(t -> t.getObject().isLiteral() && t.getObject().getLiteralLexicalForm().equals(DESCRIPTION))
                .mapWith(Triple::getSubject).toList().stream().distinct().sorted(Comparator.comparing(Node::toString)).toList();
    }
}
