package io.github.arnebdt.cimnemom.core.server;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.zaxxer.hikari.HikariDataSource;
import io.github.arnebdt.cimnemom.core.api.GridRef;
import io.github.arnebdt.cimnemom.core.api.NewStudy;
import io.github.arnebdt.cimnemom.core.api.Part;
import io.github.arnebdt.cimnemom.core.api.Period;
import io.github.arnebdt.cimnemom.core.grid.GridSystem;
import io.github.arnebdt.cimnemom.core.grid.Problem;
import io.github.arnebdt.cimnemom.core.grid.Settings;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Set;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.sparql.graph.GraphFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The filter for permissions, before the login of part B sets real permissions. For Ben, the part "SECRET" does not exist. */
class HiddenPartTest {

    private static final Part OPEN = new Part("a", "EQ");
    private static final Part SECRET = new Part("a", "SECRET");
    private static final Period DAY = new Period(Instant.parse("2031-05-01T00:00:00Z"), Instant.parse("2031-05-02T00:00:00Z"));

    private static Graph graph(String value) {
        var graph = GraphFactory.createDefaultGraph();
        graph.add(NodeFactory.createURI("urn:x"), NodeFactory.createURI("urn:name"), NodeFactory.createLiteralString(value));
        return graph;
    }

    @Test
    void hiddenDataIsTheSameAsAbsentData(@TempDir Path folder) throws Exception {
        try (var database = new HikariDataSource()) {
            database.setJdbcUrl(TestServer.newDatabase());
            database.setUsername("test");
            database.setPassword("test");
            try (var system = new GridSystem(database, folder, new Settings(2, 1000, Duration.ofHours(1), Duration.ofSeconds(10), 10),
                    (who, right, part) -> !who.equals("Ben") || !part.equals(SECRET))) {
                var ada = system.grids("Ada");
                var ben = system.grids("Ben");
                var start = ada.change(new NewStudy("Week 18", DAY, ZoneId.of("UTC"), null));
                start.replace(OPEN, DAY, graph("one"), Set.of());
                start.replace(SECRET, DAY, graph("secret"), Set.of());
                start.save("The secret", null);
                var ref = start.study().ref();
                var hidden = ada.change(ref);
                hidden.replace(SECRET, DAY, graph("new secret"), Set.of());
                var change = hidden.save("Only the secret", null);

                var seen = ben.open(ref);
                assertThat(seen.entries()).extracting(entry -> entry.part()).containsExactly(OPEN);
                assertThat(seen.history()).hasSize(1).allSatisfy(line -> {
                    assertThat(line.text()).isEmpty();
                    assertThat(line.parts()).containsExactly(OPEN);
                });
                assertThat(ben.open(seen.ref()).entries()).isEqualTo(seen.entries());
                assertThatThrownBy(() -> ben.open(new GridRef("earlier:" + change.id()))).isInstanceOf(NoSuchElementException.class);
                assertThatThrownBy(() -> ben.change(ref).undo(change.id())).isInstanceOf(NoSuchElementException.class);
                assertThat(seen.lastChange(NodeFactory.createURI("urn:x"), NodeFactory.createURI("urn:name"))).isEmpty();

                // Ben cannot write into the hidden part, and his own save keeps it.
                var forbidden = ben.change(ref);
                forbidden.replace(SECRET, DAY, graph("mine"), Set.of());
                forbidden.replace(OPEN, DAY, graph("two"), Set.of());
                assertThat(forbidden.preview().changes()).extracting(line -> line.part()).containsExactly(OPEN);
                assertThatThrownBy(() -> forbidden.save("x", null)).isInstanceOfSatisfying(Problem.class, e -> assertThat(e.code()).isEqualTo("not-permitted"));
                var correct = ben.change(ref);
                correct.replace(OPEN, DAY, graph("two"), Set.of());
                correct.save("Two", null);
                var all = ada.open(ref);
                assertThat(all.entries()).extracting(entry -> entry.part()).containsExactlyInAnyOrder(OPEN, SECRET);
                assertThat(List.of("two", "new secret")).allSatisfy(text -> assertThat(all.data().contains(null, null, null, NodeFactory.createLiteralString(text))).isTrue());
            }
        }
    }
}
