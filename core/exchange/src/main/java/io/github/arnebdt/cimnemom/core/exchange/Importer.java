package io.github.arnebdt.cimnemom.core.exchange;

import de.soptim.opencgmes.cimxml.graph.CimProfile;
import io.github.arnebdt.cimnemom.core.api.GridRef;
import io.github.arnebdt.cimnemom.core.api.NewStudy;
import io.github.arnebdt.cimnemom.core.api.NotSaved;
import io.github.arnebdt.cimnemom.core.api.Part;
import io.github.arnebdt.cimnemom.core.api.Work;
import io.github.arnebdt.cimnemom.core.grid.CallerGrids.Saved;
import io.github.arnebdt.cimnemom.core.grid.GridDraft;
import io.github.arnebdt.cimnemom.core.grid.GridSystem;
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

    private final GridSystem system;

    public Importer(GridSystem system) {
        this.system = system;
        system.makeTables(Importer.class.getResourceAsStream("/db/exchange.sql"));
    }

    public Result run(String who, Request request, Work work) throws IOException {
        var grids = system.grids(who);
        var id = UUID.fromString(work.key());
        var saved = grids.saved(id);
        if (saved.isPresent()) {
            return new Result(null, saved.get(), Set.of());
        }
        var draft = request.study() != null ? grids.change(request.study(), id) : grids.change(request.grid(), id);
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
            if (!profile.isHeaderProfile()) {
                draft.replace(new Part(SavedGrid.SCHEMA, profile.getDcatKeyword().strip()), draft.study().period(), schema, Set.of());
            }
        }
        var schemas = new Profiles(draft.after().schemas(), system.profiles());
        var contents = new ArrayList<CimXml.Model>();
        for (var file : models) {
            if (work.stopped()) {
                throw new CancellationException();
            }
            contents.add(read(uploads, file, in -> CimXml.readModel(in, schemas::of)));
            work.progress((double) contents.size() / (models.size() + 1));
        }
        // If two files have the same part and period, the later one applies.
        contents.sort(Comparator.<CimXml.Model, Instant>comparing(model -> model.header().time(), Comparator.nullsFirst(Comparator.naturalOrder()))
                .thenComparing(model -> model.header().created(), Comparator.nullsFirst(Comparator.naturalOrder())));
        var unknown = new TreeSet<String>();
        for (var model : contents) {
            model.graphs().forEach((profile, graph) -> draft.replace(new Part(model.header().authority(), profile),
                    draft.study().period(schemas.setting(profile).applies(), model.header().time()), graph, Set.of()));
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
            found.forEach(this::setting);
            var result = new LinkedHashMap<String, Schema>();
            settings.stream().map(ProfileSetting::profile).filter(found::contains).forEach(keyword -> result.put(keyword, schemas.get(keyword)));
            return result;
        }

        private ProfileSetting setting(String profile) {
            return settings.stream().filter(line -> line.profile().equals(profile)).findFirst().orElseThrow(() -> new Problem("profile-not-decided", Map.of("profile", profile)));
        }
    }
}
