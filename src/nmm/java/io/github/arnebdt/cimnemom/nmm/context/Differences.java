package io.github.arnebdt.cimnemom.nmm.context;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.github.arnebdt.cimnemom.nmm.config.ComparisonLimits;
import io.github.arnebdt.cimnemom.nmm.config.NmmSettings;
import io.github.arnebdt.cimnemom.nmm.context.Context.Chosen;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.web.ViewHeader;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.apache.jena.datatypes.xsd.XSDDatatype;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;
import org.apache.jena.sparql.graph.GraphFactory;
import org.apache.jena.vocabulary.RDF;
import org.springframework.stereotype.Component;

/**
 * Compares two contexts of a dataset, for example two hours, two versions or two results.
 *
 * <p>The store finds the different statements with a query. Thus the large graphs stay in the store.
 */
// [impl->dsn~context-differences~3]
@Component
public class Differences {

    /** The names of the two sides for the store. */
    private static final String HERE = "cgmes:here:";
    private static final String OTHER = "cgmes:other:";

    public enum State {
        SAME, DIFFERENT,
        /** Only the context of the request contains this data. */
        ADDED,
        /** Only the other context contains this data. */
        MISSING
    }

    public enum Kind {VALUE, NEW, DELETED}

    /** @param graph the name of the graph in the context */
    public record Compared(String graph, State state) {
    }

    /**
     * The differences of one property, or the new or deleted objects of one class.
     *
     * @param name    the property or the class
     * @param count   the number of the objects
     * @param largest the difference with the largest absolute value, or null if the values are not numbers
     * @param sum     the sum of all differences, or null if the values are not numbers
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Group(String graph, Kind kind, String name, int count, BigDecimal largest, BigDecimal sum) {
    }

    /** The members have the same names as in the results of SPARQL. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Value(String type, String value, String datatype) {

        private static Value of(Node node) {
            return node.isURI() ? new Value("uri", node.getURI(), null)
                    : node.isLiteral() ? new Value("literal", node.getLiteralLexicalForm(), node.getLiteralDatatypeURI())
                    : new Value("bnode", node.getBlankNodeLabel(), null);
        }
    }

    /** @param difference the new number minus the old number, or null if the values are not numbers */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Item(String object, List<Value> before, List<Value> after, BigDecimal difference) {
    }

    /**
     * @param commit      the commit of the context
     * @param otherCommit the commit of the other context
     * @param isLimited   true if the user cannot read all data
     */
    public record Result(UUID commit, UUID otherCommit, boolean isLimited, List<Compared> graphs, List<Group> groups, Map<Group, List<Item>> items) {

        /** The objects of one group. The largest differences are first. */
        public List<Item> items(String graph, Kind kind, String name) {
            return items.entrySet().stream().filter(entry -> entry.getKey().graph().equals(graph) && entry.getKey().kind() == kind && entry.getKey().name().equals(name))
                    .map(Map.Entry::getValue).findFirst().orElse(List.of());
        }
    }

    private record Key(String dataset, UUID commit, UUID otherCommit, boolean isLimited, Map<String, Set<ViewHeader.Part>> here, Map<String, Set<ViewHeader.Part>> other) {
    }

    /** What one graph of the context contributes to the result. */
    private record Found(Map<Group, List<Item>> items, int statements) {
    }

    private final Contexts contexts;
    private final StoreClient store;
    private final ComparisonLimits limits;
    /** The user looks at more than one group of the same result. A key names fixed versions, and only data that the user can read. */
    private final Map<Key, Result> recent = new LinkedHashMap<>(16, 0.75f, true);

    Differences(Contexts contexts, StoreClient store, NmmSettings settings) {
        this.limits = settings.comparisons();
        this.contexts = contexts;
        this.store = store;
    }

    public Result between(String dataset, ContextRequest request, ContextRequest other) {
        var here = contexts.resolve(dataset, request);
        var there = contexts.resolve(dataset, other);
        var key = new Key(dataset, here.commit(), there.commit(), here.isLimited() || there.isLimited(), parts(here, item -> item.data().revision()), parts(there, item -> item.data().revision()));
        synchronized (recent) {
            var known = recent.get(key);
            if (known != null) {
                return known;
            }
        }
        // The newest state is in the memory of the store, but the state of an old revision possibly not.
        var result = compare(key, parts(here, item -> item.source(here.commit())), parts(there, item -> item.source(there.commit())));
        synchronized (recent) {
            recent.put(key, result);
            var oldest = recent.values().iterator();
            for (var size = recent.values().stream().mapToLong(Differences::size).sum(); (size > limits.cacheStatements() || recent.size() > limits.kept()) && recent.size() > 1; ) {
                size -= size(oldest.next());
                oldest.remove();
            }
        }
        return result;
    }

