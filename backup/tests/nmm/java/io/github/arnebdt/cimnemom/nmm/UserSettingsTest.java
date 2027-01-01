package io.github.arnebdt.cimnemom.nmm;

import java.net.http.HttpResponse;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import static org.assertj.core.api.Assertions.assertThat;

/** The settings of each user and the defaults of the administrator. */
class UserSettingsTest extends PermissionTestBase {

    private JsonNode setting(String user, String name) throws Exception {
        return json(as(user, "GET", "/settings", null)).valueStream().filter(item -> item.get("name").asString().equals(name)).findFirst().orElseThrow();
    }

    private HttpResponse<String> set(String user, String path, String value) throws Exception {
        return as(user, "PUT", "/settings/" + path, value, "Content-Type", JSON);
    }

    // [utest->dsn~user-settings~5]
    @Test
    void eachUserHasOwnSettings() throws Exception {
        var guest = LOGIN.token("guest", List.of());
        var name = "automatic-reload";
        assertThat(set(ANNA, name, "[\"map\"]").statusCode()).isEqualTo(200);
        assertThat(set(guest, "appearance", "\"dark\"").statusCode()).isEqualTo(200);
        assertThat(setting(ANNA, name).get("value").toString()).isEqualTo("[\"map\"]");
        assertThat(setting(READER, name).get("value").toString()).isEqualTo("[]");
        assertThat(setting(guest, "appearance").get("isOwn").asBoolean()).isTrue();
        assertThat(as(null, "GET", "/settings", null).statusCode()).isEqualTo(401);
        for (var wrong : List.of("\"map\"", "[1]", "[\"<b>\"]", "{}")) {
            assertProblem(set(ANNA, name, wrong), 400, "invalid");
        }
        assertProblem(set(ANNA, "appearance", "\"pink\""), 400, "invalid");
        assertProblem(set(ANNA, "unknown", "1"), 404, "not_found");
        assertThat(set(ANNA, "names", "\"cim\"").statusCode()).isEqualTo(200);
        assertProblem(set(ANNA, "names", "\"short\""), 400, "invalid");
        assertThat(set(ANNA, "columns", "{\"http://iec.ch/TC57/CIM100#Breaker\":[\"http://iec.ch/TC57/CIM100#Switch.open\"]}").statusCode()).isEqualTo(200);
        assertThat(setting(ANNA, "columns").get("value").size()).isEqualTo(1);
        for (var wrong : List.of("[]", "{\"Breaker\":[]}", "{\"urn:a\":\"urn:b\"}", "{\"urn:a\":[1]}", "{\"urn:a\":[\"urn:<b>\"]}")) {
            assertProblem(set(ANNA, "columns", wrong), 400, "invalid");
        }
        assertThat(set(ANNA, "base-power", "2500.5").statusCode()).isEqualTo(200);
        for (var wrong : List.of("-1", "\"100\"", "1e9", "null")) {
            assertProblem(set(ANNA, "base-power", wrong), 400, "invalid");
        }
        assertThat(set(ANNA, "menu", "[\"Manage\"]").statusCode()).isEqualTo(200);
        assertThat(setting(ANNA, "menu").get("value").toString()).isEqualTo("[\"Manage\"]");
        for (var wrong : List.of("\"Manage\"", "[1]", "[\"<b>\"]", "{}")) {
            assertProblem(set(ANNA, "menu", wrong), 400, "invalid");
        }
        assertThat(as(ANNA, "DELETE", "/settings/" + name, null).statusCode()).isEqualTo(200);
        assertThat(setting(ANNA, name).get("isOwn").asBoolean()).isFalse();
    }

    // [utest->dsn~user-settings~5]
    @Test
    void anAdministratorSelectsDefaultsAndWhoCanChangeThem() throws Exception {
        var path = "appearance/default";
        var text = "{\"value\":\"light\",\"canChange\":%s}";
        try {
            assertThat(set(ANNA, "appearance", "\"dark\"").statusCode()).isEqualTo(200);
            for (var user : List.of(ANNA, BOSS, READER)) {
                assertThat(set(user, path, text.formatted(true)).statusCode()).isEqualTo(403);
            }
            // The own value of a user is more important than the default.
            assertThat(events(() -> set(ADMIN, path, text.formatted(true)))).hasSize(1).first().asString().startsWith("configuration-change success admin");
            assertThat(setting(ANNA, "appearance").get("value").asString()).isEqualTo("dark");
            assertThat(setting(READER, "appearance").get("value").asString()).isEqualTo("light");
            // Now the default applies to all users, also to the administrator.
            assertThat(set(ADMIN, path, text.formatted(false)).statusCode()).isEqualTo(200);
            assertThat(setting(ANNA, "appearance").get("value").asString()).isEqualTo("light");
            assertThat(setting(ANNA, "appearance").get("canChange").asBoolean()).isFalse();
            assertProblem(set(ANNA, "appearance", "\"dark\""), 403, "forbidden");
            assertProblem(set(ADMIN, "appearance", "\"dark\""), 403, "forbidden");
            assertProblem(set(ADMIN, path, "{\"value\":1,\"canChange\":true}"), 400, "invalid");
            // The service did not forget the own value.
            assertThat(set(ADMIN, path, text.formatted(true)).statusCode()).isEqualTo(200);
            assertThat(setting(ANNA, "appearance").get("value").asString()).isEqualTo("dark");
            assertThat(set(ANNA, "appearance", "\"system\"").statusCode()).isEqualTo(200);
        } finally {
            set(ADMIN, path, "{\"value\":\"system\",\"canChange\":true}");
        }
    }

    // [utest->dsn~user-settings~5]
    @Test
    void theSettingsOfACalculationHaveLimits() throws Exception {
        var parameter = "{\"module\":\"PowSyBl\",\"parameters\":{\"PowSyBl\":{\"%s\":\"%s\"}}}";
        for (var correct : List.of("{}", "{\"module\":\"PowSyBl\"}", parameter.formatted("n".repeat(100), "v".repeat(1000)))) {
            assertThat(set(ANNA, "calculation", correct).statusCode()).as(correct).isEqualTo(200);
            assertThat(setting(ANNA, "calculation").get("value").toString()).isEqualTo(correct);
        }
        var many = IntStream.range(0, 201).mapToObj(i -> "\"p" + i + "\":\"1\"").collect(Collectors.joining(","));
        for (var wrong : List.of("[]", "{\"other\":1}", "{\"module\":1}", "{\"module\":\"" + "m".repeat(61) + "\"}", "{\"parameters\":[]}", "{\"parameters\":{\"a\":[]}}",
                "{\"parameters\":{\"a\":{\"b\":1}}}", parameter.formatted("n".repeat(101), "v"), parameter.formatted("n", "v".repeat(1001)), "{\"parameters\":{\"a\":{" + many + "}}}")) {
            assertProblem(set(ANNA, "calculation", wrong), 400, "invalid");
        }
        // The last correct value stays.
        assertThat(setting(ANNA, "calculation").get("value").toString()).contains("v".repeat(1000));
        set(ANNA, "calculation", "{}");
    }
}
