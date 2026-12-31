package io.github.arnebdt.cimnemom.powsybl;

import com.powsybl.commons.datasource.DataSource;
import com.powsybl.triplestore.api.AbstractPowsyblTripleStore;
import com.powsybl.triplestore.api.PrefixNamespace;
import com.powsybl.triplestore.api.PropertyBag;
import com.powsybl.triplestore.api.PropertyBags;
import com.powsybl.triplestore.api.TripleStore;
import com.powsybl.triplestore.api.TripleStoreOptions;
import java.io.InputStream;
import java.io.PrintStream;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.apache.jena.graph.Node;
import org.apache.jena.sparql.core.Var;
import org.apache.jena.sparql.exec.RowSet;

/**
 * PowSyBl sends its queries to this class, and this class sends them to the NMM service. It reads one commit and changes nothing.
 *
 * <p>PowSyBl expects the literals of CIMXML without datatypes, identifiers with a "#", and the profile in the name of a graph.
 */
// [impl->dsn~powsybl-queries~6]
final class NmmTripleStore extends AbstractPowsyblTripleStore implements AutoCloseable {

    private static final String BASE = "http://cimnemom/#_";
    private static final String UUID = "urn:uuid:";
    /** The identifier of a model keeps its form. */
    private static final String MODEL = "FullModel";
    /** PowSyBl finds a boundary with the profile in its header. The headers of DCAT do not always contain it, but the service knows the boundaries. */
    private static final Pattern BOUNDARY = Pattern.compile("GRAPH \\?(\\w+) \\{\\s*\\?FullModel md:Model\\.profile \\?modelProfile \\.\\s*FILTER \\(regex\\(\\?modelProfile, \"EquipmentBoundary-\", \"i\"\\)\\)");
    /** The profiles for network codes have their own class for a boundary point. */
    private static final Pattern BOUNDARY_POINT = Pattern.compile("\\?BoundaryPoint\\s+a eu:BoundaryPoint ;\\s+eu:BoundaryPoint\\.ConnectivityNode ");
    private static final String BOUNDARY_NODE = "?BoundaryPoint eu:BoundaryPoint.ConnectivityNode|<https://cim4.eu/ns/nc#CommonResponsibilityPoint.ConnectivityNode> ";
    /**
     * A switch at a node, and other equipment that is no injection. With them, the boundary point is in a substation, for example between a line and its disconnectors.
     * PowSyBl can only join two lines at a boundary, thus it gets a usual node.
     */
    private static final String IN_STATION = "GRAPH ?switchGraph { ?switchTerminal cim:Terminal.ConnectivityNode ?%1$s ; cim:Terminal.ConductingEquipment ?switch . "
            + "?switch cim:Switch.normalOpen ?normalOpen } GRAPH ?otherGraph { ?otherTerminal cim:Terminal.ConnectivityNode ?%1$s ; cim:Terminal.ConductingEquipment ?otherEquipment . "
            + "MINUS { ?otherEquipment a cim:EquivalentInjection } } FILTER(?otherTerminal != ?switchTerminal) ";
    private static final String WITHOUT_STATIONS = "MINUS { " + IN_STATION.formatted("ConnectivityNode") + "}\n";
    private static final String INJECTIONS = "?EquivalentInjection cim:EquivalentInjection.regulationCapability ?regulationCapability";
    /** An injection replaces the grid of the other side. At a usual node, PowSyBl would use both of them. */
    private static final String WITHOUT_OTHER_SIDE = "MINUS { GRAPH ?graph { ?Terminal cim:Terminal.ConductingEquipment ?EquivalentInjection ; cim:Terminal.ConnectivityNode ?borderNode } "
            + "GRAPH ?borderGraph { ?borderNode cim:ConnectivityNode.ConnectivityNodeContainer ?borderContainer } FILTER(STRSTARTS(STR(?borderGraph), \"cgmes:boundary-file:\")) "
            + IN_STATION.formatted("borderNode") + "GRAPH ?sideGraph { ?sideTerminal cim:Terminal.ConnectivityNode ?borderNode ; cim:Terminal.ConductingEquipment ?sideEquipment . "
            + "MINUS { ?sideEquipment a cim:EquivalentInjection } } FILTER(?sideGraph != ?graph) }\n";
    /** Comparisons with a text that is a number or a boolean in the NMM service. */
    private static final Pattern NUMBER = Pattern.compile("(\\?(?:dc)?[sS]eq[12]) = \"");
    private static final Pattern REGEX = Pattern.compile("regex\\s*\\((\\?\\w+)\\s*,");
    private static final Pattern BOOLEAN = Pattern.compile("(boundaryPoint )\"(true|false)\"");

