package io.github.arnebdt.cimnemom.nmm.names;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.IntStream;

/**
 * Finds the names of classes, properties and values in a text of any language. It examines each line and not the grammar. Thus a new type of file needs no change.
 *
 * <p>Some names are certain: an IRI, a name with a prefix, and "Class.property" in quotation marks. A single word, for example "Status", can also be a normal text. It
 * counts as a name only if the known profiles contain it, or if the words around it are names.
 */
final class NameFinder {

    enum Form {
        /** Only a namespace, for example in the definition of a prefix. The name is empty. */
        NAMESPACE,
        /** Class, or Class.property. */
        NAME,
        /** Only the part after the point, for example ".normalValue". */
        ENDING,
        /** One of the two. The symbols of Julia have this form, for example refs[:ConnectivityNode]. */
        SYMBOL
    }

    enum Language {
        /** Text, data and queries. */
        TEXT,
        PROGRAM,
        /** The values usually have no quotation marks. */
        SETTINGS,
        /** The classes of Java libraries can have the same names as the classes of CIM. */
        JAVA,
        JULIA;

        static Language of(String file) {
            return file.endsWith(".java") ? JAVA : file.endsWith(".jl") ? JULIA : TEXTS.matcher(file).matches() ? TEXT
                    : SETTING_FILES.matcher(file).matches() ? SETTINGS : PROGRAM;
        }
    }

    /**
     * One name in a file.
     *
     * @param namespace the namespace, or null if the file does not contain it
     * @param prefix    the prefix without a definition in the file, or null
     */
    record Found(int line, String namespace, String prefix, String name, Form form) {}

    private static final Pattern TEXTS = Pattern.compile(".*\\.(md|rq|ru|ttl|trig|txt|xml|rdf|tsv|csv|html)");
    private static final Pattern SETTING_FILES = Pattern.compile(".*(\\.(properties|ya?ml|toml|conf|cfg|ini|env)|Dockerfile)");
    private static final String WORD = "[A-Z][A-Za-z0-9_]*";
    private static final Pattern DEFINITION = Pattern.compile("(?i:prefix\\s+|xmlns:|\\b)([\\w-]+)[\"']?\\s*(?::|=>?|,|:=)\\s*[\"'(]*<?(https?://[^\\s<>\"'`#]*#)[>\"']");
    private static final Pattern TOKEN = Pattern.compile(
            "(?<iri>https?://[^\\s<>\"'`#|)\\]]*#)(?<iriName>[A-Za-z_][\\w-]*(?:\\.[A-Za-z_][\\w-]*)*)?"
                    + "|(?<![\\w?$.-])(?<prefix>[a-z][\\w-]*):(?<prefixName>[A-Za-z_][\\w-]*(?:\\.[A-Za-z_][\\w-]*)*)"
                    + "|(?<![\\w.$-])(?<type>" + WORD + ")[.#](?<property>[A-Za-z]\\w*)(?!\\w|\\$(?![\"'`]))(?!\\.[A-Za-z])"
                    + "|(?<=[\"'`])(?<ending>\\.[A-Za-z]\\w*)(?=[\"'`])"
                    + "|(?<=[\"'`]#)(?<fragment>" + WORD + ")(?=\\$?[\"'`])"
                    + "|(?<=[\"'`#}])(?<word>" + WORD + ")\\.?\\$?(?=[\"'`])"
                    + "|(?:(?<=[{,(])|^)\\s*(?<key>" + WORD + ")(?=\\s*:(?!:))"
                    + "|(?<=[\\s(\\[,=]):(?<symbol>[A-Za-z]\\w*)(?![\\w(:])"
                    // A word with two capital letters is not the start of a sentence.
                    + "|(?<![\\w$])(?<camel>[A-Z]\\w*[a-z]\\w*[A-Z]\\w*)");
    /** The function, the constant or the variable directly before a name, for example cim("Switch"), CIM + "Switch", ${cim}Switch or refs[:Terminal]. */
    private static final Pattern BEFORE = Pattern.compile("(?:([\\w$]+)(?:\\(|\\s*\\+\\s*)[\"'`]|\\$[{(]([\\w$]+)[})]|([\\w$]+)(?:\\[|,\\s*))$");
    private static final Pattern FILE = Pattern.compile("(?i)cs[sv]|html?|java|jl|js|json|md|pdf|py|rdf|rq|svelte|toml|ttl|txt|vue|xlsx|xml|ya?ml|zip");
    /** A value of a setting: a complete value or a part of a list, or Class.property at any place. */
    private static final Pattern VALUE = Pattern.compile("(?<=[=,\\[{]\\s{0,9}|[:-]\\s{1,9})" + WORD + "(?=\\s*(?:[,\\]}]|$))|(?<=^|[\\s=,\\[{])" + WORD + "[.#][A-Za-z]\\w*(?=[\\s,\\]}:=]|$)");
    /** A line break, a tab or a quotation mark in a string. */
    private static final Pattern ESCAPE = Pattern.compile("\\\\+([ntr\"'`])");
    private static final Pattern COLOR = Pattern.compile("[0-9A-Fa-f]{3,8}");
    private static final Pattern CAPITALS = Pattern.compile("[A-Z0-9_]+");

