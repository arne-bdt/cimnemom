package io.github.arnebdt.cimnemom.text;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.VersionException;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.riot.RiotException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class PatchTextsTest {

    private static final TextLimits NORMAL = TextLimits.current();
    private static final String A = "PA \"a\" <urn:a:> .\n";

    @AfterEach
    void resetLimits() {
        TextLimits.configure(NORMAL);
    }

    private static Changes read(String text) {
        return PatchTexts.read(new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)));
    }

    /** The rows of a patch without its transaction, in the form with complete names. */
    private static List<String> rows(String text) {
        var out = new ByteArrayOutputStream();
        read(text).write(out);
        return out.toString(StandardCharsets.UTF_8).lines().filter(line -> !line.startsWith("T")).sorted().toList();
    }

    // [utest->dsn~patch-names~1]
    @Test
    void differentShortNamesStayDifferent() {
        assertThat(rows("TX .\n" + A + "A a:s1 a:p a:o a:g .\nA a:s2 a:p a:o a:g .\nD a:s3 a:p 1 .\nTC .\n"))
                .containsExactly("A <urn:a:s1> <urn:a:p> <urn:a:o> <urn:a:g> .", "A <urn:a:s2> <urn:a:p> <urn:a:o> <urn:a:g> .", "D <urn:a:s3> <urn:a:p> 1 .");
    }

    // [utest->dsn~patch-names~1]
    @Test
    void differentBlankNodesStayDifferent() {
        assertThat(rows("A _:abc <urn:p> _:zbc .\nA <_:abc> <urn:q> _:x .\n")).containsExactly("A <_:abc> <urn:p> <_:zbc> .", "A <_:abc> <urn:q> <_:x> .");
    }

    // [utest->dsn~patch-names~1]
    @Test
    void eachPartOfAStatementCanHaveAShortName() {
        assertThat(rows("PA \"\" \"urn:e:\" .\nPA \"b\" :b- .\n" + "A :s b:x\\-y%41 \"1\"^^b:t .\nA : :p <<( :s :p b:o )>> .\n"))
                .containsExactly("A <urn:e:> <urn:e:p> <<( <urn:e:s> <urn:e:p> <urn:e:b-o> )>> .", "A <urn:e:s> <urn:e:b-x-y%41> \"1\"^^<urn:e:b-t> .");
    }

    // [utest->dsn~patch-names~1]
    @Test
    void aRowAppliesToTheRowsAfterIt() {
        assertThat(rows(A + "A a:s <urn:p> 1 .\nPA \"a\" <urn:b:> .\nA a:s <urn:p> 1 .\n")).containsExactly("A <urn:a:s> <urn:p> 1 .", "A <urn:b:s> <urn:p> 1 .");
        assertThatThrownBy(() -> read(A + "PD \"a\" .\nA a:s <urn:p> 1 .\n")).isInstanceOf(VersionException.class).hasMessageContaining("line: 3");
        // The prefix of a graph disappears, but not the one of the patch.
        assertThat(rows(A + "PD \"a\" <urn:g> .\nA a:s <urn:p> 1 .\n")).containsExactly("A <urn:a:s> <urn:p> 1 .");
    }

    // [utest->dsn~patch-names~1]
    @ParameterizedTest
    @ValueSource(strings = {"A a:s <urn:p> 1 .", "D <urn:s> a:p 1 .", "A <urn:s> <urn:p> a:o .", "A <urn:s> <urn:p> 1 a:g .", "A <urn:s> <urn:p> \"1\"^^a:t .", "PA \"b\" a:x .",
            "A <urn:s> <urn:p> <<( <urn:s> <urn:p> a:o )>> ."})
    void aNameWithAnUnknownPrefixIsAnError(String row) {
        assertThatThrownBy(() -> read(row)).isInstanceOf(VersionException.class).hasMessageContaining("line: 1").hasMessageContaining("the prefix \"a\"").hasMessageContaining("PA");
        assertThatThrownBy(() -> read(A + "PA \"a\" <urn:b:> <urn:g> .\n" + row)).isInstanceOf(VersionException.class).hasMessageContaining("line: 3")
                .hasMessageContaining("for one graph").hasMessageContaining("complete name");
    }

    // [utest->dsn~patch-names~1]
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {"X y .|must start", ". .|must start", "TA .|aborted", "TX|not complete", "TX TC .|end with a dot", "A <urn:s> <urn:p> .|too short",
            "A <urn:s> <urn:p> 1 <urn:g> <urn:h> .|end with a dot", "A <urn:s> <urn:p> 1|not complete", "A 1 <urn:p> 1 .|not an RDF statement", "A <urn:s> _:p 1 .|not an RDF statement",
            "A <urn:s> a 1 .|not an RDF term", "A <urn:s> <urn:p> ?x .|not an RDF term", "A <urn:s> <urn:p> ANY .|not an RDF term", "PA a <urn:x> .|quotation marks", "PD a .|quotation marks",
            "PA 'a' 1 .|angle brackets", "A <urn:s> <urn:p> <<( <urn:s> <urn:p> 1 2 .|triple term"})
    void anIncorrectRowIsAnError(String row, String message) {
        assertThatThrownBy(() -> read(row)).isInstanceOf(VersionException.class).hasMessageContaining(message);
    }

    // [utest->dsn~patch-names~1]
    @Test
    void readsAllOtherRowsAsBefore() {
        assertThat(read("").isEmpty()).isTrue();
        assertThatThrownBy(() -> read("A <urn:s> <urn:p> \"x")).isInstanceOf(RiotException.class);
        var text = "H id <uuid:1> .\nH \"prev\" \"x\" .\nTB . # comment\nA <urn:s> <urn:p> \"\"\"a\nb\"\"\" <urn:g> .\nA <urn:s> <urn:p> 'x'@en .\nA <urn:s> <urn:p> true . Z .\n"
                + "A <urn:s> <urn:p> 1.5 .\nD <urn:s> <urn:p> 1.5 .\nD <urn:s> <urn:p> 'x'@en .\nA <urn:s> <urn:p> 'x'@en .\nTC .\n";
        assertThat(rows(text)).containsExactly("A <urn:s> <urn:p> \"a\\nb\" <urn:g> .", "A <urn:s> <urn:p> \"x\"@en .", "A <urn:s> <urn:p> true .", "D <urn:s> <urn:p> 1.5 .");
        assertThat(read(text).graphs()).containsKey(NodeFactory.createURI("urn:g")).hasSize(2);
    }

    // [utest->dsn~name-growth~3]
    @Test
    void theNamesOfAPatchHaveALimit() throws IOException {
        TextLimits.configure(new TextLimits(10, 100, 3, 200_000, 20_000, 10, 100, Duration.ofSeconds(30), 1 << 20));
        var names = IntStream.range(0, 100).mapToObj(i -> "A a:s" + i + " <urn:p> 1 .\n").collect(Collectors.joining());
        assertThat(read("PA \"a\" <urn:" + "x".repeat(50) + "> .\n" + names).additions()).isEqualTo(100);
        assertThatThrownBy(() -> read("PA \"a\" <urn:" + "x".repeat(1000) + "> .\n" + names)).isInstanceOf(VersionException.class).hasMessageContaining("access.max-name-growth");
        var counted = new long[1];
        try (var in = new CountedInput(new ByteArrayInputStream(new byte[10]), number -> counted[0] += number)) {
            assertThat(in.read()).isZero();
            assertThat(in.read(new byte[20])).isEqualTo(9);
            assertThat(in.read()).isEqualTo(-1);
        }
        assertThat(counted[0]).isEqualTo(10);
    }
}
