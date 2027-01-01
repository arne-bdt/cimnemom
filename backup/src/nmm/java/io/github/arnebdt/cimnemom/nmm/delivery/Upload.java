package io.github.arnebdt.cimnemom.nmm.delivery;

import io.github.arnebdt.cimnemom.nmm.config.ArchiveLimits;
import io.github.arnebdt.cimnemom.nmm.delivery.Contents.Content;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.web.LimitedInputStream;
import io.github.arnebdt.cimnemom.web.SizeLimit;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Receives the files of one request. The thread of the request reads and compares. Other threads compress and store the blocks, and they put
 * each file into the run after its last block. Thus the request does not wait after each file.
 */
// [impl->dsn~archive-upload~1]
final class Upload implements DeliveredFiles {

    /** The parts that all uploads use together. */
    static final class Shared {
        private final Contents contents;
        private final DeliveryLog log;
        private final Work work;
        private final ArchiveLimits limits;
        private final ProfileNames names;
        /** The first files of a series that are on their way. The next ones wait for them, because they need a base. */
        private final ConcurrentHashMap<String, CompletableFuture<Void>> firsts = new ConcurrentHashMap<>();

        Shared(Contents contents, DeliveryLog log, Work work, ArchiveLimits limits) {
            this.contents = contents;
            this.log = log;
            this.work = work;
            this.limits = limits;
            this.names = new ProfileNames(limits.profiles());
        }
    }

    private final Shared shared;
    private final long archive;
    private final long run;
    private final String authority;
    private final Writing permission;
    private final Counter counter;
    private final List<CompletableFuture<FileResult>> results = new ArrayList<>();
    private int files;

    /** @param authority the authority of the files whose headers contain none, or null */
    Upload(Shared shared, long archive, long run, String authority, Writing permission, Counter counter) {
        this.shared = shared;
        this.archive = archive;
        this.run = run;
        this.authority = authority;
        this.permission = permission;
        this.counter = counter;
    }

    /** Counts the files and their sizes for the operator. */
    interface Counter {
        void count(FileResult.Result result, long bytes, long stored);
    }

    /** Receive all files, and wait until they are in the database. */
    List<FileResult> receive(Source source) throws IOException {
        try {
            source.send(this);
        } catch (IOException | RuntimeException e) {
            // No thread of this request must continue after the answer. The complete files stay in the run.
            results.forEach(result -> result.exceptionally(problem -> null).join());
            throw e;
        }
        CompletableFuture.allOf(results.toArray(CompletableFuture[]::new)).exceptionally(e -> null).join();
        return results.stream().map(Upload::join).toList();
    }

    private static <T> T join(CompletableFuture<T> result) {
        try {
            return result.join();
        } catch (CompletionException e) {
            throw e.getCause() instanceof RuntimeException cause ? cause : e;
        }
    }

    private void count() {
        if (++files > shared.limits.maxFiles()) {
            throw new VersionException(Code.TOO_LARGE, "The request contains more than " + shared.limits.maxFiles() + " files (setting nmm.archive.max-files).");
        }
        // The other files have no use after an error.
        results.stream().filter(CompletableFuture::isCompletedExceptionally).findFirst().ifPresent(Upload::join);
    }

    @Override
    public void ignored(String name) {
        count();
        results.add(CompletableFuture.completedFuture(new FileResult(name, FileResult.Result.IGNORED, null, null, null, null, "This is not a CIMXML file.")));
    }

    @Override
    public void damaged(String name, String message) {
        count();
        permission.require(null, List.of());
        shared.log.addDamaged(archive, run, name, message);
        counter.count(FileResult.Result.DAMAGED, 0, 0);
        results.add(CompletableFuture.completedFuture(new FileResult(name, FileResult.Result.DAMAGED, null, null, null, null, message)));
    }

