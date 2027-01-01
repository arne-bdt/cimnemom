package io.github.arnebdt.cimnemom.measure;

import com.sun.management.OperatingSystemMXBean;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import de.soptim.opencgmes.cimxml.parser.CimXmlParser;
import io.github.arnebdt.cimnemom.core.exchange.cimxml.CimXmlReader;
import io.github.arnebdt.cimnemom.core.store.Entries;
import io.github.arnebdt.cimnemom.core.store.Entry;
import io.github.arnebdt.cimnemom.core.store.State;
import io.github.arnebdt.cimnemom.core.store.Store;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ForkJoinPool;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.query.QueryExecutionFactory;
import org.apache.jena.sparql.core.DatasetGraphMapLink;
import org.apache.jena.sparql.graph.GraphFactory;

/** One process of a measurement. The file measure.py starts it and describes its cases. */
public final class Measure {

    static final UUID STUDY = name("study");
    private static final Instant DAY = Instant.parse("2026-01-15T00:00:00Z");

    private Measure() {
    }

    interface Case {
        void run(Store store, ForkJoinPool threads) throws Exception;
    }

    /** Arguments: the address of the database, the folder for files, the number of threads, the case, and the arguments of the case. */
    public static void main(String[] args) throws Exception {
        var settings = new HikariConfig();
        settings.setJdbcUrl(args[0]);
        settings.setUsername("test");
        settings.setPassword("test");
        int number = Integer.parseInt(args[2]);
        settings.setMaximumPoolSize(number + 2);
        var threads = new ForkJoinPool(number);
        try (var source = new HikariDataSource(settings)) {
            long start = System.nanoTime();
            try (var store = new Store(source, Path.of(args[1]), threads)) {
                print("start of the store", start);
                select(args).run(store, threads);
            }
        } finally {
            threads.close();
        }
        memory();
    }

    private static Case select(String[] args) {
        var options = Arrays.copyOfRange(args, 4, args.length);
        return switch (args[3]) {
            case "import" -> (store, threads) -> new Import(store, threads, reader(Path.of(options[0]))).run(Path.of(options[1]), Integer.parseInt(options[2]));
            case "compare" -> (store, threads) -> new Import(store, threads, reader(Path.of(options[0]))).compare(Path.of(options[1]));
            case "read" -> (store, threads) -> read(store);
            case "study" -> (store, threads) -> study(store);
            case "small" -> (store, threads) -> Many.small(store, threads, Integer.parseInt(options[0]));
            case "daily" -> (store, threads) -> Many.daily(store, new Import(store, threads, reader(Path.of(options[0]))).eq(Path.of(options[1])), Integer.parseInt(options[2]),
                    options[3].equals("growing"));
            default -> throw new IllegalArgumentException(args[3]);
        };
    }

    private static CimXmlReader reader(Path schemas) throws IOException {
        var parser = new CimXmlParser();
        try (var files = Files.newDirectoryStream(schemas, "*.rdf")) {
            for (var file : files) {
                parser.parseAndRegisterCimProfile(file);
            }
        }
        return new CimXmlReader(parser.getCimProfileRegistry());
    }

    /** The first answer after a restart, and then usual reading of the same hour. */
    private static void read(Store store) {
        long start = System.nanoTime();
        var state = store.newest(STUDY);
        print("read the newest state with " + state.entries().all().size() + " entries", start);
        for (int i = 0; i < 5; i++) {
            start = System.nanoTime();
            value(store, state, i);
            print("one value of hour " + i, start);
        }
        for (int i = 0; i < 5; i++) {
            start = System.nanoTime();
            long rows = query(store, state.entries().at(hour(5)), """
                    PREFIX cim: <http://iec.ch/TC57/CIM100#>
                    SELECT (COUNT(*) AS ?n) { GRAPH <urn:part:grid00/EQ> { ?load cim:Equipment.EquipmentContainer ?place }
                      GRAPH <urn:part:grid00/SSH> { ?load cim:EnergyConsumer.p ?p FILTER (?p > 10) } }""");
            print("query of the large loads of a grid: " + rows, start);
        }
        for (int i = 0; i < 3; i++) {
            start = System.nanoTime();
            long rows = query(store, state.entries().at(hour(6)), """
                    PREFIX cim: <http://iec.ch/TC57/CIM100#>
                    SELECT (SUM(<http://www.w3.org/2001/XMLSchema#double>(?p)) AS ?n) { GRAPH ?ssh { ?load cim:EnergyConsumer.p ?p } }""");
            print("query of the sum of all loads of an hour: " + rows, start);
        }
        start = System.nanoTime();
        long statements = state.entries().all().stream().mapToLong(entry -> store.graph(entry.version()).size()).sum();
        print("open all entries with " + statements + " statements", start);
    }

    private static void value(Store store, State state, int hour) {
        var ssh = store.graph(state.entries().at(hour(hour)).of("grid00/SSH").getFirst().version());
        var load = ssh.find(Node.ANY, NodeFactory.createURI(Import.CIM + "EnergyConsumer.p"), Node.ANY).next();
        if (!ssh.contains(load)) {
            throw new IllegalStateException("The value is absent.");
        }
    }

    private static long query(Store store, Entries entries, String query) {
        var data = new DatasetGraphMapLink(GraphFactory.emptyGraph());
        entries.all().forEach(entry -> data.addGraph(NodeFactory.createURI("urn:part:" + entry.part()), store.graph(entry.version())));
        try (var execution = QueryExecutionFactory.create(query, org.apache.jena.query.DatasetFactory.wrap(data))) {
            return Math.round(execution.execSelect().next().getLiteral("n").getDouble());
        }
    }

    /** A new study refers to the same versions. */
    private static void study(Store store) throws Exception {
        for (int i = 0; i < 5; i++) {
            long start = System.nanoTime();
            var copy = new ArrayList<Entry>(store.newest(STUDY).entries().all());
            store.save(store.newest(UUID.randomUUID()), Entries.of(copy), UUID.randomUUID(), "Ada", "A new study", Store.Addition.NONE);
            print("new study with " + copy.size() + " entries", start);
        }
    }

    static Instant hour(int hour) {
        return DAY.plus(hour, ChronoUnit.HOURS);
    }

    static UUID name(String text) {
        return UUID.nameUUIDFromBytes(text.getBytes(StandardCharsets.UTF_8));
    }

    static void print(String text, long start) {
        System.out.printf(Locale.ROOT, "%9.3f s  %s%n", (System.nanoTime() - start) / 1e9, text);
    }

    /** What the operating system tells about this process. */
    private static void memory() throws IOException {
        System.out.printf(Locale.ROOT, "%9.1f s  processor time of Java%n",
                ((OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean()).getProcessCpuTime() / 1e9);
        Files.readAllLines(Path.of("/proc/self/status")).stream().filter(line -> line.matches("(VmHWM|RssAnon|RssFile):.*")).forEach(System.out::println);
        try (var maps = Files.lines(Path.of("/proc/self/maps"))) {
            System.out.println("mapped graph files: " + maps.filter(line -> line.contains("/graphs-")).count());
        }
    }

    static Graph checked(Graph graph, int size) {
        if (graph.size() != size) {
            throw new IllegalStateException("The difference does not belong to its named model.");
        }
        return graph;
    }
}
