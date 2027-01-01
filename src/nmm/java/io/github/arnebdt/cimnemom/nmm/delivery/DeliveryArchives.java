package io.github.arnebdt.cimnemom.nmm.delivery;

import io.github.arnebdt.cimnemom.data.Database;
import io.github.arnebdt.cimnemom.data.Database.DatabaseException;
import io.github.arnebdt.cimnemom.nmm.config.ArchiveLimits;
import io.github.arnebdt.cimnemom.version.Selector;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.web.Slots;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.io.IOException;
import java.io.OutputStream;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** The archives for delivered grid models. An import into an archive changes no dataset. */
// [impl->dsn~archive-runs~1]
public final class DeliveryArchives implements AutoCloseable {

    private static final Logger LOG = LoggerFactory.getLogger(DeliveryArchives.class);
    private static final Pattern PROFILE = Pattern.compile("[A-Za-z0-9._-]{1,50}");

    private final ArchiveLimits limits;
    private final MeterRegistry meters;
    private final Database database;
    private final Work work;
    private final Contents contents;
    private final DeliveryLog log;
    private final DeliveryQueries queries;
    private final Upload.Shared shared;
    private final Slots uploads;
    private final Slots uploadsOfUser;
    private final Slots downloads;

    /** @param database null if the service has no database. Then there are no archives. */
    public DeliveryArchives(Database database, ArchiveLimits limits, MeterRegistry meters) {
        this.database = database;
        this.limits = limits;
        this.meters = meters;
        this.work = new Work(limits);
        this.contents = new Contents(database);
        this.log = new DeliveryLog(database, new SetBuilder(limits.profilesWithoutOwnSet(), limits.maxChain(), limits.maxValidity()));
        this.queries = new DeliveryQueries(database, limits);
        this.shared = new Upload.Shared(contents, log, work, limits);
        this.uploads = new Slots(limits.parallelUploads(), limits.uploadWait(), "uploads");
        this.uploadsOfUser = new Slots(limits.maxUploads(), limits.uploadWait(), "uploads of this user");
        this.downloads = new Slots(limits.maxDownloads(), limits.uploadWait(), "downloads of this user");
    }

    private void requireDatabase() {
        if (database == null) {
            throw new VersionException(Code.BUSY, "Delivery archives need a PostgreSQL database. This service keeps its data only in memory.");
        }
    }

    public List<DeliveryArchive> archives() {
        requireDatabase();
        return log.archives();
    }

    public DeliveryArchive archive(String name) {
        requireDatabase();
        return log.archive(name).orElseThrow(() -> new VersionException(Code.NOT_FOUND, "There is no delivery archive " + name));
    }

    /**
     * Make an archive or change its settings.
     *
     * @param profiles the short names of the profiles that a complete set needs
     * @param longest  the longest period of a set
     */
    public DeliveryArchive put(String name, List<String> profiles, Duration longest) {
        requireDatabase();
        if (!Selector.isName(name)) {
            throw new VersionException(Code.INVALID, "This name is not permitted for a delivery archive: " + name);
        }
        if (profiles == null || profiles.isEmpty() || profiles.size() > limits.maxProfiles() || !profiles.stream().allMatch(profile -> profile != null && PROFILE.matcher(profile).matches())) {
            throw new VersionException(Code.INVALID, "The archive needs the short names of the profiles of a complete set, for example EQ, SSH and TP. The limit is "
                    + limits.maxProfiles() + " (setting nmm.archive.max-profiles).");
        }
        if (longest == null || longest.toSeconds() < 1 || longest.compareTo(limits.longestSet()) > 0) {
            throw new VersionException(Code.INVALID, "The longest period of a set must be from PT1S to " + limits.longestSet() + ", for example PT1H.");
        }
        log.put(name, profiles.stream().distinct().sorted().toList(), longest);
        return archive(name);
    }

    public void delete(DeliveryArchive archive) {
        log.delete(archive);
    }

