package io.github.arnebdt.cimnemom.version;

import io.github.arnebdt.cimnemom.data.Blobs;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.ref.Cleaner;
import java.nio.channels.FileChannel;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.IntStream;
import org.apache.jena.graph.Graph;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * A directory with {@link PackedGraph packed graphs}. It is a cache: the database can supply each graph again. The name of a file is the
 * hash value of the data in the database. Thus a file can never belong to different data, also after somebody restores a backup.
 */
// [impl->dsn~graph-files~1]
public final class GraphFiles implements AutoCloseable {

    private static final Logger LOG = LoggerFactory.getLogger(GraphFiles.class);
    private static final String END = ".graph";
    private static final String TEMPORARY = ".tmp";
    /** The operating system can release the space of a deleted file only when nobody reads it. This part of the limit is for such files. */
    private static final int RESERVED_PART = 4;
    private static final Cleaner CLEANER = Cleaner.create();

    private static final class Entry {
        private final long size;
        /** The graph, or null if this process did not open the file. */
        private PackedGraph graph;

        private Entry(long size) {
            this.size = size;
        }
    }

    private final Path directory;
    private final long limit;
    private final List<String> names;
    private final int minTriples;
    private final FileChannel lock;
    private final Object[] locks = IntStream.range(0, 64).mapToObj(i -> new Object()).toArray();
    /** The files, from the least recently opened one. Use it only with the lock of this object. */
    private final Map<String, Entry> entries = new LinkedHashMap<>();
    private long total;
    /** The size of the deleted files that a thread possibly reads. */
    private final AtomicLong unreleased = new AtomicLong();
    /** Increases with each new file. It is the time for the selection of the least recently used file. */
    private final AtomicLong clock = new AtomicLong();

    /**
     * Use a directory. Only one server at a time can use it.
     *
     * @param limit the maximum size of all files in bytes
     * @param names the starts of the names of the graphs that use files
     */
    public GraphFiles(Path directory, long limit, List<String> names) {
        this(directory, limit, names, BaseGraphs.MIN_TRIPLES);
    }

