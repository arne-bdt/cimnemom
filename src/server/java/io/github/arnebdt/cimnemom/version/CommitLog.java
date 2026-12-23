package io.github.arnebdt.cimnemom.version;

import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import org.apache.jena.shared.JenaException;
import tools.jackson.databind.json.JsonMapper;

/**
 * The permanent storage of one dataset: a log that only grows, and one RDF Patch file for each commit.
 *
 * <p>An event is valid when its line in the log is complete. The patch file is on the disk before the line.
 * Thus an interruption can leave an unused patch file or an incomplete last line, but never a damaged commit.
 */
// [impl->dsn~commit-log~2]
final class CommitLog implements AutoCloseable {

    /**
     * One line of the log.
     *
     * @param commit the new commit, or null if the event only moves a name
     * @param target the commit that the branch or tag points to, or null if the event deletes it
     */
    record Event(Type type, String name, UUID target, Commit commit, Instant time, String author) {
        enum Type { BRANCH, TAG }
    }

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final Path patches;
    private final FileChannel log;
    private final FileLock lock;
    private final List<Event> events = new ArrayList<>();

    CommitLog(Path directory) throws IOException {
        patches = Files.createDirectories(directory.resolve("patches"));
        log = FileChannel.open(directory.resolve("log.jsonl"),
                StandardOpenOption.CREATE, StandardOpenOption.READ, StandardOpenOption.WRITE);
        lock = log.tryLock();
        if (lock == null) {
            log.close();
            throw new IOException("A different process uses the dataset in " + directory);
        }
        readEvents();
    }

    private void readEvents() throws IOException {
        byte[] content = Channels.newInputStream(log).readAllBytes();
        int start = 0;
        for (int i = 0; i < content.length; i++) {
            if (content[i] == '\n') {
                events.add(JSON.readValue(new String(content, start, i - start, StandardCharsets.UTF_8), Event.class));
                start = i + 1;
            }
        }
        // An incomplete last line is an event that did not finish.
        log.truncate(start);
        log.position(start);
    }

    /** The events that were in the log when it was opened. */
    List<Event> events() {
        return List.copyOf(events);
    }

    /** Store an event. When this method returns, the event is on the disk. */
    void append(Event event, Changes changes) {
        try {
            if (event.commit() != null) {
                writePatch(event.commit().id(), changes);
            }
            long start = log.position();
            try {
                var line = ByteBuffer.wrap((JSON.writeValueAsString(event) + "\n").getBytes(StandardCharsets.UTF_8));
                while (line.hasRemaining()) {
                    log.write(line);
                }
                log.force(true);
            } catch (IOException e) {
                log.truncate(start);
                log.position(start);
                throw e;
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private Path patchFile(UUID commit) {
        return patches.resolve(commit + ".rdfp.gz");
    }

    private void writePatch(UUID commit, Changes changes) throws IOException {
        try (var channel = FileChannel.open(patchFile(commit), StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
            var zip = new GZIPOutputStream(new BufferedOutputStream(Channels.newOutputStream(channel)));
            changes.write(zip);
            zip.finish();
            zip.flush();
            channel.force(true);
        }
        // Some values are possible in memory but not in RDF Patch, for example an incorrect language tag.
        // Such a commit would be different after a restart, or the server could not read it.
        if (!canReadAgain(commit, changes)) {
            Files.delete(patchFile(commit));
            throw new VersionException(Code.INVALID, "The change contains an IRI, a literal or a language tag that is not correct RDF.");
        }
        forceDirectory();
    }

    private boolean canReadAgain(UUID commit, Changes changes) {
        try {
            return readPatch(commit).graphs().equals(changes.graphs());
        } catch (JenaException | IllegalArgumentException | VersionException e) {
            return false;
        }
    }

    /** Make the name of a new file permanent. Windows does not support this and does not need it. */
    private void forceDirectory() {
        try (var directory = FileChannel.open(patches, StandardOpenOption.READ)) {
            directory.force(true);
        } catch (IOException e) {
            // The operating system does not support this for a directory.
        }
    }

    Changes readPatch(UUID commit) {
        try (var in = new GZIPInputStream(new BufferedInputStream(Files.newInputStream(patchFile(commit))))) {
            return Changes.read(in);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public void close() throws IOException {
        lock.release();
        log.close();
    }
}
