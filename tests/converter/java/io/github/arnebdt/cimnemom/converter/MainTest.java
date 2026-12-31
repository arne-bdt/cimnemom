package io.github.arnebdt.cimnemom.converter;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** The command line. */
// [utest->dsn~conversion-command~2]
class MainTest {
    private static final String TWO_AREAS = "tests/converter/resources/two-areas";
    @TempDir
    private Path directory;
    private String out;
    private String err;

    private int run(String... arguments) {
        var output = new ByteArrayOutputStream();
        var error = new ByteArrayOutputStream();
        int code = Main.run(List.of(arguments), new PrintStream(output, true, StandardCharsets.UTF_8), new PrintStream(error, true, StandardCharsets.UTF_8));
        out = output.toString(StandardCharsets.UTF_8);
        err = error.toString(StandardCharsets.UTF_8);
        return code;
    }

    private String path(String name) {
        return directory.resolve(name).toString();
    }

    private List<String> names(Path folder) throws IOException {
        try (var files = Files.list(folder)) {
            return files.map(file -> file.getFileName().toString()).sorted().toList();
        }
    }

    @Test
    void aDirectoryGoesToVersion3AndBack() throws IOException {
        assertThat(run("convert", "--to", "3.0", "--output", path("next"), TWO_AREAS)).isEqualTo(Main.COMPLETE);
        assertThat(out).contains("EQ A_EQ.xml: 1 lost").contains("conversion-report.txt");
        assertThat(err).isEmpty();
        assertThat(names(directory)).containsExactly("next");
        assertThat(names(directory.resolve("next"))).hasSize(15).contains("A_EQ.xml", "conversion-record.json", "conversion-report.txt");
        assertThat(run("convert", "--to", "2.4.15", "--record", path("next/conversion-record.json"), "--output", path("back"), path("next"))).isZero();
        assertThat(Files.readString(directory.resolve("back/A_EQ.xml"))).contains("rdf:ID=\"_A_VL110\"").contains("<cim:GeneratingUnit.initialP>41<");
        assertThat(run("report", path("next/conversion-record.json"))).isZero();
        assertThat(out).contains("lost, rule G1");
        assertThat(Files.readString(directory.resolve("next/conversion-report.txt"))).startsWith(out + "Files:\n").contains("Converted: A_SV.xml\n")
                .contains("Converted: BD_TP.xml. Its content is in the TP files\n");
        assertThat(Files.readString(directory.resolve("back/conversion-report.txt"))).contains("Converted: BD_EQ.xml. The output is BD_TP.xml\n");
    }

    @Test
    void aZipFileCannotSelectThePlaceOfTheOutput() throws IOException {
        var archive = directory.resolve("grid.zip");
        try (var zip = new ZipOutputStream(Files.newOutputStream(archive)); var files = Files.list(Path.of(TWO_AREAS))) {
            for (var file : files.toList()) {
                zip.putNextEntry(new ZipEntry("../../" + file.getFileName()));
                zip.write(Files.readAllBytes(file));
            }
        }
        assertThat(run("convert", "--to", "3.0", "--nodes", "--output", path("a/b/next"), archive.toString())).isZero();
        assertThat(names(directory.resolve("a/b/next"))).hasSize(15);
        assertThat(names(directory)).containsExactly("a", "grid.zip");
    }

    @Test
    void aFileWithoutRulesIsNotInTheOutput() throws IOException {
        var input = Files.createDirectory(directory.resolve("input"));
        Files.copy(Path.of(TWO_AREAS, "BD_EQ.xml"), input.resolve("BD_EQ.xml"));
        Files.writeString(input.resolve("DY.xml"), Cim.document(Cim.V2, Cim.header("dy", "http://entsoe.eu/CIM/Dynamics/3/1")));
        assertThat(run("convert", "--to", "3.0", "--output", path("next"), input.toString())).isEqualTo(Main.INCOMPLETE);
        assertThat(out).contains("Not converted: DY.xml");
        assertThat(Files.readString(directory.resolve("next/conversion-report.txt"))).contains("Not converted: DY.xml");
        assertThat(names(directory.resolve("next"))).contains("BD_EQ.xml").doesNotContain("DY.xml");
    }

