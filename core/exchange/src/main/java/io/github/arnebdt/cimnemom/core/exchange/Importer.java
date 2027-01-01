package io.github.arnebdt.cimnemom.core.exchange;

import de.soptim.opencgmes.cimxml.graph.CimProfile;
import io.github.arnebdt.cimnemom.core.api.GridRef;
import io.github.arnebdt.cimnemom.core.api.Part;
import io.github.arnebdt.cimnemom.core.grid.CallerGrids.Saved;
import io.github.arnebdt.cimnemom.core.grid.GridDraft;
import io.github.arnebdt.cimnemom.core.grid.GridSystem;
import io.github.arnebdt.cimnemom.core.grid.Jobs.Work;
import io.github.arnebdt.cimnemom.core.grid.NewStudy;
import io.github.arnebdt.cimnemom.core.grid.NotSaved;
import io.github.arnebdt.cimnemom.core.grid.Problem;
import io.github.arnebdt.cimnemom.core.grid.ProfileSetting;
import io.github.arnebdt.cimnemom.core.grid.SavedGrid;
import io.github.arnebdt.cimnemom.core.grid.Schema;
import io.github.arnebdt.cimnemom.core.grid.Uploads;
import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.function.Function;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFWriter;

/** A job that puts files into a draft. The person then sees the preview, or the job saves the draft immediately. */
public final class Importer {

    /**
     * @param grid  the study that gets the data, or null
     * @param study a new study in place of "grid", or null
     * @param save  true to save immediately
     * @param text  the text of the change if "save" is true
     */
    public record Request(GridRef grid, NewStudy study, List<UUID> files, boolean save, String text) {
    }

    /**
     * @param draft   null if the job saved it
     * @param saved   null if the job did not save
     * @param unknown the properties that no schema describes. The import keeps them
     */
    public record Result(UUID draft, Saved saved, Set<String> unknown) {
    }

    private static final String NOT_DECIDED = "profile-not-decided";
    private final GridSystem system;

    public Importer(GridSystem system) {
        this.system = system;
        system.makeTables(Importer.class, "/db/exchange.sql");
    }

    public Result run(String who, Request request, Work work) throws IOException {
        var grids = system.grids(who);
        var saved = grids.saved(work.id());
        if (saved.isPresent()) {
            return new Result(null, saved.get(), Set.of());
        }
        var draft = request.study() != null ? grids.newChange(request.study(), work.id()) : grids.newChange(request.grid(), work.id());
        try {
            var unknown = fill(draft, request.files(), system.files(who), work);
            if (!request.save()) {
                draft.touch();
                return new Result(draft.id(), null, unknown);
            }
            return new Result(null, save(draft, request.text()), unknown);
        } catch (IOException | RuntimeException | Error e) {
            draft.close();
            throw e;
        }
    }

    private static Saved save(GridDraft draft, String text) {
        try {
            return new Saved(draft.study().ref(), draft.save(text, null));
        } catch (NotSaved e) {
            throw new Problem("not-saved", Map.of("reason", e.getMessage()));
        }
    }

