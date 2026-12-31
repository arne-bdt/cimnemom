package io.github.arnebdt.cimnemom.nmm;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

/** The errors for master data name no data that the user cannot read. */
@TestPropertySource(properties = "nmm.master-data-type=true")
class MasterDataPermissionTest extends PermissionTestBase {

    // [utest->dsn~master-data-rule~1]
    @Test
    void anErrorNamesNoUnreadableData() throws Exception {
        dataset = "d" + UUID.randomUUID();
        assertThat(as(ADMIN, "PUT", "/datasets/" + dataset + "?type=MASTER_DATA", null).statusCode()).isEqualTo(201);
        assertThat(as(ADMIN, "PUT", "/" + dataset + "/profile-types", "{\"profiles\":{\"EQ\":\"structural\",\"SSH\":\"structural\"}}", "Content-Type", JSON).statusCode()).isEqualTo(201);
        token = BOSS;
        load(model(SSH1, "SteadyStateHypothesis", NORTH, T1, 1, "ssh"));
        var graph = "/" + dataset + "/data?graph=" + encode("cgmes:profile-types");
        var types = as(ADMIN, "GET", graph, null, "Accept", TURTLE).body();
        assertThat(types).contains("\"structural\"");
        for (var text : new String[] {"\"schedule\"", null}) {
            var wrong = text == null ? as(ADMIN, "DELETE", graph, null) : as(ADMIN, "PUT", graph, types.replace("\"structural\"", text), "Content-Type", TURTLE);
            assertProblem(wrong, 400, "wrong_type");
            assertThat(wrong.body()).doesNotContain("SSH", "north", "schedule");
        }
        // Another user with a permission for the data gets the name.
        grant(GRANTS.replace("{\"grants\":[", "{\"grants\":[{\"subject\":\"user:admin\",\"mas\":\"*\",\"profile\":\"SSH\",\"operations\":[\"READ\"]},"));
        var visible = as(ADMIN, "PUT", graph, types.replace("\"structural\"", "\"schedule\""), "Content-Type", TURTLE);
        assertProblem(visible, 400, "wrong_type");
        assertThat(visible.body()).contains("cgmes:model:SSH:example.org_north");
    }
}
