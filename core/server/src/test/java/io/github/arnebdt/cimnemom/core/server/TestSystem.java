package io.github.arnebdt.cimnemom.core.server;

import com.zaxxer.hikari.HikariDataSource;
import io.github.arnebdt.cimnemom.core.api.GridRef;
import io.github.arnebdt.cimnemom.core.api.Part;
import io.github.arnebdt.cimnemom.core.grid.GridDraft;
import io.github.arnebdt.cimnemom.core.grid.GridSystem;
import io.github.arnebdt.cimnemom.core.grid.NewStudy;
import io.github.arnebdt.cimnemom.core.grid.Period;
import io.github.arnebdt.cimnemom.core.grid.Permissions;
import io.github.arnebdt.cimnemom.core.grid.Settings;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.sparql.graph.GraphFactory;

/** The grids without HTTP and without components, for the tests that need more than the addresses give. */
record TestSystem(HikariDataSource database, GridSystem system) implements AutoCloseable {

    static final Part PART = new Part("a", "EQ");
    static final Period DAY = new Period(Instant.parse("2031-05-01T00:00:00Z"), Instant.parse("2031-05-02T00:00:00Z"));
    static final Node OBJECT = NodeFactory.createURI("urn:x");
    static final Node NAME = NodeFactory.createURI("urn:name");

    static TestSystem start(Path folder, Duration life, Duration checkTime, Permissions permissions) {
        var database = new HikariDataSource();
        database.setJdbcUrl(TestServer.newDatabase());
        database.setUsername("test");
        database.setPassword("test");
        return new TestSystem(database, new GridSystem(database, folder, new Settings(4, 1000, life, checkTime, 10), permissions));
    }

    static TestSystem start(Path folder) {
        return start(folder, Duration.ofHours(1), Duration.ofSeconds(1), (who, right, part) -> true);
    }

    /** One object with one value. */
    static Graph graph(String value) {
        var graph = GraphFactory.createDefaultGraph();
        graph.add(OBJECT, NAME, node(value));
        return graph;
    }

    static Node node(String value) {
        return NodeFactory.createLiteralString(value);
    }

    static Period hours(int from, int until) {
        return new Period(DAY.from().plus(Duration.ofHours(from)), DAY.from().plus(Duration.ofHours(until)));
    }

    GridDraft newStudy(String who) {
        return system.grids(who).newChange(new NewStudy("Week 18", DAY, ZoneId.of("UTC")), UUID.randomUUID());
    }

    /** A saved study of Ada with the value "one". */
    GridRef study() throws Exception {
        var draft = newStudy("Ada");
        draft.replace(PART, DAY, graph("one"));
        draft.save("Start", null);
        return draft.study().ref();
    }

    List<String> values(GridRef ref, int hour) {
        return system.grids("Ada").open(ref).at(hours(hour, hour + 1).from()).data().stream(Node.ANY, OBJECT, NAME, Node.ANY).map(quad -> quad.getObject().getLiteralLexicalForm()).sorted().toList();
    }

    @Override
    public void close() {
        system.close();
        database.close();
    }
}
