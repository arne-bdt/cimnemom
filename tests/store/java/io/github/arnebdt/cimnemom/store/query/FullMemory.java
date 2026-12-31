package io.github.arnebdt.cimnemom.store.query;

import com.sun.management.GarbageCollectionNotificationInfo;
import java.io.OutputStream;
import java.lang.management.ManagementFactory;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;
import javax.management.NotificationEmitter;
import javax.management.openmbean.CompositeData;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.graph.impl.GraphBase;
import org.apache.jena.query.ARQ;
import org.apache.jena.riot.resultset.ResultSetLang;
import org.apache.jena.sparql.core.DatasetGraph;
import org.apache.jena.sparql.core.DatasetGraphFactory;
import org.apache.jena.util.iterator.ExtendedIterator;
import org.apache.jena.util.iterator.WrappedIterator;

/** Executes queries while other data fills nine tenths of the memory. {@link FullMemoryTest} starts this program in its own process and reads the lines. */
final class FullMemory {

    private static final int BLOCK = 100_000;
    private static final Duration LIMIT = Duration.ofMinutes(1);
    /** The memory of the loaded data */
    private static final List<byte[]> LOADED = new ArrayList<>();
    private static final AtomicInteger REQUESTED = new AtomicInteger();

    private FullMemory() {
    }

    /** A graph that makes its triples during the search, thus it needs no memory. */
    private static Graph graph(int size) {
        var name = NodeFactory.createURI("urn:p");
        return new GraphBase() {
            @Override
            protected ExtendedIterator<Triple> graphBaseFind(Triple pattern) {
                return WrappedIterator.create(IntStream.range(0, size)
                        .mapToObj(i -> Triple.create(NodeFactory.createURI("urn:" + i % 1000), name, NodeFactory.createLiteralString("the value " + i))).filter(pattern::matches).iterator());
            }
        };
    }

    private static void load(double part) {
        var java = Runtime.getRuntime();
        while (true) {
            System.gc();
            long missing = (long) (java.maxMemory() * part) - java.totalMemory() + java.freeMemory();
            if (missing < BLOCK) {
                return;
            }
            for (long i = missing / BLOCK; i > 0; i--) {
                LOADED.add(new byte[BLOCK]);
            }
        }
    }

    private static void execute(QueryWatch watch, String name, String query, DatasetGraph data) {
        try {
            watch.run(LIMIT, () -> {
                new SparqlQuery(query, "urn:base:", List.of(), List.of(), Parameters.NONE).execute(data, ResultSetLang.RS_CSV, LIMIT, OutputStream.nullOutputStream());
                return null;
            });
            System.out.println(name + ": complete");
        } catch (Exception e) {
            System.out.println(name + ": " + e.getClass().getSimpleName());
        }
    }

    public static void main(String[] arguments) throws Exception {
        ARQ.init();
        Functions.restrict();
        CorrectOptimizer.install();
        WatchedExecutor.install();
        for (var collector : ManagementFactory.getGarbageCollectorMXBeans()) {
            ((NotificationEmitter) collector).addNotificationListener((notification, nothing) -> {
                if (GarbageCollectionNotificationInfo.from((CompositeData) notification.getUserData()).getGcCause().equals("System.gc()")) {
                    REQUESTED.incrementAndGet();
                }
            }, null, null);
        }
        var data = DatasetGraphFactory.wrap(graph(2_000_000));
        load(0.6);
        try (var watch = new QueryWatch(Runtime.getRuntime().maxMemory() / 4 * 3, Duration.ofHours(1))) {
            // The import increases the used memory while others read.
            var isComplete = new AtomicBoolean();
            var reader = Thread.ofPlatform().start(() -> {
                while (!isComplete.get()) {
                    execute(watch, "export during an import", "SELECT * { ?s ?p ?o }", data);
                    execute(watch, "path during an import", "SELECT (COUNT(*) AS ?n) { <urn:a> <urn:q>* ?o ; ^<urn:p>? ?s }", data);
                }
            });
            load(0.9);
            isComplete.set(true);
            reader.join();
            execute(watch, "export", "SELECT * { ?s ?p ?o }", data);
            execute(watch, "count", "SELECT (COUNT(*) AS ?n) { ?s ?p ?o }", data);
            execute(watch, "groups", "SELECT ?s (COUNT(*) AS ?n) (MAX(CONCAT(STR(?s), ?o)) AS ?m) { ?s ?p ?o } GROUP BY ?s", data);
            execute(watch, "path", "SELECT (COUNT(*) AS ?n) { <urn:a> <urn:q>* ?o ; ^<urn:p>? ?s }", data);
            Thread.sleep(500);
            int before = REQUESTED.get();
            for (int i = 0; i < 3; i++) {
                execute(watch, "sort", "SELECT * { ?s ?p ?o } ORDER BY ?o", data);
            }
            execute(watch, "count after the sorts", "SELECT (COUNT(*) AS ?n) { ?s ?p ?o }", data);
            Thread.sleep(500);
            System.out.println("requested collections: " + (REQUESTED.get() - before));
        }
        System.out.println("loaded: " + LOADED.size());
    }
}
