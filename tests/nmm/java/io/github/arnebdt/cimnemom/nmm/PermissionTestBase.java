package io.github.arnebdt.cimnemom.nmm;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.github.arnebdt.cimnemom.web.SecurityLog;
import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.slf4j.LoggerFactory;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/** A service with a login, some users with different roles, and their permissions. */
@SpringBootTest(classes = NmmApplication.class, properties = {"spring.config.name=nmm",
        "nmm.schemas-directory=tests/nmm/resources/schemas/cgmes-3.0"}, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
abstract class PermissionTestBase extends GridTestBase {

    static final LoginServer LOGIN = new LoginServer();
    static final String JSON = "application/json";
    static final String SECRET = "cgmes:model:SSH:example.org_north";
    static final String OPEN = "cgmes:model:EQ:example.org_north";
    /** Only one user gets SSH. No other entry contains it. */
    static final String GRANTS = """
            {"grants":[
              {"subject":"role:model-user","mas":"*","profile":"EQ","operations":["READ"]},
              {"subject":"role:model-administrator","mas":"*","profile":"EQ","operations":["READ"]},
              {"subject":"role:modeler","mas":"*","profile":"EQ","operations":["CREATE","READ","UPDATE","DELETE"]},
              {"subject":"role:model-manager","mas":"*","profile":"EQ","operations":["CREATE","READ","UPDATE","DELETE"],"approveOwn":true},
              {"subject":"user:boss","mas":"*","profile":"SSH","operations":["CREATE","READ","UPDATE","DELETE"],"approveOwn":true},
              {"subject":"user:reader","mas":"*","profile":"EQ","operations":["READ"]},
              {"subject":"group:/south","mas":"http://example.org/south","profile":"EQ","operations":["CREATE","READ","UPDATE"]}]}""";

    static final String ADMIN = LOGIN.token("admin", List.of("model-administrator"));
    static final String BOSS = LOGIN.token("boss", List.of("model-manager"));
    static final String ANNA = LOGIN.token("anna", List.of("modeler"));
    static final String MANAGER = LOGIN.token("max", List.of("model-manager"));
    static final String READER = LOGIN.token("rita", List.of("model-user"));

    @DynamicPropertySource
    static void login(DynamicPropertyRegistry registry) {
        registry.add("nmm.login.issuer", LOGIN::issuer);
        registry.add("nmm.login.client-secret", () -> "secret");
        registry.add("nmm.login.protected-branches", () -> "main,release");
    }

    @Override
    String type() {
        return "MASTER_DATA";
    }

    @Override
    @BeforeEach
    void createDataset() throws Exception {
        token = ADMIN;
        super.createDataset();
        if (type().equals("MASTER_DATA")) {
            permitInMasterData("SSH", "SV", "TP");
        }
        token = ADMIN;
        grant(GRANTS);
    }

    JsonNode json(HttpResponse<String> response) {
        assertThat(response.statusCode()).as(response.body()).isBetween(200, 299);
        return JsonMapper.shared().readTree(response.body());
    }

    void grant(String grants) throws Exception {
        var version = id(as(ADMIN, "GET", "/permissions", null));
        json(as(ADMIN, "PUT", "/permissions", grants, "Content-Type", JSON, "If-Match", "\"" + version + "\""));
    }

    HttpResponse<String> as(String user, String method, String path, String body, String... headers) throws Exception {
        token = user;
        return send(method, path, body, headers);
    }

    HttpResponse<String> update(String user, String branch, String update) throws Exception {
        return as(user, "POST", "/" + dataset + "/update?branch=" + encode(branch), update, "Content-Type", "application/sparql-update");
    }

    HttpResponse<String> branch(String user, String name) throws Exception {
        return as(user, "POST", "/" + dataset + "/version/branches", "{\"name\":\"" + name + "\"}", "Content-Type", JSON);
    }

    HttpResponse<String> merge(String user, String from, String into) throws Exception {
        return as(user, "POST", "/" + dataset + "/version/merge", "{\"into\":\"" + into + "\",\"from\":\"" + from + "\"}", "Content-Type", JSON);
    }

    static String insert(String graph, String object) {
        return "INSERT DATA { GRAPH <" + graph + "> { <urn:uuid:" + object + "> <http://iec.ch/TC57/CIM100#IdentifiedObject.name> \"new\" } }";
    }

    static void assertDenied(HttpResponse<String> response) {
        assertProblem(response, 403, "forbidden");
    }

    void loadSecret() throws Exception {
        token = BOSS;
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "eq"), model(SSH1, "SteadyStateHypothesis", NORTH, T1, 1, "top secret", EQ));
    }

    /** The events of an action: the result, the user, the path and the status. */
    interface Requests {
        void send() throws Exception;
    }

    static List<String> events(Requests requests) throws Exception {
        var logger = (Logger) LoggerFactory.getLogger(SecurityLog.NAME);
        var events = new ListAppender<ILoggingEvent>();
        events.start();
        logger.addAppender(events);
        try {
            requests.send();
            // The service writes an event after it sends the answer.
            Thread.sleep(300);
        } finally {
            logger.detachAppender(events);
        }
        return List.copyOf(events.list).stream().map(event -> {
            var values = new HashMap<String, Object>();
            event.getKeyValuePairs().forEach(pair -> values.put(pair.key, pair.value));
            assertThat(values.get("source.ip")).isEqualTo("127.0.0.1");
            assertThat(event.getFormattedMessage()).doesNotContain("eyJ", "?", "secret");
            return String.join(" ", String.valueOf(values.get("event.action")), String.valueOf(values.get("event.outcome")), String.valueOf(values.get("user.name")),
                    String.valueOf(values.get("url.path")), String.valueOf(values.get("http.response.status_code")));
        }).toList();
    }

    void login(HttpClient browser) throws Exception {
        var login = get(browser, "/oauth2/authorization/keycloak").headers().firstValue("Location").orElseThrow();
        LOGIN.nonce = parameter(login, "nonce");
        get(browser, "/login/oauth2/code/keycloak?code=c&state=" + encode(parameter(login, "state")));
    }

    URI uri(String path) {
        return URI.create("http://localhost:" + port + path);
    }

    HttpResponse<String> get(HttpClient browser, String path, String... headers) throws Exception {
        var request = HttpRequest.newBuilder(uri(path));
        if (headers.length > 0) {
            request.headers(headers);
        }
        return browser.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    static String parameter(String address, String name) {
        for (var item : URI.create(address).getRawQuery().split("&")) {
            if (item.startsWith(name + "=")) {
                return URLDecoder.decode(item.substring(name.length() + 1), StandardCharsets.UTF_8);
            }
        }
        throw new AssertionError(address);
    }

    static final String ALL = "[\"CREATE\",\"READ\",\"UPDATE\",\"DELETE\"]";

    static String entry(String subject, String dataset, String profile, String operations, boolean approveOwn) {
        return "{\"subject\":\"" + subject + "\",\"dataset\":\"" + dataset + "\",\"mas\":\"*\",\"profile\":\"" + profile + "\",\"operations\":" + operations
                + ",\"approveOwn\":" + approveOwn + "}";
    }

    /** The same permissions, and the roles that also get the right for the rules. */
    static String withRulesRoles(String grants, String... roles) {
        return grants.substring(0, grants.lastIndexOf('}')) + ",\"rulesRoles\":[" + Stream.of(roles).map(role -> '"' + role + '"').collect(Collectors.joining(",")) + "]}";
    }

    static String entries(String... entries) {
        return "{\"grants\":[" + String.join(",", entries) + "]}";
    }
}
