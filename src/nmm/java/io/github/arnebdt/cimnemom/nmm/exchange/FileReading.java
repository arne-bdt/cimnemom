package io.github.arnebdt.cimnemom.nmm.exchange;

import de.soptim.opencgmes.cimxml.sparql.core.CimDatasetGraph;
import io.github.arnebdt.cimnemom.nmm.model.CimXml;
import io.github.arnebdt.cimnemom.nmm.model.CimXml.Header;
import io.github.arnebdt.cimnemom.text.TextLimitException;
import io.github.arnebdt.cimnemom.text.RequestTexts;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.web.Slots;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.SequenceInputStream;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

/**
 * Reads the files of imports at the same time. The thread of a request unzips the files, and a group of threads for all imports reads their
 * content.
 */
// [impl->dsn~import-reading~2]
public class FileReading implements AutoCloseable {

    /** Takes the files of a request, one after the other. */
    public interface Target {

        /** @param name the name of the file for a message, or null */
        void xml(String name, InputStream content) throws IOException;

        void jelly(String name, InputStream content) throws IOException;
    }

    /**
     * The models of a request.
     *
     * @param names the name of the file of each model. A name is null if the request has no names.
     * @param files the number of files
     * @param texts the limits for the work with all these files
     */
    public record Received(List<CimDatasetGraph> models, List<String> names, int files, RequestTexts texts) {
    }

    private final ExecutorService readers;
    private final Semaphore places;
    private final Slots userPlaces;
    private final ImportMemory memory;
    private final int largestFile;
    private final int maxModels;
    private final Duration patience;

    /**
     * @param imports     the number of imports at the same time
     * @param userImports the number of imports of one user at the same time
     * @param memory      the maximum number of bytes for the files of all imports together
     * @param largestFile a file with more bytes does not wait for a thread
     * @param maxModels   the number of models in the Jelly files of one import
     * @param patience    the time that an import waits for the end of others
     */
    public FileReading(int imports, int userImports, long memory, long largestFile, int threads, int maxModels, Duration patience) {
        this.userPlaces = new Slots(userImports, patience, () -> new VersionException(Code.TOO_MANY, "You already do " + userImports
                + " imports at the same time (setting nmm.max-imports). Nothing changed. Try again after the end of one of them."));
        this.maxModels = maxModels;
        this.places = new Semaphore(imports, true);
        this.memory = new ImportMemory(memory);
        this.readers = Executors.newFixedThreadPool(threads, Thread.ofPlatform().daemon().name("import-", 0).factory());
        this.largestFile = Math.toIntExact(largestFile);
        this.patience = patience;
    }

    @Override
    public void close() {
        readers.shutdownNow();
    }

    /**
     * Wait for the start of an import. The caller must close the result after the commit, because the graphs need memory until then.
     *
     * @param user the name of the user, or null if all users are the same
     * @param name the name of the import for the log
     */
    // [impl->dsn~import-places~1]
    public Place enter(String user, String name) {
        // The place of the user comes first. Thus an import that waits for others of the same user does not stop a different user.
        var own = user == null ? null : userPlaces.enter(user);
        try {
            awaitPlace();
        } catch (RuntimeException | Error e) {
            if (own != null) {
                own.close();
            }
            throw e;
        }
        return new Place(own, name);
    }

