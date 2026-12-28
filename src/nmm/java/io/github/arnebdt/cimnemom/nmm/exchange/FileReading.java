package io.github.arnebdt.cimnemom.nmm.exchange;

import de.soptim.opencgmes.cimxml.sparql.core.CimDatasetGraph;
import io.github.arnebdt.cimnemom.nmm.config.NmmSettings;
import io.github.arnebdt.cimnemom.nmm.model.CimXml;
import io.github.arnebdt.cimnemom.nmm.model.CimXml.Header;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import jakarta.annotation.PreDestroy;
import java.io.ByteArrayInputStream;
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
import java.util.function.Function;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Reads the files of imports at the same time. The thread of a request unzips the files, and a group of threads for all imports reads their
 * content.
 */
// [impl->dsn~import-reading~1]
@Component
public class FileReading {

    private static final int MAX_THREADS = 8;
    /** A file that needs a larger part of the memory does not wait for a thread. */
    private static final int PARTS = 8;
    private static final Duration PATIENCE = Duration.ofMinutes(5);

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
     */
    public record Received(List<CimDatasetGraph> models, List<String> names, int files) {
    }

    private final ExecutorService readers;
    private final Semaphore places;
    private final ImportMemory memory;
    private final Duration patience;

    @Autowired
    public FileReading(NmmSettings settings) {
        this(settings.parallelImports(), settings.importMemory() == null ? Runtime.getRuntime().maxMemory() / 4 : settings.importMemory().toBytes(),
                Math.min(MAX_THREADS, Runtime.getRuntime().availableProcessors()), PATIENCE);
    }

    FileReading(int imports, long memory, int threads, Duration patience) {
        if (imports < 1 || memory < 1) {
            throw new IllegalArgumentException("The settings nmm.parallel-imports and nmm.import-memory must be more than 0.");
        }
        this.places = new Semaphore(imports, true);
        this.memory = new ImportMemory(memory);
        this.readers = Executors.newFixedThreadPool(threads, Thread.ofPlatform().daemon().name("import-", 0).factory());
        this.patience = patience;
    }

    @PreDestroy
    void close() {
        readers.shutdownNow();
    }

    /** Wait for the start of an import. The caller must close the result after the commit, because the graphs need memory until then. */
    public Place enter() {
        try {
            if (!places.tryAcquire(patience.toMillis(), TimeUnit.MILLISECONDS)) {
                throw new VersionException(Code.BUSY, "The server does too many imports at the same time. Nothing changed. Try again later.");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new VersionException(Code.BUSY, "The server stops.");
        }
        return new Place();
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

        private Place() {
        }

        /** A place for the files that a client sends. */
        public Target files(CimXml cimXml) {
            return new Target() {
                @Override
                public void xml(String name, InputStream content) throws IOException {
                    add(name, content, cimXml::header, in -> List.of(cimXml.read(in, name)));
                }

                @Override
                public void jelly(String name, InputStream content) throws IOException {
                    add(name, content, in -> Optional.empty(), cimXml::readJelly);
                }
            };
        }

        private void add(String name, InputStream content, Function<InputStream, Optional<Header>> header, Function<InputStream, List<CimDatasetGraph>> reader)
                throws IOException {
            int maximum = (int) Math.min(Integer.MAX_VALUE - 16, memory.limit() / PARTS);
            var start = content.readNBytes(maximum + 1);
            memory.add(id, start.length);
            var entry = new Entry(entries.size(), name, header.apply(new ByteArrayInputStream(start)).orElse(null), reader);
            entries.add(entry);
            if (start.length <= maximum) {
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
                    problems.check(entries.size(), names());
                }
                selected = null;
                entries.stream().filter(entry -> !entry.isDone()).forEach(entry -> entry.result = readers.submit(entry));
            }
            await();
            entries.forEach(entry -> entry.addProblem(problems));
            problems.check(entries.size(), names());
            var models = new ArrayList<CimDatasetGraph>();
            var names = new ArrayList<String>();
            for (var entry : entries) {
                entry.models.forEach(model -> {
                    models.add(model);
                    names.add(entry.name);
                });
            }
            return new Received(models, names, entries.size());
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
                    if (e.code() != Code.INVALID && e.code() != Code.MODEL_CONFLICT) {
                        // This is a problem of the complete request, for example its size.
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
