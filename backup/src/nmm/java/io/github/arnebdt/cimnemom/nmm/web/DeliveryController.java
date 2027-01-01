package io.github.arnebdt.cimnemom.nmm.web;

import io.github.arnebdt.cimnemom.nmm.access.Needs;
import io.github.arnebdt.cimnemom.nmm.access.Right;
import io.github.arnebdt.cimnemom.nmm.access.Users;
import io.github.arnebdt.cimnemom.nmm.config.ArchiveLimits;
import io.github.arnebdt.cimnemom.nmm.config.NmmSettings;
import io.github.arnebdt.cimnemom.nmm.delivery.DeliveredFiles;
import io.github.arnebdt.cimnemom.nmm.delivery.DeliveryArchive;
import io.github.arnebdt.cimnemom.nmm.delivery.DeliveryArchives;
import io.github.arnebdt.cimnemom.nmm.delivery.FileResult;
import io.github.arnebdt.cimnemom.nmm.delivery.Reading;
import io.github.arnebdt.cimnemom.nmm.delivery.Runs;
import io.github.arnebdt.cimnemom.nmm.delivery.Sets;
import io.github.arnebdt.cimnemom.nmm.delivery.Writing;
import io.github.arnebdt.cimnemom.nmm.model.Part;
import io.github.arnebdt.cimnemom.nmm.store.Version;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.web.Access;
import io.github.arnebdt.cimnemom.web.Access.Operation;
import io.github.arnebdt.cimnemom.web.LimitedInputStream;
import io.github.arnebdt.cimnemom.web.SizeLimit;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.time.DateTimeException;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.apache.jena.graph.NodeFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The HTTP interface of the archives for delivered grid models. */
// [impl->dsn~archive-interface~1]
@RestController
@RequestMapping("/delivery-archives")
class DeliveryController {

    private final DeliveryArchives archives;
    private final Users users;
    private final ArchiveLimits limits;

    DeliveryController(DeliveryArchives archives, Users users, NmmSettings settings) {
        this.archives = archives;
        this.users = users;
        this.limits = settings.archive();
    }

    /** @param longestSet a period in the form of ISO 8601, for example PT1H */
    record Settings(List<String> profiles, String longestSet) {
    }

    /**
     * @param otherTimes the files that some sets use for a different time
     * @param files      the result for each file of the request
     */
    record Import(UUID id, List<Runs.OtherTimes> otherTimes, List<FileResult> files) {
    }

    /** @param canSend true if the user can send some data to the archive */
    record Listed(String name, List<String> profiles, Duration longestSet, boolean canSend) {
    }

    /** @param canDelete true if the user can delete the import. This needs a permission for all of its files. */
    record Details(Runs.Run run, boolean canDelete, List<Runs.OtherTimes> otherTimes, List<Runs.File> files) {
    }

    /** The answer is the same as for an archive that does not exist. */
    // [impl->dsn~archive-permissions~1]
    private DeliveryArchive archive(String name) {
        var archive = archives.archive(name);
        if (!users.canSeeArchive(archive.name())) {
            throw new VersionException(Code.NOT_FOUND, "There is no delivery archive " + name);
        }
        return archive;
    }

    // [impl->dsn~archive-permissions~1]
    private Reading reading(DeliveryArchive archive) {
        var access = users.forArchive(archive.name(), false);
        var user = users.current();
        return new Reading() {
            @Override
            public boolean canRead(String authority, List<String> profiles) {
                return Reading.graphs(authority, profiles).stream().allMatch(access::canRead);
            }

            @Override
            public String user() {
                return user.isLocal() ? null : user.name();
            }
        };
    }

    // [impl->dsn~archive-permissions~1]
    private Writing writing(DeliveryArchive archive, Operation operation) {
        var access = users.forArchive(archive.name(), true);
        return (authority, profiles) -> {
            for (var graph : Reading.graphs(authority, profiles)) {
                if (!access.operations(graph).contains(operation)) {
                    throw Access.denied(NodeFactory.createURI(graph));
                }
            }
        };
    }

    /** An archive to which the user can send something. */
    // [impl->dsn~archive-permissions~1]
    private DeliveryArchive target(String name) {
        var archive = archive(name);
        if (!users.canSendTo(archive.name())) {
            throw new VersionException(Code.FORBIDDEN, "You have no permission to send files to the delivery archive " + archive.name() + ".");
        }
        return archive;
    }

    @Needs(Right.READ)
    @GetMapping
    List<Listed> list() {
        return archives.archives().stream().filter(archive -> users.canSeeArchive(archive.name()))
                .map(archive -> new Listed(archive.name(), archive.profiles(), archive.longestSet(), users.canSendTo(archive.name()))).toList();
    }

