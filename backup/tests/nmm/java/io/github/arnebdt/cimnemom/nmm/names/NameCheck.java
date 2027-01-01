package io.github.arnebdt.cimnemom.nmm.names;

import de.soptim.opencgmes.cimvocabcheck.core.SparqlValidationAnnotation;
import de.soptim.opencgmes.cimvocabcheck.core.SparqlValidationApi;
import de.soptim.opencgmes.cimvocabcheck.core.SparqlValidationCode;
import de.soptim.opencgmes.cimxml.graph.CimProfile;
import io.github.arnebdt.cimnemom.nmm.model.Schemas;
import io.github.arnebdt.cimnemom.nmm.names.NameFinder.Form;
import io.github.arnebdt.cimnemom.nmm.names.NameFinder.Found;
import io.github.arnebdt.cimnemom.nmm.names.NameFinder.Language;
import io.github.arnebdt.cimnemom.version.VersionException;
import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.PathMatcher;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.jena.graph.GraphMemFactory;
import org.apache.jena.graph.Node;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFParser;
import org.apache.jena.riot.RiotException;

/** Compares the names in files with the profiles. OpenCGMES examines the queries and the shapes, and {@link NameFinder} all files. */
final class NameCheck {

    private static final Path SCHEMAS = Path.of("tests/nmm/resources/schemas");
    static final List<Path> PRESENT = List.of(SCHEMAS.resolve("cgmes-3.0"), SCHEMAS.resolve("cgmes-3.0-dynamics"), SCHEMAS.resolve("ncp-2.5.0"));
    private static final Path OLD = SCHEMAS.resolve("cgmes-2.4.15");
    private static final Path SUPPLIED = Path.of("src/nmm/resources/supplied-profiles");
    private static final Pattern BLOCK = Pattern.compile("(?ms)^[ \\t]*```(sparql|turtle|ttl)\\b[^\\n]*\\n(.*?)^[ \\t]*```");
    /** The other codes are about the use of a name, for example a missing type in a query. They depend on the task of a query and not on the version of a profile. */
    private static final Set<SparqlValidationCode> CODES = Set.of(SparqlValidationCode.SYNTAX_ERROR, SparqlValidationCode.UNKNOWN_CLASS, SparqlValidationCode.UNKNOWN_PROPERTY,
            SparqlValidationCode.UNKNOWN_TERM_IN_EXPRESSION, SparqlValidationCode.INVALID_ENUM_VALUE);

    /** One line of the rules: skip, old, permit or query. */
    private static final class Rule {
        private final String line;
        private final String kind;
        private final PathMatcher path;
        private final String name;
        private boolean isUsed;

        Rule(String line) {
            var words = line.strip().split("\\s+", 4);
            if (words.length < 4 || !List.of("skip", "old", "permit", "query").contains(words[0])) {
                throw new IllegalArgumentException("This line needs a kind (skip, old, permit or query), a path, a name and a reason: " + line);
            }
            if (words[0].equals("skip") != words[2].equals("*") && !words[0].equals("old")) {
                throw new IllegalArgumentException("The kind \"skip\" needs a star, and the kinds \"permit\" and \"query\" need one name: " + line);
            }
            this.line = line;
            this.kind = words[0];
            this.path = FileSystems.getDefault().getPathMatcher("glob:" + words[1]);
            this.name = words[2];
        }

        boolean applies(String kind, Path file, String name) {
            return this.kind.equals(kind) && (this.name.equals("*") || this.name.equals(name)) && path.matches(file);
        }
    }

    /**
     * The profiles from some directories.
     *
     * @param present         the names in the directories and in the supplied profiles
     * @param usual           the names in the profiles of the repository. They are different from the present ones if the test gets other directories.
     * @param old             the names of CGMES 2.4.15
     * @param known           the names of all versions. A name that a new version removes is still a name in our files.
     * @param queryNamespaces the namespaces that the library examines. It does not know the profile for the headers of files and the supplied profiles.
     * @param unreadable      the files that the library cannot read, for example because of a new namespace. The product cannot read them either.
     */
    record Profiles(ProfileNames present, ProfileNames usual, ProfileNames old, ProfileNames known, SparqlValidationApi queries, Set<String> queryNamespaces, List<String> unreadable) {

        static Profiles read(List<Path> directories) throws IOException {
            var supplied = ProfileNames.read(List.of(SUPPLIED));
            var present = ProfileNames.read(directories).with(supplied);
            var usual = ProfileNames.read(PRESENT).with(supplied);
            var old = ProfileNames.read(List.of(OLD));
            var unreadable = new ArrayList<String>();
            var queries = new SparqlValidationApi(vocabulary(directories, unreadable).vocabulary().schemaIndex());
            var schemas = queries.schemaIndex();
            return new Profiles(present, usual, old, usual.with(present).with(old), queries,
                    Stream.concat(schemas.allClasses().stream(), schemas.allProperties().stream()).map(NameCheck::namespace).collect(Collectors.toSet()), unreadable);
        }