    /** Also a result without a difference has a key with all names of the graphs. */
    private static long size(Result result) {
        return result.graphs().size() + result.items().values().stream().mapToLong(List::size).sum();
    }

    /** The stored graphs with their versions, by the names in the context. */
    private static Map<String, Set<ViewHeader.Part>> parts(Context context, Function<Chosen, UUID> commit) {
        return context.chosen().stream().collect(Collectors.groupingBy(item -> item.data().part().modelInContext().getURI(), TreeMap::new,
                Collectors.mapping(item -> new ViewHeader.Part(item.data().part().model().getURI(), commit.apply(item)), Collectors.toSet())));
    }

    /** @param sources the stored graphs with the commits from which the store reads them */
    private Result compare(Key key, Map<String, Set<ViewHeader.Part>> sources, Map<String, Set<ViewHeader.Part>> otherSources) {
        var names = new TreeSet<>(key.here().keySet());
        names.addAll(key.other().keySet());
        var graphs = new ArrayList<Compared>();
        var content = new HashMap<String, List<ViewHeader.Part>>();
        for (var name : names) {
            var mine = key.here().getOrDefault(name, Set.of());
            var others = key.other().getOrDefault(name, Set.of());
            var state = mine.equals(others) ? State.SAME : others.isEmpty() ? State.ADDED : mine.isEmpty() ? State.MISSING : State.DIFFERENT;
            graphs.add(new Compared(name, state));
            if (state == State.DIFFERENT) {
                content.put(HERE + name, List.copyOf(sources.get(name)));
                content.put(OTHER + name, List.copyOf(otherSources.get(name)));
            }
        }
        var items = new LinkedHashMap<Group, List<Item>>();
        var statements = 0;
        var view = ViewHeader.encode(new ViewHeader.Content(content, List.of(), null));
        var different = graphs.stream().filter(graph -> graph.state() == State.DIFFERENT).map(Compared::graph).toList();
        try (var threads = Executors.newVirtualThreadPerTaskExecutor()) {
            var after = different.stream().map(graph -> threads.submit(() -> statements(key, view, HERE, OTHER, graph))).toList();
            var before = different.stream().map(graph -> threads.submit(() -> statements(key, view, OTHER, HERE, graph))).toList();
            for (var i = 0; i < different.size(); i++) {
                var found = differences(different.get(i), result(after.get(i)), result(before.get(i)));
                statements += found.statements();
                if (statements > limits.maxStatements()) {
                    throw new VersionException(Code.TOO_LARGE, "The two states have more than " + limits.maxStatements()
                            + " different statements. Select fewer authorities, or two similar states. An administrator can increase the setting nmm.comparisons.max-statements.");
                }
                items.putAll(found.items());
            }
        }
        return new Result(key.commit(), key.otherCommit(), key.isLimited(), graphs, List.copyOf(items.keySet()), items);
    }

    /** The result of a task, or its error. */
    private static Graph result(Future<Graph> task) {
        try {
            return task.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        } catch (ExecutionException e) {
            throw e.getCause() instanceof RuntimeException cause ? cause : new IllegalStateException(e.getCause());
        }
    }

    /** The statements that only one side contains. */
    private Graph statements(Key key, String view, String side, String without, String graph) {
        return store.construct(key.dataset(), key.commit(), view, "CONSTRUCT { ?s ?p ?o } WHERE { GRAPH <" + side + graph + "> { ?s ?p ?o } FILTER NOT EXISTS { GRAPH <"
                + without + graph + "> { ?s ?p ?o } } } LIMIT " + (limits.maxStatements() + 1L));
    }

    /**
     * Some objects have no identity, for example the voltage of a node in a result. Each program gives them new identifiers.
     * Two such objects are the same if they have the same class and the same links, and if no other object has them.
     *
     * @return the old statements with the identifiers of the new objects
     */
    private static Graph paired(Graph after, Graph before) {
        var now = anonymous(after, before);
        var old = anonymous(before, after);
        var names = new HashMap<Node, Node>();
        old.forEach((links, objects) -> {
            var same = now.getOrDefault(links, List.of());
            if (objects.size() == 1 && same.size() == 1) {
                names.put(objects.getFirst(), same.getFirst());
            }
        });
        if (names.isEmpty()) {
            return before;
        }
        var result = GraphFactory.createDefaultGraph();
        before.stream().map(item -> Triple.create(names.getOrDefault(item.getSubject(), item.getSubject()), item.getPredicate(), item.getObject())).forEach(result::add);
        return result;
    }

