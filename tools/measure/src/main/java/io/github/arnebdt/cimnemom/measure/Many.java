package io.github.arnebdt.cimnemom.measure;

import io.github.arnebdt.cimnemom.core.store.Difference;
import io.github.arnebdt.cimnemom.core.store.Entries;
import io.github.arnebdt.cimnemom.core.store.Entry;
import io.github.arnebdt.cimnemom.core.store.NewVersion;
import io.github.arnebdt.cimnemom.core.store.Store;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ForkJoinPool;
import java.util.stream.IntStream;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.sparql.graph.GraphFactory;

/** Many versions of a part. */
final class Many {

    private static final int PARTS = 105;
    private static final int OBJECTS = 1000;
    private static final int CHANGES = 1000;
    private static final Node VALUE = NodeFactory.createURI("urn:value");

    private Many() {
    }

    /** Each version has 20 other values than the first one of its part. */
    static void small(Store store, ForkJoinPool threads, int number) throws Exception {
        long start = System.nanoTime();
        var bases = IntStream.range(0, PARTS).mapToObj(part -> UUID.randomUUID()).toList();
        var graphs = bases.stream().map(id -> store.write(new NewVersion(id, "small", values(OBJECTS, 0), Set.of(), null))).toList();
        var entries = threads.submit(() -> IntStream.range(0, number).parallel().mapToObj(i -> {
            int part = i % PARTS;
            var id = UUID.randomUUID();
            store.write(new NewVersion(id, "small", new Difference(values(20, i + 1), values(20, 0)).applyTo(graphs.get(part)), Set.of(), bases.get(part)));
            var from = Instant.EPOCH.plus(i / PARTS, ChronoUnit.HOURS);
            return new Entry("part" + part, from, from.plus(1, ChronoUnit.HOURS), id);
        }).toList()).get();
        Measure.print("write " + number + " small versions", start);
        start = System.nanoTime();
        var list = Entries.of(entries);
        Measure.print("make the list of the entries", start);
        start = System.nanoTime();
        store.save(store.newest(UUID.randomUUID()), list, UUID.randomUUID(), "Ada", "Many versions", Store.Addition.NONE);
        Measure.print("save " + number + " entries", start);
        start = System.nanoTime();
        long statements = entries.stream().mapToLong(entry -> store.graph(entry.version()).size()).sum();
        Measure.print("open them all, with " + statements + " statements", start);
    }

    private static Graph values(int objects, int variant) {
        var graph = GraphFactory.createDefaultGraph();
        for (int i = 0; i < objects; i++) {
            graph.add(Triple.create(NodeFactory.createURI("urn:uuid:" + new UUID(7, i)), VALUE, NodeFactory.createLiteralString(variant + "." + i)));
        }
        return graph;
    }

    /** @param isGrowing each day changes the day before, and not the first day */
    static void daily(Store store, Graph first, int days, boolean isGrowing) {
        var random = new Random(1);
        var texts = first.stream().filter(triple -> triple.getObject().isLiteral()).toList();
        var id = UUID.randomUUID();
        var base = store.write(new NewVersion(id, "EQ", first, Set.of(), null));
        var graph = base;
        long start = System.nanoTime();
        for (int day = 1; day <= days; day++) {
            var before = isGrowing ? graph : base;
            var added = GraphFactory.createDefaultGraph();
            var removed = GraphFactory.createDefaultGraph();
            for (int i = 0; i < CHANGES; i++) {
                var text = texts.get(random.nextInt(texts.size()));
                before.find(text.getSubject(), text.getPredicate(), Node.ANY).forEach(removed::add);
                added.delete(text.getSubject(), text.getPredicate(), Node.ANY);
                added.add(Triple.create(text.getSubject(), text.getPredicate(), NodeFactory.createLiteralDT(day + "." + i, text.getObject().getLiteralDatatype())));
            }
            var next = UUID.randomUUID();
            graph = store.write(new NewVersion(next, "EQ", new Difference(added, removed).applyTo(before), Set.of(), id));
            id = isGrowing ? next : id;
            if (day % 365 == 0 || day == days) {
                Measure.print(day + " daily versions", start);
            }
        }
        if (List.of(graph.size(), base.size()).stream().distinct().count() != 1) {
            throw new IllegalStateException("The number of the statements changed.");
        }
    }
}