        /** A published directory can contain two versions of a profile. The last one applies. */
        private static Schemas vocabulary(List<Path> directories, List<String> unreadable) throws IOException {
            var profiles = new TreeMap<String, CimProfile>();
            for (var directory : directories) {
                for (var file : ProfileNames.files(directory)) {
                    try (var in = Files.newInputStream(file)) {
                        Schemas.read(in, file.toString()).ifPresent(profile -> profiles.put(Schemas.EMPTY.with(List.of(profile)).list().getFirst().name(), profile));
                    } catch (VersionException e) {
                        unreadable.add(e.getMessage());
                    }
                }
            }
            return Schemas.EMPTY.with(profiles.values());
        }
    }

    private final Profiles profiles;
    private final ProfileNames present;
    private final ProfileNames old;
    private final NameFinder finder;
    private final List<Rule> rules;
    private final Map<String, int[]> counts = new TreeMap<>();
    private int checkedQueries;
    private int checkedShapes;

    /**
     * @param rules the lines of the rules
     * @param files the files of the project
     */
    NameCheck(Profiles profiles, Stream<String> rules, Collection<Path> files) {
        this.profiles = profiles;
        this.present = profiles.present;
        this.old = profiles.old;
        this.rules = rules.filter(line -> !line.isBlank() && !line.startsWith("#")).map(Rule::new).toList();
        var own = new HashSet<String>();
        for (var file : files) {
            own.add(file.getFileName().toString());
            own.add(file.getFileName().toString().replaceFirst("\\..*", ""));
        }
        finder = new NameFinder(profiles.known, own);
    }

    boolean isSkipped(Path file) {
        return permits("skip", file, "*");
    }

    /** @return the problems of the file */
    List<String> examine(Path file, String text) {
        var problems = new Problems(file);
        var found = finder.find(text, Language.of(file.toString()));
        long names = found.stream().filter(item -> item.form() != Form.NAMESPACE).count();
        if (names > 0) {
            var count = counts.computeIfAbsent(place(file), key -> new int[2]);
            count[0]++;
            count[1] += (int) names;
        }
        var ending = file.toString().replaceFirst(".*\\.", "");
        var blocks = ending.equals("md") ? BLOCK.matcher(text).results().toList() : List.<MatchResult>of();
        var queryLines = new BitSet();
        if (List.of("rq", "ru", "ttl").contains(ending)) {
            queryLines.set(0, (int) text.lines().count() + 1);
        }
        blocks.forEach(block -> queryLines.set(linesBefore(text, block) + 1, linesBefore(text, block) + 1 + (int) block.group(2).lines().count()));
        var absent = new HashSet<String>();
        for (var name : found) {
            var problem = problem(file, name, absent, queryLines.get(name.line()) ? "query" : "permit");
            if (problem != null) {
                problems.add(name.line(), problem);
            }
        }
        if (ending.equals("rq") || ending.equals("ru")) {
            query(file, text, 0, true, problems);
        } else if (ending.equals("ttl")) {
            shapes(file, text, true, problems);
        }
        for (var block : blocks) {
            if (block.group(1).equals("sparql")) {
                query(file, block.group(2), linesBefore(text, block), false, problems);
            } else {
                shapes(file, block.group(2), false, problems);
            }
        }
        return problems.list();
    }

    private static int linesBefore(String text, MatchResult block) {
        return (int) text.substring(0, block.start(2)).lines().count();
    }

    /** Each problem of a file has one entry with its lines. A file with data can contain the same name many times. */
    private static final class Problems {
        private static final int LINES = 5;
        private final Path file;
        private final Map<String, Set<Integer>> lines = new LinkedHashMap<>();

        Problems(Path file) {
            this.file = file;
        }

        /** @param line the line, or 0 if it is not known */
        void add(int line, String problem) {
            lines.computeIfAbsent(problem, key -> new TreeSet<>()).add(line);
        }

        List<String> list() {
            return lines.entrySet().stream().map(entry -> {
                var numbers = entry.getValue().stream().filter(line -> line > 0).map(String::valueOf).toList();
                var others = numbers.stream().skip(1).limit(LINES).collect(Collectors.joining(", "));
                int more = numbers.size() - 1 - LINES;
                return file + (numbers.isEmpty() ? "" : ":" + numbers.getFirst()) + ": " + entry.getKey()
                        + (others.isEmpty() ? "" : " (also in line " + others + (more > 0 ? " and " + more + " more" : "") + ")");
            }).toList();
        }
    }

    List<String> unusedRules() {
        return rules.stream().filter(rule -> !rule.isUsed).map(rule -> "Nothing uses this rule: " + rule.line).toList();
    }

    List<String> counts() {
        var result = new ArrayList<String>();
        result.add(present.size() + " names in the profiles, " + checkedQueries + " queries, " + checkedShapes + " files or blocks with SHACL");
        counts.forEach((place, count) -> result.add(place + ": " + count[1] + " names in " + count[0] + " files"));
        return result;
    }

    private static String place(Path file) {
        return file.getNameCount() == 1 ? "." : file.subpath(0, Math.min(file.startsWith("src/book") ? 4 : 2, file.getNameCount() - 1)).toString();
    }

