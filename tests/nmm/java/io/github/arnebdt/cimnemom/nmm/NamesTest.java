package io.github.arnebdt.cimnemom.nmm;

import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** The names of objects in other systems, and the permissions for them. */
class NamesTest extends PermissionTestBase {

    private static final String LINE = "urn:uuid:00000000-0000-0000-0000-0000000000aa";
    private static final String LINES = "SELECT ?o ?n { GRAPH <cgmes:names:GIS:example.org_north> { ?o <http://purl.org/dc/terms/identifier> ?n } }";

    private HttpResponse<String> put(String user, String system, String branch, String names) throws Exception {
        return as(user, "PUT", path(system, branch), "Identifier,External name\n" + names, "Content-Type", "text/csv");
    }

    private String path(String system, String branch) {
        return "/" + dataset + "/names/" + system + "?branch=" + branch + "&mas=" + encode(NORTH);
    }

    private void grantGis() throws Exception {
        grant(GRANTS.replace("{\"grants\":[", """
                {"grants":[{"subject":"user:anna","mas":"http://example.org/north","profile":"GIS","operations":["CREATE","READ","UPDATE","DELETE"]},
                  {"subject":"user:reader","mas":"http://example.org/north","profile":"GIS","operations":["READ"]},"""));
    }

    // [utest->dsn~external-names-interface~2]
    @Test
    void aListIsAPartOfTheVersions() throws Exception {
        loadSecret();
        grantGis();
        assertThat(branch(BOSS, "work").statusCode()).isEqualTo(201);
        assertThat(as(ANNA, "GET", path("GIS", "work"), null).statusCode()).isEqualTo(404);
        assertThat(json(put(ANNA, "GIS", "work", LINE + ",4711\n")).get("message").asString()).isEqualTo("Load the names of GIS");
        // The same list again makes no commit. A different list replaces the first one.
        assertThat(put(ANNA, "GIS", "work", LINE + ",4711\n").statusCode()).isEqualTo(204);
        json(put(ANNA, "GIS", "work", LINE + ",4712\n"));
        assertThat(as(ANNA, "GET", path("GIS", "work"), null).body()).isEqualTo("\ufeffIdentifier,External name\r\n" + LINE + ",4712\r\n");
        // A context also shows the list, and the branch main does not contain it.
        token = ANNA;
        assertThat(query(LINES, "&branch=work&mas=" + encode(NORTH))).contains("4712").doesNotContain("4711");
        assertThat(query(LINES, "&mas=" + encode(NORTH))).doesNotContain("4712");
        assertThat(as(ANNA, "DELETE", path("GIS", "work"), null).statusCode()).isEqualTo(201);
        assertThat(as(ANNA, "DELETE", path("GIS", "work"), null).statusCode()).isEqualTo(404);
        assertProblem(as(ANNA, "PUT", path("GIS", "work"), "a,b\n", "Content-Type", "text/csv"), 400, "invalid");
        // A different authority with the same short name cannot replace the list.
        var other = path("GIS", "work").replace(encode(NORTH), encode(NORTH.replace("http:", "https:")));
        assertProblem(as(ANNA, "PUT", other, "Identifier,External name\n" + LINE + ",4713\n", "Content-Type", "text/csv"), 409, "model_conflict");
    }

    // [utest->dsn~external-names-interface~2]
    // [utest->dsn~grants~6]
    @Test
    void aSystemNeedsAPermissionLikeAProfile() throws Exception {
        loadSecret();
        grantGis();
        assertThat(branch(BOSS, "work").statusCode()).isEqualTo(201);
        json(put(ANNA, "GIS", "work", LINE + ",4711\n"));
        assertDenied(put(ANNA, "SCADA", "work", LINE + ",4711\n"));
        assertDenied(put(MANAGER, "GIS", "work", LINE + ",4712\n"));
        assertDenied(as(MANAGER, "GET", path("GIS", "work"), null));
        assertDenied(as(MANAGER, "GET", path("SCADA", "work"), null));
        assertDenied(put(READER, "GIS", "work", LINE + ",4712\n"));
        token = MANAGER;
        assertThat(query(LINES, "&branch=work")).doesNotContain("4711");
        // An entry for all profiles includes all systems.
        grant(entries(entry("role:model-manager", "*", "*", ALL, true)));
        assertThat(as(MANAGER, "GET", path("GIS", "work"), null).body()).contains("4711");
    }
}