    private void awaitPlace() {
        try {
            if (!places.tryAcquire(patience.toMillis(), TimeUnit.MILLISECONDS)) {
                throw new VersionException(Code.BUSY, "The server does too many imports at the same time (setting nmm.parallel-imports). Nothing changed. Try again later.");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new VersionException(Code.BUSY, "The server stops.");
        }
    }

    /**
     * Keep the start of a body in memory. A large one counts together with the files of all imports, but it never waits for them. The caller must close
     * the result.
     */
    // [impl->dsn~request-limits~4]
    public Kept keep() {
        return new Kept();
    }

    /** A body that the service can need more than one time. */
    public final class Kept implements AutoCloseable {

        /** The bytes in the memory of the imports. */
        private long counted;
        private boolean isComplete;

        private Kept() {
        }

        /**
         * @param small a body with not more bytes does not count
         * @return the first bytes of the body, not more than the limit. There are fewer bytes if the imports need the memory.
         */
        public byte[] read(InputStream in, long limit, long small) throws IOException {
            var out = new ByteArrayOutputStream();
            var buffer = new byte[1 << 16];
            while (out.size() < limit) {
                int bytes = in.read(buffer, 0, (int) Math.min(buffer.length, limit - out.size()));
                if (bytes < 0) {
                    isComplete = true;
                    break;
                }
                out.write(buffer, 0, bytes);
                if (out.size() > small) {
                    long more = out.size() - counted;
                    if (!memory.addIfFree(more)) {
                        break;
                    }
                    counted += more;
                }
            }
            return out.toByteArray();
        }

        /** Tell if the memory contains the complete body. */
        public boolean isComplete() {
            return isComplete;
        }

        @Override
        public void close() {
            memory.release(counted);
            counted = 0;
        }
    }

    /** The number of users with an import */
    int users() {
        return userPlaces.size();
    }

    int freePlaces() {
        return places.availablePermits();
    }

    long usedMemory() {
        return memory.used();
    }

    /** One import. Only the thread of the request uses it. */
    public final class Place implements AutoCloseable {

        private final long id = memory.start();
        private final List<Entry> entries = new ArrayList<>();
        /** The files that the threads can still read, or null for all. */
        private volatile Set<Integer> selected;
        private final Slots.Slot own;
        private final RequestTexts texts;
        private final AtomicInteger models = new AtomicInteger();

        private Place(Slots.Slot own, String name) {
            this.own = own;
            this.texts = new RequestTexts(name);
        }

        // [impl->dsn~import-files~1]
        private void countModel() {
            if (models.incrementAndGet() > maxModels) {
                throw new VersionException(Code.TOO_LARGE, "The Jelly files contain more than " + maxModels + " models (setting nmm.max-import-files).");
            }
        }

        /** A place for the files that a client sends. */
        public Target files(CimXml cimXml) {
            return new Target() {
                @Override
                public void xml(String name, InputStream content) throws IOException {
                    add(name, content, in -> cimXml.header(in, texts), in -> List.of(cimXml.read(in, texts, name == null ? CimXml.MODEL : name)));
                }

                @Override
                public void jelly(String name, InputStream content) throws IOException {
                    add(name, content, in -> Optional.empty(), in -> cimXml.readJelly(in, texts, name == null ? CimXml.MODEL : name, Place.this::countModel));
                }
            };
        }

        private void add(String name, InputStream content, Function<InputStream, Optional<Header>> header, Function<InputStream, List<CimDatasetGraph>> reader)
                throws IOException {
            var start = content.readNBytes(largestFile + 1);
            memory.add(id, start.length);
            var entry = new Entry(entries.size(), name, header.apply(new ByteArrayInputStream(start)).orElse(null), reader);
            entries.add(entry);
            if (start.length <= largestFile) {
                entry.content = start;
                entry.result = readers.submit(entry);
            } else {
                // A copy of this file would need too much memory.
                entry.read(new SequenceInputStream(new ByteArrayInputStream(start), new CountedStream(content)));
            }
        }

        /**
         * Wait for all files.
         *
         * @param test finds the files with incorrect links from the headers. If there are some, the threads do not start to read more files.
         * @throws VersionException if a file is not correct
         */
        public Received finish(Function<List<Header>, ModelLinks> test) {
            var problems = new FileProblems();
            var headers = entries.stream().map(entry -> entry.header).toList();
            // Without all identifiers, nobody knows if a link is incorrect.
            var links = headers.contains(null) ? null : test.apply(headers);
            if (links != null && !links.problems().isEmpty()) {
                var concerned = links.problems().keySet();
                selected = Set.copyOf(concerned);
                await();
                // The header can continue after the differences.
                if (concerned.stream().map(entries::get).allMatch(entry -> entry.models == null || entry.models.stream().map(Header::of).allMatch(entry.header::equals))) {
                    entries.forEach(entry -> entry.addProblem(problems));
                    links.report(problems);
                    problems.check(entries.size(), "file", names());
                }
                selected = null;
                entries.stream().filter(entry -> !entry.isDone()).forEach(entry -> entry.result = readers.submit(entry));
            }
            await();
            entries.forEach(entry -> entry.addProblem(problems));
            problems.check(entries.size(), "file", names());
            var models = new ArrayList<CimDatasetGraph>();
            var names = new ArrayList<String>();
            for (var entry : entries) {
                entry.models.forEach(model -> {
                    models.add(model);
                    names.add(entry.name);
                });
            }
            return new Received(models, names, entries.size(), texts);
        }

        private FileProblems.Names names() {
            return new FileProblems.Names() {
                @Override
                public String file(int position) {
                    return entries.get(position).name;
                }

                @Override
                public String model(int position) {
                    var header = entries.get(position).header;
                    return header == null ? null : header.model();
                }
            };
        }

        private void await() {
            for (var entry : entries) {
                try {
                    if (entry.result != null) {
                        entry.result.get();
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new VersionException(Code.BUSY, "The server stops.");
                } catch (ExecutionException e) {
                    throw e.getCause() instanceof RuntimeException cause ? cause : new IllegalStateException(e.getCause());
                }
            }
        }

        private void awaitEnd(Entry entry) {
            try {
                if (entry.result != null) {
                    entry.result.get();
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (ExecutionException e) {
                // The client gets the first error.
            }
        }

        /** Release the memory. After an error, the threads do not start to read the files that wait. */
        @Override
        public void close() {
            selected = Set.of();
            try {
                for (var entry : entries) {
                    awaitEnd(entry);
                }
            } finally {
                entries.clear();
                memory.end(id);
                places.release();
                if (own != null) {
                    own.close();
                }
                texts.close();
            }
        }

        /** Counts the bytes of a file that nobody copies. Its graph needs memory. */
        private final class CountedStream extends FilterInputStream {

            private CountedStream(InputStream in) {
                super(in);
            }

            @Override
            public int read() throws IOException {
                int value = super.read();
                memory.add(id, value < 0 ? 0 : 1);
                return value;
            }

            @Override
            public int read(byte[] buffer, int offset, int length) throws IOException {
                int bytes = super.read(buffer, offset, length);
                memory.add(id, Math.max(bytes, 0));
                return bytes;
            }
        }

        private final class Entry implements Runnable {

            private final int position;
            private final String name;
            /** The header from the start of the file, or null if there is none. */
            private final Header header;
            private final Function<InputStream, List<CimDatasetGraph>> reader;
            private volatile byte[] content;
            private volatile Future<?> result;
            private volatile List<CimDatasetGraph> models;
            private volatile VersionException problem;

            private Entry(int position, String name, Header header, Function<InputStream, List<CimDatasetGraph>> reader) {
                this.position = position;
                this.name = name;
                this.header = header;
                this.reader = reader;
            }

            private boolean isDone() {
                return models != null || problem != null;
            }

            @Override
            public void run() {
                var only = selected;
                if (only == null || only.contains(position)) {
                    read(new ByteArrayInputStream(content));
                    content = null;
                }
            }

            private void read(InputStream in) {
                try {
                    models = reader.apply(in);
                } catch (VersionException e) {
                    // The size and the time are problems of the complete request.
                    if (e.code() != Code.INVALID && e.code() != Code.MODEL_CONFLICT && !(e instanceof TextLimitException)) {
                        throw e;
                    }
                    problem = e;
                }
            }

            private void addProblem(FileProblems problems) {
                if (problem != null) {
                    problems.add(position, problem);
                }
            }
        }
    }
}