    private Set<String> fill(GridDraft draft, List<UUID> files, Uploads.Own uploads, Work work) throws IOException {
        var models = new ArrayList<UUID>();
        for (var file : files) {
            if (read(uploads, file, CimXml::isModel)) {
                models.add(file);
                continue;
            }
            // The schemas go first, because they can belong to the other files.
            var schema = read(uploads, file, CimXml::readSchema);
            var profile = read(uploads, file, in -> CimXml.profile(schema));
            var keyword = profile.getDcatKeyword().strip();
            if (keyword.chars().anyMatch(Character::isWhitespace)) {
                throw new Problem("not-a-schema", Map.of("file", uploads.name(file)));
            }
            if (!profile.isHeaderProfile()) {
                draft.replace(new Part(SavedGrid.SCHEMA, keyword), draft.study().period(), schema);
            }
        }
        var schemas = new Profiles(draft.after().schemas(), system.profiles());
        var contents = new ArrayList<CimXml.Model>();
        var undecided = new TreeSet<String>();
        for (var file : models) {
            if (work.stopped()) {
                throw new CancellationException();
            }
            try {
                contents.add(read(uploads, file, in -> CimXml.readModel(in, schemas::of)));
            } catch (Problem e) {
                if (!e.code().equals(NOT_DECIDED)) {
                    throw e;
                }
                undecided.addAll(List.of(e.values().get("profiles").split(" ")));
            }
            work.progress((double) contents.size() / (models.size() + 1));
        }
        // The administrator decides about all of them at the same time.
        if (!undecided.isEmpty()) {
            throw new Problem(NOT_DECIDED, Map.of("profiles", String.join(" ", undecided)));
        }
        // If two files have the same part and period, the later one applies.
        contents.sort(Comparator.<CimXml.Model, Instant>comparing(model -> model.header().time(), Comparator.nullsFirst(Comparator.naturalOrder()))
                .thenComparing(model -> model.header().created(), Comparator.nullsFirst(Comparator.naturalOrder())));
        var unknown = new TreeSet<String>();
        for (var model : contents) {
            if (model.header().authority().equals(SavedGrid.SCHEMA)) {
                throw new Problem("reserved-authority", Map.of("authority", SavedGrid.SCHEMA));
            }
            model.graphs().forEach((profile, graph) -> draft.replace(new Part(model.header().authority(), profile),
                    draft.study().period(schemas.setting(profile).applies(), model.header().time()), graph));
            unknown.addAll(model.unknown());
            log(draft, model);
        }
        return unknown;
    }

    private static void log(GridDraft draft, CimXml.Model model) {
        var header = RDFWriter.source(model.header().graph()).lang(Lang.NTRIPLES).asString();
        draft.add((connection, change) -> {
            try (var statement = connection.prepareStatement("insert into exchange.received (change, model, parts, header) values (?, ?, ?, ?) on conflict do nothing")) {
                statement.setObject(1, change);
                statement.setString(2, model.header().model());
                statement.setArray(3, connection.createArrayOf("text", model.graphs().keySet().toArray()));
                statement.setString(4, header);
                statement.executeUpdate();
            }
        });
    }

    /** Each message about a file contains its name. */
    private static <T> T read(Uploads.Own uploads, UUID file, Function<InputStream, T> reader) throws IOException {
        try (var in = uploads.open(file)) {
            return reader.apply(in);
        } catch (Problem e) {
            var values = new HashMap<>(e.values());
            values.put("file", uploads.name(file));
            throw new Problem(e.code(), values);
        }
    }

    /** Finds the profiles of a file. */
    private record Profiles(Map<String, Schema> schemas, Map<String, CimProfile> profiles, List<ProfileSetting> settings) {

        private Profiles(Map<String, Schema> schemas, List<ProfileSetting> settings) {
            this(schemas, new HashMap<>(), settings);
            schemas.forEach((keyword, schema) -> profiles.put(keyword, CimXml.profile(schema.graph())));
        }

        private Map<String, Schema> of(Header header) {
            var found = new TreeSet<String>();
            for (var iri : header.profiles()) {
                found.add(profiles.entrySet().stream().filter(entry -> entry.getValue().isMeantBy(iri)).map(Map.Entry::getKey).findFirst()
                        .orElseThrow(() -> new Problem("no-schema", Map.of("profile", iri))));
            }
            if (found.isEmpty()) {
                throw new Problem("no-profile", Map.of());
            }
            var open = found.stream().filter(profile -> settings.stream().noneMatch(line -> line.profile().equals(profile))).toList();
            if (!open.isEmpty()) {
                throw new Problem(NOT_DECIDED, Map.of("profiles", String.join(" ", open)));
            }
            var result = new LinkedHashMap<String, Schema>();
            settings.stream().map(ProfileSetting::profile).filter(found::contains).forEach(keyword -> result.put(keyword, schemas.get(keyword)));
            return result;
        }

        private ProfileSetting setting(String profile) {
            return settings.stream().filter(line -> line.profile().equals(profile)).findFirst().orElseThrow();
        }
    }
}