    private final ProfileNames known;
    private final Set<String> ownNames;

    /**
     * @param known    all names of the known profiles
     * @param ownNames the files of the project, and the same names without the ending. "Contexts.between" is a part of our own code.
     */
    NameFinder(ProfileNames known, Set<String> ownNames) {
        this.known = known;
        this.ownNames = ownNames;
    }

    private record Word(int line, String name, String before, boolean isKnown) {}

    List<Found> find(String text, Language language) {
        var result = new ArrayList<Found>();
        var words = new ArrayList<Word>();
        var definitions = new HashMap<String, String>();
        int number = 0;
        for (var original : (Iterable<String>) text.lines()::iterator) {
            number++;
            var kind = language != Language.SETTINGS ? language : original.strip().startsWith("#") ? Language.TEXT : Language.PROGRAM;
            var line = kind == Language.TEXT ? original : ESCAPE.matcher(original).replaceAll(match -> "ntr".contains(match.group(1)) ? " " : "'");
            if (language == Language.SETTINGS && kind == Language.PROGRAM) {
                line = VALUE.matcher(line).replaceAll("`$0`");
            }
            if (line.strip().startsWith("```")) {
                // The prefixes of an example do not apply to the text around it.
                definitions.clear();
            }
            define(line, definitions);
            var matcher = TOKEN.matcher(line);
            while (matcher.find()) {
                token(matcher, line, number, kind, definitions, result, words);
            }
        }
        if (language != Language.TEXT) {
            addNeighbours(words, result);
        }
        return result;
    }

    private static void define(String line, Map<String, String> definitions) {
        if (line.contains("#")) {
            DEFINITION.matcher(line).results().forEach(match -> definitions.put(match.group(1), match.group(2)));
        }
    }

    private void token(Matcher matcher, String line, int number, Language language, Map<String, String> definitions, List<Found> result, List<Word> words) {
        if (matcher.group("iri") != null) {
            var name = matcher.group("iriName");
            if (ProfileNames.isExamined(matcher.group("iri"))) {
                result.add(new Found(number, matcher.group("iri"), null, name == null ? "" : name, name == null ? Form.NAMESPACE : Form.NAME));
            }
        } else if (matcher.group("prefix") != null) {
            var prefix = matcher.group("prefix");
            var namespace = definitions.get(prefix);
            if (namespace == null ? known.hasPrefix(prefix) : ProfileNames.isExamined(namespace)) {
                result.add(new Found(number, namespace, namespace == null ? prefix : null, matcher.group("prefixName"), Form.NAME));
            }
        } else if (matcher.group("type") != null) {
            var name = matcher.group("type") + "." + matcher.group("property");
            if (isName(matcher, line, language == Language.TEXT)) {
                result.add(new Found(number, null, null, name, Form.NAME));
            }
            if (known.contains(name)) {
                words.add(new Word(number, name, before(line, matcher.start()), true));
            }
        } else if (matcher.group("ending") != null) {
            var ending = matcher.group("ending").substring(1);
            if (known.hasEnding(ending)) {
                result.add(new Found(number, null, null, ending, Form.ENDING));
            }
        } else if (matcher.group("symbol") != null) {
            var name = matcher.group("symbol");
            if (language == Language.JULIA) {
                boolean isKnown = known.contains(name) || known.hasEnding(name);
                if (isKnown) {
                    result.add(new Found(number, null, null, name, Form.SYMBOL));
                }
                words.add(new Word(number, name, before(line, matcher.start()), isKnown));
            }
        } else if (matcher.group("camel") != null) {
            if (language != Language.JAVA && known.contains(matcher.group("camel"))) {
                result.add(new Found(number, null, null, matcher.group("camel"), Form.NAME));
            }
        } else if (matcher.group("fragment") != null) {
            var name = matcher.group("fragment");
            boolean isKnown = known.contains(name);
            if (isKnown || language != Language.TEXT && !COLOR.matcher(name).matches() && !CAPITALS.matcher(name).matches()) {
                result.add(new Found(number, null, null, name, Form.NAME));
            }
        } else if (matcher.group("word") != null || language != Language.TEXT) {
            var name = matcher.group("word") != null ? matcher.group("word") : matcher.group("key");
            boolean isKnown = known.contains(name);
            if (isKnown) {
                result.add(new Found(number, null, null, name, Form.NAME));
            }
            words.add(new Word(number, name, before(line, matcher.start()), isKnown));
        }
    }