    /** The objects without an identity that only one side contains, by their class and links. */
    private static Map<Set<Triple>, List<Node>> anonymous(Graph side, Graph other) {
        var found = new HashMap<Set<Triple>, List<Node>>();
        classes(side, other).values().stream().flatMap(List::stream).distinct().forEach(object -> {
            var links = new HashSet<Triple>();
            for (var item : side.stream(object, Node.ANY, Node.ANY).toList()) {
                if (item.getPredicate().getURI().contains("#IdentifiedObject.")) {
                    return;
                }
                if (item.getObject().isURI()) {
                    links.add(Triple.create(Node.ANY, item.getPredicate(), item.getObject()));
                }
            }
            // The class is the first link. Without a second one, nothing tells which object it is.
            if (links.size() > 1) {
                found.computeIfAbsent(links, key -> new ArrayList<>()).add(object);
            }
        });
        return found;
    }

    private static Found differences(String graph, Graph after, Graph original) {
        var before = paired(after, original);
        var items = new LinkedHashMap<Group, List<Item>>();
        var hidden = new HashSet<Node>();
        classes(after, before).forEach((type, objects) -> put(items, graph, Kind.NEW, type, objects, hidden));
        classes(before, after).forEach((type, objects) -> put(items, graph, Kind.DELETED, type, objects, hidden));
        var properties = new TreeMap<String, Map<Node, Item>>();
        var old = values(before, hidden);
        var now = values(after, hidden);
        var keys = new HashSet<>(old.keySet());
        keys.addAll(now.keySet());
        for (var key : keys) {
            var item = item(key.getSubject(), old.getOrDefault(key, List.of()), now.getOrDefault(key, List.of()));
            // Two programs can write the same number differently, for example 1 and 1.0.
            if (item.difference() == null ? !item.before().equals(item.after()) : item.difference().signum() != 0) {
                properties.computeIfAbsent(key.getPredicate().getURI(), name -> new HashMap<>()).put(key.getSubject(), item);
            }
        }
        properties.forEach((property, objects) -> {
            var list = objects.values().stream().sorted(ORDER).toList();
            var numbers = list.stream().map(Item::difference).filter(Objects::nonNull).toList();
            items.put(new Group(graph, Kind.VALUE, property, list.size(), numbers.isEmpty() ? null : numbers.getFirst(),
                    numbers.stream().reduce(BigDecimal::add).orElse(null)), list);
        });
        return new Found(items, after.size() + before.size());
    }

    private static final Comparator<Item> ORDER = Comparator.comparing((Item item) -> item.difference() == null ? BigDecimal.ONE.negate() : item.difference().abs())
            .reversed().thenComparing(Item::object);

    private static void put(Map<Group, List<Item>> items, String graph, Kind kind, String type, Collection<Node> objects, Set<Node> hidden) {
        hidden.addAll(objects);
        items.put(new Group(graph, kind, type, objects.size(), null, null), objects.stream().map(Node::toString).sorted()
                .map(object -> new Item(object, List.of(), List.of(), null)).toList());
    }

    /** The objects that have a class only on one side. An object with a different class exists on the two sides. */
    private static Map<String, List<Node>> classes(Graph side, Graph other) {
        return side.stream(Node.ANY, RDF.Nodes.type, Node.ANY).filter(type -> type.getObject().isURI() && !other.contains(type.getSubject(), RDF.Nodes.type, Node.ANY))
                .collect(Collectors.groupingBy(type -> type.getObject().getURI(), TreeMap::new, Collectors.mapping(Triple::getSubject, Collectors.toList())));
    }

    /** The values, by subject and property. */
    private static Map<Triple, List<Node>> values(Graph graph, Set<Node> hidden) {
        return graph.stream().filter(triple -> !hidden.contains(triple.getSubject()))
                .collect(Collectors.groupingBy(triple -> Triple.create(triple.getSubject(), triple.getPredicate(), Node.ANY), Collectors.mapping(Triple::getObject, Collectors.toList())));
    }

    private static Item item(Node object, List<Node> before, List<Node> after) {
        var old = number(before);
        var now = number(after);
        return new Item(object.toString(), values(before), values(after), old == null || now == null ? null : now.subtract(old).stripTrailingZeros());
    }

    private static List<Value> values(List<Node> nodes) {
        return nodes.stream().map(Value::of).sorted(Comparator.comparing(Value::value)).toList();
    }

    private static BigDecimal number(List<Node> nodes) {
        if (nodes.size() != 1 || !nodes.getFirst().isLiteral() || !(nodes.getFirst().getLiteralDatatype() instanceof XSDDatatype)
                || !nodes.getFirst().getLiteral().isWellFormed() || !(nodes.getFirst().getLiteralValue() instanceof Number)) {
            return null;
        }
        try {
            return new BigDecimal(nodes.getFirst().getLiteralLexicalForm().strip());
        } catch (NumberFormatException e) {
            // Not a number, or infinite.
            return null;
        }
    }
}