    /** Start an import. The client can then send files with more than one request, also at the same time. */
    public UUID start(DeliveryArchive archive, String author, String process) {
        for (long run : log.forgotten(archive.id(), limits.runTimeout())) {
            LOG.warn("The archive {} closes an import, because no file came for {}.", archive.name(), limits.runTimeout());
            log.end(archive, run, "No file came for " + limits.runTimeout() + ".", null);
        }
        return log.start(archive.id(), author, process);
    }

    private DeliveryLog.OpenRun run(DeliveryArchive archive, UUID id) {
        return log.run(archive.id(), id).orElseThrow(() -> new VersionException(Code.NOT_FOUND, "There is no import " + id + " in the delivery archive " + archive.name() + "."));
    }

    /** Only the author can change an import, or a user who can write all data of the archive. For all others without a permission, it does not exist. */
    // [impl->dsn~archive-permissions~1]
    private DeliveryLog.OpenRun runToChange(DeliveryArchive archive, UUID id, Reading reading, Writing permission) {
        var run = run(archive, id);
        if (!run.author().equals(reading.user())) {
            // An import can have many files. The usual client must not read all of them again for each request.
            if (!reading.canReadAll()) {
                details(archive, id, reading);
            }
            permission.require(null, List.of());
        }
        return run;
    }

    /**
     * Receive files. After an error, the files that are complete stay in the run, and the client can send them again.
     *
     * @param authority the authority of the files whose headers contain none, or null
     */
    public List<FileResult> upload(DeliveryArchive archive, UUID id, String authority, Reading reading, Writing permission, DeliveredFiles.Source source) throws IOException {
        var run = runToChange(archive, id, reading, permission);
        if (run.status() != Runs.Status.OPEN) {
            throw new VersionException(Code.EXISTS, "This import has an end. Start a new one for more files.");
        }
        var result = new Object() {
            private List<FileResult> files;
        };
        // A slow client must not use the places of other users.
        uploadsOfUser.run(owner(reading), () -> uploads.run("all", () -> result.files = new Upload(shared, archive.id(), run.id(), authority, permission, this::count).receive(source)));
        return result.files;
    }

    private static String owner(Reading reading) {
        return reading.user() == null ? "" : reading.user();
    }

    /** @param stored the number of the compressed bytes. It is zero for a file that the archive had before. */
    // [impl->dsn~archive-metrics~1]
    private void count(FileResult.Result result, long bytes, long stored) {
        Counter.builder("cimnemom.archive.files").description("The files that arrived in the delivery archives").tag("result", result.name().toLowerCase(Locale.ROOT))
                .register(meters).increment();
        Counter.builder("cimnemom.archive.received").description("The size of these files without compression").baseUnit("bytes").register(meters).increment(bytes);
        Counter.builder("cimnemom.archive.stored").description("The size of the new files in the database").baseUnit("bytes").register(meters).increment(stored);
    }

    /**
     * Close an import and make its sets.
     *
     * @param files the number of files that the client sent, or null. If the archive has a different number, the import stays open.
     */
    public Runs.Details end(DeliveryArchive archive, UUID id, Integer files, Reading reading, Writing permission) {
        var run = runToChange(archive, id, reading, permission);
        // The author sent all files, or another user with a permission for all of them.
        log.end(archive, run.id(), null, files);
        return details(archive, id, reading);
    }

    /** Close an import without sets. */
    public void fail(DeliveryArchive archive, UUID id, String error) {
        log.end(archive, run(archive, id).id(), error, null);
    }

    /** Delete an import and all data that no other import needs. */
    public Runs.Deleted delete(DeliveryArchive archive, UUID id, Writing permission) {
        long run = run(archive, id).id();
        try {
            return log.delete(archive, run, permission);
        } catch (DatabaseException e) {
            if (e.isReference()) {
                throw new VersionException(Code.BUSY, "An upload started to use a file of this import as its base. The archive deleted nothing. Try again later.");
            }
            throw e;
        }
    }