    /** Each file is in the output, or the report tells the reason. */
    @Test
    void aFileOfAnUnknownKindIsNeverLostWithoutAMessage() throws IOException {
        var input = Files.createDirectory(directory.resolve("input"));
        Files.copy(Path.of(TWO_AREAS, "BD_EQ.xml"), input.resolve("BD_EQ.xml"));
        Files.writeString(input.resolve("other.xml"), Cim.document(Cim.V2, Cim.header("other", "http://example.org/profile/1")));
        Files.writeString(input.resolve("change.xml"), Cim.document(Cim.V2, Cim.header("change", Cim.profile(Cim.V2, ModelKind.SSH))
                .replace("md:FullModel", "dm:DifferenceModel xmlns:dm=\"http://iec.ch/TC57/61970-552/DifferenceModel/1#\"").replace("</dm:DifferenceModel xmlns:dm="
                        + "\"http://iec.ch/TC57/61970-552/DifferenceModel/1#\">", "</dm:DifferenceModel>")));
        var diagram = Cim.document(Cim.V3, Cim.header("dl", Cim.profile(Cim.V3, ModelKind.DL)), Cim.object("cim:Diagram d"));
        Files.writeString(input.resolve("DL.xml"), diagram);
        assertThat(run("convert", "--to", "3.0", "--output", path("next"), input.toString())).isEqualTo(Main.INCOMPLETE);
        var report = Files.readString(directory.resolve("next/conversion-report.txt"));
        for (var text : List.of(out, report)) {
            assertThat(text).contains("Not converted: other.xml: unknown profile http://example.org/profile/1")
                    .contains("Not converted: change.xml: only full models are possible, but this is a difference model")
                    .contains("Copied: DL.xml already has the version 3.0\n");
        }
        assertThat(directory.resolve("next/DL.xml")).hasContent(diagram);
        assertThat(names(directory.resolve("next"))).containsExactly("BD_EQ.xml", "DL.xml", "conversion-record.json", "conversion-report.txt");
    }

    /** The unknown file can be the reason for an error of a different file. */
    @Test
    void anErrorAlsoNamesTheFilesWithoutRules() throws IOException {
        var input = Files.createDirectory(directory.resolve("input"));
        Files.copy(Path.of(TWO_AREAS, "A_SSH.xml"), input.resolve("A_SSH.xml"));
        Files.writeString(input.resolve("A_EQ.xml"), Files.readString(Path.of(TWO_AREAS, "A_EQ.xml")).replace("EquipmentCore/3/1", "EquipmentCore/3/7"));
        assertThat(run("convert", "--to", "3.0", "--output", path("next"), input.toString())).isEqualTo(Main.FAILED);
        assertThat(err).contains("the files contain no EQ").contains("Not converted: A_EQ.xml: unknown profile http://entsoe.eu/CIM/EquipmentCore/3/7");
    }

    @Test
    void anErrorGivesNoOutput() throws IOException {
        var damaged = directory.resolve("damaged.xml");
        Files.writeString(damaged, Files.readString(Path.of(TWO_AREAS, "A_EQ.xml")).substring(0, 5000));
        assertThat(run("convert", "--to", "3.0", "--output", path("next"), damaged.toString())).isEqualTo(Main.FAILED);
        assertThat(err).contains("damaged.xml: the XML is damaged").contains("line ");
        assertThat(run("convert", "--to", "3.0", "--output", path("next"), TWO_AREAS + "/A_SSH.xml", TWO_AREAS + "/BD_EQ.xml")).isEqualTo(Main.FAILED);
        assertThat(err).contains("rule H15");
        assertThat(run("convert", "--to", "3.0", "--output", path("next"), path("nothing.xml"))).isEqualTo(Main.FAILED);
        Files.writeString(directory.resolve("damaged.zip"), "no archive");
        assertThat(run("convert", "--to", "3.0", "--output", path("next"), path("damaged.zip"))).isEqualTo(Main.FAILED);
        assertThat(names(directory)).containsExactly("damaged.xml", "damaged.zip");
    }

