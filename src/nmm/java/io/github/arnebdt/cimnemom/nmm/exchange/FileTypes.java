package io.github.arnebdt.cimnemom.nmm.exchange;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.github.arnebdt.cimnemom.nmm.model.CimXml.Purpose;
import io.github.arnebdt.cimnemom.nmm.model.CimXml;
import io.github.arnebdt.cimnemom.nmm.model.Part;
import io.github.arnebdt.cimnemom.nmm.model.ProfileType;
import io.github.arnebdt.cimnemom.nmm.model.ProfileTypes;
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
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.apache.jena.graph.NodeFactory;

/** Finds the files that master data must not contain. Only the headers decide. */
// [impl->dsn~master-data-wrong-files~5]
final class FileTypes {

    private static final String STRUCTURAL = ProfileType.STRUCTURAL.toString();

    /**
     * A file that the import left out.
     *
     * @param file the name of the file, or null
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record Omitted(String file, String model, String profile, String type, Instant scenarioTime) {
    }

    /** @param received the structural files. It can be empty, for example if a client sends each file of a delivery in its own request. */
    record Selected(FileReading.Received received, List<Omitted> omitted) {
    }

    private FileTypes() {
    }

    /**
     * Select the structural files of a request.
     *
     * @param kind    the purpose of the files from the client, or null
     * @param omits   true if the client permits that the server leaves out operating data
     * @param exchanged finds the exchanged models that the user can read
     * @throws VersionException if the import is not possible
     */
    static Selected select(FileReading.Received received, CimXml cimXml, Part.Kind kind, ProfileTypes types, boolean omits, Function<Collection<String>, Map<String, Register.Entry>> exchanged) {
        var purposes = purposes(received, cimXml, kind, exchanged);
        var files = new ArrayList<Omitted>();
        for (int i = 0; i < received.models().size(); i++) {
            var purpose = purposes.get(i);
            files.add(new Omitted(received.names().get(i), CimXml.model(received.models().get(i)).toString(), purpose == null ? null : purpose.profile(), typeOf(purpose, types), CimXml.time(received.models().get(i)).orElse(null)));
        }
        var wrong = files.stream().filter(file -> !STRUCTURAL.equals(file.type())).toList();
        var unknown = wrong.stream().filter(file -> file.type() == null).toList();
        if (wrong.isEmpty()) {
            return new Selected(received, List.of());
        }
        if (!omits || !unknown.isEmpty()) {
            throw new VersionException(Code.WRONG_TYPE, "").withProblems(files.size(), "model", (omits && !unknown.isEmpty() ? unknown : wrong).stream()
                    .map(file -> new FileProblem(file.file(), file.model(), Code.WRONG_TYPE, text(file))).toList(), profiles(files, received));
        }
        var kept = IntStream.range(0, files.size()).filter(i -> STRUCTURAL.equals(files.get(i).type())).boxed().toList();
        return new Selected(new FileReading.Received(kept.stream().map(received.models()::get).toList(), kept.stream().map(received.names()::get).collect(Collectors.toCollection(ArrayList::new)),
                received.files(), received.texts()), wrong);
    }

    /**
     * The files with operating data whose time is not in the period of a study. The pages and the calculations use the times of the files. Thus the user
     * must know that the study contains a different day than its name tells.
     */
    // [impl->dsn~study-outside-files~1]
    static List<ModelImport.Told> outside(FileReading.Received received, CimXml cimXml, Part.Kind kind, ProfileTypes types, Study study) {
        return IntStream.range(0, received.models().size()).filter(i -> {
            var time = CimXml.time(received.models().get(i)).orElse(null);
            var purpose = cimXml.purpose(received.models().get(i), kind).orElse(null);
            return time != null && purpose != null && !STRUCTURAL.equals(typeOf(purpose, types)) && (time.isBefore(study.start()) || !time.isBefore(study.end()));
        }).mapToObj(i -> new ModelImport.Told(received.names().get(i), CimXml.model(received.models().get(i)).toString(), CimXml.time(received.models().get(i)).orElse(null))).toList();
    }

    /** The type of a file. If nobody knows the profile, the examination of the links tells the problem. */
    private static String typeOf(Purpose purpose, ProfileTypes types) {
        return purpose == null ? STRUCTURAL : Objects.toString(types.of(purpose.kind(), purpose.profile()), null);
    }

    private static String text(Omitted file) {
        return file.type() == null ? "The profile " + file.profile() + " has no type, and master data needs it. An administrator can add its schema on the page \"Datasets\"."
                : "Master data contains only structural data. The type of the profile " + file.profile() + " is " + file.type() + ". Use a study for it.";
    }

    /** The profiles with their times. A client can then propose the period of a study for these files. */
    private static List<ProfileFiles> profiles(List<Omitted> files, FileReading.Received received) {
        var numbers = new TreeMap<String, ProfileFiles>();
        for (int i = 0; i < files.size(); i++) {
            var file = files.get(i);
            if (file.profile() != null) {
                var time = CimXml.time(received.models().get(i)).orElse(null);
                numbers.merge(file.profile() + " " + file.type(), new ProfileFiles(file.profile(), file.type(), 1, time, time),
                        (one, other) -> new ProfileFiles(one.profile(), one.type(), one.files() + 1, first(one.firstTime(), other.firstTime()), last(one.lastTime(), other.lastTime())));
            }
        }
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