    /** The three queries for values that depend on the service status, and their columns */
    private static final String POSITION = "Switch.open";
    private static final String SWITCH = "Switch";
    private static final String OPEN = "open";
    private static final String CONNECTION = "cim:ACDCTerminal.connected";
    private static final String TERMINAL = "Terminal";
    private static final String CONNECTED = "connected";
    private static final String INJECTION = "EquivalentInjection";
    private static final String INJECTED = "EquivalentInjection.p ";

    private final Function<String, PropertyBags> source;
    private final Map<String, String> files = new HashMap<>();
    /** PowSyBl sends some queries more than one time. */
    private final Map<String, CompletableFuture<PropertyBags>> results = new ConcurrentHashMap<>();
    private final ExecutorService threads;
    private ServiceStatus service = ServiceStatus.NONE;

    NmmTripleStore(NmmClient client, NmmClient.Selection selection, NmmClient.Report report) {
        super(new TripleStoreOptions());
        for (var item : report.models()) {
            // PowSyBl finds "_EQ_" and "_BD" in the name.
            var key = item.data().split(":", 4);
            files.put(item.file(), namespaceForContexts() + key[3].replaceAll("[^A-Za-z0-9.-]", "-") + "_" + item.profile() + (key[1].equals("boundary") ? "_BD" : "") + "_.xml");
        }
        this.threads = Executors.newFixedThreadPool(client.queryThreads(), Thread.ofPlatform().daemon().name("nmm-query-", 0).factory());
        this.source = query -> {
            var rows = client.query(report, selection, query, this::read);
            return query.contains("ORDER BY") ? rows : sort(rows);
        };
    }

    /**
     * PowSyBl selects some data by the sequence of the rows, for example the busbar for a voltage control. SPARQL does not define this sequence.
     * After this method, the same data always gives the same network.
     */
    static PropertyBags sort(PropertyBags rows) {
        record Row(String key, PropertyBag bag) {
        }
        var names = rows.stream().flatMap(bag -> bag.keySet().stream()).distinct().sorted(Comparator.comparing((String name) -> name.startsWith("graph"))
                .thenComparing(Comparator.naturalOrder())).toList();
        return new PropertyBags(rows.stream().map(bag -> {
            var key = new StringBuilder();
            for (var name : names) {
                var value = bag.getOrDefault(name, "");
                key.append(value, value.indexOf('#') + 1, value.length()).append('\n');
            }
            return new Row(key.toString(), bag);
        }).sorted(Comparator.comparing(Row::key)).map(Row::bag).toList());
    }

    /**
     * Use the results of an earlier commit. The changes are all differences between the models of the two commits.
     * Only the queries that cannot show them go to the service again.
     */
    // [impl->dsn~powsybl-updates~5]
    void reuse(NmmTripleStore earlier, ChangedRows changes) {
        CompletableFuture.allOf(earlier.results.entrySet().stream().filter(entry -> entry.getValue().isDone() && !entry.getValue().isCompletedExceptionally())
                .map(entry -> CompletableFuture.runAsync(() -> changes.apply(entry.getKey(), entry.getValue().join(), this::text).ifPresent(rows -> results.putIfAbsent(entry.getKey(),
                        CompletableFuture.completedFuture(rows == entry.getValue().join() || entry.getKey().contains("ORDER BY") ? rows : sort(rows)))), threads))
                .toArray(CompletableFuture[]::new)).join();
    }

