package io.github.arnebdt.cimnemom.nmm;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.github.arnebdt.cimnemom.web.SecurityLog;
import java.net.CookieManager;
import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** The login, the roles, and the permissions for authorities and profiles. */
@SpringBootTest(classes = NmmApplication.class, properties = {"spring.config.name=nmm",
        "nmm.schemas-directory=tests/nmm/resources/schemas/cgmes-3.0"}, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class PermissionTest extends GridTestBase {

    private static final LoginServer LOGIN = new LoginServer();
    private static final String JSON = "application/json";
    private static final String SECRET = "cgmes:model:SSH:example.org_north:20260101T003000Z";
    private static final String OPEN = "cgmes:model:EQ:example.org_north:20260101T003000Z";
    /** Only one user gets SSH. No other entry contains it. */
    private static final String GRANTS = """
            {"grants":[
              {"subject":"role:model-user","mas":"*","profile":"EQ","operations":["READ"]},
              {"subject":"role:model-administrator","mas":"*","profile":"EQ","operations":["READ"]},
              {"subject":"role:modeler","mas":"*","profile":"EQ","operations":["CREATE","READ","UPDATE","DELETE"]},
              {"subject":"role:model-manager","mas":"*","profile":"EQ","operations":["CREATE","READ","UPDATE","DELETE"],"approveOwn":true},
              {"subject":"user:boss","mas":"*","profile":"SSH","operations":["CREATE","READ","UPDATE","DELETE"],"approveOwn":true},
              {"subject":"user:reader","mas":"*","profile":"EQ","operations":["READ"]},
              {"subject":"group:/south","mas":"http://example.org/south","profile":"EQ","operations":["CREATE","READ","UPDATE"]}]}""";

    private static final String ADMIN = LOGIN.token("admin", List.of("model-administrator"));
    private static final String BOSS = LOGIN.token("boss", List.of("model-manager"));
    private static final String ANNA = LOGIN.token("anna", List.of("modeler"));
    private static final String MANAGER = LOGIN.token("max", List.of("model-manager"));
    private static final String READER = LOGIN.token("rita", List.of("model-user"));

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping mappings;

    @DynamicPropertySource
    static void login(DynamicPropertyRegistry registry) {
        registry.add("nmm.login.issuer", LOGIN::issuer);
        registry.add("nmm.login.client-secret", () -> "secret");
        registry.add("nmm.login.protected-branches", () -> "main,release");
    }

    @Override
    @BeforeEach
    void createDataset() throws Exception {
        token = ADMIN;
        super.createDataset();
        grant(GRANTS);
    }

    private JsonNode json(HttpResponse<String> response) {
        assertThat(response.statusCode()).as(response.body()).isBetween(200, 299);
        return JsonMapper.shared().readTree(response.body());
    }

    private void grant(String grants) throws Exception {
        var version = id(as(ADMIN, "GET", "/permissions", null));
        json(as(ADMIN, "PUT", "/permissions", grants, "Content-Type", JSON, "If-Match", "\"" + version + "\""));
    }

    private HttpResponse<String> as(String user, String method, String path, String body, String... headers) throws Exception {
        token = user;
        return send(method, path, body, headers);
    }

    private HttpResponse<String> update(String user, String branch, String update) throws Exception {
        return as(user, "POST", "/" + dataset + "/update?branch=" + encode(branch), update, "Content-Type", "application/sparql-update");
    }

    private HttpResponse<String> branch(String user, String name) throws Exception {
        return as(user, "POST", "/" + dataset + "/version/branches", "{\"name\":\"" + name + "\"}", "Content-Type", JSON);
    }

    private HttpResponse<String> merge(String user, String from, String into) throws Exception {
        return as(user, "POST", "/" + dataset + "/version/merge", "{\"into\":\"" + into + "\",\"from\":\"" + from + "\"}", "Content-Type", JSON);
    }

    private static String insert(String graph, String object) {
        return "INSERT DATA { GRAPH <" + graph + "> { <urn:uuid:" + object + "> <http://iec.ch/TC57/CIM100#IdentifiedObject.name> \"new\" } }";
    }

    private static void assertDenied(HttpResponse<String> response) {
        assertProblem(response, 403, "forbidden");
    }

    private void loadSecret() throws Exception {
        token = BOSS;
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "eq"), model(SSH1, "SteadyStateHypothesis", NORTH, T1, 1, "top secret", EQ));
    }

    // Login

    // [utest->dsn~login~1]
    @Test
    void aRequestNeedsAValidToken() throws Exception {
        var later = Instant.now().plusSeconds(300);
        for (var bad : new String[] {null, "x", LOGIN.token("boss", List.of("model-manager"), List.of(), LOGIN.issuer(), "other", later),
                LOGIN.token("boss", List.of("model-manager"), List.of(), "http://example.org", LoginServer.CLIENT, later),
                LOGIN.token("boss", List.of("model-manager"), List.of(), LOGIN.issuer(), LoginServer.CLIENT, Instant.now().minusSeconds(120)),
                new LoginServer().token("boss", List.of("model-manager"))}) {
            for (var path : List.of("/datasets", "/session", "/permissions", "/" + dataset + "/sparql?query=ASK%7B%7D", "/index.html", "/actuator/env")) {
                assertThat(as(bad, "GET", path, null).statusCode()).as(path).isEqualTo(401);
            }
        }
        assertThat(as(null, "GET", "/actuator/health", null).statusCode()).isEqualTo(200);
        var session = json(as(ANNA, "GET", "/session", null));
        assertThat(session.get("user").asString()).isEqualTo("anna");
        assertThat(session.get("rights").toString()).isEqualTo("[\"READ\",\"EDIT\"]");
        assertThat(session.toString()).contains("role:modeler").doesNotContain("SSH");
    }

    // [utest->dsn~roles~1]
    @Test
    void aUserWithoutARoleCanDoNothing() throws Exception {
        var guest = LOGIN.token("guest", List.of("offline_access"));
        assertThat(json(as(guest, "GET", "/session", null)).get("rights")).isEmpty();
        assertDenied(as(guest, "GET", "/datasets", null));
        assertThat(as(guest, "GET", "/" + dataset + "/data", null).body()).contains("You have no role");
    }

    // [utest->dsn~login~1]
    // [utest->dsn~login-session~1]
    @Test
    void aBrowserGetsASession() throws Exception {
        var browser = HttpClient.newBuilder().cookieHandler(new CookieManager()).build();
        LOGIN.user = "anna";
        LOGIN.roles = List.of("modeler");
        LOGIN.seconds = 5;
        LOGIN.isClosed = false;
        var start = get(browser, "/?dataset=a", "Accept", "text/html");
        assertThat(start.headers().firstValue("Location").orElseThrow()).endsWith("/oauth2/authorization/keycloak");
        var login = get(browser, "/oauth2/authorization/keycloak").headers().firstValue("Location").orElseThrow();
        assertThat(login).startsWith(LOGIN.issuer() + "/protocol/openid-connect/auth").contains("code_challenge=");
        LOGIN.nonce = parameter(login, "nonce");
        // After a logout, the browser comes from the login server to the start of the next login. A different page cannot load it as an image.
        assertThat(get(browser, "/oauth2/authorization/keycloak", "Sec-Fetch-Site", "cross-site", "Sec-Fetch-Dest", "image").statusCode()).isEqualTo(403);
        login = get(browser, "/oauth2/authorization/keycloak", "Sec-Fetch-Site", "cross-site", "Sec-Fetch-Dest", "document").headers().firstValue("Location").orElseThrow();
        LOGIN.nonce = parameter(login, "nonce");
        // A browser marks the return from a different site.
        var done = get(browser, "/login/oauth2/code/keycloak?code=c&state=" + encode(parameter(login, "state")), "Sec-Fetch-Site", "cross-site", "Sec-Fetch-Dest", "document");
        assertThat(done.statusCode()).as(done.body()).isEqualTo(302);
        assertThat(done.headers().firstValue("Location").orElseThrow()).contains("/?dataset=a");
        assertThat(done.headers().firstValue("Set-Cookie").orElseThrow()).contains("HttpOnly", "SameSite=Lax");
        assertThat(get(browser, "/session").body()).contains("\"user\":\"anna\"", "EDIT").doesNotContain("eyJ");
        // The token is always almost at its end. Thus the new role has an effect immediately.
        var before = LOGIN.refreshes.get();
        LOGIN.roles = List.of("model-user");
        assertThat(get(browser, "/session").body()).contains("READ").doesNotContain("EDIT");
        assertThat(LOGIN.refreshes.get()).isGreaterThan(before);
        // A different web page cannot use the session.
        assertThat(browser.send(HttpRequest.newBuilder(uri("/logout")).header("Origin", "http://example.org").POST(HttpRequest.BodyPublishers.noBody()).build(),
                HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(403);
        // The messages for a page end together with the session.
        var events = new EventStream(browser, HttpRequest.newBuilder(uri("/" + dataset + "/context/events")).build());
        assertThat(events.next()).contains("event:start");
        // The login server closed the session.
        LOGIN.isClosed = true;
        assertThat(get(browser, "/session").statusCode()).isEqualTo(401);
        assertThat(events.next()).isEqualTo(EventStream.CLOSED);
        LOGIN.isClosed = false;
        assertThat(get(browser, "/session").statusCode()).isEqualTo(401);
        LOGIN.nonce = null;
    }

    // [utest->dsn~context-events~2]
    @Test
    void aMessageDoesNotTellSecretChanges() throws Exception {
        loadSecret();
        var path = "/" + dataset + "/context/events?branch=work&mas=" + encode(NORTH);
        assertThat(branch(BOSS, "work").statusCode()).isEqualTo(201);
        assertThat(as(null, "GET", path, null).statusCode()).isEqualTo(401);
        token = READER;
        try (var reader = new EventStream(client, request("GET", path, new byte[0]))) {
            token = BOSS;
            try (var boss = new EventStream(client, request("GET", path, new byte[0]))) {
                reader.next();
                boss.next();
                json(update(BOSS, "work", insert(SECRET, "2")));
                assertThat(boss.next()).contains("event:change", "cgmes:model:SSH");
                reader.assertSilent();
                json(update(BOSS, "work", insert(OPEN, "3")));
                assertThat(boss.next()).contains("cgmes:model:EQ");
                assertThat(reader.next()).contains("cgmes:model:EQ").doesNotContain("SSH");
            }
        }
        token = READER;
        try (var all = new EventStream(client, request("GET", "/" + dataset + "/models/events?branch=work", new byte[0]))) {
            all.next();
            json(update(BOSS, "work", insert(SECRET, "4")));
            all.assertSilent();
            json(update(BOSS, "work", insert(OPEN, "5")));
            assertThat(all.next()).contains("cgmes:model:EQ").doesNotContain("SSH");
        }
        // The subscription ends together with the token.
        token = LOGIN.token("rita", List.of("model-user"), List.of(), LOGIN.issuer(), LoginServer.CLIENT, Instant.now().plusSeconds(2));
        try (var reader = new EventStream(client, request("GET", path, new byte[0]))) {
            reader.next();
            assertThat(reader.next()).isEqualTo(EventStream.CLOSED);
        }
    }

    // Settings

    private JsonNode setting(String user, String name) throws Exception {
        return json(as(user, "GET", "/settings", null)).valueStream().filter(item -> item.get("name").asString().equals(name)).findFirst().orElseThrow();
    }

    private HttpResponse<String> set(String user, String path, String value) throws Exception {
        return as(user, "PUT", "/settings/" + path, value, "Content-Type", JSON);
    }

    // [utest->dsn~user-settings~1]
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
        assertThat(as(ANNA, "DELETE", "/settings/" + name, null).statusCode()).isEqualTo(200);
        assertThat(setting(ANNA, name).get("isOwn").asBoolean()).isFalse();
    }

    // [utest->dsn~user-settings~1]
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
        } finally {
            set(ADMIN, path, "{\"value\":\"system\",\"canChange\":true}");
        }
    }

    // Security log

    /** The events of an action: the result, the user, the path and the status. */
    private interface Requests {
        void send() throws Exception;
    }

    private static List<String> events(Requests requests) throws Exception {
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

    // [utest->dsn~security-events~1]
    // [utest->dsn~security-event-fields~1]
    @Test
    void theSecurityLogContainsTheImportantRequests() throws Exception {
        loadSecret();
        assertThat(branch(ANNA, "work").statusCode()).isEqualTo(201);
        var path = "/" + dataset;
        assertThat(events(() -> {
            json(as(ANNA, "GET", "/session", null));
            json(update(ANNA, "work", insert(OPEN, "1")));
            json(as(ADMIN, "GET", "/permissions", null));
            as(null, "GET", "/datasets", null);
        })).isEmpty();
        assertThat(events(() -> as("x", "GET", "/datasets", null))).containsExactly("authentication failure anonymous /datasets 401");
        assertThat(events(() -> as(ANNA, "GET", "/permissions?token=secret", null))).containsExactly("access-denied failure anna /permissions 403");
        assertThat(events(() -> update(ANNA, "main", insert(OPEN, "1")))).containsExactly("access-denied failure anna " + path + "/update 403");
        assertThat(events(() -> as(ANNA, "GET", "/datasets", null, "Origin", "http://example.org"))).containsExactly("access-denied failure anonymous /datasets 403");
        assertThat(events(() -> merge(BOSS, "work", "main"))).containsExactly("merge success boss " + path + "/version/merge 200");
        assertThat(events(() -> merge(BOSS, "unknown", "main"))).containsExactly("merge failure boss " + path + "/version/merge 404");
        assertThat(events(() -> as(BOSS, "DELETE", path + "/version/branches/work", null))).containsExactly("deletion success boss " + path + "/version/branches/work 204");
        assertThat(events(() -> as(ADMIN, "PUT", path + "/rule-sets", "{\"rules\":[]}", "Content-Type", JSON)).getFirst()).startsWith("configuration-change success admin " + path + "/rule-sets");
        assertThat(events(() -> as(ADMIN, "PUT", "/permissions", GRANTS, "Content-Type", JSON, "If-Match", "\"0\""))).hasSize(1).first().asString()
                .startsWith("permission-change failure admin /permissions 412");
        grant(entries(entry("user:anna", dataset, "EQ", ALL, false)));
        // The user gets the answer that the dataset does not exist. The log tells more.
        assertThat(events(() -> as(READER, "GET", path + "/context", null))).containsExactly("access-denied failure rita " + path + "/context 404");
    }

    // [utest->dsn~security-events~1]
    @Test
    void theSecurityLogContainsTheLoginOfABrowser() throws Exception {
        var browser = HttpClient.newBuilder().cookieHandler(new CookieManager()).build();
        LOGIN.user = "anna";
        LOGIN.roles = List.of("modeler");
        LOGIN.seconds = 300;
        LOGIN.isClosed = false;
        assertThat(events(() -> login(browser))).containsExactly("login success anna /login/oauth2/code/keycloak 302");
        assertThat(events(() -> assertThat(browser.send(HttpRequest.newBuilder(uri("/logout")).POST(HttpRequest.BodyPublishers.noBody()).build(),
                HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(200))).containsExactly("logout success anna /logout 200");
        LOGIN.isClosed = true;
        assertThat(events(() -> login(browser))).containsExactly("login failure anonymous /login/oauth2/code/keycloak 403");
        LOGIN.isClosed = false;
        LOGIN.seconds = 5;
        login(browser);
        LOGIN.isClosed = true;
        assertThat(events(() -> get(browser, "/session"))).containsExactly("session-end success anonymous /session 401");
        LOGIN.isClosed = false;
        LOGIN.nonce = null;
    }

    private void login(HttpClient browser) throws Exception {
        var login = get(browser, "/oauth2/authorization/keycloak").headers().firstValue("Location").orElseThrow();
        LOGIN.nonce = parameter(login, "nonce");
        get(browser, "/login/oauth2/code/keycloak?code=c&state=" + encode(parameter(login, "state")));
    }

    private URI uri(String path) {
        return URI.create("http://localhost:" + port + path);
    }

    private HttpResponse<String> get(HttpClient browser, String path, String... headers) throws Exception {
        var request = HttpRequest.newBuilder(uri(path));
        if (headers.length > 0) {
            request.headers(headers);
        }
        return browser.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static String parameter(String address, String name) {
        for (var item : URI.create(address).getRawQuery().split("&")) {
            if (item.startsWith(name + "=")) {
                return URLDecoder.decode(item.substring(name.length() + 1), StandardCharsets.UTF_8);
            }
        }
        throw new AssertionError(address);
    }

    // [utest->dsn~login-author~1]
    @Test
    void theAuthorIsTheUser() throws Exception {
        loadSecret();
        var response = as(BOSS, "POST", "/" + dataset + "/update", insert(OPEN, "1"), "Content-Type", "application/sparql-update",
                "SPARQL-VC-Author", "somebody");
        assertThat(json(response).get("author").asString()).isEqualTo("boss");
        assertThat(as(BOSS, "GET", "/" + dataset + "/version/history", null).body()).doesNotContain("somebody");
    }

    // Reading

    // [utest->dsn~grants~3]
    @Test
    void onlyAnEntryForTheProfileOrForAllProfilesShowsIt() throws Exception {
        loadSecret();
        var path = "/" + dataset + "/models";
        assertThat(as(READER, "GET", path, null).body()).contains(OPEN).doesNotContain("SSH");
        grant(GRANTS.replace("\"user:reader\",\"mas\":\"*\",\"profile\":\"EQ\"", "\"user:rita\",\"mas\":\"*\",\"profile\":\"*\""));
        assertThat(as(READER, "GET", path, null).body()).contains(OPEN, SECRET);
        assertThat(as(ANNA, "GET", path, null).body()).contains(OPEN).doesNotContain("SSH");
    }

    // [utest->dsn~permission-enforcement~1]
    @Test
    void noAnswerContainsSecretData() throws Exception {
        loadSecret();
        var head = json(as(BOSS, "GET", "/" + dataset + "/version/branches/main", null)).get("commit").asString();
        assertThat(branch(BOSS, "work").statusCode()).isEqualTo(201);
        var changed = json(update(BOSS, "work", insert(SECRET, "2"))).get("id").asString();
        json(as(BOSS, "POST", "/" + dataset + "/validations?rules=profiles&mas=" + encode(NORTH), ""));
        var set = json(as(BOSS, "POST", "/" + dataset + "/change-sets", "{\"branch\":\"work\",\"title\":\"x\",\"status\":\"IN_REVIEW\"}", "Content-Type", JSON)).get("id").asString();
        var all = "SELECT%20*%20%7B%7B%3Fs%20%3Fp%20%3Fo%7D%20UNION%20%7BGRAPH%20%3Fg%20%7B%3Fs%20%3Fp%20%3Fo%7D%7D%7D";
        var paths = new LinkedHashMap<String, List<String>>();
        paths.put("/{dataset}/sparql", List.of("sparql?query=" + all, "sparql?mas=" + encode(NORTH) + "&query=" + all, "sparql?branch=work&query=" + all));
        paths.put("/{dataset}/data", List.of("data", "data?prefix=cgmes:model", "data?commit=" + changed));
        paths.put("/{dataset}/{function}/**", List.of("version/history", "version/history?branch=work", "version/commits/" + changed, "version/commits/" + changed + "/graphs",
                "version/commits/" + changed + "/changes", "version/commits/" + head + "/changes", "version/changes?since=main&branch=work", "version/refs"));
        paths.put("/{dataset}/context", List.of("context?mas=" + encode(NORTH), "context?branch=work&mas=" + encode(NORTH)));
        paths.put("/{dataset}/models", List.of("models", "models?branch=work"));
        paths.put("/{dataset}/cimxml", List.of("cimxml?mas=" + encode(NORTH)));
        paths.put("/{dataset}/cimxml/log", List.of("cimxml/log"));
        paths.put("/{dataset}/context/data", List.of("context/data?format=jsonld&mas=" + encode(NORTH)));
        paths.put("/{dataset}/validations", List.of("validations", "validations?commit=" + changed));
        paths.put("/{dataset}/change-sets", List.of("change-sets"));
        paths.put("/{dataset}/change-sets/{id}", List.of("change-sets/" + set));
        paths.put("/{dataset}/schemas", List.of());
        paths.put("/{dataset}/profiles", List.of());
        paths.put("/{dataset}/profiles/{name}", List.of());
        paths.put("/{dataset}/rule-sets", List.of("rule-sets"));
        paths.put("/{dataset}/time-resolutions", List.of("time-resolutions"));
        // Other tests examine these paths.
        paths.put("/{dataset}/context/events", List.of());
        paths.put("/{dataset}/models/events", List.of());
        paths.put("/{dataset}/validations/{id}", List.of());
        paths.put("/{dataset}/validations/{id}/report", List.of());
        paths.put("/{dataset}/scenario", List.of());
        paths.put("/{dataset}/scenario/cimxml", List.of());
        paths.put("/datasets", List.of());
        paths.put("/session", List.of());
        paths.put("/settings", List.of());
        paths.put("/permissions", List.of());
        paths.put("/permissions/history", List.of());

        // A new path must also be in this list.
        var known = new TreeSet<String>();
        mappings.getHandlerMethods().forEach((mapping, method) -> {
            if (method.getBeanType().getPackage().equals(PermissionTest.class.getPackage())
                    && (mapping.getMethodsCondition().getMethods().isEmpty() || mapping.getMethodsCondition().getMethods().stream().anyMatch(item -> item.name().equals("GET")))) {
                known.addAll(mapping.getPatternValues());
            }
        });
        assertThat(paths.keySet()).containsAll(known);

        for (var list : paths.values()) {
            for (var path : list) {
                var secret = as(BOSS, "GET", "/" + dataset + "/" + path, null);
                assertThat(secret.statusCode()).as(path + secret.body()).isEqualTo(200);
                for (var user : List.of(ANNA, READER, ADMIN)) {
                    var response = as(user, "GET", "/" + dataset + "/" + path, null);
                    assertThat(response.statusCode()).as(path + response.body()).isEqualTo(200);
                    assertThat(response.body()).as(path).doesNotContain("top secret", "SSH:example", "urn:uuid:" + SSH1);
                }
            }
        }
        // This answer is compressed. Thus the comparison above finds nothing.
        assertThat(view(BOSS)).contains(OPEN, "top secret");
        assertThat(view(ANNA)).contains(OPEN).doesNotContain("top secret", "SSH:example", "urn:uuid:" + SSH1);
        // The other data is visible, and the report tells that there is more data.
        assertThat(as(ANNA, "GET", "/" + dataset + "/" + paths.get("/{dataset}/sparql").getFirst(), null).body()).contains(OPEN);
        assertThat(as(ANNA, "GET", "/" + dataset + "/context?mas=" + encode(NORTH), null).body()).contains("\"limited\":true");
        assertThat(as(BOSS, "GET", "/" + dataset + "/context?mas=" + encode(NORTH), null).body()).contains("\"limited\":false");
        assertThat(as(BOSS, "GET", "/" + dataset + "/" + paths.get("/{dataset}/sparql").getFirst(), null).body()).contains("top secret");
    }

    private byte[] bytes(String user, String path) throws Exception {
        token = user;
        var response = client.send(request("GET", path, new byte[0]), HttpResponse.BodyHandlers.ofByteArray());
        assertThat(response.statusCode()).as(new String(response.body(), java.nio.charset.StandardCharsets.UTF_8)).isEqualTo(200);
        return response.body();
    }

    private String view(String user) throws Exception {
        var file = bytes(user, "/" + dataset + "/context/data?format=jsonld&mas=" + encode(NORTH));
        return new String(new java.util.zip.GZIPInputStream(new java.io.ByteArrayInputStream(file)).readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
    }

    // [utest->dsn~permission-enforcement~1]
    // [utest->dsn~scenario-export~1]
    @Test
    void theArchiveOfAScenarioContainsOnlyReadableData() throws Exception {
        loadSecret();
        var name = dataset + "-export";
        json(as(BOSS, "POST", "/" + dataset + "/scenarios", "{\"name\":\"" + name + "\",\"start\":\"2026-01-01T00:00:00Z\",\"end\":\"2026-01-02T00:00:00Z\"}", "Content-Type", JSON));
        for (var user : List.of(BOSS, ANNA)) {
            var text = new StringBuilder();
            try (var zip = new java.util.zip.ZipInputStream(new java.io.ByteArrayInputStream(bytes(user, "/" + name + "/scenario/cimxml?difference=true")))) {
                while (zip.getNextEntry() != null) {
                    text.append(new String(zip.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
                }
            }
            assertThat(text.toString()).contains(">eq<");
            assertThat(text.toString().contains("top secret")).isEqualTo(user.equals(BOSS));
        }
        assertThat(as(ANNA, "GET", "/" + name + "/cimxml/log", null).body()).doesNotContain("does not contain", SSH1);
    }

    // [utest->dsn~permission-enforcement~1]
    @Test
    void aRequestForSecretDataGetsAnError() throws Exception {
        loadSecret();
        for (var name : List.of("cgmes:model:SSH", SECRET, "cgmes:model-info:SSH:example.org_north:20260101T003000Z", "cgmes:model:SSH:does.not:20260101T003000Z")) {
            assertDenied(as(ANNA, "GET", "/" + dataset + "/data?mas=" + encode(NORTH) + "&graph=" + encode(name), null));
            assertDenied(as(ANNA, "GET", "/" + dataset + "/sparql?mas=" + encode(NORTH) + "&query=" + encode("SELECT * { GRAPH <" + name + "> { ?s ?p ?o } }"), null));
            assertDenied(as(ANNA, "GET", "/" + dataset + "/sparql?query=" + encode("PREFIX x: <" + name.substring(0, 10) + "> SELECT * FROM x:" + name.substring(10) + " { ?s ?p ?o }"), null));
            assertDenied(as(ANNA, "POST", "/" + dataset + "/shacl?mas=" + encode(NORTH) + "&graph=" + encode(name), "", "Content-Type", TURTLE));
        }
        assertDenied(as(ANNA, "GET", "/" + dataset + "/version/history?graph=" + encode(SECRET), null));
        // A name that the query calculates finds nothing.
        assertThat(as(ANNA, "GET", "/" + dataset + "/sparql?query=" + encode("SELECT ?o { BIND(IRI(CONCAT('cgmes:model:', 'SSH:example.org_north:20260101T003000Z')) AS ?g) GRAPH ?g { ?s ?p ?o } }"),
                null, "Accept", "text/csv").body().strip()).isEqualTo("o");
        // The client cannot give itself permissions.
        assertThat(as(ANNA, "GET", "/" + dataset + "/data", null, "SPARQL-VC-Access", "x", "SPARQL-VC-View", "x").body()).doesNotContain("top secret");
    }

    // [utest->dsn~permission-enforcement~1]
    @Test
    void aReportIsVisibleOnlyWithAllItsData() throws Exception {
        loadSecret();
        token = BOSS;
        assertThat(as(ADMIN, "PUT", "/" + dataset + "/data?graph=" + encode("cgmes:shapes:names"), """
                @prefix sh: <http://www.w3.org/ns/shacl#> . @prefix cim: <http://iec.ch/TC57/CIM100#> .
                <urn:shape> a sh:NodeShape ; sh:targetSubjectsOf cim:IdentifiedObject.name ; sh:property [ sh:path cim:IdentifiedObject.name ; sh:maxCount 0 ; sh:message "bad" ] .
                """, "Content-Type", TURTLE).statusCode()).isEqualTo(201);
        var id = json(as(BOSS, "POST", "/" + dataset + "/validations?rules=profiles&mas=" + encode(NORTH), "")).get("id").asString();
        var path = "/" + dataset + "/validations/" + id;
        for (int i = 0; json(as(BOSS, "GET", path, null)).get("status").asString().matches("QUEUED|RUNNING"); i++) {
            assertThat(i).isLessThan(200);
            Thread.sleep(50);
        }
        var report = as(BOSS, "GET", path + "/report", null);
        assertThat(report.body()).contains("bad");
        assertDenied(as(ANNA, "GET", path, null));
        assertDenied(as(ANNA, "GET", path + "/report", null));
        assertThat(as(ANNA, "GET", "/" + dataset + "/validations", null).body()).doesNotContain(id);
    }

    // Changes

    // [utest->dsn~grants~3]
    @Test
    void aGrantIsForOneAuthority() throws Exception {
        loadSecret();
        var south = LOGIN.token("sam", List.of("modeler"), "/south");
        // Without the permission of the role, only the group counts.
        grant(GRANTS.replace("role:modeler", "user:nobody"));
        assertThat(branch(south, "south").statusCode()).isEqualTo(201);
        var mine = "cgmes:model:EQ:example.org_south:20260101T003000Z";
        assertThat(load(zip(model(id('d'), "CoreEquipment", SOUTH, T1, 1, "south")), "application/zip", "branch=south").statusCode()).isEqualTo(201);
        assertThat(update(south, "south", insert(mine, "1")).statusCode()).isEqualTo(201);
        assertThat(as(south, "GET", "/" + dataset + "/data?branch=south", null).body()).contains(mine).doesNotContain(OPEN);
        assertDenied(update(south, "south", insert(OPEN, "1")));
        assertDenied(update(south, "south", insert(SECRET, "1")));
        assertDenied(update(south, "south", insert("http://example.org/g", "1")));
        // The group has no permission to delete.
        var change = "DELETE WHERE { GRAPH <" + mine + "> { <urn:uuid:1> ?p ?o } }";
        assertDenied(update(south, "south", change));
        assertThat(update(south, "south", change + " ; " + insert(mine, "1").replace("new", "newer")).statusCode()).isEqualTo(201);
        assertDenied(as(south, "DELETE", "/" + dataset + "/data?branch=south&graph=" + encode(mine.replace("model:", "model-info:")), null));
    }

    // [utest->dsn~protected-branches~1]
    // [utest->dsn~roles~1]
    @Test
    void onlyAManagerChangesTheOfficialData() throws Exception {
        loadSecret();
        var change = insert(OPEN, "1");
        assertDenied(update(ANNA, "main", change));
        assertDenied(update(READER, "main", change));
        assertDenied(update(ADMIN, "main", change));
        assertDenied(branch(READER, "mine"));
        assertThat(branch(ANNA, "anna").statusCode()).isEqualTo(201);
        assertThat(update(ANNA, "anna", change).statusCode()).isEqualTo(201);
        // The user of the read role has no right to edit, although a grant would permit it.
        assertDenied(update(READER, "anna", change));
        assertDenied(merge(ANNA, "anna", "main"));
        assertDenied(as(ANNA, "POST", "/" + dataset + "/version/tags", "{\"name\":\"v1\"}", "Content-Type", JSON));
        assertDenied(as(ANNA, "DELETE", "/" + dataset + "/version/branches/anna?data=true", null));
        assertThat(json(merge(MANAGER, "anna", "main")).get("result").asString()).isEqualTo("MOVED_BRANCH");
        // The branch does not only move now.
        assertThat(update(ANNA, "anna", insert(OPEN, "2")).statusCode()).isEqualTo(201);
        assertThat(update(MANAGER, "main", insert(OPEN, "3")).statusCode()).isEqualTo(201);
        assertDenied(merge(ANNA, "anna", "main"));
        assertThat(json(merge(MANAGER, "anna", "main")).get("result").asString()).isEqualTo("NEW_COMMIT");
    }

    // [utest->dsn~protected-branches~1]
    @Test
    void aMergeNeedsThePermissionForAllItsData() throws Exception {
        loadSecret();
        assertThat(branch(ANNA, "anna").statusCode()).isEqualTo(201);
        assertThat(branch(BOSS, "boss").statusCode()).isEqualTo(201);
        assertThat(update(BOSS, "boss", insert(SECRET, "1")).statusCode()).isEqualTo(201);
        for (var into : List.of("main", "anna")) {
            var denied = merge(MANAGER, "boss", into);
            assertDenied(denied);
            assertThat(denied.body()).doesNotContain("SSH");
        }
        var commit = json(as(BOSS, "GET", "/" + dataset + "/version/branches/boss", null)).get("commit").asString();
        var revert = as(ANNA, "POST", "/" + dataset + "/version/revert", "{\"branch\":\"boss\",\"commit\":\"" + commit + "\"}", "Content-Type", JSON);
        assertDenied(revert);
        json(merge(BOSS, "boss", "main"));
        // This data is approved. Thus each user can continue the work with it, but the answer does not show it.
        assertThat(update(ANNA, "anna", insert(OPEN, "2")).statusCode()).isEqualTo(201);
        var merged = merge(ANNA, "main", "anna");
        assertThat(json(merged).get("result").asString()).isEqualTo("NEW_COMMIT");
        assertThat(merged.body()).doesNotContain("SSH");
        assertThat(as(BOSS, "GET", "/" + dataset + "/data?branch=anna&graph=" + encode(SECRET), null).body()).contains("urn:uuid:1");
    }

    // [utest->dsn~permission-enforcement~1]
    @Test
    void conflictsInSecretDataHaveNoNames() throws Exception {
        loadSecret();
        assertThat(branch(BOSS, "a").statusCode()).isEqualTo(201);
        assertThat(branch(BOSS, "b").statusCode()).isEqualTo(201);
        for (var branch : List.of("a", "b")) {
            assertThat(update(BOSS, branch, "DELETE { GRAPH <" + SECRET + "> { ?s ?p \"top secret\" } } INSERT { GRAPH <" + SECRET + "> { ?s ?p \"" + branch
                    + "\" } } WHERE { GRAPH <" + SECRET + "> { ?s ?p \"top secret\" } }").statusCode()).isEqualTo(201);
        }
        assertThat(merge(BOSS, "a", "b").body()).contains(SECRET);
        var hidden = merge(MANAGER, "a", "b");
        assertThat(hidden.statusCode()).isEqualTo(409);
        assertThat(hidden.body()).doesNotContain("SSH");
    }

    // [utest->dsn~permission-enforcement~1]
    @Test
    void anImportNeedsPermissions() throws Exception {
        var ssh = model(SSH1, "SteadyStateHypothesis", NORTH, T1, 1, "ssh", EQ);
        var eq = model(EQ, "CoreEquipment", NORTH, T1, 1, "eq");
        assertThat(branch(ANNA, "anna").statusCode()).isEqualTo(201);
        assertDenied(load(zip(eq, ssh), "application/zip", "branch=anna"));
        token = ANNA;
        assertDenied(load(zip(eq), "application/zip"));
        assertThat(load(zip(eq), "application/zip", "branch=anna").statusCode()).isEqualTo(201);
        // An import without an effect could otherwise tell that the data is equal.
        token = BOSS;
        assertThat(load(zip(ssh), "application/zip", "branch=anna").statusCode()).isEqualTo(201);
        token = ANNA;
        assertDenied(load(zip(ssh), "application/zip", "branch=anna"));
        token = READER;
        assertDenied(load(zip(eq), "application/zip", "branch=anna"));
    }

    // [utest->dsn~roles~1]
    @Test
    void onlyAnAdministratorChangesTheSettings() throws Exception {
        var shapes = "/" + dataset + "/data?graph=" + encode("cgmes:shapes:names");
        var requests = Map.of("/" + dataset + "/rule-sets", "{\"rules\":[]}", "/" + dataset + "/time-resolutions", "{\"profiles\":{\"SSH\":\"quarter-hourly\"}}", shapes, "<urn:a> <urn:b> 1 .",
                "/datasets/x" + UUID.randomUUID(), "");
        for (var request : requests.entrySet()) {
            var type = request.getKey().equals(shapes) ? TURTLE : JSON;
            for (var user : List.of(BOSS, ANNA, READER)) {
                assertDenied(as(user, "PUT", request.getKey(), request.getValue(), "Content-Type", type));
            }
            assertThat(as(ADMIN, "PUT", request.getKey(), request.getValue(), "Content-Type", type).statusCode()).as(request.getKey()).isBetween(200, 299);
        }
        assertThat(as(ANNA, "GET", shapes, null).statusCode()).isEqualTo(200);
        assertDenied(as(BOSS, "DELETE", "/datasets/" + dataset, null));
        assertThat(as(ADMIN, "DELETE", "/datasets/" + dataset, null).statusCode()).isEqualTo(204);
    }

    // [utest->dsn~scenario-permissions~1]
    @Test
    void aScenarioBelongsToItsUser() throws Exception {
        loadSecret();
        var name = "s" + UUID.randomUUID();
        var body = "{\"name\":\"" + name + "\",\"start\":\"" + T1 + "\",\"end\":\"" + T2 + "\"}";
        assertDenied(as(READER, "POST", "/" + dataset + "/scenarios", body, "Content-Type", JSON));
        json(as(ANNA, "POST", "/" + dataset + "/scenarios", body, "Content-Type", JSON));
        // It contains only the data that the user can read, and it needs no approval.
        assertThat(as(BOSS, "GET", "/" + name + "/data", null).body()).contains(OPEN).doesNotContain("top secret");
        assertThat(as(ANNA, "POST", "/" + name + "/update", insert(OPEN, "1"), "Content-Type", "application/sparql-update").statusCode()).isEqualTo(201);
        assertDenied(as(LOGIN.token("otto", List.of("modeler")), "DELETE", "/datasets/" + name, null));
        assertThat(as(ANNA, "DELETE", "/datasets/" + name, null).statusCode()).isEqualTo(204);
    }

    // [utest->dsn~grant-history~1]
    // [utest->dsn~grants~3]
    @Test
    void eachChangeOfThePermissionsHasAVersion() throws Exception {
        for (var user : List.of(BOSS, ANNA, READER)) {
            assertDenied(as(user, "GET", "/permissions", null));
            assertDenied(as(user, "GET", "/permissions/history", null));
            assertDenied(as(user, "PUT", "/permissions", GRANTS, "Content-Type", JSON, "If-Match", "\"1\""));
        }
        assertProblem(as(ADMIN, "PUT", "/permissions", GRANTS, "Content-Type", JSON, "If-Match", "\"0\""), 412, "precondition_failed");
        assertProblem(as(ADMIN, "PUT", "/permissions", GRANTS, "Content-Type", JSON), 400, "invalid");
        var version = "\"" + id(as(ADMIN, "GET", "/permissions", null)) + "\"";
        for (var bad : List.of("role:king", "anna", "user:")) {
            assertThat(as(ADMIN, "PUT", "/permissions", GRANTS.replace("role:modeler", bad), "Content-Type", JSON, "If-Match", version).statusCode()).as(bad).isEqualTo(400);
        }
        assertThat(as(ADMIN, "PUT", "/permissions", GRANTS.replace("[\"READ\"]", "[\"DELETE\"]"), "Content-Type", JSON, "If-Match", version).statusCode()).isEqualTo(400);
        var history = json(as(ADMIN, "GET", "/permissions/history", null));
        assertThat(history.get(0).get("author").asString()).isEqualTo("admin");
    }

    // The review of the permissions. SAM only knows the authority south.

    private static final String SAM = LOGIN.token("sam", List.of("modeler"), "/south");
    private static final String PATCH = "text/rdf-patch";
    private static final String HIDDEN = OPEN;
    private static final String OWN = HIDDEN.replace("north", "south");

    private void loadForSam() throws Exception {
        grant(GRANTS.replace("role:modeler", "user:anna"));
        loadSecret();
        load(model(id('d'), "CoreEquipment", SOUTH, T1, 1, "south"));
        assertThat(branch(SAM, "sam").statusCode()).isEqualTo(201);
    }

    // [utest->dsn~permission-enforcement~1]
    @Test
    void aDifferenceModelDoesNotCopyHiddenData() throws Exception {
        loadForSam();
        for (var base : List.of(EQ, id('7'))) {
            var file = CimXmlTest.difference(id('9'), base, "x", "y").replace("http://example.org/TestEquipment/1.0", "http://iec.ch/TC57/ns/CIM/CoreEquipment-EU/3.0")
                    .replaceAll("(?s)<dm:reverseDifferences.*?</dm:reverseDifferences>", "")
                    .replace("<md:Model.Supersedes", "<md:Model.modelingAuthoritySet>" + SOUTH + "</md:Model.modelingAuthoritySet><md:Model.version>5</md:Model.version><md:Model.Supersedes");
            token = SAM;
            var response = load(file.getBytes(StandardCharsets.UTF_8), "application/xml", "branch=sam");
            assertProblem(response, 409, "model_conflict");
            assertThat(response.body()).contains("The server does not know the model");
        }
        assertThat(as(SAM, "GET", "/" + dataset + "/data?branch=sam&graph=" + encode(OWN), null).body()).contains("south").doesNotContain("\"eq\"");
    }

    // [utest->dsn~permission-enforcement~1]
    @Test
    void aTrialAndAPatchTellNothing() throws Exception {
        loadForSam();
        var graph = encode(HIDDEN);
        for (var method : List.of("PUT", "POST", "DELETE")) {
            for (var trial : List.of("&trial=true", "")) {
                assertDenied(as(SAM, method, "/" + dataset + "/data?branch=sam" + trial + "&graph=" + graph, "", "Content-Type", TURTLE));
            }
        }
        var statement = as(BOSS, "GET", "/" + dataset + "/data?graph=" + graph, null, "Accept", "application/n-triples").body().lines().findFirst().orElseThrow();
        for (var triple : List.of(statement.substring(0, statement.lastIndexOf('.')), "<urn:a> <urn:b> <urn:c>")) {
            for (var trial : List.of("&trial=true", "")) {
                assertDenied(as(SAM, "POST", "/" + dataset + "/version/commits?branch=sam" + trial, "D " + triple + " <" + HIDDEN + "> .\n", "Content-Type", PATCH));
            }
        }
    }

    // [utest->dsn~protected-branches~1]
    @Test
    void aModelerCannotHideAChangeInAProtectedBranch() throws Exception {
        loadForSam();
        assertThat(branch(BOSS, "fix").statusCode()).isEqualTo(201);
        var commit = json(update(BOSS, "fix", insert(HIDDEN, "5"))).get("id").asString();
        for (var branch : List.of("", "&branch=main")) {
            assertDenied(as(SAM, "POST", "/" + dataset + "/version/commits?merged=" + commit + branch, "TX .\nTC .\n", "Content-Type", PATCH));
        }
        assertDenied(merge(SAM, "fix", "main"));
        assertThat(json(merge(BOSS, "fix", "main")).get("result").asString()).isNotEqualTo("NOTHING_TO_DO");
        assertThat(as(SAM, "GET", "/" + dataset + "/version/commits/" + commit, null).body()).contains("\"graphs\":[]").doesNotContain("additions", "deletions");
    }

    // [utest->dsn~permission-enforcement~1]
    @Test
    void anErrorDoesNotTellHiddenAuthoritiesTimesAndModels() throws Exception {
        loadForSam();
        var unknown = as(SAM, "GET", "/" + dataset + "/context?mas=http://nobody", null);
        assertProblem(unknown, 404, "not_found");
        assertThat(unknown.body()).contains(SOUTH).doesNotContain(NORTH);
        for (var time : List.of("", "&scenarioTime=1999-01-01T00:00:00Z")) {
            var hidden = as(SAM, "GET", "/" + dataset + "/context?mas=" + encode(NORTH) + time, null);
            assertProblem(hidden, 404, "not_found");
            assertThat(hidden.body()).isEqualTo(as(SAM, "GET", "/" + dataset + "/context?mas=http://nobody" + time, null).body().replace("http://nobody", NORTH));
        }
        for (var model : List.of(EQ, id('7'))) {
            assertProblem(as(SAM, "GET", "/" + dataset + "/context?model=urn:uuid:" + model, null), 404, "not_found");
        }
        // The answer for the correct content is the same as for a guess.
        for (var name : List.of("guess", "eq")) {
            token = SAM;
            assertDenied(load(zip(model(EQ, "CoreEquipment", NORTH, T1, 1, name)), "application/zip", "branch=sam"));
        }
        assertProblem(as(SAM, "GET", "/" + dataset + "/cimxml?mas=" + encode(NORTH), null), 404, "not_found");
        assertThat(as(SAM, "GET", "/" + dataset + "/cimxml/log", null).body()).doesNotContain(HIDDEN);
    }

    // [utest->dsn~permission-enforcement~1]
    @Test
    void aReportWithoutDataIsOnlyForItsAuthor() throws Exception {
        loadForSam();
        json(as(BOSS, "PUT", "/" + dataset + "/data?graph=cgmes:model:EQ:example.org_north:20260101T003000Z", "<urn:uuid:1> a <http://iec.ch/TC57/CIM100#Breaker> .", "Content-Type", TURTLE));
        var path = "/" + dataset + "/validations";
        assertProblem(as(SAM, "POST", path + "?rules=profiles&mas=" + encode(NORTH), ""), 404, "not_found");
        json(as(BOSS, "POST", path + "?rules=profiles&mas=" + encode(NORTH), ""));
        for (int i = 0; i < 40; i++) {
            assertThat(as(SAM, "GET", path, null).body()).doesNotContain(NORTH);
            Thread.sleep(50);
        }
    }

    // [utest->dsn~protected-branches~1]
    @Test
    void aStrangeRequestDoesNotMakeAProtectedBranch() throws Exception {
        loadForSam();
        token = SAM;
        var body = "{\"from\":\"\u00e4\",\"name\":\"release\",\"from\":\"sam\"}".getBytes(StandardCharsets.ISO_8859_1);
        assertProblem(client.send(request("POST", "/" + dataset + "/version/branches", body, "Content-Type", "application/json;charset=ISO-8859-1"),
                HttpResponse.BodyHandlers.ofString()), 400, "invalid");
        assertThat(as(null, "GET", "/logout", null).statusCode()).isNotIn(200, 302);
    }

    // [utest->dsn~permission-enforcement~1]
    @Test
    void aMergeARevertAndANewBranchDoNotNameHiddenData() throws Exception {
        loadForSam();
        json(as(ADMIN, "PUT", "/" + dataset + "/rule-sets", "{\"rules\":[{\"name\":\"all\",\"profiles\":true,\"branch\":\"BACKGROUND\"}]}", "Content-Type", JSON));
        assertThat(branch(BOSS, "fix").statusCode()).isEqualTo(201);
        var commit = json(update(BOSS, "fix", insert(HIDDEN, "5"))).get("id").asString();
        json(update(SAM, "sam", insert(OWN, "6")));
        var merge = merge(SAM, "fix", "sam");
        assertDenied(merge);
        var revert = as(SAM, "POST", "/" + dataset + "/version/revert", "{\"branch\":\"sam\",\"commit\":\"" + commit + "\"}", "Content-Type", JSON);
        assertThat(revert.statusCode()).isBetween(400, 499);
        assertThat(merge.body() + revert.body()).doesNotContain("north");
        assertThat(branch(SAM, "other").statusCode()).isEqualTo(201);
        for (int i = 0; i < 20; i++) {
            assertThat(as(SAM, "GET", "/" + dataset + "/validations", null).body()).doesNotContain("north");
            Thread.sleep(50);
        }
    }

    // [utest->dsn~permission-enforcement~1]
    @Test
    void aReasonDoesNotTellAboutHiddenData() throws Exception {
        loadForSam();
        grant(GRANTS.replace("\"profile\":\"EQ\"", "\"profile\":\"*\"").replace("role:modeler", "user:anna"));
        token = BOSS;
        load(model(id('8'), "StateVariables", SOUTH, T1, 1, "result", SSH1));
        load(model(id('a'), "SteadyStateHypothesis", NORTH, T1, 2, "newer", EQ));
        var path = "/" + dataset + "/context?mas=" + encode(SOUTH);
        // The complete reason names the other authority.
        assertThat(json(as(BOSS, "GET", path, null)).get("leftOut").toString()).contains("It uses SSH of " + NORTH);
        var hidden = json(as(SAM, "GET", path, null)).get("leftOut").toString();
        assertThat(hidden).contains("It uses data that you do not have the permission for").doesNotContain("north", "newer");
        assertThat(as(SAM, "GET", "/" + dataset + "/cimxml?mas=" + encode(SOUTH) + "&start=SV", null).body()).doesNotContain(NORTH);
    }

    // Datasets

    private static final String ALL = "[\"CREATE\",\"READ\",\"UPDATE\",\"DELETE\"]";

    private static String entry(String subject, String dataset, String profile, String operations, boolean approveOwn) {
        return "{\"subject\":\"" + subject + "\",\"dataset\":\"" + dataset + "\",\"mas\":\"*\",\"profile\":\"" + profile + "\",\"operations\":" + operations
                + ",\"approveOwn\":" + approveOwn + "}";
    }

    private static String entries(String... entries) {
        return "{\"grants\":[" + String.join(",", entries) + "]}";
    }

    // [utest->dsn~dataset-permissions~1]
    @Test
    void aDatasetWithoutAPermissionDoesNotExist() throws Exception {
        loadSecret();
        grant(entries(entry("role:model-manager", "*", "*", ALL, true), entry("user:anna", dataset, "EQ", ALL, false), entry("user:rita", "other", "*", "[\"READ\"]", false)));
        assertThat(as(ANNA, "GET", "/datasets", null).body()).contains(dataset);
        assertThat(as(ADMIN, "GET", "/datasets", null).body()).contains(dataset);
        assertThat(as(READER, "GET", "/datasets", null).body()).doesNotContain(dataset);
        for (var path : List.of("/version/history", "/version/refs", "/context", "/models", "/sparql?query=ASK%7B%7D", "/data", "/validations", "/cimxml", "/schemas", "/scenario", "/change-sets", "/version/commits?since=main")) {
            var hidden = as(READER, "GET", "/" + dataset + path, null);
            assertProblem(hidden, 404, "not_found");
            assertThat(hidden.body()).as(path).contains("There is no dataset " + dataset);
        }
        assertProblem(as(ANNA, "DELETE", "/datasets/unknown", null), 404, "not_found");
        assertThat(json(as(READER, "GET", "/session?dataset=" + dataset, null)).get("grants")).hasSize(1);
        assertThat(json(as(ANNA, "GET", "/session?dataset=" + dataset, null)).get("grants")).hasSize(1);
        assertProblem(as(ADMIN, "GET", "/" + dataset + "x/version/refs", null), 404, "not_found");
    }

    // [utest->dsn~dataset-permissions~1]
    @Test
    void aScenarioHasThePermissionsOfItsSource() throws Exception {
        loadSecret();
        grant(entries(entry("role:model-manager", "*", "*", ALL, true), entry("user:anna", dataset, "EQ", ALL, false), entry("user:rita", dataset + "-study", "*", "[\"READ\"]", false)));
        var name = dataset + "-study";
        var body = "{\"name\":\"%s\",\"start\":\"2026-01-01T00:30:00Z\",\"end\":\"2026-01-01T01:30:00Z\"}";
        json(as(BOSS, "POST", "/" + dataset + "/scenarios", body.formatted(name), "Content-Type", JSON));
        json(as(BOSS, "POST", "/" + name + "/scenarios", body.formatted(name + "2"), "Content-Type", JSON));
        for (var scenario : List.of(name, name + "2")) {
            assertThat(as(ANNA, "GET", "/datasets", null).body()).contains("\"" + scenario + "\"");
            var context = as(ANNA, "GET", "/" + scenario + "/context", null).body();
            assertThat(context).contains("cgmes:model:EQ").doesNotContain("cgmes:model:SSH");
            // The name of a scenario gives nobody a permission, because its creator selects the name.
            assertProblem(as(READER, "GET", "/" + scenario + "/context", null), 404, "not_found");
        }
    }

    // Approval

    // [utest->dsn~own-approval~1]
    @Test
    void anotherPersonApprovesTheChange() throws Exception {
        loadSecret();
        grant(entries(entry("role:model-manager", "*", "*", ALL, false), entry("role:modeler", "*", "*", ALL, false), entry("user:boss", "*", "EQ", ALL, true)));
        // Nobody else sees a direct change before it is in the branch.
        assertDenied(update(MANAGER, "main", insert(OPEN, "1")));
        token = MANAGER;
        assertDenied(load(zip(model(id('d'), "CoreEquipment", SOUTH, T1, 1, "south")), "application/zip", ""));
        assertThat(branch(MANAGER, "max").statusCode()).isEqualTo(201);
        json(update(MANAGER, "max", insert(OPEN, "1")));
        var own = merge(MANAGER, "max", "main");
        assertDenied(own);
        assertThat(own.body()).contains("A different model manager must approve it");

        // A merge into the branch of a different person does not hide the author.
        assertThat(branch(ANNA, "work").statusCode()).isEqualTo(201);
        json(update(ANNA, "work", insert(OPEN, "2")));
        json(merge(ANNA, "max", "work"));
        assertDenied(merge(MANAGER, "work", "main"));
        var tip = json(as(ANNA, "GET", "/" + dataset + "/version/branches/work", null)).get("commit").asString();
        assertDenied(as(MANAGER, "POST", "/" + dataset + "/version/commits?merged=" + tip, "TX .\nTC .\n", "Content-Type", PATCH));

        // The branch main could get the change also with a new start.
        json(merge(BOSS, "work", "main"));
        assertThat(branch(ANNA, "more").statusCode()).isEqualTo(201);
        json(update(ANNA, "more", insert(OPEN, "3")));
        json(merge(MANAGER, "more", "main"));
    }

    // [utest->dsn~own-approval~1]
    // [utest->dsn~commits-since~1]
    @Test
    void anUpdateOfABranchIsNoOwnChange() throws Exception {
        loadSecret();
        grant(entries(entry("role:model-manager", "*", "*", ALL, false), entry("role:modeler", "*", "*", ALL, false), entry("user:boss", "*", "*", ALL, true)));
        assertThat(branch(ANNA, "work").statusCode()).isEqualTo(201);
        json(update(ANNA, "work", insert(OPEN, "2")));
        json(update(BOSS, "main", insert(SECRET, "3")));
        // The manager only brings approved data into the branch.
        json(merge(MANAGER, "main", "work"));
        // The only own commit is this merge.
        var own = json(as(MANAGER, "GET", "/" + dataset + "/version/commits?branch=work&since=main&author=max", null));
        assertThat(own).hasSize(1);
        assertThat(own.get(0).get("parents")).hasSize(2);
        json(merge(MANAGER, "work", "main"));
    }

    // [utest->dsn~own-approval~1]
    @Test
    void aNewProtectedBranchNeedsTheApprovalToo() throws Exception {
        loadSecret();
        grant(entries(entry("role:model-manager", "*", "*", ALL, false), entry("user:boss", "*", "*", ALL, true)));
        assertThat(branch(MANAGER, "max").statusCode()).isEqualTo(201);
        json(update(MANAGER, "max", insert(OPEN, "1")));
        var body = "{\"name\":\"release\",\"from\":\"max\"}";
        assertDenied(as(MANAGER, "POST", "/" + dataset + "/version/branches", body, "Content-Type", JSON));
        assertThat(as(BOSS, "POST", "/" + dataset + "/version/branches", body, "Content-Type", JSON).statusCode()).isEqualTo(201);
    }

    // [utest->dsn~grants~3]
    @Test
    void anEntryWithoutADatasetAppliesToAll() throws Exception {
        var grants = json(as(ADMIN, "GET", "/permissions", null)).get("grants").get("grants");
        assertThat(grants.get(0).get("dataset").asString()).isEqualTo("*");
        assertThat(grants.get(0).get("approveOwn").asBoolean()).isFalse();
        var version = "\"" + id(as(ADMIN, "GET", "/permissions", null)) + "\"";
        for (var bad : List.of(entry("user:a", " ", "*", ALL, false), entry("user:a", "*", "*", "[\"READ\"]", true))) {
            assertProblem(as(ADMIN, "PUT", "/permissions", entries(bad), "Content-Type", JSON, "If-Match", version), 400, "invalid");
        }
    }

    private String head(String user, String branch) throws Exception {
        return json(as(user, "GET", "/" + dataset + "/version/branches/" + branch, null)).get("commit").asString();
    }

    private HttpResponse<String> ownMerge(String user, String branch, String merged) throws Exception {
        return as(user, "POST", "/" + dataset + "/version/commits?branch=" + branch + "&merged=" + merged, "TX .\nTC .\n", "Content-Type", PATCH);
    }

    // [utest->dsn~own-approval~1]
    // [utest->dsn~commits-since~1]
    @Test
    void aMergeCannotLeaveOutTheChangesOfOthers() throws Exception {
        loadSecret();
        grant(entries(entry("role:model-manager", "*", "*", ALL, false), entry("role:modeler", "*", "*", ALL, false), entry("user:boss", "*", "*", ALL, true)));
        for (var name : List.of("old", "good")) {
            assertThat(branch(ANNA, name).statusCode()).isEqualTo(201);
        }
        json(update(BOSS, "main", insert(OPEN, "3")));
        json(ownMerge(MANAGER, "old", head(MANAGER, "main")));
        assertDenied(merge(MANAGER, "old", "main"));
        json(update(ANNA, "good", insert(SECRET, "4")));
        assertDenied(ownMerge(MANAGER, "main", head(ANNA, "good")));
        json(merge(MANAGER, "good", "main"));
        assertThat(as(BOSS, "GET", "/" + dataset + "/data?graph=" + encode(OPEN), null).body()).contains("urn:uuid:3");
    }

    // [utest->dsn~own-approval~1]
    @Test
    void aBranchCannotHaveTheNameOfACommit() throws Exception {
        loadSecret();
        var commit = head(BOSS, "main");
        assertProblem(branch(BOSS, commit), 400, "invalid");
        assertProblem(as(BOSS, "POST", "/" + dataset + "/version/tags", "{\"name\":\"" + commit + "\"}", "Content-Type", JSON), 400, "invalid");
    }

    // [utest->dsn~own-approval~1]
    @Test
    void theApprovalNeedsAllOperations() throws Exception {
        loadSecret();
        grant(entries(entry("role:model-manager", "*", "*", ALL, false), entry("user:max", "*", "*", "[\"READ\",\"CREATE\"]", true)));
        assertThat(branch(MANAGER, "max").statusCode()).isEqualTo(201);
        json(update(MANAGER, "max", "DELETE WHERE { GRAPH <" + OPEN + "> { ?s ?p ?o } }"));
        assertDenied(merge(MANAGER, "max", "main"));
        assertThat(branch(MANAGER, "other").statusCode()).isEqualTo(201);
        json(update(MANAGER, "other", "INSERT DATA { GRAPH <http://example.org/g> { <urn:a> <urn:b> <urn:c> } }"));
        assertDenied(merge(MANAGER, "other", "main"));
    }

    // [utest->dsn~dataset-permissions~1]
    @Test
    void theNameOfADeletedSourceGivesNothing() throws Exception {
        loadSecret();
        grant(entries(entry("role:model-manager", "*", "*", ALL, true), entry("user:anna", dataset, "EQ", ALL, false), entry("user:sam", dataset + "-open", "*", ALL, false)));
        var body = "{\"name\":\"%s\",\"start\":\"2026-01-01T00:30:00Z\",\"end\":\"2026-01-01T01:30:00Z\"}";
        token = ADMIN;
        assertThat(send("PUT", "/datasets/" + dataset + "-open", "").statusCode()).isBetween(200, 299);
        token = BOSS;
        var secret = dataset;
        dataset = secret + "-open";
        load(model(id('d'), "CoreEquipment", SOUTH, T1, 1, "south"));
        dataset = secret;
        json(as(BOSS, "POST", "/" + dataset + "/scenarios", body.formatted(dataset + "-a"), "Content-Type", JSON));
        json(as(BOSS, "POST", "/" + dataset + "-a/scenarios", body.formatted(dataset + "-b"), "Content-Type", JSON));
        assertThat(as(BOSS, "DELETE", "/datasets/" + dataset + "-a", null).statusCode()).isEqualTo(204);
        // A request with a different case must not keep the old source.
        json(as(SAM, "POST", "/" + dataset + "-open/scenarios", body.formatted(dataset + "-c"), "Content-Type", JSON));
        assertThat(as(SAM, "GET", "/" + dataset + "-C/context", null).statusCode()).isEqualTo(200);
        assertThat(as(BOSS, "DELETE", "/datasets/" + dataset + "-c", null).statusCode()).isIn(204, 403);
        token = ADMIN;
        send("DELETE", "/datasets/" + dataset + "-c", null);
        json(as(BOSS, "POST", "/" + dataset + "/scenarios", body.formatted(dataset + "-c"), "Content-Type", JSON));
        for (var name : List.of("-c", "-C")) {
            assertProblem(as(SAM, "GET", "/" + dataset + name + "/context", null), 404, "not_found");
        }
        // Sam uses the free name for a scenario of data that Sam can read.
        json(as(SAM, "POST", "/" + dataset + "-open/scenarios", body.formatted(dataset + "-a"), "Content-Type", JSON));
        assertThat(as(SAM, "GET", "/" + dataset + "-a/context", null).statusCode()).isEqualTo(200);
        assertProblem(as(SAM, "GET", "/" + dataset + "-b/context", null), 404, "not_found");
        assertProblem(as(SAM, "GET", "/" + dataset + "-B/context", null), 404, "not_found");
        assertThat(as(ANNA, "GET", "/" + dataset + "-B/context", null).statusCode()).isEqualTo(200);
        assertThat(as(ANNA, "GET", "/" + dataset + "-b/context", null).body()).contains("cgmes:model:EQ");
    }

    // [utest->dsn~dataset-permissions~1]
    @Test
    void anUnloadedOrEncodedDatasetKeepsItsPermissions() throws Exception {
        loadSecret();
        grant(entries(entry("role:model-manager", "*", "*", ALL, true), entry("user:anna", dataset, "EQ", ALL, false), entry("user:sam", "other", "*", ALL, false)));
        for (var path : List.of("/datasets/", "/%64atasets/")) {
            assertProblem(as(SAM, "POST", path + dataset + "/unload", ""), 404, "not_found");
        }
        assertThat(as(BOSS, "POST", "/datasets/" + dataset + "/unload", "").statusCode()).isEqualTo(204);
        assertThat(as(SAM, "GET", "/datasets", null).body()).doesNotContain(dataset);
        assertThat(as(ANNA, "GET", "/datasets", null).body()).contains(dataset);
        assertThat(as(ANNA, "POST", "/datasets/" + dataset + "/load", "").statusCode()).isEqualTo(204);
        assertThat(as(ANNA, "GET", "/" + dataset + "/context", null).statusCode()).isEqualTo(200);
    }

    // [utest->dsn~own-approval~1]
    // [utest->dsn~commits-since~1]
    @Test
    void mergesInTwoDirectionsAreNoOwnChange() throws Exception {
        loadSecret();
        grant(entries(entry("role:model-manager", "*", "*", ALL, false), entry("role:modeler", "*", "*", ALL, false)));
        for (var name : List.of("one", "two")) {
            assertThat(branch(ANNA, name).statusCode()).isEqualTo(201);
        }
        json(update(ANNA, "one", insert(OPEN, "7")));
        json(update(ANNA, "two", insert(OPEN, "8")));
        var first = head(ANNA, "one");
        json(merge(MANAGER, head(ANNA, "two"), "one"));
        json(merge(MANAGER, first, "two"));
        json(merge(MANAGER, "one", "two"));
        json(merge(MANAGER, "two", "main"));
    }

    // [utest->dsn~shared-data~1]
    // [utest->dsn~permission-enforcement~1]
    @Test
    void sharedDataDoesNotShowThatAHiddenGridExists() throws Exception {
        grant(entries(entry("role:model-manager", "*", "*", ALL, true)));
        token = BOSS;
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "eq"), model(id('5'), "CoreEquipment", SOUTH, T1, 1, "south"));
        assertThat(load(zip(model(id('6'), "DiagramLayout", "http://example.org/region", T1, 1, "shared", EQ, id('5'))), "application/zip", "kind=common").statusCode()).isEqualTo(201);
        grant(entries(entry("role:model-manager", "*", "*", ALL, true), entry("user:anna", "*", "*", ALL, false), entry("user:sam", "*", "DL", ALL, false)));
        var shared = "cgmes:common:DL:example.org_region";
        assertThat(as(ANNA, "GET", "/" + dataset + "/context", null).body()).contains(shared);
        assertThat(as(SAM, "GET", "/" + dataset + "/context", null).body()).doesNotContain(shared, "example.org_south", "example.org_north");
    }

    // [utest->dsn~permission-enforcement~1]
    @Test
    void aLinkDoesNotShowThatAHiddenGridExists() throws Exception {
        grant(entries(entry("role:model-manager", "*", "*", ALL, true), entry("role:modeler", "*", "DL", ALL, false)));
        token = BOSS;
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "eq"), model(id('6'), "DiagramLayout", SOUTH, T1, 1, "own"));
        var main = head(BOSS, "main");
        assertThat(branch(ANNA, "work").statusCode()).isEqualTo(201);
        var info = "cgmes:model-info:DL:example.org_south:20260101T003000Z";
        var answers = new ArrayList<String>();
        for (var grid : List.of("example.org_north:20260101T003000Z", "example.org_other:20260101T003000Z")) {
            json(update(ANNA, "work", "PREFIX : <https://arne-bdt.github.io/cimnemom/ns#> DELETE { GRAPH <" + info + "> { ?s <http://purl.org/dc/terms/requires> ?o } } "
                    + "INSERT { GRAPH <" + info + "> { ?s <" + WorkingData.USES.getURI() + "> <cgmes:model:EQ:" + grid + "#" + main + "> } } WHERE { GRAPH <" + info + "> { ?s a ?t OPTIONAL { ?s <http://purl.org/dc/terms/requires> ?o } } }"));
            var report = json(as(ANNA, "GET", "/" + dataset + "/context?branch=work", null));
            answers.add(report.get("missing") + " " + report.get("limited"));
            assertThat(report.toString()).doesNotContain(grid);
        }
        assertThat(answers.get(0)).isEqualTo(answers.get(1)).contains("true");
    }
}