    /** If the text Class.property is a name of a profile, and not a function of a program, a file or an abbreviation. */
    private boolean isName(Matcher matcher, String line, boolean isText) {
        var type = matcher.group("type");
        var name = type + "." + matcher.group("property");
        if (known.contains(name)) {
            return true;
        }
        boolean isCall = matcher.end() < line.length() && line.charAt(matcher.end()) == '(';
        if (isCall || ownNames.contains(name)) {
            return false;
        }
        boolean isQuoted = isQuoted(line, matcher.start());
        if (known.contains(type)) {
            return isText || isQuoted;
        }
        return isQuoted && !ownNames.contains(type) && !FILE.matcher(matcher.group("property")).matches() && !CAPITALS.matcher(type).matches()
                && (isText || matcher.end() < line.length() && "\"'`".indexOf(line.charAt(matcher.end())) >= 0);
    }

    /** If a quotation mark is open at this place of the line, or if the name follows a prefix or a variable. */
    private static boolean isQuoted(String line, int position) {
        if (position > 0 && ":#}".indexOf(line.charAt(position - 1)) >= 0) {
            return true;
        }
        var before = line.substring(0, position);
        return "\"'`".chars().anyMatch(mark -> before.chars().filter(c -> c == mark).count() % 2 == 1);
    }

    private static String before(String line, int position) {
        var matcher = BEFORE.matcher(line.substring(0, position));
        return !matcher.find() ? null : IntStream.rangeClosed(1, 3).mapToObj(matcher::group).filter(Objects::nonNull).findFirst().orElseThrow();
    }

    /**
     * An unknown word is a name if it is in a line with many classes, or if it goes to a function that otherwise gets names. An example of the last one is
     * cim("Swich") in a file that also contains cim("Breaker") and cim("Terminal").
     */
    private static void addNeighbours(List<Word> words, List<Found> result) {
        var lines = new HashMap<Integer, Neighbours>();
        var functions = new HashMap<String, Neighbours>();
        for (var word : words) {
            if (word.name.indexOf('.') < 0 && Character.isUpperCase(word.name.charAt(0))) {
                lines.computeIfAbsent(word.line, key -> new Neighbours()).add(word);
            }
            if (word.before != null) {
                functions.computeIfAbsent(word.before, key -> new Neighbours()).add(word);
            }
        }
        for (var word : words) {
            if (!word.isKnown && !CAPITALS.matcher(word.name).matches()) {
                var line = lines.get(word.line);
                var function = functions.get(word.before);
                if (line != null && line.known.size() >= 3 && line.known.size() >= 3 * line.unknown.size()
                        || function != null && function.known.size() >= 2 && function.known.size() > function.unknown.size()) {
                    result.add(new Found(word.line, null, null, word.name, Form.NAME));
                }
            }
        }
    }

    /** The different words of a line, or the ones that go to a function. */
    private static final class Neighbours {
        private final Set<String> known = new HashSet<>();
        private final Set<String> unknown = new HashSet<>();

        void add(Word word) {
            if (word.isKnown) {
                known.add(word.name);
            } else if (!CAPITALS.matcher(word.name).matches()) {
                unknown.add(word.name);
            }
        }
    }
}
