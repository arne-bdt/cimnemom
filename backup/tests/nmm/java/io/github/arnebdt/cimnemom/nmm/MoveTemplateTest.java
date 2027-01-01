package io.github.arnebdt.cimnemom.nmm;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** Errors in the templates of an operator that only a move can find. */
class MoveTemplateTest extends MoveTestBase {

    private static final String NODE = "Terminal.ConnectivityNode";
    @TempDir
    private static Path directory;

    @DynamicPropertySource
    static void templates(DynamicPropertyRegistry registry) throws Exception {
        // The name of a graph must be correct, but this boundary has no data of the profile XY.
        Files.writeString(directory.resolve("own.make.ru"), """
                # @title Own template
                # @link cim:Terminal.ConnectivityNode
                # @option good "Good"
                # @option lost "Lost"
                # @option double "Double"
                PREFIX cim: <CIM_NAMESPACE>
                INSERT { GRAPH ?boundary_EQ { ?node ?p ?o } } WHERE { FILTER(?option != "lost") GRAPH ?from_EQ { ?node ?p ?o } } ;
                INSERT { GRAPH ?boundary_XY { ?node ?p ?o } } WHERE { FILTER(?option = "lost") GRAPH ?from_EQ { ?node ?p ?o } } ;
                INSERT { GRAPH ?boundary_EQ { ?node cim:IdentifiedObject.name "second name" } } WHERE { FILTER(?option = "double") } ;
                DELETE WHERE { GRAPH ?from_EQ { ?node ?p ?o } }
                """);
        registry.add("nmm.moves.templates-directory", directory::toString);
    }

    // [utest->dsn~move-border-templates~2]
    @Test
    void anIncorrectResultStopsTheMove() throws Exception {
        loadAll();
        var body = request(FROM_NORTH, TO_SOUTH, selected("s1"), "");
        var answers = answers(preview(body), "FROM_STAYING RegulatingControl.Terminal OPEN", "TO_STAYING ConformLoad.LoadGroup OPEN", "TO_STAYING OperationalLimit.OperationalLimitType COPY",
                "TO_STAYING Substation.Region OPEN", "FROM_STAYING " + NODE + " OPEN half", "FROM_STAYING " + NODE + " BORDER line");
        for (var option : new String[] {"good", "lost", "double"}) {
            var preview = preview(request(FROM_NORTH, TO_SOUTH, selected("s1"), answers.replace("\"answer\":\"BORDER\"", "\"answer\":\"BORDER\",\"option\":\"" + option + "\"")));
            assertThat(preview.get("isPossible").asBoolean()).as(option + preview.get("problems")).isEqualTo(option.equals("good"));
            var problems = preview.get("problems").valueStream().map(problem -> problem.get("kind").asString() + problem.get("names")).toList();
            assertThat(problems).as(option).isEqualTo(option.equals("good") ? List.of() : List.of("TEMPLATE[\"Own template\"]"));
        }
    }
}
