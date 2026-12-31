package io.github.arnebdt.cimnemom.nmm.model;

import io.github.arnebdt.cimnemom.version.VersionException;
import java.io.ByteArrayInputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.apache.jena.graph.Graph;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ExternalNamesTest {

    private static final String ID = "urn:uuid:00000000-0000-0000-0000-00000000000a";
    private static final String OTHER = "urn:uuid:00000000-0000-0000-0000-00000000000b";

    private static Graph read(String text) throws IOException {
        return ExternalNames.read(new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)));
    }

    private static String write(Graph graph) {
        return new String(ExternalNames.write(graph), StandardCharsets.UTF_8);
    }

    // [utest->dsn~external-names~1]
    @Test
    void readsTheTablesOfDifferentPrograms() throws IOException {
        var expected = "\ufeffIdentifier,External name\r\n" + ID + ",4711\r\n" + OTHER + ",\"a, b\"\r\n";
        assertThat(write(read("Identifier,External name\n" + ID + ",4711\n" + OTHER + ",\"a, b\"\n"))).isEqualTo(expected);
        // A spreadsheet with a different separator, more columns, a line without a name, and different forms of the identifier.
        assertThat(write(read("\ufeffidentifier;name;External Name\r\n_00000000-0000-0000-0000-00000000000A;x; 4711 \r\n" + ID.substring(9) + ";y;\r\n#_" + OTHER.substring(9)
                + ";z;\"a, b\"\r\n"))).isEqualTo(expected);
        assertThat(write(read(expected))).isEqualTo(expected);
        assertThat(read("Identifier\tExternal name\n" + ID + "\t1\n" + ID + "\t2\n" + ID + "\t2\n").size()).isEqualTo(2);
    }

    /** The network divides a file at any place. */
    // [utest->dsn~external-names~1]
    @Test
    void theSeparatorIsIndependentOfTheParts() throws IOException {
        for (var separator : new String[] {",", ";", "\t"}) {
            var bytes = ("Identifier" + separator + "External name\n" + ID + separator + "4711\n").getBytes(StandardCharsets.UTF_8);
            for (int size : new int[] {1, 5, 12}) {
                var in = new FilterInputStream(new ByteArrayInputStream(bytes)) {
                    @Override
                    public int read(byte[] buffer, int offset, int length) throws IOException {
                        return super.read(buffer, offset, Math.min(length, size));
                    }

                    @Override
                    public int available() {
                        return 0;
                    }
                };
                assertThat(write(ExternalNames.read(in))).endsWith("\r\n" + ID + ",4711\r\n");
            }
        }
    }

    // [utest->dsn~external-names~1]
    @Test
    void aSpreadsheetDoesNotExecuteAName() throws IOException {
        for (var name : new String[]{"=1+1", "+49", "@x", "-x", "'=1", "-5", "-1.5E-3", "-2+3+cmd|' /C calc'!A0", "'x", "O'Neil"}) {
            var text = write(read("Identifier,External name\n" + ID + ",\"" + (name.matches("(?s)[=+@].*|-x|-2.*|'=.*") ? "'" + name : name) + "\"\n"));
            assertThat(text.lines().toList().get(1)).doesNotContainPattern(",\"?[=+@]").doesNotContain(",-x").doesNotContainPattern(",\"?-2");
            assertThat(read(text).stream().map(triple -> triple.getObject().getLiteralLexicalForm())).containsExactly(name);
        }
    }

    // [utest->dsn~external-names~1]
    @Test
    void tellsWhichLineIsNotCorrect() {
        assertThatThrownBy(() -> read("a,b\n1,2\n")).isInstanceOf(VersionException.class).hasMessageContaining("\"External name\"");
        assertThatThrownBy(() -> read("")).isInstanceOf(VersionException.class);
        assertThatThrownBy(() -> read("Identifier,External name\n" + ID + ",\n")).hasMessageContaining("contains no external name");
        assertThatThrownBy(() -> read("Identifier,External name\n" + ID + ",1\nline 5,2\n<x>,3\n")).hasMessageContaining("Line 3").hasMessageContaining("Line 4");
        assertThatThrownBy(() -> read("Identifier,External name\n" + ID + ",\"1\n")).isInstanceOf(VersionException.class);
        assertThatThrownBy(() -> ExternalNames.read(new ByteArrayInputStream("Identifier,External name\nx,\u00e4".getBytes(StandardCharsets.ISO_8859_1))))
                .hasMessageContaining("UTF-8");
        assertThatThrownBy(() -> ExternalNames.graph("a:b", "http://example.org/north")).isInstanceOf(VersionException.class);
    }

    // [utest->dsn~external-names~1]
    @Test
    void anImportHasLimits() {
        assertThatThrownBy(() -> read("Identifier,External name\n" + ID + "," + "x".repeat(10_000) + "\n")).isInstanceOf(VersionException.class).hasMessageContaining("line 2");
        // A file with the wrong column gives a short answer, and not one sentence for each line.
        assertThatThrownBy(() -> read("Identifier,External name\n" + "x,1\n".repeat(5000))).isInstanceOf(VersionException.class)
                .satisfies(e -> assertThat(e.getMessage()).contains("Line 2 ").hasSizeLessThan(1000));
        // A short line has no name.
        assertThatThrownBy(() -> read("Identifier,External name\n" + ID + "\n")).hasMessageContaining("contains no external name");
    }
}
