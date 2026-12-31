package io.github.arnebdt.cimnemom.powsybl;

import com.powsybl.iidm.network.Connectable;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.Terminal;
import com.powsybl.loadflow.LoadFlow;
import io.github.arnebdt.cimnemom.web.ServiceClient;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.jena.graph.Node;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFParser;
import org.apache.jena.shacl.vocabulary.SHACL;
import org.assertj.core.data.Offset;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/** Moves real substations with their new boundary points. The complete grid must stay the same for a power flow. */
class BorderMoveTest {

    private static final String SVEDALA = "http://svedala.sd/CGMES";
    private static final String BELGOVIA = "http://belgovia.bo/CGMES";
    private static final String TIME = "2022-06-16T23:30:00Z";
    private static final Pattern GRAPH = Pattern.compile("cgmes:(?:model|boundary):[^\"]+");
    /** The two halves of the line at the old border, and the busbar at its open end */
    private static final String[] OLD_LINE = {"536f4b84-db4c-4545-96e9-bb5a87f65d13", "d9622e7f-5bf0-4e7e-b766-b8596c6fe4ae", "f352fcad-0445-2666-f332-1f48a1a0afde"};
    private static final TestServices SERVICES = new TestServices();

    @BeforeAll
    static void start() {
        SERVICES.start();
    }

    @AfterAll
    static void stop() {
        SERVICES.close();
    }

