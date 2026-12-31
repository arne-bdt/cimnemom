package io.github.arnebdt.cimnemom.nmm.names;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.arnebdt.cimnemom.nmm.names.NameCheck.Profiles;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Compares the names of classes, properties and values in all files of the project with the profiles. The concept is in docs/arc42/08-concepts.md, chapter "Names of the
 * profiles". The property "names.profiles" selects other directories of profiles.
 */
class ProfileNamesTest {

    private static final Path RULES = Path.of("tests/nmm/resources/names/rules.txt");
    private static final Path REPORT = Path.of("dist/profile-names.txt");

    private static List<Path> directories;
    private static Profiles profiles;

    @BeforeAll
    static void read() throws IOException {
        var selected = System.getProperty("names.profiles", "");
        directories = selected.isBlank() ? NameCheck.PRESENT : Arrays.stream(selected.split(File.pathSeparator)).map(Path::of).toList();
        profiles = Profiles.read(directories);
    }

    /** All files that Git knows, and the new ones that it does not ignore. Thus nobody must register a new file. */
    private static List<Path> projectFiles() throws IOException {
        var process = new ProcessBuilder("git", "ls-files", "-z", "--cached", "--others", "--exclude-standard").redirectError(ProcessBuilder.Redirect.INHERIT).start();
        var names = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        return Arrays.stream(names.split("\0")).filter(name -> !name.isEmpty()).distinct().map(Path::of).filter(Files::isRegularFile).toList();
    }

