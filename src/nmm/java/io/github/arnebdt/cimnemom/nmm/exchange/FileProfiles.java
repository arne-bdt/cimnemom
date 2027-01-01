package io.github.arnebdt.cimnemom.nmm.exchange;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.github.arnebdt.cimnemom.nmm.change.ProfileRule;
import io.github.arnebdt.cimnemom.nmm.model.CimXml.Purpose;
import io.github.arnebdt.cimnemom.nmm.model.CimXml;
import io.github.arnebdt.cimnemom.nmm.model.Part;
import io.github.arnebdt.cimnemom.nmm.model.AppliesTo;
import io.github.arnebdt.cimnemom.nmm.model.ProfileChoices;
import io.github.arnebdt.cimnemom.nmm.model.Study;
import io.github.arnebdt.cimnemom.nmm.register.Register;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException.FileProblem;
import io.github.arnebdt.cimnemom.version.VersionException.ProfileFiles;
import io.github.arnebdt.cimnemom.version.VersionException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.apache.jena.graph.NodeFactory;

/** Finds the files that master data must not contain. Only the headers decide. */
// [impl->dsn~master-data-wrong-files~6]
final class FileProfiles {

    /**
     * A file that the import left out.
     *
     * @param file the name of the file, or null
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record Omitted(String file, String model, String profile, Instant scenarioTime) {
    }

    /** @param received the files for the master data. It can be empty, for example if a client sends each file of a delivery in its own request. */
    record Selected(FileReading.Received received, List<Omitted> omitted) {
    }

    /** @param isPermitted true or false, or null if nobody decided about the profile */
    private record Examined(Omitted file, Boolean isPermitted) {
    }

    private FileProfiles() {
    }

    /**
     * Select the files of a request that master data can contain.
     *
     * @param kind    the purpose of the files from the client, or null
     * @param omits   true if the client permits that the server leaves out the other files. It never leaves out a file without a decision.
     * @param exchanged finds the exchanged models that the user can read
     * @throws VersionException if the import is not possible
     */
    static Selected select(FileReading.Received received, CimXml cimXml, Part.Kind kind, ProfileChoices choices, boolean omits, Function<Collection<String>, Map<String, Register.Entry>> exchanged) {
        var purposes = purposes(received, cimXml, kind, exchanged);
        var files = IntStream.range(0, received.models().size()).mapToObj(i -> {
            var profile = purposes.get(i) == null ? null : deciding(purposes.get(i), cimXml);
            // If nobody knows the profile, the examination of the links tells the problem.
            return new Examined(told(received, i, profile), profile == null ? Boolean.TRUE : choices.inMasterData(profile));
        }).toList();
        var wrong = files.stream().filter(file -> file.isPermitted() == null || !file.isPermitted()).toList();
        if (wrong.isEmpty()) {
            return new Selected(received, List.of());
        }
        var undecided = wrong.stream().filter(file -> file.isPermitted() == null).toList();
        if (!omits || !undecided.isEmpty()) {
            throw new VersionException(Code.WRONG_PROFILE, "").withProblems(files.size(), "model", (omits ? undecided : wrong).stream()
                    .map(item -> new FileProblem(item.file().file(), item.file().model(), Code.WRONG_PROFILE, ProfileRule.text(item.file().profile(), item.isPermitted() == null))).toList(), profiles(files));
        }
        var kept = IntStream.range(0, files.size()).filter(i -> files.get(i).isPermitted()).boxed().toList();
        return new Selected(new FileReading.Received(kept.stream().map(received.models()::get).toList(), kept.stream().map(received.names()::get).collect(Collectors.toCollection(ArrayList::new)),
                received.files(), received.texts()), wrong.stream().map(Examined::file).toList());
    }

    private static String deciding(Purpose purpose, CimXml cimXml) {
        return ProfileChoices.deciding(purpose.kind(), purpose.profile(), cimXml.schemas()::contains);
    }

    private static Omitted told(FileReading.Received received, int i, String profile) {
        var model = received.models().get(i);
        return new Omitted(received.names().get(i), CimXml.model(model).toString(), profile, CimXml.time(model).orElse(null));
    }

