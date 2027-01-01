package io.github.arnebdt.cimnemom.core.store;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.lang.ref.SoftReference;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Collection;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * A folder with a few large files that contain all packed graphs. The operating system maps them into the memory. Linux limits the number of mapped
 * files, thus a graph has no own file. The folder is only a cache: the database can supply each graph again.
 */
final class GraphFiles implements AutoCloseable {

    /** A file gets a new graph until it has this size. It uses only the space on the disk that the graphs need. */
    static final int SIZE = 1 << 28;
    /** In front of each graph: a mark, the version, its kind and the number of its bytes. */
    private static final int HEADER = 32;
    private static final int MARK = 0x31504e43;

    /** A graph in the files. A version on a base has two: the added and the removed statements. */
    record Key(UUID version, boolean isRemoved) {
    }

    private static final class Segment {
        private final Path path;
        private final ByteBuffer bytes;
        /** The end of the last graph. */
        private int used;
        /** The size of the graphs that are not deleted. */
        private int living;

        private Segment(Path path, ByteBuffer bytes) {
            this.path = path;
            this.bytes = bytes;
        }
    }

    private static final class Place {
        private final Segment segment;
        private final int start;
        private final int length;
        private SoftReference<PackedGraph> graph = new SoftReference<>(null);

        private Place(Segment segment, int start, int length) {
            this.segment = segment;
            this.start = start;
            this.length = length;
        }

        /** The result is null if the bytes are damaged, for example after the computer lost its power. */
        private synchronized PackedGraph open() {
            var known = graph.get();
            if (known == null) {
                known = PackedGraph.of(segment.bytes.slice(start + HEADER, length));
                graph = new SoftReference<>(known);
            }
            return known;
        }
    }

    private final Path folder;
    private final int fileSize;
    private final FileChannel lock;
    private final Map<Key, Place> places = new ConcurrentHashMap<>();
    private Segment current;
    private long files;

    /**
     * @param versions the versions in the database. The folder loses all other ones
     * @param fileSize usually {@link #SIZE}
     * @throws IllegalStateException if a different process uses the folder
     */
    GraphFiles(Path folder, Set<UUID> versions, int fileSize) {
        this.folder = folder;
        this.fileSize = fileSize;
        try {
            Files.createDirectories(folder);
            lock = FileChannel.open(folder.resolve("lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
            if (!isLocked()) {
                lock.close();
                throw new IllegalStateException("A different server uses the folder " + folder + ". Each server needs its own folder.");
            }
            var old = new HashSet<Segment>();
            try (var found = Files.newDirectoryStream(folder, "graphs-*")) {
                for (var path : found) {
                    files = Math.max(files, Long.parseLong(folder.relativize(path).toString().substring(7)) + 1);
                    old.add(read(path, versions));
                }
            }
            old.forEach(this::tidy);
        } catch (IOException e) {
            throw new StoreException("The server cannot use the folder " + folder, e);
        }
    }

    private boolean isLocked() throws IOException {
        try {
            return lock.tryLock() != null;
        } catch (OverlappingFileLockException e) {
            return false;
        }
    }

    private Segment read(Path path, Set<UUID> versions) throws IOException {
        var segment = map(path);
        var bytes = segment.bytes;
        while (segment.used + HEADER <= bytes.limit() && bytes.getInt(segment.used) == MARK) {
            var key = new Key(new UUID(bytes.getLong(segment.used + 8), bytes.getLong(segment.used + 16)), bytes.getInt(segment.used + 4) == 1);
            int length = bytes.getInt(segment.used + 24);
            if (length < 0 || length > bytes.limit() - segment.used - HEADER) {
                break;
            }
            if (versions.contains(key.version())) {
                put(key, new Place(segment, segment.used, length));
            }
            segment.used += size(length);
        }
        return segment;
    }

    private static Segment map(Path path) throws IOException {
        try (var channel = FileChannel.open(path, StandardOpenOption.READ)) {
            return new Segment(path, channel.map(FileChannel.MapMode.READ_ONLY, 0, channel.size()).order(ByteOrder.LITTLE_ENDIAN));
        }
    }

    /** The space for a graph. The next one starts at a multiple of 8. */
    private static int size(int length) {
        return Math.addExact(length, HEADER + 7) & -8;
    }

    private synchronized void put(Key key, Place place) {
        place.segment.living += size(place.length);
        var old = places.put(key, place);
        if (old != null) {
            old.segment.living -= size(old.length);
        }
    }

    /** @return null if the folder does not contain the graph */
    PackedGraph get(Key key) {
        var place = places.get(key);
        return place == null ? null : place.open();
    }

    PackedGraph add(Key key, ByteBuffer graph) {
        try {
            return write(key, graph).open();
        } catch (IOException e) {
            throw new StoreException("The server cannot write into the folder " + folder, e);
        }
    }

    private synchronized Place write(Key key, ByteBuffer graph) throws IOException {
        int size = size(graph.limit());
        var last = current;
        if (current == null || current.used + (long) size > current.bytes.limit()) {
            var path = folder.resolve("graphs-" + files++);
            try (var file = new RandomAccessFile(path.toFile(), "rw")) {
                file.setLength(Math.max(fileSize, size));
            }
            current = map(path);
        }
        var bytes = new byte[graph.limit()];
        graph.get(0, bytes);
        var place = new Place(current, current.used, bytes.length);
        // Only this old class of Java keeps the file open if somebody interrupts the thread, for example at the end of a query.
        try (var file = new RandomAccessFile(current.path.toFile(), "rw")) {
            file.seek(place.start);
            file.write(ByteBuffer.allocate(HEADER).order(ByteOrder.LITTLE_ENDIAN).putInt(MARK).putInt(key.isRemoved() ? 1 : 0)
                    .putLong(key.version().getMostSignificantBits()).putLong(key.version().getLeastSignificantBits()).putInt(bytes.length).array());
            file.write(bytes);
        }
        current.used += size;
        put(key, place);
        if (last != null && last != current) {
            tidy(last);
        }
        return place;
    }

    /** Forget versions. A thread that reads one of them can continue. */
    void delete(Collection<UUID> versions) {
        var changed = new HashSet<Segment>();
        synchronized (this) {
            for (var version : versions) {
                for (var isRemoved : new boolean[] {false, true}) {
                    var place = places.remove(new Key(version, isRemoved));
                    if (place != null) {
                        place.segment.living -= size(place.length);
                        changed.add(place.segment);
                    }
                }
            }
        }
        changed.forEach(this::tidy);
    }

    /** If less than a half of a file is necessary, move its graphs to the current file and delete it. */
    private synchronized void tidy(Segment segment) {
        if (segment == current || segment.living >= segment.bytes.limit() / 2) {
            return;
        }
        places.forEach((key, place) -> {
            if (place.segment == segment) {
                var graph = place.open();
                if (graph == null) {
                    places.remove(key);
                } else {
                    add(key, graph.bytes());
                }
            }
        });
        try {
            Files.deleteIfExists(segment.path);
        } catch (IOException e) {
            throw new StoreException("The server cannot delete a file in the folder " + folder, e);
        }
    }

    @Override
    public void close() {
        try {
            lock.close();
        } catch (IOException e) {
            throw new StoreException("The server cannot release the folder " + folder, e);
        }
    }
}
