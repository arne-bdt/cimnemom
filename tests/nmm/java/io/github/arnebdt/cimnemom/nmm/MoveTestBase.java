package io.github.arnebdt.cimnemom.nmm;

import static io.github.arnebdt.cimnemom.nmm.MoveTestGrid.BORDER;
import static io.github.arnebdt.cimnemom.nmm.MoveTestGrid.COMMON;
import static io.github.arnebdt.cimnemom.nmm.MoveTestGrid.uuid;
import static io.github.arnebdt.cimnemom.nmm.MoveTestGrid.iri;
import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.boot.test.context.SpringBootTest;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** The requests for moves, with the grids of {@link MoveTestGrid}. */
@SpringBootTest(classes = NmmApplication.class, properties = {"spring.config.name=nmm", "nmm.schemas-directory=tests/nmm/resources/schemas/cgmes-3.0", "nmm.moves.max-objects=60",
        "nmm.moves.max-statements=5000", "nmm.moves.max-users=20"}, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
abstract class MoveTestBase extends GridTestBase {

    static final String JSON = "application/json";
    static final List<String> SUBSTATION = List.of("s1", "v1", "n1", "b1", "b1-t", "b1-set", "b1-limit", "load", "load-t", "tr", "tr-t", "tr-end", "tap", "table", "point");
    static final List<String> HALF = List.of("half", "half-1", "half-2", "l2", "injection", "injection-t");
    static final Map<String, String> NAMES = new LinkedHashMap<>();
    static final String EQ_NORTH = "cgmes:model:EQ:example.org_north";
    static final String EQ_SOUTH = EQ_NORTH.replace("north", "south");

    static {
        Stream.of("country region s1 s2 v1 v2 n1 n2 b1 b1-t b2 b2-t patl b1-set b2-set b1-limit b2-limit area sub-area group load load-t tr tr-t tr-end tap table point machine machine-t control "
                + "unit l1 line line-1 line-2 half half-1 half-2 l2 injection injection-t south-region south-country south-group south-long south-patl south-half south-half-t border-line border-node "
                + "border-line-2 base diagram drawing drawing-point other-drawing system place place-point other-place south-system").flatMap(text -> Stream.of(text.split(" "))).forEach(name -> NAMES.put(iri(name), name));
    }

    @Override
    String type() {
        return "MASTER_DATA";
    }

    @BeforeEach
    void permitOperatingData() throws Exception {
        permitInMasterData("SSH", "SV", "TP");
    }

    static String place(String kind, String mas) {
        return "{\"kind\":\"" + kind + "\",\"mas\":\"" + mas + "\"}";
    }

    static final String FROM_NORTH = place("grid", NORTH);
    static final String TO_SOUTH = place("grid", SOUTH);

    static String request(String from, String to, String objects, String more) {
        return "{\"from\":" + from + ",\"to\":" + to + ",\"objects\":[" + objects + "]" + more + "}";
    }

    static String selected(String... names) {
        return Arrays.stream(names).map(name -> "{\"object\":\"" + iri(name) + "\"}").collect(Collectors.joining(","));
    }

    static String only(String name) {
        return "{\"object\":\"" + iri(name) + "\",\"parts\":false}";
    }

    /** @param answers "KIND Class.property answer [object [replacement]]" */
    static String answers(JsonNode preview, String... answers) {
        return ",\"answers\":[" + Arrays.stream(answers).map(text -> {
            var parts = text.split(" ");
            var id = question(preview, parts[0], parts[1]).get("id").asString();
            return "{\"question\":\"" + id + "\",\"answer\":\"" + parts[2] + "\"" + (parts.length > 3 ? ",\"object\":\"" + iri(parts[3]) + "\"" : "")
                    + (parts.length > 4 ? ",\"use\":\"" + iri(parts[4]) + "\"" : "") + "}";
        }).collect(Collectors.joining(",")) + "]";
    }

    /** @param name the end of the property, or of the type if the question has no property */
    static JsonNode question(JsonNode preview, String kind, String name) {
        return preview.get("questions").valueStream().filter(item -> item.get("kind").asString().equals(kind)
                && (item.has("property") ? item.get("property") : item.get("type")).asString().endsWith("#" + name)).findFirst()
                .orElseThrow(() -> new AssertionError(kind + " " + name + " in " + kinds(preview)));
    }

    /** The questions, for example "TO_STAYING ConformLoad.LoadGroup: group". */
    static List<String> kinds(JsonNode preview) {
        return preview.get("questions").valueStream().map(item -> item.get("kind").asString() + " " + (item.has("property") ? item.get("property") : item.get("type")).asString().replaceFirst(".*#", "")
                + ": " + names(item.get("objects"), "object").stream().sorted().collect(Collectors.joining(" "))).sorted().toList();
    }

    static List<String> names(JsonNode items, String member) {
        return items.valueStream().map(item -> item.get(member).asString()).map(name -> NAMES.getOrDefault(name, name)).toList();
    }

    HttpResponse<String> post(String path, String body, String... headers) throws Exception {
        return send("POST", "/" + dataset + path, body, Stream.concat(Stream.of("Content-Type", JSON), Stream.of(headers)).toArray(String[]::new));
    }

    JsonNode preview(String body) throws Exception {
        return preview(body, "");
    }

    JsonNode preview(String body, String parameters) throws Exception {
        var response = post("/moves/preview" + parameters, body);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        var preview = JsonMapper.shared().readTree(response.body());
        assertThat(response.headers().firstValue("ETag")).contains("\"" + preview.get("commit").asString() + "\"");
        return preview;
    }

    HttpResponse<String> move(JsonNode preview, String body) throws Exception {
        return post("/moves", body, "If-Match", "\"" + preview.get("commit").asString() + "\"");
    }

    JsonNode moved(String body) throws Exception {
        var preview = preview(body);
        assertThat(preview.get("isPossible").asBoolean()).as(preview.toString()).isTrue();
        var response = move(preview, body);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
        return JsonMapper.shared().readTree(response.body());
    }

    void loadAll(String... more) throws Exception {
        loadAll(MoveTestGrid.north(), MoveTestGrid.south(), more);
    }

    void loadAll(String north, String south, String[] more) throws Exception {
        var border = MoveTestGrid.model("EquipmentBoundary", BORDER, T1, MoveTestGrid.border());
        var common = MoveTestGrid.model("CoreEquipment", COMMON, T1, MoveTestGrid.common());
        var response = load(zip(common), "application/zip", "kind=common");
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
        load(Stream.concat(Stream.of(border, eq(NORTH, T1, north), eq(SOUTH, T1, south),
                MoveTestGrid.model("SteadyStateHypothesis", NORTH, T1, MoveTestGrid.operation(), uuid("CoreEquipment" + NORTH + T1))), Stream.of(more)).toArray(String[]::new));
    }

    static String eq(String authority, String time, String objects) {
        return MoveTestGrid.model("CoreEquipment", authority, time, objects, uuid("EquipmentBoundary" + BORDER + T1), uuid("CoreEquipment" + COMMON + T1));
    }

    /** All statements of the grids, without the names of the graphs. */
    String statements(String filter) throws Exception {
        return query("SELECT ?s ?p ?o { GRAPH ?g { ?s ?p ?o } FILTER(STRSTARTS(STR(?g), 'cgmes:" + filter + "')) } ORDER BY ?s ?p ?o", "");
    }

    Set<String> objectsIn(String graph) throws Exception {
        return Arrays.stream(query("SELECT DISTINCT ?s { GRAPH <" + graph + "> { ?s a ?t } }", "").split("\n")).skip(1).map(name -> NAMES.getOrDefault(name, name)).collect(Collectors.toCollection(TreeSet::new));
    }

    void change(String text) throws Exception {
        var response = send("POST", "/" + dataset + "/update", "PREFIX cim: <http://iec.ch/TC57/CIM100#> " + text, "Content-Type", "application/sparql-update");
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
    }

    /** A move of the first substation. All links across the border stay open. */
    String open(String from, String to) throws Exception {
        return open(from, to, "");
    }

    String open(String from, String to, String parameters) throws Exception {
        var plain = request(from, to, selected("s1"), "");
        var answers = preview(plain, parameters).get("questions").valueStream().map(item -> "{\"question\":\"" + item.get("id").asString() + "\",\"answer\":\"OPEN\"}").collect(Collectors.joining(","));
        return request(from, to, selected("s1"), ",\"answers\":[" + answers + "]");
    }
}
