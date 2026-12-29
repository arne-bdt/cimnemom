package io.github.arnebdt.cimnemom.nmm;

import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.ContextConfiguration;

import static org.assertj.core.api.Assertions.assertThat;

/** What different users see of an import in the background. */
@ContextConfiguration(initializers = HeldStore.class)
class BackgroundPermissionTest extends PermissionTestBase {

    @AfterEach
    void end() {
        HeldStore.open(dataset);
    }

    // [utest->dsn~saving-state~1]
    // [utest->dsn~import-saving~1]
    @Test
    void onlyTheAuthorGetsTheProblem() throws Exception {
        HeldStore.hold(dataset);
        token = BOSS;
        var response = load(zip(model(EQ, "CoreEquipment", NORTH, T1, 1, "eq"), model(SSH1, "SteadyStateHypothesis", NORTH, T1, 1, "top secret", EQ)), "application/zip", "save=background");
        assertThat(response.statusCode()).as(response.body()).isEqualTo(202);
        var path = "/" + dataset + "/version/commits/" + id(response) + "/saving?wait=";
        var log = "/" + dataset + "/cimxml/log";
        assertThat(json(as(READER, "GET", path + 0, null)).toString()).isEqualTo("{\"commit\":\"" + id(response) + "\",\"state\":\"SAVING\"}");
        // The reader has no permission for SSH, thus not for this import.
        assertThat(json(as(READER, "GET", log, null))).isEmpty();
        assertThat(json(as(BOSS, "GET", log, null)).findValuesAsString("result")).containsExactly("SAVING");
        HeldStore.fail(dataset);
        assertThat(json(as(READER, "GET", path + 20, null)).toString()).isEqualTo("{\"commit\":\"" + id(response) + "\",\"state\":\"FAILED\"}");
        assertThat(json(as(BOSS, "GET", path + 20, null)).get("problem").asString()).contains("EQ, SSH", NORTH);
        assertThat(json(as(READER, "GET", log, null))).isEmpty();
        assertThat(json(as(BOSS, "GET", log, null)).findValuesAsString("result")).containsExactly("FAILED");
        var stranger = LOGIN.token("nobody", List.of());
        assertThat(as(stranger, "GET", path + 0, null, HttpHeaders.ACCEPT, JSON).statusCode()).isBetween(400, 499);
        assertDenied(as(READER, "POST", "/" + dataset + "/cimxml?save=background", "x", "Content-Type", "application/zip"));
    }
}