    /** @param permit the kind of the rules that can permit the name: permit for a text, and query for a query */
    private String problem(Path file, Found found, Set<String> absent, String permit) {
        var name = found.name();
        if (found.form() == Form.ENDING) {
            return contains(present, found) || isPermitted(file, found, permit) ? null : "." + name;
        }
        var namespace = found.namespace();
        if (namespace != null && (present.hasNamespace(namespace) || old.hasNamespace(namespace))) {
            // The namespace shows if this name belongs to the old version.
            boolean isOld = !present.hasNamespace(namespace);
            return found.form() == Form.NAMESPACE || (isOld ? old : present).contains(namespace, name) || permits(permit, file, name) ? null : "<" + namespace + name + ">";
        }
        if (namespace != null && absent.add(namespace) && !permits(permit, file, namespace)) {
            // One line for each file is sufficient. The other names of the namespace count as names without one.
            return "the profiles do not use the namespace " + namespace;
        }
        if (found.form() == Form.NAMESPACE) {
            return null;
        }
        // The symbol of a class can also be the ending of a property, for example :Terminal. If the class is no longer there, a person must examine the symbol.
        boolean isRemovedClass = found.form() == Form.SYMBOL && profiles.usual.contains(name) && !present.contains(name);
        return !isRemovedClass && contains(present, found) || isPermitted(file, found, permit) ? null : (found.prefix() == null ? "" : found.prefix() + ":") + name + (isOld(found) ? " (a name of CGMES 2.4.15)" : "");
    }

    private static boolean contains(ProfileNames names, Found found) {
        var name = found.name();
        if (found.form() == Form.ENDING) {
            return names.hasEnding(name);
        }
        if (found.prefix() != null && !names.namespaces(found.prefix()).isEmpty()) {
            return names.namespaces(found.prefix()).stream().anyMatch(item -> names.contains(item, name));
        }
        return names.contains(name) || found.form() == Form.SYMBOL && names.hasEnding(name);
    }

    private boolean isOld(Found found) {
        return found.form() != Form.ENDING && old.contains(found.name()) || found.form() != Form.NAME && old.hasEnding(found.name());
    }

    /** A rule for the old names does not hide a name that only the new version removes. */
    private boolean isPermitted(Path file, Found found, String permit) {
        return isOld(found) && !contains(profiles.usual, found) && permits("old", file, found.name()) || permits(permit, file, found.name());
    }

    /** Each rule that applies counts as used. */
    private boolean permits(String kind, Path file, String name) {
        boolean result = false;
        for (var rule : rules) {
            if (rule.applies(kind, file, name)) {
                rule.isUsed = true;
                result = true;
            }
        }
        return result;
    }

    /** @param isComplete if false, the text can be a part of a query. Then {@link NameFinder} is sufficient. */
    private void query(Path file, String text, int linesBefore, boolean isComplete, Problems problems) {
        var annotations = profiles.queries.validateSparql(text).annotations();
        if (isComplete || annotations.stream().noneMatch(item -> item.code() == SparqlValidationCode.SYNTAX_ERROR)) {
            checkedQueries++;
            add(file, annotations.stream(), linesBefore, problems);
        }
    }

    private void shapes(Path file, String text, boolean isComplete, Problems problems) {
        if (!text.contains("sh:")) {
            return;
        }
        var graph = GraphMemFactory.createDefaultGraph();
        try {
            RDFParser.fromString(text.replace("CIM_NAMESPACE", usualNamespace()), Lang.TURTLE).base("http://example.org/").parse(graph);
        } catch (RiotException e) {
            if (isComplete) {
                problems.add(0, e.getMessage());
            }
            return;
        }
        checkedShapes++;
        var result = profiles.queries.validateShacl(graph);
        // The graph does not contain the lines of the file.
        add(file, Stream.concat(result.shapeAnnotations().stream(), result.embeddedResults().stream().flatMap(item -> item.result().annotations().stream())), -1, problems);
    }

    /** The namespace of CIM in the profiles. The service puts it into the supplied profiles. */
    private String usualNamespace() {
        return present.namespaces("cim").stream().filter(namespace -> present.contains(namespace, "IdentifiedObject.name")).sorted().findFirst().orElse(Schemas.USUAL_NAMESPACE);
    }

    /** The name can exist, but not as a class or as a property. An example is "a cim:Switch.open". */
    private void add(Path file, Stream<SparqlValidationAnnotation> annotations, int linesBefore, Problems problems) {
        annotations.filter(item -> CODES.contains(item.code())).forEach(item -> {
            int line = linesBefore < 0 || item.line() == null ? 0 : linesBefore + item.line();
            if (item.term() == null) {
                problems.add(line, item.message());
                return;
            }
            var namespace = namespace(item.term());
            var name = item.term().toString().substring(namespace.length());
            if (ProfileNames.isExamined(namespace) && profiles.queryNamespaces.contains(namespace) && !permits("query", file, name)) {
                problems.add(line, "<" + namespace + name + ">" + (present.contains(namespace, name) ? " " + item.code() : ""));
            }
        });
    }

    private static String namespace(Node name) {
        return name.isURI() ? name.getURI().substring(0, name.getURI().indexOf('#') + 1) : "";
    }
}
