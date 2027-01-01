package io.github.arnebdt.cimnemom.measure;

import de.soptim.opencgmes.cimxml.rdfs.CimProfileRegistry;
import io.github.arnebdt.cimnemom.core.exchange.CimXmlReader;
import io.github.arnebdt.cimnemom.core.store.Difference;
import io.github.arnebdt.cimnemom.core.store.Entries;
import io.github.arnebdt.cimnemom.core.store.Entry;
import io.github.arnebdt.cimnemom.core.store.GraphPacker;
import io.github.arnebdt.cimnemom.core.store.NewVersion;
import io.github.arnebdt.cimnemom.core.store.Store;
import java.io.BufferedInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinTask;
import java.util.concurrent.atomic.LongAdder;
import java.util.stream.IntStream;
import java.util.zip.ZipFile;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Triple;

/** Imports the files of large_data.py into one study, with one save at the end. The complete hour of each part is the similar version of the others. */
final class Import {

    static final String CIM = "http://iec.ch/TC57/CIM100#";
    private static final int LAST = 23;

    private final Store store;
    private final ForkJoinPool threads;
    private final CimProfileRegistry schemas;
    private final Collection<Entry> entries = new ConcurrentLinkedQueue<>();
    private final LongAdder statements = new LongAdder();
    private final LongAdder reading = new LongAdder();
    private final LongAdder writing = new LongAdder();

    Import(Store store, ForkJoinPool threads, CimProfileRegistry schemas) {
        this.store = store;
        this.threads = threads;
        this.schemas = schemas;
    }

    void run(Path folder, int grids) throws Exception {
        List<Path> files;
        try (var found = Files.list(folder)) {
            files = found.sorted().toList();
        }
        long start = System.nanoTime();
        var zips = new ArrayList<ZipFile>();
        for (int i = 0; i < grids; i++) {
            // If there are fewer files, several grids have the same content. No graph knows the graphs of other grids, thus the work is the same.
            zips.add(new ZipFile(files.get(i % files.size()).toFile()));
        }
        threads.submit(() -> ForkJoinTask.invokeAll(IntStream.range(0, grids).boxed().flatMap(i -> parts(zips.get(i), "grid%02d".formatted(i)).stream()).toList())).get();
        Measure.print("write the versions of " + entries.size() + " files with " + statements.sum() + " statements", start);
        long save = System.nanoTime();
        var before = store.newest(Measure.STUDY);
        store.save(before, Entries.of(entries), UUID.randomUUID(), "Ada", "The large import", Store.Addition.NONE);
        Measure.print("save the entries", save);
        Measure.print("IMPORT, everything is saved", start);
        System.out.printf(Locale.ROOT, "all threads together: %.1f s reading, %.1f s writing%n", reading.sum() / 1e9, writing.sum() / 1e9);
        for (var zip : zips) {
            zip.close();
        }
    }

    /** Each hour in the store must be equal to its complete file. */
    void compare(Path folder) throws Exception {
        var saved = store.newest(Measure.STUDY).entries();
        try (var zip = new ZipFile(folder.resolve("grid00.zip").toFile())) {
            for (var file : zip.stream().toList()) {
                var name = file.getName().replace(".xml", "").split("_");
                var entry = saved.at(Measure.hour(name.length == 1 ? 0 : Integer.parseInt(name[1]))).of("grid00/" + name[0]).getFirst();
                if (!Difference.between(read(zip, file.getName(), null), store.graph(entry.version())).isEmpty()) {
                    throw new IllegalStateException("The saved version is different: " + file.getName());
                }
            }
            System.out.println("All " + zip.size() + " versions of the first grid are correct.");
        }
    }

    Graph eq(Path folder) throws IOException {
        try (var zip = new ZipFile(folder.resolve("grid00.zip").toFile())) {
            return read(zip, "EQ.xml", null);
        }
    }

    private List<ForkJoinTask<?>> parts(ZipFile zip, String grid) {
        var tasks = new ArrayList<ForkJoinTask<?>>();
        tasks.add(ForkJoinTask.adapt(() -> add(zip, "EQ.xml", grid + "/EQ", null, null, Instant.MIN, Instant.MAX)));
        if (zip.size() > 1) {
            tasks.add(ForkJoinTask.adapt(() -> hours(zip, grid, "SSH")));
            tasks.add(ForkJoinTask.adapt(() -> hours(zip, grid, "TP")));
        }
        return tasks;
    }

    private void hours(ZipFile zip, String grid, String profile) {
        var base = UUID.randomUUID();
        var last = hour(zip, grid, profile, LAST, base, null);
        ForkJoinTask.invokeAll(IntStream.range(0, LAST).mapToObj(hour -> ForkJoinTask.adapt(() -> hour(zip, grid, profile, hour, UUID.randomUUID(), new Version(base, last)))).toList());
    }

    private record Version(UUID id, Graph graph) {
    }

    private Graph hour(ZipFile zip, String grid, String profile, int hour, UUID id, Version base) {
        return add(zip, "%s_%02d.xml".formatted(profile, hour), grid + "/" + profile, base, id, Measure.hour(hour), Measure.hour(hour + 1));
    }

    private Graph add(ZipFile zip, String file, String part, Version base, UUID wanted, Instant from, Instant until) {
        long start = System.nanoTime();
        var id = wanted == null ? UUID.randomUUID() : wanted;
        var graph = read(zip, file, base);
        statements.add(graph.size());
        long read = System.nanoTime();
        var saved = store.write(new NewVersion(id, part, graph, Set.of(), base == null ? null : base.id()));
        reading.add(read - start);
        writing.add(System.nanoTime() - read);
        entries.add(new Entry(part, from, until, id));
        return saved;
    }

    private Graph read(ZipFile zip, String file, Version base) {
        var added = new GraphPacker();
        var removed = new GraphPacker();
        try (var in = new BufferedInputStream(zip.getInputStream(zip.getEntry(file)), 1 << 16)) {
            CimXmlReader.read(in, schemas, header -> new CimXmlReader.Target() {
                @Override
                public void add(Triple triple) {
                    added.accept(triple);
                }

                @Override
                public void remove(Triple triple) {
                    removed.accept(triple);
                }
            });
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
        var less = removed.pack();
        var more = added.pack();
        // A full model names no other model, and it removes nothing.
        return less.isEmpty() ? more
                : Measure.checked(new Difference(more, less).applyTo(base.graph()), base.graph().size() + more.size() - less.size());
    }
}
