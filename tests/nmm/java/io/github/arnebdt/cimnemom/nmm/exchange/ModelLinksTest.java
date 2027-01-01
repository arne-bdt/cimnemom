package io.github.arnebdt.cimnemom.nmm.exchange;

import io.github.arnebdt.cimnemom.nmm.model.CimXml.Header;
import io.github.arnebdt.cimnemom.version.VersionException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

class ModelLinksTest {

    private static final FileProblems.Names NAMES = new FileProblems.Names() {
        @Override
        public String file(int position) {
            return position + ".xml";
        }

        @Override
        public String model(int position) {
            return "m" + position;
        }
    };

    private static Header full(String id) {
        return new Header(id, false, List.of("old"));
    }

    private static Header difference(String id, String... bases) {
        return new Header(id, true, List.of(bases));
    }

    private static ModelLinks links(Header... headers) {
        return new ModelLinks(List.of(headers), "server"::equals);
    }

    private static VersionException problem(ModelLinks links, int files) {
        var problems = new FileProblems();
        links.report(problems);
        return catchThrowableOfType(VersionException.class, () -> problems.check(files, "file", NAMES));
    }

    // [utest->dsn~import-links~2]
    @Test
    void theHeadersGiveTheSequence() {
        var links = links(difference("c", "b"), difference("b", "a"), full("a"), difference("d", "a"), difference("e", "server"), full("f"));
        assertThat(links.problems()).isEmpty();
        assertThat(links.levels()).containsExactly(List.of(2, 4, 5), List.of(1, 3), List.of(0));
        assertThat(links.base(0)).isEqualTo(new ModelLinks.Base(1, "b"));
        assertThat(links.base(4)).isEqualTo(new ModelLinks.Base(-1, "server"));
        assertThat(links.base(2)).isNull();
    }

    // [utest->dsn~import-links~2]
    @Test
    void theRequestComesBeforeTheServer() {
        assertThat(links(difference("b", "server", "a"), full("a")).base(0)).isEqualTo(new ModelLinks.Base(1, "a"));
        assertThat(links(difference("b", "server"), full("server")).base(0)).isEqualTo(new ModelLinks.Base(1, "server"));
    }

    // [utest->dsn~import-links~2]
    // [utest->dsn~import-problems~3]
    @Test
    void anUnknownModelIsOneProblemWithTheNumberOfTheOthers() {
        var error = problem(links(difference("c", "b"), difference("b", "x"), difference("d", "c"), full("a")), 4);
        assertThat(error.fileProblems()).singleElement().satisfies(item -> {
            assertThat(item.file()).isEqualTo("1.xml");
            assertThat(item.message()).contains("does not know").contains("[x]").contains("2 files that start");
        });
        assertThat(error).hasMessageStartingWith("1 of 4 files has a problem. 1.xml: ");
    }

    // [utest->dsn~import-links~2]
    @Test
    void aCircleNamesAllItsFiles() {
        var error = problem(links(difference("a", "c"), difference("b", "a"), difference("c", "b"), difference("d", "c"), difference("e", "e")), 5);
        assertThat(error.fileProblems()).extracting(VersionException.FileProblem::file).containsExactly("0.xml", "1.xml", "2.xml", "4.xml");
        assertThat(error.fileProblems().subList(0, 3)).allSatisfy(item -> assertThat(item.message()).contains("circle: a, b, c"));
        assertThat(error.fileProblems()).filteredOn(item -> item.message().contains("Because of")).hasSize(1);
    }

    // [utest->dsn~import-links~2]
    @Test
    void aLongChainInAnySequenceIsPossible() {
        var headers = new ArrayList<Header>();
        headers.add(full("0"));
        for (int i = 1; i < 20_000; i++) {
            headers.add(difference("" + i, "" + (i - 1)));
        }
        Collections.shuffle(headers, new Random(1));
        var links = new ModelLinks(headers, id -> false);
        assertThat(links.problems()).isEmpty();
        assertThat(links.levels()).hasSize(20_000).allMatch(level -> level.size() == 1);
    }
}
