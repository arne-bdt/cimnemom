package io.github.arnebdt.cimnemom.nmm;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Moves two substations of a public test grid to the authority of a different one, and back. It also uses this grid with an unknown boundary. */
@SpringBootTest(classes = NmmApplication.class, properties = {"spring.config.name=nmm", "nmm.schemas-directory=tests/nmm/resources/schemas/cgmes-3.0"},
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class SvedalaMoveTest extends GridTestBase {

    private static final String SVEDALA = "http://svedala.sd/CGMES";
    private static final String BELGOVIA = "http://belgovia.bo/CGMES";
    private static final Pattern GRAPH = Pattern.compile("cgmes:(?:model|boundary|common):[^:\"#]+:[^\"#]+");
    private static final String TIME = "?scenarioTime=2022-06-16T23:30:00Z";

    @DynamicPropertySource
    static void largeImport(DynamicPropertyRegistry registry) {
        set("nmm.max-import-size", () -> "60MB");
    }

    @Override
    String type() {
        return "MASTER_DATA";
    }

    @BeforeEach
    void loadGrids() throws Exception {
        permitInMasterData("SSH", "SV", "TP");
        assertThat(load(Files.readAllBytes(Path.of("src/demo/common.zip")), "application/zip", "kind=common").statusCode()).isEqualTo(201);
        var response = load(Files.readAllBytes(Path.of("src/demo/grids.zip")), "application/zip");
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
    }

    /** All statements of each graph with grid data. */
    private Map<String, Set<String>> graphs() throws Exception {
        var result = new TreeMap<String, Set<String>>();
        // The results are out of date after a move. Only their full names select them.
        var names = GRAPH.matcher(send("GET", "/" + dataset + "/models", null).body()).results().map(MatchResult::group).collect(Collectors.toCollection(TreeSet::new));
        assertThat(names).hasSizeGreaterThan(8);
        for (var name : names) {
            var response = send("GET", "/" + dataset + "/data?graph=" + encode(name), null, "Accept", "application/n-triples");
            assertThat(response.statusCode()).as(name + " " + response.body()).isEqualTo(200);
            result.put(name, response.body().lines().collect(Collectors.toSet()));
        }
        return result;
    }

    private static int count(Map<String, Set<String>> graphs) {
        return graphs.values().stream().mapToInt(Set::size).sum();
    }

    private static Set<String> union(Map<String, Set<String>> graphs) {
        return graphs.values().stream().flatMap(Set::stream).collect(Collectors.toSet());
    }

    private static Set<String> difference(Set<String> one, Set<String> other) {
        var result = new TreeSet<>(one);
        result.removeAll(other);
        return result;
    }

    private static String request(String from, String to, String objects, String answers) {
        return "{\"from\":{\"kind\":\"grid\",\"mas\":\"" + from + "\"},\"to\":{\"kind\":\"grid\",\"mas\":\"" + to + "\"},\"objects\":[" + objects + "],\"answers\":[" + answers + "]}";
    }

    private JsonNode preview(String body) throws Exception {
        var response = send("POST", "/" + dataset + "/moves/preview" + TIME, body, "Content-Type", "application/json");
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        return JsonMapper.shared().readTree(response.body());
    }

    private HttpResponse<String> move(JsonNode preview, String body) throws Exception {
        assertThat(preview.get("problems")).as(preview.get("problems").toString()).isEmpty();
        assertThat(preview.get("isPossible").asBoolean()).isTrue();
        var response = send("POST", "/" + dataset + "/moves" + TIME, body, "Content-Type", "application/json", "If-Match", "\"" + preview.get("commit").asString() + "\"");
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
        return response;
    }

    private static String open(JsonNode preview) {
        return preview.get("questions").valueStream().map(item -> "{\"question\":\"" + item.get("id").asString() + "\",\"answer\":\""
                + (item.get("choices").toString().contains("OPEN") ? "OPEN" : "STAY") + "\"}").collect(Collectors.joining(","));
    }

    private String substation(String name) throws Exception {
        return query("SELECT ?s { GRAPH ?g { ?s a <http://iec.ch/TC57/CIM100#Substation> ; <http://iec.ch/TC57/CIM100#IdentifiedObject.name> '" + name + "' } }", "").lines().skip(1).findFirst().orElseThrow();
    }

    private static int amount(JsonNode preview, String profile, String member) {
        return preview.get("statements").valueStream().filter(item -> item.get("profile").asString().equals(profile)).mapToInt(item -> item.get(member).asInt()).sum();
    }

    // [utest->dsn~move-content~2]
    // [utest->dsn~move-commit~4]
    // [utest->dsn~move-links~5]
    // [utest->dsn~move-old-border~2]
    @ParameterizedTest
    @CsvSource({"NORRSELE AT241,140,818,1", "NORRÅS FT42,469,2789,1"})
    void aSubstationGoesToTheOtherAuthorityAndComesBack(String name, int objects, int statements, int lines) throws Exception {
        var before = graphs();
        var all = union(before);
        var substation = "{\"object\":\"" + substation(name) + "\"}";
        var first = preview(request(SVEDALA, BELGOVIA, substation, ""));
        assertThat(amount(first, "EQ", "objects")).isEqualTo(objects);
        assertThat(amount(first, "EQ", "statements")).isEqualTo(statements);
        assertThat(first.get("brokenLinks")).isEmpty();
        // A line to a present border is an own proposal, together with its injection there. The second one goes to a third grid.
        var borders = first.get("questions").valueStream().flatMap(question -> question.get("objects").valueStream()).filter(object -> object.has("border")).toList();
        assertThat(borders).hasSize(lines).allMatch(object -> object.get("type").asString().endsWith("#ACLineSegment")
                && object.get("border").get("with").get(0).get("type").asString().endsWith("#EquivalentInjection"));
        var there = request(SVEDALA, BELGOVIA, substation, open(first));
        move(preview(there), there);
        var moved = graphs();
        // No statement is absent, and none is in two authorities.
        assertThat(difference(all, union(moved))).isEmpty();
        assertThat(difference(union(moved), all)).isEmpty();
        assertThat(count(moved)).isEqualTo(count(before));
        assertThat(moved).isNotEqualTo(before);

        var back = request(BELGOVIA, SVEDALA, substation, "");
        back = request(BELGOVIA, SVEDALA, substation, open(preview(back)));
        var second = preview(back);
        assertThat(second.get("objects")).hasSameSizeAs(first.get("objects"));
        move(second, back);
        var end = graphs();
        end.values().removeIf(Set::isEmpty);
        assertThat(end).isEqualTo(before);
    }

    // [utest->dsn~move-content~2]
    @Test
    void noObjectBelongsToTwoSubstations() throws Exception {
        var found = new ArrayList<String>();
        var stations = query("SELECT ?s { GRAPH ?g { ?s a <http://iec.ch/TC57/CIM100#Substation> } }", "&mas=" + encode(SVEDALA)).lines().skip(1).toList();
        assertThat(stations).hasSize(56);
        for (var station : stations) {
            preview(request(SVEDALA, BELGOVIA, "{\"object\":\"" + station + "\"}", "")).get("objects").valueStream().filter(item -> item.get("profiles").toString().equals("[\"EQ\"]"))
                    .forEach(item -> found.add(item.get("object").asString()));
        }
        // The concept contains the same number from a list that people made.
        assertThat(found).hasSize(7241);
        assertThat(new HashSet<>(found)).hasSize(7241);
        assertThat(List.of(stations.getFirst())).allMatch(found::contains);
    }

    /** The header of a real grid names a boundary that nobody imported. All its links to the known data must stay without a message. */
    // [utest->dsn~missing-shared-objects~2]
    @Test
    void onlyTheObjectThatNoBoundaryContainsIsMissing() throws Exception {
        String equipment;
        try (var files = FileSystems.newFileSystem(Path.of("src/demo/grids.zip"))) {
            equipment = Files.readString(files.getPath("/20220615T2230Z__Svedala_EQ_1.xml"));
        }
        var unknown = "urn:uuid:00000000-0000-4000-8000-000000000001";
        var lost = "urn:uuid:00000000-0000-4000-8000-000000000002";
        var changed = equipment.replace("urn:uuid:bea45848-a05d-496b-9ab2-f42c6714183e", "urn:uuid:00000000-0000-4000-8000-000000000003").replace("Model.version>1<", "Model.version>2<")
                .replace("urn:uuid:329b3bf7-7c62-4cc0-8e05-c91eb571d1b5", unknown);
        assertThat(load(changed.getBytes(StandardCharsets.UTF_8), "application/rdf+xml").statusCode()).isEqualTo(201);
        var context = JsonMapper.shared().readTree(send("GET", "/" + dataset + "/context" + TIME, null).body());
        assertThat(context.get("missing")).as(context.toString()).isEmpty();
        assertThat(context.get("notes").findValuesAsString("named")).contains(unknown);
        assertThat(context.get("missingObjects")).as(context.get("missingObjects").toString()).isEmpty();
        var line = "PREFIX cim: <http://iec.ch/TC57/CIM100#> INSERT DATA { GRAPH <cgmes:model:EQ:svedala.sd_CGMES> { <urn:uuid:00000000-0000-4000-8000-000000000004> a cim:Terminal ; cim:Terminal.ConnectivityNode <" + lost + "> } }";
        assertThat(send("POST", "/" + dataset + "/update", line, "Content-Type", "application/sparql-update").statusCode()).isEqualTo(201);
        context = JsonMapper.shared().readTree(send("GET", "/" + dataset + "/context" + TIME, null).body());
        assertThat(context.get("missingObjects").findValuesAsString("object")).containsOnly(lost);
    }
}