    /** Test if the user can delete an import. The answer needs a permission for each of its files. */
    // [impl->dsn~archive-permissions~1]
    public boolean canDelete(DeliveryArchive archive, UUID id, Writing permission) {
        try {
            log.requirePermission(run(archive, id).id(), permission);
            return true;
        } catch (VersionException e) {
            return false;
        }
    }

    /** @param before the start of the last run of the previous answer, or null */
    public List<Runs.Run> runs(DeliveryArchive archive, Instant before, int limit, Reading reading) {
        if (limit < 1 || limit > limits.maxRuns()) {
            throw new VersionException(Code.INVALID, "The limit must be from 1 to " + limits.maxRuns() + ".");
        }
        return queries.runs(archive, before, limit, reading);
    }

    public Runs.Details details(DeliveryArchive archive, UUID id, Reading reading) {
        return queries.run(archive, id, reading).orElseThrow(() -> new VersionException(Code.NOT_FOUND, "There is no import " + id + " in the delivery archive " + archive.name() + "."));
    }

    private static void requirePeriod(Instant from, Instant to) {
        if (!from.isBefore(to)) {
            throw new VersionException(Code.INVALID, "The start of the period must be before its end.");
        }
    }

    public List<Sets.Set> sets(DeliveryArchive archive, Instant from, Instant to, String authority, Reading reading) {
        requirePeriod(from, to);
        return queries.sets(archive, from, to, authority, limits.maxSets(), reading);
    }

    public Sets.Overview overview(DeliveryArchive archive, Instant from, Instant to, Duration step, String authority, Reading reading) {
        requirePeriod(from, to);
        if (step.toSeconds() < 1) {
            throw new VersionException(Code.INVALID, "The step must be one second or more.");
        }
        long times = Math.ceilDiv(Duration.between(from, to).toMillis(), step.toMillis());
        if (times > limits.maxTimes()) {
            throw new VersionException(Code.TOO_LARGE, "The period has " + times + " times. The limit is " + limits.maxTimes() + " (setting nmm.archive.max-times).");
        }
        return queries.overview(archive, from, step, (int) times, authority, reading);
    }

    /** A file for a download. */
    public static final class Original {
        private final Runs.Model model;
        private final Contents.Content content;
        private final Contents.Content base;

        private Original(Runs.Model model, Contents.Content content, Contents.Content base) {
            this.model = model;
            this.content = content;
            this.base = base;
        }

        public Runs.Model model() {
            return model;
        }

        /** The SHA-256 hash of the original bytes. */
        public String hash() {
            return HexFormat.of().formatHex(content.hash());
        }
    }

    public Original original(DeliveryArchive archive, long id, Reading reading) {
        var model = queries.model(archive, id, reading).orElseThrow(() -> new VersionException(Code.NOT_FOUND, "There is no file " + id + " in the delivery archive " + archive.name() + "."));
        var content = queries.content(id);
        if (content == null) {
            throw new VersionException(Code.NOT_FOUND, "Somebody deleted the file " + id + " at this time.");
        }
        return new Original(model, content, content.base() == null ? null : contents.find(content.base()).orElseThrow());
    }

    /** The answer to a client. */
    public interface Answer {
        /** Send the headers. The service calls this when the first bytes are ready. Before that, an error message is still possible. */
        OutputStream open() throws IOException;
    }

    /** Write the original bytes. Only one block is in the memory. */
    // [impl->dsn~archive-download~1]
    public void write(Reading reading, Original file, Answer answer) throws IOException {
        downloads.run(owner(reading), () -> {
            OutputStream out = null;
            for (int i = 0; i < file.content.blocks(); i++) {
                int number = i;
                var block = work.run(Contents.memory(file.content.blockSize(), file.base), () -> contents.read(file.content, file.base, number));
                out = out == null ? answer.open() : out;
                out.write(block);
            }
        });
    }

    @Override
    public void close() {
        work.close();
    }
}
