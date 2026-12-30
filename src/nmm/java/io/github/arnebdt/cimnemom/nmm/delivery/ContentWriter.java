package io.github.arnebdt.cimnemom.nmm.delivery;

import io.github.arnebdt.cimnemom.data.Database.DatabaseException;
import io.github.arnebdt.cimnemom.nmm.delivery.Contents.Content;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Stores the blocks of one file. If the archive has a file with the same identifier, the writer first only compares the blocks. Usually all of
 * them are equal, and then there is no compression.
 */
// [impl->dsn~archive-upload~1]
final class ContentWriter implements BlockStream.Target {

    private final Contents contents;
    private final Work work;
    private final long archive;
    private final long run;
    private final String series;
    private final Content known;
    private final List<byte[]> hashes;
    private final List<CompletableFuture<Integer>> tasks = new ArrayList<>();
    private Content base;
    /** The number of blocks that are equal to the known file. */
    private int equal;
    private Long id;

    /**
     * @param base  the content with the dictionaries, or null
     * @param known the content of a file with the same identifier, or null
     */
    ContentWriter(Contents contents, Work work, long archive, long run, String series, Content base, Content known) {
        this.contents = contents;
        this.work = work;
        this.archive = archive;
        this.run = run;
        this.series = series;
        this.base = base;
        this.known = known;
        this.hashes = known == null ? List.of() : contents.hashes(known);
    }

    @Override
    public void write(int number, byte[] block) {
        if (id == null && equal == number && number < hashes.size() && Arrays.equals(hashes.get(number), BlockStream.sha256().digest(block))) {
            equal++;
            return;
        }
        begin();
        store(number, block);
    }

    private void begin() {
        if (id != null) {
            return;
        }
        try {
            id = contents.start(archive, run, series, base);
        } catch (DatabaseException e) {
            if (!e.isReference() || base == null) {
                throw e;
            }
            // Somebody deleted the base in the meantime.
            base = null;
            id = contents.start(archive, run, series, null);
        }
        var knownBase = known == null || known.base() == null ? null : contents.find(known.base()).orElseThrow(ContentWriter::deleted);
        for (int i = 0; i < equal; i++) {
            int number = i;
            store(number, work.run(Contents.memory(known.blockSize(), knownBase), () -> contents.read(known, knownBase, number)));
        }
    }

    private static VersionException deleted() {
        return new VersionException(Code.BUSY, "Somebody deleted a file with the same identifier at this time. Send the file again.");
    }

    private void store(int number, byte[] block) {
        // An error makes all other work useless.
        tasks.stream().filter(CompletableFuture::isCompletedExceptionally).findFirst().ifPresent(CompletableFuture::join);
        long content = id;
        var dictionary = base;
        tasks.add(work.start(Contents.memory(block.length, dictionary), () -> contents.write(content, dictionary, number, block)));
    }

    /** The end of the file. If all blocks are equal, there is nothing to store. */
    void finish(int blocks, long size) {
        if (known == null || equal != blocks || blocks != hashes.size() || size != known.size()) {
            begin();
        }
    }

    /** The new content, or null if the known one has the same bytes. */
    Long id() {
        return id;
    }

    /** The number of the stored bytes, after the end of all work. */
    CompletableFuture<Long> stored() {
        return CompletableFuture.allOf(tasks.toArray(CompletableFuture[]::new)).thenApply(done -> tasks.stream().mapToLong(CompletableFuture::join).sum());
    }

    /** Wait for the work that is not complete, and delete the blocks. */
    void delete() {
        stored().exceptionally(e -> 0L).join();
        if (id != null) {
            contents.delete(id);
        }
    }
}