    @Override
    public void xml(String name, InputStream content) throws IOException {
        count();
        var in = new BlockStream(new LimitedInputStream(content, new SizeLimit(shared.limits.maxFileSize().toBytes(), "nmm.archive.max-file-size")), (int) shared.limits.maxHeaderSize().toBytes());
        var reader = new HeaderReader(in, shared.names, shared.limits);
        DeliveryHeader header = null;
        String problem = null;
        try {
            reader.start();
            header = reader.header();
            problem = header.problem();
        } catch (UnreadableException e) {
            problem = e.getMessage();
        }
        var owner = owner(header);
        var profile = header == null ? null : header.profile();
        permission.require(owner, profiles(header));
        var known = header == null || header.identifier() == null ? null : shared.contents.known(archive, header.identifier()).orElse(null);
        var series = header == null || owner == null || profile == null ? null : owner + "|" + profile + "|" + header.isDifference();
        var first = new CompletableFuture<Void>();
        Content base = null;
        if (known != null) {
            base = known.base() == null ? known : shared.contents.find(known.base()).orElse(null);
        } else if (series != null) {
            base = base(series, first);
        }
        ContentWriter writer = null;
        try {
            writer = new ContentWriter(shared.contents, shared.work, archive, run, series, base, known);
            in.start(writer);
            if (header != null) {
                try {
                    reader.finish();
                    // The other part of the header can contain more values, also the authority.
                    header = reader.header();
                    problem = header.problem();
                    owner = owner(header);
                    profile = header.profile();
                    permission.require(owner, profiles(header));
                } catch (UnreadableException e) {
                    problem = e.getMessage();
                }
            }
            in.finish();
            writer.finish(in.blocks(), in.size());
            if (problem == null && !in.hasEnd()) {
                problem = "The end of the document is missing.";
            }
            results.add(complete(name, header, owner, profile, problem, writer, in, first, series));
        } catch (IOException | RuntimeException e) {
            leave(series, first);
            if (writer != null) {
                writer.delete();
            }
            throw e;
        }
    }

    /** The parameter of the request is only for a header without an authority. */
    private String owner(DeliveryHeader header) {
        return header == null || header.authority() == null ? authority : header.authority();
    }

    private static List<String> profiles(DeliveryHeader header) {
        return header == null ? List.of() : header.profiles();
    }

    private CompletableFuture<FileResult> complete(String name, DeliveryHeader header, String owner, String profile, String problem, ContentWriter writer, BlockStream in,
                                                   CompletableFuture<Void> first, String series) {
        var hash = in.hash();
        long size = in.size();
        var arrived = Instant.now();
        return writer.stored().thenApplyAsync(stored -> {
            var result = shared.log.add(archive, run,
                    new ReceivedFile(name, header, owner, profile, problem, writer.id(), hash, size, stored, arrived), permission);
            counter.count(result.result(), size, result.result() == FileResult.Result.KNOWN ? 0 : stored);
            return result;
        }, shared.work.threads())
                .whenComplete((result, e) -> {
                    if (e != null) {
                        deleteQuietly(writer);
                    }
                    leave(series, first);
                });
    }

    private static void deleteQuietly(ContentWriter writer) {
        try {
            writer.delete();
        } catch (RuntimeException e) {
            // The end of the run deletes the blocks. The first error is more important.
        }
    }

    /**
     * Find the base for a file. Without one, this file becomes the base for the next ones.
     *
     * @param first the signal for the end of this file
     */
    private Content base(String series, CompletableFuture<Void> first) {
        var found = shared.contents.base(archive, series, shared.limits.baseAge(), shared.limits.maxDifference());
        if (found.isPresent()) {
            return found.get();
        }
        var other = shared.firsts.putIfAbsent(archive + "|" + series, first);
        if (other != null) {
            try {
                other.get(shared.limits.uploadWait().toMillis(), TimeUnit.MILLISECONDS);
            } catch (TimeoutException | ExecutionException e) {
                // The other upload is slow. Without a base, this file only needs more space.
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new UncheckedIOException(new IOException("The service stops.", e));
            }
        }
        // Another upload can be complete since the first search.
        return shared.contents.base(archive, series, shared.limits.baseAge(), shared.limits.maxDifference()).orElse(null);
    }

    private void leave(String series, CompletableFuture<Void> first) {
        if (series != null) {
            shared.firsts.remove(archive + "|" + series, first);
        }
        first.complete(null);
    }
}