    /** Forget all other results. The network contains their data. */
    void keep(Collection<String> queries) {
        results.keySet().retainAll(queries.stream().map(query -> adapt(adjustedQuery(query))).collect(Collectors.toSet()));
    }

    /** @return the query for the data of the service */
    static String adapt(String query) {
        var text = NUMBER.matcher(query).replaceAll("str($1) = \"");
        if (query.contains("\"EquipmentBoundary-\"")) {
            // Without these nodes, PowSyBl does not connect the grids, but the power flow can have a solution all the same.
            if (!BOUNDARY.matcher(query).find() || !BOUNDARY_POINT.matcher(query).find()) {
                throw new IllegalStateException("This version of PowSyBl reads boundaries in a different way: " + query);
            }
            text = BOUNDARY.matcher(text).replaceAll("FILTER(STRSTARTS(STR(?$1), \"cgmes:boundary-file:\"))\nGRAPH ?$1 {");
            text = BOUNDARY_POINT.matcher(text).replaceAll(Matcher.quoteReplacement(BOUNDARY_NODE));
            text = atTheEnd(text, WITHOUT_STATIONS);
        }
        if (query.contains(INJECTIONS)) {
            text = atTheEnd(text, WITHOUT_OTHER_SIDE);
        }
        text = REGEX.matcher(text).replaceAll("regex(str($1),");
        return BOOLEAN.matcher(text).replaceAll("$1$2");
    }

    private static String atTheEnd(String query, String part) {
        int end = query.lastIndexOf('}');
        return query.substring(0, end) + part + query.substring(end);
    }

    private String text(String name, Node node) {
        if (node.isLiteral()) {
            return node.getLiteralLexicalForm();
        }
        var text = node.toString();
        if (text.startsWith(UUID) && !name.equals(MODEL)) {
            return BASE + text.substring(UUID.length());
        }
        return files.getOrDefault(text, text);
    }

    private PropertyBags read(RowSet rows) {
        var names = rows.getResultVars().stream().map(Var::getVarName).toList();
        var variables = rows.getResultVars().toArray(Var[]::new);
        // Most values occur many times.
        var texts = new HashMap<Node, String>();
        var result = new PropertyBags();
        // Two PropertyBags are equal if they have the same columns. Thus a set of them loses rows.
        var known = new HashSet<List<String>>();
        while (rows.hasNext()) {
            var row = rows.next();
            var bag = new PropertyBag(names, getOptions().isRemoveInitialUnderscoreForIdentifiers(), getOptions().unescapeIdentifiers());
            var values = new String[variables.length];
            for (int i = 0; i < variables.length; i++) {
                var node = row.get(variables[i]);
                if (node != null) {
                    var name = variables[i].getVarName();
                    values[i] = name.equals(MODEL) ? text(name, node) : texts.computeIfAbsent(node, n -> text(name, n));
                    bag.put(name, values[i]);
                }
            }
            // The other implementations also remove equal rows.
            if (!bag.isEmpty() && known.add(Arrays.asList(values))) {
                result.add(bag);
            }
        }
        return result;
    }

    /** Do other work with the threads of the queries. */
    <T> CompletableFuture<T> start(Supplier<T> work) {
        return CompletableFuture.supplyAsync(work, threads);
    }

    private CompletableFuture<PropertyBags> start(String query) {
        return results.computeIfAbsent(adapt(adjustedQuery(query)), text -> CompletableFuture.supplyAsync(() -> source.apply(text), threads));
    }