    @Needs(Right.CONFIGURE)
    @PutMapping("/{archive}")
    DeliveryArchive put(@PathVariable String archive, @RequestBody Settings settings) {
        return archives.put(archive, settings.profiles(), settings.longestSet() == null ? null : duration(settings.longestSet()));
    }

    @Needs(value = Right.CONFIGURE, action = "deletion")
    @DeleteMapping("/{archive}")
    ResponseEntity<Void> delete(@PathVariable String archive) {
        archives.delete(archive(archive));
        return ResponseEntity.noContent().build();
    }

    /** Start an import that gets its files with later requests. */
    @Needs(Right.EDIT)
    @PostMapping("/{archive}/runs")
    ResponseEntity<Import> start(@PathVariable String archive, @RequestParam(required = false) String process, HttpServletRequest request) {
        if (request.getContentLengthLong() > 0 || request.getHeader(HttpHeaders.TRANSFER_ENCODING) != null) {
            throw new VersionException(Code.INVALID, "The archive accepts only the content types application/xml, text/xml, application/rdf+xml and application/zip.");
        }
        var target = target(archive);
        return created(target, new Import(archives.start(target, author(request), text(process, "process")), List.of(), List.of()));
    }

    /** Do a complete import with one request. After an error, the import has the status FAILED and no sets. */
    @Needs(Right.EDIT)
    @PostMapping(path = "/{archive}/runs", consumes = {"application/xml", "text/xml", "application/rdf+xml", Archives.ZIP})
    ResponseEntity<Import> load(@PathVariable String archive, @RequestParam(required = false) String process, @RequestParam(required = false) String mas,
                                @RequestParam(required = false) String name, HttpServletRequest request) throws IOException {
        var target = target(archive);
        var id = archives.start(target, author(request), text(process, "process"));
        try {
            var files = upload(target, id, mas, name, request);
            var details = archives.end(target, id, null, reading(target), writing(target, Operation.CREATE));
            return created(target, new Import(id, details.otherTimes(), files));
        } catch (IOException | RuntimeException e) {
            fail(target, id, e);
            throw e;
        }
    }

    private void fail(DeliveryArchive target, UUID id, Exception error) {
        try {
            archives.fail(target, id, error instanceof VersionException ? error.getMessage() : "The upload stopped before its end.");
        } catch (RuntimeException e) {
            // The run stays open and has no sets. The service closes it later. The client needs the first error.
            error.addSuppressed(e);
        }
    }

    private static ResponseEntity<Import> created(DeliveryArchive archive, Import run) {
        return ResponseEntity.created(URI.create("/delivery-archives/" + archive.name() + "/runs/" + run.id())).body(run);
    }

    private static String author(HttpServletRequest request) {
        return Version.of(request).info().author();
    }

    private String text(String value, String name) {
        if (value == null || value.isBlank()) {
            return null;
        }
        if (value.length() > limits.maxTextLength()) {
            throw new VersionException(Code.INVALID, "The parameter " + name + " must not have more than " + limits.maxTextLength() + " characters (setting nmm.archive.max-text-length).");
        }
        return value.strip().replaceAll("\\p{Cntrl}", "?");
    }

    /**
     * Send files to an open import. A client can send more than one request at the same time.
     *
     * @param mas  the authority of the files whose headers contain none, or null
     * @param name the name of the file if the body is one document
     */
    @Needs(Right.EDIT)
    @PostMapping(path = "/{archive}/runs/{run}/files", consumes = {"application/xml", "text/xml", "application/rdf+xml", Archives.ZIP})
    List<FileResult> files(@PathVariable String archive, @PathVariable UUID run, @RequestParam(required = false) String mas, @RequestParam(required = false) String name,
                           HttpServletRequest request) throws IOException {
        return upload(target(archive), run, mas, name, request);
    }

    private List<FileResult> upload(DeliveryArchive target, UUID run, String mas, String name, HttpServletRequest request) throws IOException {
        var file = text(name, "name");
        return archives.upload(target, run, text(mas, "mas"), reading(target), writing(target, Operation.CREATE), files -> {
            var in = new LimitedInputStream(new SteadyInputStream(request.getInputStream(), limits.minUploadSpeed().toBytes(), limits.uploadSpeedTime(), "nmm.archive.min-upload-speed"), size());
            if (Archives.isArchive(request.getContentType())) {
                readArchive(in, files);
            } else {
                files.xml(file, in);
            }
        });
    }

    private SizeLimit size() {
        return new SizeLimit(limits.maxUploadSize().toBytes(), "nmm.archive.max-upload-size");
    }

