package io.github.arnebdt.cimnemom.nmm;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.GZIPInputStream;
import java.util.zip.ZipInputStream;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/** Small models for tests. They have the same structure as the public test grids of ENTSO-E. */
abstract class GridTestBase extends ServerTestBase {

    static final String NORTH = "http://example.org/north";
    static final String SOUTH = "http://example.org/south";
    static final String T1 = "2026-01-01T00:30:00Z";
    static final String T2 = "2026-01-01T01:30:00Z";
    static final String NAME = "SELECT ?n { GRAPH <cgmes:model:%s> { ?s <http://iec.ch/TC57/CIM100#IdentifiedObject.name> ?n } } ORDER BY ?n";

    static final String EQ = id('e');
    static final String SSH1 = id('1');
    static final String SSH2 = id('2');
    static final String TP = id('3');
    static final String SV = id('4');

    static String id(char c) {
        return "cccccccc-cccc-4ccc-8ccc-cccccccccccc".replace('c', c);
    }

    /** One full model whose only object has the name of the test. */
    static String model(String id, String profile, String authority, String time, int version, String name, String... needs) {
        var header = new StringBuilder("<md:Model.scenarioTime>" + time + "</md:Model.scenarioTime><md:Model.version>" + version + "</md:Model.version>");
        for (var other : needs) {
            header.append("<md:Model.DependentOn rdf:resource=\"urn:uuid:").append(other).append("\"/>");
        }
        return CimXmlTest.full(id, name, false).replace("http://example.org/TestEquipment/1.0", "http://iec.ch/TC57/ns/CIM/" + profile + "-EU/3.0")
                .replace(NORTH, authority).replace("</md:FullModel>", header + "</md:FullModel>");
    }

    /** All files of an answer as one text. */
    static String textOf(byte[] body) throws IOException {
        if (body[0] == 0x1f) {
            return new String(new GZIPInputStream(new ByteArrayInputStream(body)).readAllBytes(), StandardCharsets.UTF_8);
        }
        if (body[0] != 'P') {
            return new String(body, StandardCharsets.UTF_8);
        }
        var text = new StringBuilder();
        try (var zip = new ZipInputStream(new ByteArrayInputStream(body))) {
            for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                text.append(entry.getName()).append(new String(zip.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
        return text.toString();
    }

    HttpResponse<String> load(String... documents) throws Exception {
        var response = load(zip(documents), "application/zip");
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
        return response;
    }

    void loadNorth() throws Exception {
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "eq", id('b')), model(id('b'), "EquipmentBoundary", "http://example.org/border", T1, 1, "border"),
                model(SSH1, "SteadyStateHypothesis", NORTH, T1, 1, "ssh 1", EQ), model(TP, "Topology", NORTH, T1, 1, "tp", SSH1),
                model(SV, "StateVariables", NORTH, T1, 1, "sv", TP, SSH1));
    }

    HttpResponse<String> loadSecondSsh() throws Exception {
        return load(model(SSH2, "SteadyStateHypothesis", NORTH, T1, 2, "ssh 2", EQ));
    }

    JsonNode context(String parameters) throws Exception {
        var response = send("GET", "/" + dataset + "/context?" + parameters, null);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        return JsonMapper.shared().readTree(response.body());
    }

    /** The profile and the version of each entry, for example "SSH 2". */
    static List<String> versions(JsonNode items) {
        var result = new ArrayList<String>();
        items.forEach(item -> result.add(item.get("profile").asString() + " " + item.get("version").asString("-")));
        return result.stream().sorted().toList();
    }

    HttpResponse<String> select(String profile, String parameters) throws Exception {
        return send("GET", "/" + dataset + "/sparql?query=" + encode(NAME.formatted(profile)) + parameters, null, "Accept", "text/csv");
    }

    static String mas(String authority) {
        return "&mas=" + encode(authority);
    }
}