    /** The report contains the names of all graphs. The service would read all statements for this answer. */
    void answerWithGraphs(String query) {
        var result = new PropertyBags();
        files.values().stream().sorted().forEach(name -> {
            var bag = new PropertyBag(List.of("graph"), getOptions().isRemoveInitialUnderscoreForIdentifiers(), getOptions().unescapeIdentifiers());
            bag.put("graph", name);
            result.add(bag);
        });
        results.put(adapt(adjustedQuery(query)), CompletableFuture.completedFuture(result));
    }

    /** Send the queries at the same time, before PowSyBl needs their results. */
    void prepare(Collection<String> queries) {
        queries.forEach(this::start);
    }

    @Override
    public PropertyBags query(String query) {
        // PowSyBl can change a result.
        var rows = new PropertyBags(rows(query).stream().map(bag -> (PropertyBag) bag.clone()).toList());
        applyService(query, rows);
        return rows;
    }

    /** @return the rows with the values of the data, also for equipment that is out of service. Do not change them. */
    PropertyBags rows(String query) {
        try {
            return start(query).join();
        } catch (CompletionException e) {
            throw e.getCause() instanceof RuntimeException cause ? cause : e;
        }
    }

    /** From now on, PowSyBl gets a grid in which this equipment has no connection. */
    void setService(ServiceStatus service) {
        this.service = service;
    }

    /** The rows in memory keep the values of the data. Thus a later change of the service status, of a position or of a connection gives the correct result. */
    // [impl->dsn~powsybl-switch-service~1]
    private void applyService(String query, PropertyBags rows) {
        if (query.contains(POSITION)) {
            replace(rows, SWITCH, service.out(), Map.of(OPEN, "true"));
        } else if (query.contains(CONNECTION) && !query.contains("cim:DCTerminal")) {
            replace(rows, TERMINAL, service.terminals(), Map.of(CONNECTED, "false"));
        } else if (query.contains(INJECTED)) {
            // PowSyBl adds an injection at a boundary to the line, and then its terminal has no effect.
            replace(rows, INJECTION, service.out(), Map.of("p", "0", "q", "0", "regulationStatus", "false"));
        }
    }

    private void replace(PropertyBags rows, String column, Set<Node> out, Map<String, String> values) {
        var objects = out.stream().map(node -> text(column, node)).collect(Collectors.toSet());
        for (var row : rows) {
            if (!row.containsKey(column)) {
                throw new IllegalStateException("This version of PowSyBl reads the state of the equipment in a different way: " + row.keySet());
            }
            if (objects.contains(row.get(column))) {
                row.putAll(values);
            }
        }
    }

    @Override
    public Set<String> contextNames() {
        return Set.copyOf(files.values());
    }

    @Override
    public void close() {
        threads.shutdownNow();
    }

    @Override
    public String getImplementationName() {
        return "cimnemom";
    }

    private static UnsupportedOperationException readOnly() {
        return new UnsupportedOperationException("PowSyBl can only read the data of the NMM service. Use NmmNetworks to send a result.");
    }

    @Override
    public void read(InputStream in, String base, String contextName) {
        throw readOnly();
    }

    @Override
    public void write(DataSource target) {
        throw readOnly();
    }

    @Override
    public void print(PrintStream out) {
        files.values().forEach(out::println);
    }

    @Override
    public void clear(String contextName) {
        throw readOnly();
    }

    @Override
    public void add(String contextName, String namespace, String type, PropertyBags objects) {
        throw readOnly();
    }

    @Override
    public String add(String contextName, String namespace, String type, PropertyBag properties) {
        throw readOnly();
    }

    @Override
    public void add(TripleStore other) {
        throw readOnly();
    }

    @Override
    public void update(String query) {
        throw readOnly();
    }

    @Override
    public void addNamespace(String prefix, String namespace) {
        throw readOnly();
    }

    @Override
    public List<PrefixNamespace> getNamespaces() {
        return List.of();
    }
}