    /** @return null for a file that contains no text */
    private static String text(byte[] content) {
        try {
            return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(content)).toString();
        } catch (CharacterCodingException e) {
            boolean isUtf16 = content.length > 1 && (content[0] == (byte) 0xfe && content[1] == (byte) 0xff || content[0] == (byte) 0xff && content[1] == (byte) 0xfe);
            if (isUtf16) {
                return new String(content, StandardCharsets.UTF_16);
            }
            // The names have only ASCII characters. Thus it is not important which encoding with one byte for each character the file has.
            return IntStream.range(0, content.length).anyMatch(i -> content[i] == 0) ? null : new String(content, StandardCharsets.ISO_8859_1);
        }
    }

    @Test
    void theProfilesContainEachName() throws IOException {
        var files = projectFiles();
        assertThat(files).hasSizeGreaterThan(1000);
        var problems = new ArrayList<>(profiles.unreadable());
        try (var rules = Files.lines(RULES)) {
            var check = new NameCheck(profiles, rules, files);
            for (var file : files) {
                var text = check.isSkipped(file) ? null : text(Files.readAllBytes(file));
                if (text != null) {
                    problems.addAll(check.examine(file, text));
                }
            }
            if (directories.equals(NameCheck.PRESENT)) {
                problems.addAll(check.unusedRules());
            }
            var report = new ArrayList<>(check.counts());
            report.add(problems.isEmpty() ? "The profiles contain each name." : problems.size() + " names need a change:");
            report.addAll(problems);
            Files.createDirectories(REPORT.getParent());
            Files.write(REPORT, report);
        }
        assertThat(problems).as("Names that are not in the profiles. The chapter \"Names of the profiles\" in docs/arc42/08-concepts.md tells what to do.").isEmpty();
    }

    private static NameCheck check(String... rules) {
        return new NameCheck(profiles, Stream.of(rules), List.of());
    }

    @Test
    void anIncorrectNameHasItsFileAndItsLine() {
        var check = check();
        assertThat(check.examine(Path.of("src/new.js"), "const a = 'Switch.open'\nconst b = 'Switch.opne'")).containsExactly("src/new.js:2: Switch.opne");
        assertThat(check.examine(Path.of("a.txt"), "cim:A\n".repeat(20))).containsExactly("a.txt:1: cim:A (also in line 2, 3, 4, 5, 6 and 14 more)");
        assertThat(check.examine(Path.of("src/New.java"), "var name = \"cim:Braker\";")).containsExactly("src/New.java:1: cim:Braker");
        assertThat(check.examine(Path.of("new.csv"), "http://iec.ch/TC57/CIM100#Switch,http://iec.ch/TC57/CIM100#Swich")).containsExactly("new.csv:1: <http://iec.ch/TC57/CIM100#Swich>");
        assertThat(check.examine(Path.of("new.csv"), "http://iec.ch/TC57/CIM99#\nhttp://iec.ch/TC57/CIM99#Switch"))
                .containsExactly("new.csv:1: the profiles do not use the namespace http://iec.ch/TC57/CIM99#");
        assertThat(check.examine(Path.of("src/new.js"), "Files.walk + String.valueOf(1) + Switch.create()")).isEmpty();
    }

    /** Each version has its own namespace. */
    @Test
    void aNameCanBelongToTheOldVersion() {
        var text = "property cim:GeneratingUnit.initialP";
        assertThat(check().examine(Path.of("a.txt"), text)).containsExactly("a.txt:1: cim:GeneratingUnit.initialP (a name of CGMES 2.4.15)");
        assertThat(check("old *.txt * reason").examine(Path.of("a.txt"), text + " cim:Other")).containsExactly("a.txt:1: cim:Other");
        assertThat(check("old *.txt GeneratingUnit.initialP reason").examine(Path.of("a.txt"), text)).isEmpty();
        assertThat(check().examine(Path.of("a.txt"), "<http://iec.ch/TC57/2013/CIM-schema-cim16#GeneratingUnit.initialP>")).isEmpty();
        assertThat(check().examine(Path.of("a.txt"), "<http://iec.ch/TC57/2013/CIM-schema-cim16#Equipment.inService>")).hasSize(1);
    }

    /** A name that a new version removes is in the list, although CGMES 2.4.15 contains it. */
    @Test
    void theListContainsEachRemovedName(@TempDir Path directory) throws IOException {
        for (var folder : NameCheck.PRESENT) {
            for (var file : ProfileNames.files(folder)) {
                // Only the class. The properties of other classes that refer to it stay.
                Files.writeString(directory.resolve(folder.getFileName() + "-" + file.getFileName()), Files.readString(file).replaceAll("#Terminal(?=[\"<.])", "#Endpoint"));
            }
        }
        var check = new NameCheck(Profiles.read(List.of(directory)), Stream.of("old * * a reason"), List.of());
        assertThat(check.examine(Path.of("a.txt"), "cim:Terminal cim:GeneratingUnit.initialP cim:Switch"))
                .containsExactly("a.txt:1: cim:Terminal (a name of CGMES 2.4.15)");
        assertThat(check.examine(Path.of("a.jl"), "objects_of(store, :Terminal)")).containsExactly("a.jl:1: Terminal (a name of CGMES 2.4.15)");
        assertThat(check("old * * a reason").examine(Path.of("a.jl"), "objects_of(store, :Terminal)")).isEmpty();
    }

    /** Excel does not write UTF-8 by default. */
    @Test
    void aTextCanHaveADifferentEncoding() {
        var text = "Wert;Gr\u00f6\u00dfe\ncim:Swich;1";
        for (var encoding : List.of(StandardCharsets.UTF_8, StandardCharsets.ISO_8859_1, StandardCharsets.UTF_16)) {
            assertThat(text(text.getBytes(encoding))).as(encoding.name()).isEqualTo(text);
        }
        assertThat(text(new byte[] {'P', 'K', 3, 4, 0, (byte) 0xff})).isNull();
    }

    /** A text can name an incorrect name. A query on the same page cannot use it. */
    @Test
    void anExceptionForATextDoesNotApplyToAQuery() {
        var page = "`Breaker.open` does not exist.\n```sparql\nPREFIX cim: <http://iec.ch/TC57/CIM100#>\nSELECT * { ?b cim:Breaker.open ?o }\n```\n";
        var part = "`Breaker.open` does not exist.\n```sparql\n?b cim:Breaker.open ?o\n```\n";
        var permit = "permit *.md Breaker.open a reason";
        assertThat(check(permit).examine(Path.of("a.md"), page)).containsExactly("a.md:4: <http://iec.ch/TC57/CIM100#Breaker.open>");
        assertThat(check(permit).examine(Path.of("a.md"), part)).containsExactly("a.md:3: cim:Breaker.open");
        var both = check(permit, "query *.md Breaker.open a reason");
        assertThat(both.examine(Path.of("a.md"), page)).isEmpty();
        assertThat(both.examine(Path.of("a.md"), part)).isEmpty();
        assertThat(both.unusedRules()).isEmpty();
        assertThat(check("query *.md Breaker.open a reason").examine(Path.of("a.md"), page)).containsExactly("a.md:1: Breaker.open");
    }

    /** The library examines the position of a name in a query. */
    @Test
    void aPropertyIsNotAClass() {
        var query = "PREFIX cim: <http://iec.ch/TC57/CIM100#>\nSELECT * WHERE {\n ?s a %s }";
        assertThat(check().examine(Path.of("a.rq"), query.formatted("cim:Switch"))).isEmpty();
        assertThat(check().examine(Path.of("a.rq"), query.formatted("cim:Switch.open"))).containsExactly("a.rq:3: <http://iec.ch/TC57/CIM100#Switch.open> UNKNOWN_CLASS");
        assertThat(check().examine(Path.of("a.md"), "Text\n```sparql\n" + query.formatted("cim:Switch.open") + "\n```\n"))
                .containsExactly("a.md:5: <http://iec.ch/TC57/CIM100#Switch.open> UNKNOWN_CLASS");
        assertThat(check().examine(Path.of("a.rq"), "SELECT")).hasSize(1);
        var shape = "@prefix sh: <http://www.w3.org/ns/shacl#> . @prefix cim: <http://iec.ch/TC57/CIM100#> . <urn:a> a sh:NodeShape ; sh:targetClass cim:Switch.open .";
        assertThat(check().examine(Path.of("a.ttl"), shape)).containsExactly("a.ttl: <http://iec.ch/TC57/CIM100#Switch.open> UNKNOWN_CLASS");
    }

    @Test
    void anExceptionNeedsAUseAndAReason() {
        var check = check("permit src/*.js Switch.opne a typing error", "permit src/*.js Switch.other a typing error", "skip lib/** * libraries");
        assertThat(check.examine(Path.of("src/a.js"), "'Switch.opne'")).isEmpty();
        assertThat(check.examine(Path.of("b.js"), "'Switch.opne'")).hasSize(1);
        assertThat(check.isSkipped(Path.of("lib/a.js"))).isTrue();
        assertThat(check.unusedRules()).containsExactly("Nothing uses this rule: permit src/*.js Switch.other a typing error");
        for (var line : List.of("permit src/*.js Switch.opne", "permit src/*.js * all names", "skip lib/** Switch a reason", "other a b c")) {
            assertThatThrownBy(() -> check(line)).as(line).hasMessageContaining(line);
        }
    }
}