    private static HttpResponse<String> json(String method, String path, String body, String... headers) throws Exception {
        var request = HttpRequest.newBuilder(URI.create(SERVICES.address() + path)).header("Content-Type", "application/json").method(method, HttpRequest.BodyPublishers.ofString(body));
        if (headers.length > 0) {
            request.headers(headers);
        }
        return new ServiceClient().send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    /** A move needs master data. The other types permit the operating data, because this test calculates in the same dataset. */
    private static String dataset() throws Exception {
        var dataset = "d" + UUID.randomUUID();
        assertThat(json("PUT", "/datasets/" + dataset + "?type=MASTER_DATA", "").statusCode()).isEqualTo(201);
        assertThat(json("PUT", "/" + dataset + "/profile-types", "{\"profiles\":{\"SSH\":\"structural\",\"SV\":\"structural\",\"TP\":\"structural\"}}").statusCode()).isEqualTo(201);
        for (var file : Map.of("common.zip", "?kind=common", "grids.zip", "").entrySet().stream().sorted(Map.Entry.comparingByKey()).toList()) {
            var response = SERVICES.send("POST", "/" + dataset + "/cimxml" + file.getValue(), Files.readAllBytes(Path.of("src/demo", file.getKey())), "application/zip");
            assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
        }
        return dataset;
    }

    private static Map<String, Set<String>> graphs(String dataset) throws Exception {
        var result = new TreeMap<String, Set<String>>();
        for (var name : GRAPH.matcher(json("GET", "/" + dataset + "/models", "").body()).results().map(item -> item.group()).collect(Collectors.toSet())) {
            var response = json("GET", "/" + dataset + "/data?graph=" + URLEncoder.encode(name, StandardCharsets.UTF_8), "", "Accept", "application/n-triples");
            assertThat(response.statusCode()).as(name + response.body()).isEqualTo(200);
            result.put(name, response.body().lines().collect(Collectors.toSet()));
        }
        return result;
    }

    /** What a user would answer: a boundary point for each line, and the usual choice for all others. */
    private static String answers(JsonNode preview, String option, String old) {
        var result = new ArrayList<String>();
        for (var question : preview.get("questions")) {
            var choices = question.get("choices").toString();
            for (var object : question.get("objects")) {
                boolean isSure = object.has("proposals") && object.get("proposals").valueStream().anyMatch(item -> item.get("isSure").asBoolean());
                // The tie flows of a point belong to the control area of their new grid.
                var answer = question.path("property").asString("").endsWith("#TieFlow.ControlArea") ? "USE\",\"use\":\"" + object.get("proposals").get(0).get("object").asString()
                        : object.has("border") || object.path("isInside").asBoolean(false) ? "MOVE" : choices.contains("BORDER") ? "BORDER" : isSure ? "USE" : choices.contains("COPY") ? "COPY"
                        : choices.contains("REMOVE") ? old : choices.contains("STAY") ? "STAY" : choices.contains("MOVE") ? "MOVE" : "OPEN";
                result.add("{\"question\":\"" + question.get("id").asString() + "\",\"object\":\"" + object.get("object").asString() + "\",\"answer\":\"" + answer + "\""
                        + (answer.equals("BORDER") ? ",\"option\":\"" + option + "\"" : "") + "}");
            }
        }
        return String.join(",", result);
    }

    private static JsonNode move(String dataset, String station, String option, String old) throws Exception {
        return move(dataset, SVEDALA, BELGOVIA, station, option, old);
    }

    private static JsonNode move(String dataset, String from, String to, String station, String option, String old) throws Exception {
        var found = SERVICES.send("GET", "/" + dataset + "/sparql?query=" + URLEncoder.encode("SELECT ?s { GRAPH ?g { ?s a <http://iec.ch/TC57/CIM100#Substation> ; <http://iec.ch/TC57/CIM100#IdentifiedObject.name> '"
                + station + "' } }", StandardCharsets.UTF_8), new byte[0], "text/plain").body();
        var id = Pattern.compile("urn:uuid:[0-9a-f-]+").matcher(found);
        assertThat(id.find()).as(found).isTrue();
        var answers = "";
        JsonNode preview = null;
        for (int i = 0; i < 6; i++) {
            var body = "{\"from\":{\"kind\":\"grid\",\"mas\":\"" + from + "\"},\"to\":{\"kind\":\"grid\",\"mas\":\"" + to + "\"},\"objects\":[{\"object\":\"" + id.group() + "\"}],\"answers\":["
                    + answers + "]}";
            var response = json("POST", "/" + dataset + "/moves/preview?scenarioTime=" + TIME, body);
            assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
            preview = JsonMapper.shared().readTree(response.body());
            var next = answers(preview, option, old);
            if (next.equals(answers)) {
                assertThat(preview.get("isPossible").asBoolean()).as(preview.get("problems") + " " + preview.get("questions").valueStream().filter(item -> !item.get("isAnswered").asBoolean()).toList()).isTrue();
                var moved = json("POST", "/" + dataset + "/moves?scenarioTime=" + TIME, body, "If-Match", "\"" + preview.get("commit").asString() + "\"");
                assertThat(moved.statusCode()).as(moved.body()).isEqualTo(201);
                return preview;
            }
            answers = next;
        }
        throw new AssertionError("The questions do not end: " + preview.get("questions"));
    }

    private static Network calculate(String dataset, List<String> authorities, String resultOf) {
        var service = new NmmNetworks(new NmmClient(new ServiceClient(), URI.create(SERVICES.address()), dataset, null, Duration.ofMinutes(1)));
        var loaded = service.load(new NmmClient.Selection(null, authorities, Instant.parse(TIME), false));
        var network = loaded.network();
        assertThat(LoadFlow.run(network).isFullyConverged()).isTrue();
        if (resultOf != null) {
            service.sendResults(loaded, resultOf, "Store the result");
        }
        return network;
    }

    /** The voltages and the powers by the identifiers of the equipment. */
    private static Map<String, Double> values(Network network) {
        var result = new TreeMap<String, Double>();
        network.getBusbarSections().forEach(item -> {
            result.put("v " + item.getId(), item.getV());
            result.put("angle " + item.getId(), item.getAngle());
        });
        for (var item : network.getIdentifiables()) {
            if (item instanceof Connectable<?> equipment) {
                int i = 1;
                for (Terminal end : equipment.getTerminals()) {
                    result.put("p" + i + " " + item.getId(), end.getP());
                    result.put("q" + i++ + " " + item.getId(), end.getQ());
                }
            }
        }
        result.values().removeIf(value -> value.isNaN());
        return result;
    }

    /** All findings of all rule sets, without the names of the blank nodes. */
    private static Set<List<String>> findings(String dataset) throws Exception {
        var started = json("POST", "/" + dataset + "/validations?rules=all&scenarioTime=" + TIME + "&mas=" + SVEDALA + "&mas=" + BELGOVIA, "");
        assertThat(started.statusCode()).as(started.body()).isEqualTo(202);
        var path = "/" + dataset + "/validations/" + JsonMapper.shared().readTree(started.body()).get("id").asString();
        for (int i = 0; i < 600; i++) {
            var status = JsonMapper.shared().readTree(json("GET", path, "").body());
            if (!status.get("status").asString().matches("QUEUED|RUNNING")) {
                assertThat(status.get("status").asString()).as(status.toString()).isIn("CONFORMS", "VIOLATIONS");
                break;
            }
            Thread.sleep(200);
        }
        var graph = RDFParser.fromString(json("GET", path + "/report", "", "Accept", "text/turtle").body(), Lang.TURTLE).toGraph();
        return graph.find(Node.ANY, SHACL.focusNode, Node.ANY).mapWith(t -> Stream.of(SHACL.focusNode, SHACL.resultPath, SHACL.value, SHACL.sourceShape, SHACL.resultMessage)
                .map(property -> graph.find(t.getSubject(), property, Node.ANY).mapWith(item -> item.getObject().isBlank() ? "" : item.getObject().toString()).toList().toString()).toList())
                // PowSyBl writes no state of the switches. The first result of Belgovia contains it, but it is out of date after each change.
                .filterDrop(item -> item.toString().contains("SvSwitch not instantiated")).toSet();
    }

    private static void putRules(String dataset) throws Exception {
        var names = new ArrayList<String>();
        try (var files = Files.list(Path.of("tests/nmm/resources/shapes/cgmes-3.0"))) {
            for (var file : Stream.concat(files.filter(file -> file.toString().endsWith(".ttl")).sorted(), Stream.of(Path.of("src/demo/rules.ttl"))).toList()) {
                names.add("rules" + names.size());
                var response = SERVICES.send("PUT", "/" + dataset + "/data?graph=cgmes:shapes:" + names.getLast(), Files.readAllBytes(file), "text/turtle");
                assertThat(response.statusCode()).as(file + response.body()).isEqualTo(201);
            }
        }
        var response = json("PUT", "/" + dataset + "/rule-sets", "{\"rules\":[{\"name\":\"all\",\"shapes\":[\"" + String.join("\",\"", names) + "\"]}]}");
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
    }

    private static String commit(String dataset) throws Exception {
        return JsonMapper.shared().readTree(json("GET", "/" + dataset + "/version/branches/main", "").body()).get("commit").asString();
    }

    /** No moved object has a link that its data cannot use, and no data uses an object that the boundary does not contain. */
    private static void assertComplete(String dataset, JsonNode preview) throws Exception {
        assertThat(preview.get("openLinks")).isEmpty();
        assertThat(preview.get("brokenLinks")).isEmpty();
        var objects = Stream.concat(preview.get("objects").valueStream().map(item -> item.get("object")), preview.get("borderPoints").valueStream()
                .flatMap(point -> Stream.concat(Stream.of(point.get("node").get("object")), point.get("created").valueStream().map(item -> item.get("object"))))).map(JsonNode::toString).toList();
        var links = JsonMapper.shared().readTree(json("POST", "/" + dataset + "/moves/links?scenarioTime=" + TIME, "{\"objects\":[" + String.join(",", objects) + "]}").body());
        assertThat(links.get("count").asInt()).as(links.toString()).isZero();
        var context = JsonMapper.shared().readTree(json("GET", "/" + dataset + "/context?scenarioTime=" + TIME, "").body());
        assertThat(context.get("missing")).isEmpty();
        assertThat(context.get("missingObjects")).as(context.get("missingObjects").toString()).isEmpty();
    }

    private static void assertClose(Map<String, Double> actual, Map<String, Double> expected, double tolerance) {
        assertThat(actual.keySet()).containsAll(expected.keySet());
        assertThat(expected).allSatisfy((name, value) -> assertThat(actual.get(name)).as(name).isCloseTo(value, Offset.offset(tolerance)));
    }

    /** The rows of a query for one graph. */
    private static List<List<String>> select(String dataset, String columns, String pattern) throws Exception {
        var query = "PREFIX cim: <http://iec.ch/TC57/CIM100#> SELECT " + columns + " { GRAPH ?g { " + pattern + " } }";
        var response = json("GET", "/" + dataset + "/sparql?query=" + URLEncoder.encode(query, StandardCharsets.UTF_8), "", "Accept", "text/csv");
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        return response.body().lines().skip(1).map(line -> List.of(line.split(","))).toList();
    }

    /** The interchange of the control area is the sum of the power at all boundary points. A point without a tie flow would not be in it. */
    private static void assertInterchange(Network network) {
        var areas = network.getAreaStream().filter(area -> area.getAreaType().equals("ControlAreaTypeKind.Interchange")).toList();
        assertThat(areas).hasSize(1);
        double sum = network.getBoundaryLineStream().mapToDouble(line -> line.getBoundary().getP()).filter(value -> !Double.isNaN(value)).sum();
        assertThat(sum).isNotZero();
        assertThat(areas.getFirst().getInterchange()).isCloseTo(sum, Offset.offset(1e-3));
    }

    /** In a grid alone, the injection at each new boundary point has the power that the complete grid has there. */
    private static int assertInjections(Network network, Map<String, Double> expected) {
        int count = 0;
        for (var line : network.getBoundaryLines()) {
            if (expected.containsKey("p2 " + line.getId())) {
                count++;
                assertThat(Stream.of("1", "2").anyMatch(end -> Math.abs(expected.get("p" + end + " " + line.getId()) + line.getP0()) < 1e-3
                        && Math.abs(expected.get("q" + end + " " + line.getId()) + line.getQ0()) < 1e-3)).as(line.getNameOrId()).isTrue();
            }
        }
        return count;
    }

    /** The new injections of the target take the power that the lines of the source bring to each point. */
    private static void assertTargetInjections(String dataset, JsonNode preview, Map<String, Double> expected) throws Exception {
        for (var point : preview.get("borderPoints")) {
            var lines = select(dataset, "?line ?number", " ?t cim:Terminal.ConnectivityNode <" + point.get("node").get("object").asString()
                    + "> ; cim:Terminal.ConductingEquipment ?line ; cim:ACDCTerminal.sequenceNumber ?number . ?line a cim:ACLineSegment");
            for (var name : List.of("p", "q")) {
                double sum = lines.stream().mapToDouble(line -> expected.get(name + line.getLast() + " " + line.getFirst().replace("urn:uuid:", ""))).sum();
                var injection = point.get("created").valueStream().filter(item -> item.get("type").asString().endsWith("#EquivalentInjection") && item.get("mas").asString().equals(BELGOVIA)).findFirst().orElseThrow();
                var value = injection.get("values").valueStream().filter(item -> item.get("property").asString().endsWith("#EquivalentInjection." + name)).findFirst().orElseThrow().get("value").asString();
                assertThat(Double.parseDouble(value)).as(name + " " + point.get("node").get("name")).isCloseTo(sum, Offset.offset(1e-3));
            }
        }
    }

    // [utest->dsn~move-border-points~2]
    // [utest->dsn~move-copies~1]
    // [utest->dsn~powsybl-queries~6]
    @Test
    void twoSubstationsWithNewBoundaryPointsGiveTheSamePowerFlow() throws Exception {
        var dataset = dataset();
        var before = graphs(dataset);
        var expected = values(calculate(dataset, List.of(), SVEDALA));
        assertThat(expected).hasSizeGreaterThan(1000);
        var commits = new ArrayList<>(List.of(commit(dataset)));
        int points = 0;
        for (var station : List.of(Map.entry("NORRÅS FT42", 10), Map.entry("NORRSELE AT241", 2))) {
            var preview = move(dataset, station.getKey(), "line", "KEEP");
            commits.add(commit(dataset));
            assertThat(preview.get("borderPoints")).hasSize(station.getValue()).allSatisfy(point -> {
                var created = point.get("created").valueStream().map(item -> item.get("type").asString().replaceFirst(".*#", "")).toList();
                assertThat(created).filteredOn(type -> !type.equals("TieFlow")).containsExactlyInAnyOrder("BoundaryPoint", "Line", "EquivalentInjection", "EquivalentInjection", "Terminal", "Terminal");
                // One or more for each side
                assertThat(created).filteredOn("TieFlow"::equals).hasSizeGreaterThan(1);
                assertThat(point.get("notes").valueStream().map(JsonNode::asString)).allMatch(note -> note.contains("net interchange"));
            });
            assertComplete(dataset, preview);
            assertTargetInjections(dataset, preview, expected);
            points += station.getValue();
            var alone = calculate(dataset, List.of(SVEDALA), null);
            assertThat(assertInjections(alone, expected)).isEqualTo(points);
            assertInterchange(alone);
            // The change removes the results of both sides. The next move needs a new one for the power of its injections.
            assertClose(values(calculate(dataset, List.of(), SVEDALA)), expected, 1e-6);
            commits.add(commit(dataset));
        }
        for (var commit : commits.reversed()) {
            var response = json("POST", "/" + dataset + "/version/revert", "{\"branch\":\"main\",\"commit\":\"" + commit + "\"}");
            assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
        }
        assertThat(graphs(dataset)).isEqualTo(before);
    }

    // [utest->dsn~move-internal-border~2]
    @Test
    void theWayBackGivesTheSamePowerFlow() throws Exception {
        var dataset = dataset();
        var expected = values(calculate(dataset, List.of(), SVEDALA));
        var injections = Set.copyOf(select(dataset, "?i ?g", "?i a cim:EquivalentInjection ; cim:EquivalentInjection.regulationCapability ?r"));
        assertThat(injections).isNotEmpty();
        assertThat(move(dataset, "NORRÅS FT42", "line", "KEEP").get("borderPoints")).hasSize(10);
        assertThat(select(dataset, "?i ?g", "?i a cim:EquivalentInjection ; cim:EquivalentInjection.regulationCapability ?r")).hasSize(injections.size() + 20);
        var back = move(dataset, BELGOVIA, SVEDALA, "NORRÅS FT42", "line", "REMOVE");
        assertThat(back.get("borderPoints")).isEmpty();
        assertComplete(dataset, back);
        // Each injection that stays would be a second time in the power flow.
        assertThat(Set.copyOf(select(dataset, "?i ?g", "?i a cim:EquivalentInjection ; cim:EquivalentInjection.regulationCapability ?r"))).isEqualTo(injections);
        assertClose(values(calculate(dataset, List.of(), null)), expected, 1e-6);
    }

    // [utest->dsn~move-internal-border~2]
    // [utest->dsn~move-border-templates~2]
    @Test
    void theRulesFindNothingNewAfterTheMove() throws Exception {
        var dataset = dataset();
        putRules(dataset);
        var expected = values(calculate(dataset, List.of(), SVEDALA));
        var before = findings(dataset);
        assertThat(before).isNotEmpty();
        for (var station : List.of("NORRSELE AT241", "NORRÅS FT42")) {
            var preview = move(dataset, station, "copy", "REMOVE");
            assertComplete(dataset, preview);
            var old = preview.get("questions").valueStream().filter(item -> item.get("kind").asString().equals("OLD_BORDER")).flatMap(item -> item.get("objects").valueStream()).toList();
            assertThat(old).hasSize(station.startsWith("NORRSELE") ? 1 : 0).allSatisfy(node -> assertThat(node.get("removes")).extracting(item -> item.get("type").asString().replaceFirst(".*#", ""))
                    .containsExactly("EquivalentInjection", "EquivalentInjection", "Terminal", "Terminal", "TieFlow", "TieFlow", "BoundaryPoint"));
            var actual = values(calculate(dataset, List.of(), SVEDALA));
            // PowSyBl calculates a line across a border as one simplified line. Now it calculates the two halves, and only this line has other values.
            actual.keySet().removeIf(name -> !expected.containsKey(name) || Stream.of(OLD_LINE).anyMatch(name::endsWith));
            var others = new TreeMap<>(expected);
            others.keySet().removeIf(name -> Stream.of(OLD_LINE).anyMatch(name::endsWith));
            assertClose(actual, others, 0.05);
            assertThat(findings(dataset)).isSubsetOf(before);
        }
    }
}