    private void readArchive(InputStream in, DeliveredFiles files) throws IOException {
        var hasFiles = new AtomicBoolean();
        Archives.readComplete(in, new Archives.Limits(size(), limits.maxFiles(), "nmm.archive.max-files"), new Archives.CompleteReader() {
            @Override
            public void read(String path, InputStream content) throws IOException {
                if (Archives.hasEnding(path, ".xml")) {
                    files.xml(path, content);
                    hasFiles.set(true);
                } else if (!path.endsWith("/")) {
                    files.ignored(path);
                }
            }

            @Override
            public void damaged(String path, String message) {
                files.damaged(path, message);
                hasFiles.set(true);
            }
        });
        if (!hasFiles.get()) {
            throw new VersionException(Code.INVALID, "The archive contains no XML document.");
        }
    }

    /** @param files the number of files that the client sent. If the archive has a different number, the import stays open. */
    @Needs(Right.EDIT)
    @PostMapping("/{archive}/runs/{run}/end")
    Runs.Details end(@PathVariable String archive, @PathVariable UUID run, @RequestParam(required = false) Integer files) {
        var target = target(archive);
        return archives.end(target, run, files, reading(target), writing(target, Operation.CREATE));
    }

    /** @param before the start of the last run of the previous answer, or null */
    @Needs(Right.READ)
    @GetMapping("/{archive}/runs")
    List<Runs.Run> runs(@PathVariable String archive, @RequestParam(required = false) String before, @RequestParam(defaultValue = "100") int limit) {
        var target = archive(archive);
        return archives.runs(target, before == null ? null : Part.parseTime(before), limit, reading(target));
    }

    @Needs(Right.READ)
    @GetMapping("/{archive}/runs/{run}")
    Details run(@PathVariable String archive, @PathVariable UUID run) {
        var target = archive(archive);
        var details = archives.details(target, run, reading(target));
        boolean canDelete = users.has(Right.APPROVE) && archives.canDelete(target, run, writing(target, Operation.DELETE));
        return new Details(details.run(), canDelete, details.otherTimes(), details.files());
    }

    @Needs(value = Right.APPROVE, action = "deletion")
    @DeleteMapping("/{archive}/runs/{run}")
    Runs.Deleted deleteRun(@PathVariable String archive, @PathVariable UUID run) {
        var target = archive(archive);
        // The answer must be the same as for a run that does not exist.
        archives.details(target, run, reading(target));
        return archives.delete(target, run, writing(target, Operation.DELETE));
    }

    /** The sets that apply to some time of a period, with their files. */
    @Needs(Right.READ)
    @GetMapping("/{archive}/sets")
    List<Sets.Set> sets(@PathVariable String archive, @RequestParam String from, @RequestParam String to, @RequestParam(required = false) String authority) {
        var target = archive(archive);
        return archives.sets(target, Part.parseTime(from), Part.parseTime(to), authority, reading(target));
    }

    /** The state of each authority at each time, in a small form. */
    @Needs(Right.READ)
    @GetMapping("/{archive}/overview")
    Sets.Overview overview(@PathVariable String archive, @RequestParam String from, @RequestParam String to, @RequestParam(defaultValue = "PT1H") String step,
                           @RequestParam(required = false) String authority) {
        var target = archive(archive);
        return archives.overview(target, Part.parseTime(from), Part.parseTime(to), duration(step), authority, reading(target));
    }

    private static Duration duration(String text) {
        try {
            return Duration.parse(text);
        } catch (DateTimeException e) {
            throw new VersionException(Code.INVALID, "This is not a period, for example PT1H: " + text);
        }
    }

    /** Send the original file without a change of a byte. */
    // [impl->dsn~archive-download~1]
    @Needs(Right.READ)
    @GetMapping("/{archive}/models/{model}/file")
    void file(@PathVariable String archive, @PathVariable long model, HttpServletResponse response) throws IOException {
        var target = archive(archive);
        var reading = reading(target);
        var file = archives.original(target, model, reading);
        archives.write(reading, file, () -> {
            response.setContentType(MediaType.APPLICATION_XML_VALUE);
            response.setContentLengthLong(file.model().size());
            response.setHeader(HttpHeaders.ETAG, "\"" + file.hash() + "\"");
            response.setHeader(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + name(file.model().file(), model) + "\"");
            return response.getOutputStream();
        });
    }

    /** The name comes from a different system. Only its last part is useful, and only these characters are safe in a header. */
    private static String name(String file, long model) {
        var name = file == null ? "" : file.substring(Math.max(file.lastIndexOf('/'), file.lastIndexOf('\\')) + 1).replaceAll("[^A-Za-z0-9._ -]", "_").replaceFirst("^\\.+", "");
        return name.isBlank() ? model + ".xml" : Archives.hasEnding(name, ".xml") ? name : name + ".xml";
    }
}