    /**
     * What the user must know about the files of a study.
     *
     * @param outside   the files with a time that is not in the period of the study. The pages and the calculations use the times of the files. Thus the user must
     *                  know that the study contains a different day than its name tells.
     * @param undecided the profiles for which nobody decided what one file applies to. Their data applies exactly to its time.
     */
    record InStudy(List<ModelImport.Told> outside, List<String> undecided) {
        static final InStudy NONE = new InStudy(List.of(), List.of());
    }

    /** @param study the origin with the period, or null */
    // [impl->dsn~study-outside-files~2]
    static InStudy inStudy(FileReading.Received received, CimXml cimXml, Part.Kind kind, ProfileChoices choices, Study study) {
        var outside = new ArrayList<ModelImport.Told>();
        var undecided = new TreeSet<String>();
        for (int i = 0; i < received.models().size(); i++) {
            var purpose = cimXml.purpose(received.models().get(i), kind).orElse(null);
            var file = told(received, i, purpose == null ? null : deciding(purpose, cimXml));
            var appliesTo = purpose == null ? null : choices.appliesTo(file.profile());
            if (file.scenarioTime() == null || purpose == null || appliesTo == AppliesTo.WHOLE_STUDY) {
                continue;
            }
            if (appliesTo == null) {
                undecided.add(file.profile());
            }
            if (study != null && (file.scenarioTime().isBefore(study.start()) || !file.scenarioTime().isBefore(study.end()))) {
                outside.add(new ModelImport.Told(file.file(), file.model(), file.scenarioTime()));
            }
        }
        return new InStudy(outside, List.copyOf(undecided));
    }

    /** The profiles with their times. A client can then propose the period of a study for these files. */
    private static List<ProfileFiles> profiles(List<Examined> files) {
        var numbers = new TreeMap<String, ProfileFiles>();
        files.stream().filter(item -> item.file().profile() != null).forEach(item -> {
            var file = item.file();
            numbers.merge(file.profile(), new ProfileFiles(file.profile(), item.isPermitted(), 1, file.scenarioTime(), file.scenarioTime()),
                    (one, other) -> new ProfileFiles(one.profile(), one.inMasterData(), one.files() + 1, first(one.firstTime(), other.firstTime()), last(one.lastTime(), other.lastTime())));
        });
        return List.copyOf(numbers.values());
    }

    private static Instant first(Instant one, Instant other) {
        return one == null || other != null && other.isBefore(one) ? other : one;
    }

    private static Instant last(Instant one, Instant other) {
        return one == null || other != null && other.isAfter(one) ? other : one;
    }

    /** A difference model without a profile has the purpose of the model that it changes. */
    private static List<Purpose> purposes(FileReading.Received received, CimXml cimXml, Part.Kind kind, Function<Collection<String>, Map<String, Register.Entry>> exchanged) {
        var own = received.models().stream().map(model -> cimXml.purpose(model, kind).orElse(null)).toList();
        if (!own.contains(null)) {
            return own;
        }
        var positions = new HashMap<String, Integer>();
        var bases = new ArrayList<List<String>>();
        for (int i = 0; i < own.size(); i++) {
            positions.putIfAbsent(CimXml.model(received.models().get(i)).toString(), i);
            bases.add(own.get(i) == null ? CimXml.supersedes(received.models().get(i)) : List.of());
        }
        var known = exchanged.apply(bases.stream().flatMap(List::stream).filter(id -> !positions.containsKey(id)).distinct().toList());
        return IntStream.range(0, own.size()).mapToObj(i -> follow(i, own, positions, bases, known)).toList();
    }

    private static Purpose follow(int start, List<Purpose> own, Map<String, Integer> positions, List<List<String>> bases, Map<String, Register.Entry> known) {
        var done = new HashSet<Integer>();
        Integer next = start;
        while (next != null && done.add(next)) {
            if (own.get(next) != null) {
                return own.get(next);
            }
            var found = bases.get(next).stream().map(known::get).filter(Objects::nonNull).map(entry -> Part.of(NodeFactory.createURI(entry.graph())))
                    .flatMap(Optional::stream).findFirst();
            if (found.isPresent()) {
                return new Purpose(found.get().profile(), found.get().kind());
            }
            next = bases.get(next).stream().map(positions::get).filter(Objects::nonNull).findFirst().orElse(null);
        }
        return null;
    }
}