    /** @param minTriples smaller graphs do not use files */
    public GraphFiles(Path directory, long limit, List<String> names, int minTriples) {
        this.minTriples = minTriples;
        this.directory = directory;
        this.limit = limit;
        this.names = List.copyOf(names);
        try {
            Files.createDirectories(directory);
            lock = FileChannel.open(directory.resolve("lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
            if (!lock()) {
                lock.close();
                throw new IllegalStateException("A different server uses the directory " + directory + ". Each server needs its own directory.");
            }
            findFiles();
        } catch (IOException e) {
            throw new UncheckedIOException("The server cannot use the directory " + directory, e);
        }
    }

    private boolean lock() throws IOException {
        try {
            return lock.tryLock() != null;
        } catch (OverlappingFileLockException e) {
            return false;
        }
    }

    private void findFiles() throws IOException {
        record Found(String key, long size, FileTime time) {
        }
        var found = new ArrayList<Found>();
        try (var files = Files.newDirectoryStream(directory)) {
            for (var file : files) {
                var name = file.getFileName().toString();
                if (name.endsWith(TEMPORARY)) {
                    Files.deleteIfExists(file);
                } else if (name.endsWith(END)) {
                    found.add(new Found(name.substring(0, name.length() - END.length()), Files.size(file), Files.getLastModifiedTime(file)));
                }
            }
        }
        found.sort(Comparator.comparing(Found::time));
        synchronized (this) {
            for (var file : found) {
                entries.put(file.key(), new Entry(file.size()));
                total += file.size();
            }
            makeSpace(0);
        }
    }

    /** Tell if a graph uses a file. The name can also be the name of a series. */
    public boolean accepts(String name, int triples) {
        return triples >= minTriples && accepts(name);
    }

    public boolean accepts(String name) {
        return names.stream().anyMatch(name::startsWith);
    }

    /**
     * Open a graph. If there is no correct file, make it.
     *
     * @param key    the hash value of the data
     * @param source supplies the data from the database
     */
    public Graph open(String key, Supplier<byte[]> source) {
        synchronized (locks[Math.floorMod(key.hashCode(), locks.length)]) {
            synchronized (this) {
                var entry = entries.get(key);
                if (entry != null && entry.graph != null) {
                    return entry.graph;
                }
            }
            var file = directory.resolve(key + END);
            var graph = read(file);
            if (graph != null) {
                touch(file);
                return register(key, graph);
            }
            forget(key);
            return make(key, file, source.get());
        }
    }

    private Graph make(String key, Path file, byte[] blob) {
        var packer = new GraphPacker();
        Blobs.read(blob, NodePool.NONE, packer);
        var bytes = packer.pack();
        if (bytes == null) {
            var graph = GraphContent.newGraph();
            Blobs.read(blob, new NodePool(), graph::add);
            return graph;
        }
        synchronized (this) {
            makeSpace(bytes.limit());
            if (total + unreleased.get() + bytes.limit() > limit) {
                return PackedGraph.of(bytes);
            }
            // Other threads must not use the same space.
            entries.put(key, new Entry(bytes.limit()));
            total += bytes.limit();
        }
        try {
            var temporary = directory.resolve(key + TEMPORARY);
            try (var channel = FileChannel.open(temporary, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE)) {
                for (var rest = bytes.duplicate(); rest.hasRemaining(); ) {
                    channel.write(rest);
                }
            }
            Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            var graph = read(file);
            if (graph != null) {
                return register(key, graph);
            }
        } catch (IOException e) {
            LOG.warn("The server cannot write the file {}. It keeps the graph in memory.", file, e);
        }
        forget(key);
        return PackedGraph.of(bytes);
    }

    /** Read a file. The result is null if the file does not exist or if it is damaged. */
    private static PackedGraph read(Path file) {
        try (var channel = FileChannel.open(file, StandardOpenOption.READ)) {
            var graph = channel.size() > Integer.MAX_VALUE ? null : PackedGraph.of(channel.map(FileChannel.MapMode.READ_ONLY, 0, channel.size()));
            if (graph == null) {
                LOG.warn("The file {} is damaged, or a different version of the server made it. The server makes it again.", file);
            }
            return graph;
        } catch (NoSuchFileException e) {
            return null;
        } catch (IOException e) {
            LOG.warn("The server cannot read the file {}.", file, e);
            return null;
        }
    }

    private static void touch(Path file) {
        try {
            Files.setLastModifiedTime(file, FileTime.from(Instant.now()));
        } catch (IOException e) {
            LOG.debug("The server cannot change the time of the file {}.", file, e);
        }
    }

    private synchronized PackedGraph register(String key, PackedGraph graph) {
        var old = entries.remove(key);
        total += graph.bytes() - (old == null ? 0 : old.size);
        var entry = new Entry(graph.bytes());
        entry.graph = graph;
        clock.incrementAndGet();
        graph.useClock(clock);
        entries.put(key, entry);
        return graph;
    }

    /** Delete the least recently used files until there is sufficient space. */
    private void makeSpace(long size) {
        long target = limit - limit / RESERVED_PART - size;
        if (total <= target) {
            return;
        }
        // The sort keeps the sequence of the files with an equal time.
        var oldest = entries.entrySet().stream().sorted(Comparator.comparingLong(entry -> entry.getValue().graph == null ? -1 : entry.getValue().graph.lastUse()))
                .map(Map.Entry::getKey).toList();
        for (var key : oldest) {
            if (total <= target) {
                return;
            }
            forget(key);
        }
    }

    /** Delete a file. A thread that reads it can continue. */
    private synchronized void forget(String key) {
        var entry = entries.get(key);
        if (entry == null) {
            return;
        }
        if (entry.graph != null) {
            var graph = entry.graph;
            graph.retire();
            entry.graph = null;
            // Windows does not delete a file that a process reads. The server then tries again later.
            if (!delete(key)) {
                return;
            }
            long size = entry.size;
            unreleased.addAndGet(size);
            CLEANER.register(graph, () -> unreleased.addAndGet(-size));
        } else if (!delete(key)) {
            return;
        }
        entries.remove(key);
        total -= entry.size;
    }

    private boolean delete(String key) {
        try {
            Files.deleteIfExists(directory.resolve(key + END));
            return true;
        } catch (IOException e) {
            LOG.debug("The server cannot delete the file of the graph {} now.", key, e);
            return false;
        }
    }

    /**
     * Delete the files of data that the database does not contain now.
     *
     * @param existing finds the keys in the database
     */
    public void clean(Function<Collection<String>, Set<String>> existing) {
        List<String> keys;
        synchronized (this) {
            keys = List.copyOf(entries.keySet());
        }
        var kept = existing.apply(keys);
        keys.stream().filter(key -> !kept.contains(key)).forEach(this::forget);
    }

    synchronized Map<String, Long> sizes() {
        var sizes = new HashMap<String, Long>();
        entries.forEach((key, entry) -> sizes.put(key, entry.size));
        return sizes;
    }

    @Override
    public void close() {
        try {
            lock.close();
        } catch (IOException e) {
            LOG.debug("The server cannot release the directory {}.", directory, e);
        }
    }
}