    @ParameterizedTest
    @ValueSource(strings = {"other", "convert", "convert --to 3.0 x", "convert --to 4.0 --output o x", "convert --to 2.4.15 --nodes --output o x", "convert --to",
        "convert --wrong", "report", "convert --to 3.0 --output tests tests/converter/resources/two-areas"})
    void wrongArgumentsGiveTheHelp(String line) {
        assertThat(run(line.split(" "))).isEqualTo(Main.WRONG_ARGUMENTS);
        assertThat(err).contains("convert --to VERSION");
    }

    @Test
    void theHelpIsAlwaysAvailable() {
        for (var arguments : List.of(new String[0], new String[] {"help"}, new String[] {"--help"})) {
            assertThat(run(arguments)).isZero();
            assertThat(out).contains("Exit codes");
        }
    }

    @Test
    void eachFileThatIsNotInTheOutputHasALine() throws IOException {
        var input = directory.resolve("input");
        Files.createDirectories(input.resolve("sub"));
        Files.copy(Path.of(TWO_AREAS, "BD_EQ.xml"), input.resolve("sub/BD_EQ.xml"));
        Files.copy(Path.of(TWO_AREAS, "BD_EQ.xml"), input.resolve("sub/copy.xml"));
        Files.writeString(input.resolve("note.txt"), "a note");
        assertThat(run("convert", "--to", "3.0", "--output", path("first"), input.toString())).isEqualTo(Main.COMPLETE);
        assertThat(names(directory.resolve("first"))).contains("BD_EQ.xml").hasSize(3);
        assertThat(out).contains("Ignored: note.txt").contains("Ignored: copy.xml has the same content as BD_EQ.xml");

        try (var zip = new ZipOutputStream(Files.newOutputStream(input.resolve("all.zip")))) {
            for (var name : List.of("inner/more.zip", "readme.md")) {
                zip.putNextEntry(new ZipEntry(name));
            }
        }
        assertThat(run("convert", "--to", "3.0", "--output", path("second"), input.toString())).isEqualTo(Main.INCOMPLETE);
        assertThat(out).contains("Not converted: all.zip/inner/more.zip").contains("Ignored: all.zip/readme.md");
        assertThat(Files.readString(directory.resolve("second/conversion-report.txt"))).contains("Not converted: all.zip/inner/more.zip").contains("note.txt");
    }

    /** Some collections of Java have a different sequence in each process. Thus one process cannot find a dependency on it. */
    @Test
    void eachProcessGivesTheSameRecord() throws Exception {
        var input = Files.createDirectory(directory.resolve("input"));
        Files.writeString(input.resolve("EQ.xml"), Cim.document(Cim.V2, Cim.header("EQ", Cim.profile(Cim.V2, ModelKind.EQ)), Cim.object("cim:EnergySource e",
                "cim:EnergySource.voltageMagnitude 110", "cim:EnergySource.voltageAngle 0", "cim:EnergySource.r 1", "cim:EnergySource.x0 1")));
        Files.writeString(input.resolve("SSH.xml"), Cim.document(Cim.V2, Cim.header("SSH", Cim.profile(Cim.V2, ModelKind.SSH), "EQ"),
                Cim.object("about cim:EnergySource e", "cim:EnergySource.activePower 5")));
        var processes = new java.util.ArrayList<Process>();
        for (int i = 0; i < 5; i++) {
            for (var step : List.of("a", "b")) {
                if (step.equals("b")) {
                    processes.getLast().waitFor();
                }
                processes.add(new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(), "-Xmx128m", "-XX:TieredStopAtLevel=1", "-cp",
                        System.getProperty("surefire.test.class.path", System.getProperty("java.class.path")), Main.class.getName(), "convert", "--to",
                        step.equals("a") ? "3.0" : "2.4.15", "--output", path(step + i), step.equals("a") ? input.toString() : path("a" + i))
                        .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start());
            }
        }
        for (var process : processes) {
            process.waitFor();
        }
        for (var step : List.of("a", "b")) {
            for (var name : List.of("EQ.xml", "SSH.xml", "conversion-record.json", "conversion-report.txt")) {
                for (int i = 1; i < 5; i++) {
                    assertThat(directory.resolve(step + i).resolve(name)).hasSameBinaryContentAs(directory.resolve(step + "0").resolve(name));
                }
            }
        }
    }
}
