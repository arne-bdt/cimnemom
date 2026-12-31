package io.github.arnebdt.cimnemom.nmm;

import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.server.PathContainer;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import static org.assertj.core.api.Assertions.assertThat;

/** The answers of each function to a user without the right, for a missing dataset, and for incorrect input. */
@Timeout(120)
class EndpointTest extends PermissionTestBase {

    /**
     * One request for each function: the roles that can use it, the method, the path, and possibly the type and the body.
     * The roles are u (model user), m (modeler), M (model manager) and a (model administrator). A star is also a user without a role.
     * The body is correct. Thus only the dataset of the request can be the reason for an error.
     */
    private static final String REQUESTS = """
            umMa GET    /datasets
            a    PUT    /datasets/{d}
            mMa  DELETE /datasets/{d}
            mMa  POST   /datasets/{d}/load
            mMa  POST   /datasets/{d}/unload
            a    PUT    /datasets/{d}/content               application/json "OFFICIAL"
            a    GET    /datasets/{d}/type
            a    PUT    /datasets/{d}/type                  application/json "MASTER_DATA"
            umMa GET    /{d}/data
            umMa GET    /{d}/version/history
            umMa GET    /{d}/version/commits/{id}/saving
            umMa GET    /{d}/sparql?query=ASK%7B%7D
            umMa POST   /{d}/sparql                         application/sparql-query ASK{}
            mMa  POST   /{d}/update                         application/sparql-update INSERT DATA { GRAPH <urn:g> { <urn:a> <urn:b> 1 } }
            mMa  PUT    /{d}/data?graph=urn:g               text/turtle <urn:a> <urn:b> 1 .
            mMa  POST   /{d}/data?graph=urn:g               text/turtle <urn:a> <urn:b> 1 .
            mMa  DELETE /{d}/data?graph=urn:g
            mMa  POST   /{d}/version/commits                text/rdf-patch A <urn:a> <urn:b> <urn:c> <urn:g> .
            M    POST   /{d}/version/tags                   application/json {"name":"one"}
            mMa  POST   /{d}/version/branches               application/json {"name":"one"}
            mMa  DELETE /{d}/version/branches/one
            mMa  DELETE /{d}/version/branches/one/commits/{id}
            mMa  POST   /{d}/version/merge                  application/json {"into":"main","from":"one"}
            mMa  POST   /{d}/version/revert                 application/json {"commit":"{id}"}
            umMa POST   /{d}/shacl                          text/turtle <urn:a> <urn:b> 1 .
            umMa GET    /{d}/context
            umMa GET    /{d}/context/events
            umMa GET    /{d}/models/events
            umMa GET    /{d}/context/differences?with=branch%3Dmain
            umMa GET    /{d}/context/data?format=jelly
            mM   POST   /{d}/context/copy                   application/json {"scenarioTime":"2026-01-01T00:30:00Z"}
            umMa GET    /{d}/moves/targets
            umMa POST   /{d}/moves/preview                  application/json {"from":{"kind":"grid","mas":"http://example.org/north"},"to":{"kind":"grid","mas":"http://example.org/south"},"objects":[{"object":"urn:uuid:00000000-0000-0000-0000-000000000001"}]}
            mM   POST   /{d}/moves                          application/json {"from":{"kind":"grid","mas":"http://example.org/north"},"to":{"kind":"grid","mas":"http://example.org/south"},"objects":[{"object":"urn:uuid:00000000-0000-0000-0000-000000000001"}]}
            umMa POST   /{d}/moves/links                    application/json {"objects":["urn:uuid:00000000-0000-0000-0000-000000000001"]}
            umMa GET    /{d}/models
            mM   POST   /{d}/cimxml                         application/xml <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#"/>
            umMa GET    /{d}/cimxml
            umMa GET    /{d}/cimxml/log
            umMa GET    /{d}/study
            umMa GET    /{d}/study/cimxml
            mM   POST   /{d}/studies                        application/json {"name":"study","start":"2026-01-01T00:00:00Z","end":"2026-01-02T00:00:00Z"}
            umMa GET    /{d}/names/scada?mas=http%3A%2F%2Fexample.org%2Fnorth
            mM   PUT    /{d}/names/scada?mas=http%3A%2F%2Fexample.org%2Fnorth text/csv Identifier,External name{line}00000000-0000-0000-0000-000000000001,one
            mM   DELETE /{d}/names/scada?mas=http%3A%2F%2Fexample.org%2Fnorth
            umMa GET    /{d}/schemas
            a    POST   /{d}/schemas                        application/xml {schema}
            umMa GET    /{d}/supplied-profiles
            a    POST   /{d}/supplied-profiles/TimeSeriesMapping
            umMa GET    /{d}/time-resolutions
            a    PUT    /{d}/time-resolutions               application/json {"profiles":{}}
            umMa GET    /{d}/profile-types
            a    PUT    /{d}/profile-types                  application/json {"profiles":{}}
            umMa POST   /{d}/vocabulary-check               application/sparql-query ASK{}
            umMa GET    /{d}/profiles
            umMa GET    /{d}/profiles/EQ
            a    POST   /{d}/profiles                       text/turtle <urn:p> a <http://www.w3.org/ns/dx/prof/Profile> ; <http://www.w3.org/ns/dx/prof/hasToken> "EQ" .
            umMa GET    /{d}/rule-sets
            umMa GET    /{d}/gates
            a    PUT    /{d}/rule-sets                      application/json {"rules":[]}
            umMa GET    /{d}/validations
            umMa POST   /{d}/validations?rules=usual
            umMa GET    /{d}/validations/{id}
            umMa GET    /{d}/validations/{id}/report
            umMa GET    /{d}/change-sets
            umMa GET    /{d}/change-sets/{id}
            mM   POST   /{d}/change-sets                    application/json {"branch":"one","title":"x"}
            mM   POST   /{d}/change-sets/{id}               application/json {"status":"REJECTED"}
            umMa GET    /{d}/projects
            umMa GET    /{d}/projects/{id}
            mM   POST   /{d}/projects                       application/json {"title":"x","target":"2030-01-01"}
            mM   POST   /{d}/projects/{id}                  application/json {"title":"x"}
            mM   DELETE /{d}/projects/{id}
            mM   POST   /{d}/projects/{id}/update           application/json {}
            umMa POST   /{d}/projects/grid                  application/json {"date":"2030-01-01"}
            umMa GET    /modules
            umMa GET    /limits
            umMa GET    /calculations
            umMa GET    /{d}/calculations
            umMa GET    /{d}/calculations/{id}
            mM   POST   /{d}/calculations                   application/json {"module":"test"}
            mM   POST   /{d}/calculations/{id}/stop
            mM   DELETE /{d}/calculations/{id}
            umMa GET    /{d}/workflows
            a    PUT    /{d}/workflows/check                application/json {"format":1,"name":"check","title":"x","appliesTo":"MASTER_DATA","triggers":[{"type":"MANUAL"}],"steps":[{"id":"a","title":"x","task":"service/VALIDATE","parameters":{"ruleSet":"x"}}]}
            a    DELETE /{d}/workflows/check
            a    GET    /{d}/workflows/options
            a    POST   /{d}/workflows/check/examination    application/json {}
            a    PUT    /{d}/workflows/check/approval       application/json {"definition":"x"}
            mM   POST   /{d}/runs                           application/json {"workflow":"check"}
            umMa GET    /runs
            umMa GET    /runs/{id}
            umMa GET    /runs/events
            mMa  POST   /runs/{id}/stop
            mM   POST   /runs/{id}/continue
            umMa GET    /delivery-archives
            a    PUT    /delivery-archives/one              application/json {"profiles":["EQ"],"longestSet":"PT1H"}
            a    DELETE /delivery-archives/one
            mM   POST   /delivery-archives/one/runs
            mM   POST   /delivery-archives/one/runs/{id}/files application/xml <a/>
            mM   POST   /delivery-archives/one/runs/{id}/end
            umMa GET    /delivery-archives/one/runs
            umMa GET    /delivery-archives/one/runs/{id}
            M    DELETE /delivery-archives/one/runs/{id}
            umMa GET    /delivery-archives/one/sets?from=2026-01-01T00:00:00Z&to=2026-01-02T00:00:00Z
            umMa GET    /delivery-archives/one/overview?from=2026-01-01T00:00:00Z&to=2026-01-02T00:00:00Z
            umMa GET    /delivery-archives/one/models/1/file
            *    GET    /session
            *    GET    /notice
            *    POST   /session/notice                     application/json {"text":""}
            a    PUT    /notice                             application/json {"text":""}
            *    GET    /settings
            *    PUT    /settings/names                     application/json "readable"
            *    DELETE /settings/names
            a    PUT    /settings/names/default             application/json {"value":"readable","canChange":true}
            a    GET    /permissions
            a    GET    /permissions/history
            a    PUT    /permissions                        application/json {"grants":[]}
            """;
    /** The dataset exists, but something in the request is wrong: the expected status, the role, the method, the path, and possibly the type and the body. */
    private static final String INCORRECT = """
            400 M POST   /{d}/studies                       application/json {"name":"a/b","start":"2026-01-01T00:00:00Z","end":"2026-01-02T00:00:00Z"}
            400 M POST   /{d}/studies                       application/json {"name":"","start":"2026-01-01T00:00:00Z","end":"2026-01-02T00:00:00Z"}
            400 M POST   /{d}/studies                       application/json {"name":"..","start":"2026-01-01T00:00:00Z","end":"2026-01-02T00:00:00Z"}
            400 M POST   /{d}/studies                       application/json {"name":"a b","start":"2026-01-01T00:00:00Z","end":"2026-01-02T00:00:00Z"}
            400 M POST   /{d}/studies                       application/json {"name":"study","start":"2026-01-02T00:00:00Z","end":"2026-01-02T00:00:00Z"}
            400 M POST   /{d}/studies                       application/json {"name":"study","start":"2026-01-01T00:00:00Z","end":"2026-01-02T00:00:00Z","omit":[null]}
            400 M POST   /{d}/studies                       application/json {"name":"study","start":"2026-01-01T00:00:00Z","end":"2026-01-02T00:00:00Z","mas":[null]}
            404 M POST   /{d}/studies                       application/json {"name":"study","start":"2026-01-01T00:00:00Z","end":"2026-01-02T00:00:00Z","mas":["http://example.org/other"]}
            400 a PUT    /{d}/rule-sets                     application/json {"rules":[null]}
            400 a PUT    /{d}/rule-sets                     application/json {"rules":[{"name":"a","shapes":["none"]}]}
            400 a PUT    /{d}/time-resolutions              application/json {"profiles":{"EQ":null}}
            400 a PUT    /{d}/workflows/check               application/json {"format":1,"steps":[null]}
            404 a DELETE /{d}/workflows/none
            404 a PUT    /{d}/workflows/none/approval      application/json {"definition":"x"}
            400 a PUT    /{d}/time-resolutions              application/json {"timeZone":"Mars","profiles":{"EQ":"daily"}}
            400 a PUT    /settings/names/default            application/json {"value":null,"canChange":true}
            400 a PUT    /datasets/{d}/content              application/json "STUDY"
            400 a PUT    /datasets/{d}/type                 application/json "OTHER"
            400 a PUT    /datasets/{d}/type                 application/json null
            400 a PUT    /{d}/profile-types                 application/json {"profiles":{"EQ":null}}
            400 a PUT    /{d}/profile-types                 application/json {"profiles":{"EQ":"static"}}
            400 M POST   /{d}/change-sets                   application/json {"branch":null,"title":"x"}
            404 M POST   /{d}/change-sets                   application/json {"branch":"none","title":"x"}
            400 u POST   /{d}/projects/grid                 application/json {"date":null}
            400 u POST   /{d}/projects/grid                 application/json {"projects":[null]}
            400 M POST   /{d}/calculations                  application/json {"module":"none"}
            400 M POST   /{d}/calculations                  application/json {"module":"none","scenarioTimes":[null]}
            400 M POST   /{d}/calculations?start=2026-01-01T00:00:00Z application/json {"module":"none"}
            400 M POST   /{d}/context/copy                  application/json {"scenarioTime":"tomorrow"}
            400 u POST   /{d}/moves/preview                 application/json {"objects":[null]}
            400 u POST   /{d}/moves/links                   application/json {}
            400 u POST   /{d}/moves/links                   application/json {"objects":[]}
            400 u POST   /{d}/moves/links                   application/json {"objects":[null]}
            400 u POST   /{d}/moves/links                   application/json {"objects":["urn:x> } #"]}
            400 u POST   /{d}/moves/preview                 application/json {"from":{"kind":"x","mas":"y"}}
            400 M POST   /{d}/moves                         application/json {"from":{"kind":"grid","mas":"http://example.org/north"},"to":{"kind":"grid","mas":"http://example.org/south"},"objects":[{"object":"urn:uuid:00000000-0000-0000-0000-000000000001"}]}
            400 M POST   /{d}/context/copy?start=2026-01-01T00:00:00Z application/json {"scenarioTime":"2026-01-02T00:30:00Z"}
            400 M POST   /{d}/version/branches              application/json {"name":"a b"}
            400 M POST   /{d}/version/merge                 application/json {"into":"main"}
            400 M POST   /{d}/version/revert                application/json {}
            400 u GET    /{d}/change-sets?limit=1001
            400 u GET    /{d}/change-sets/x
            400 u GET    /{d}/validations?limit=0
            400 u GET    /{d}/validations?limit=1001
            400 u POST   /{d}/validations
            404 u POST   /{d}/validations?rules=none
            400 u POST   /{d}/validations?rules=none&start=2026-01-01T00:00:00Z
            400 a GET    /permissions/history?limit=0
            400 a GET    /permissions/history?limit=1001
            400 u GET    /{d}/context/differences?with=branch%3Dmain&limit=1001
            400 u GET    /{d}/context/differences?with=branch%3Dmain&graph=a
            404 u GET    /{d}/context/differences?with=branch%3Dnone
            400 u GET    /{d}/context/data?format=xml
            400 u GET    /{d}/context?commit=x
            404 u GET    /{d}/context?commit={id}
            404 u GET    /{d}/context?tag=none
            400 u GET    /{d}/context/events?since=x
            400 u GET    /runs/events?since=x
            404 u GET    /{d}/context/events?branch=none
            404 u GET    /{d}/cimxml?graph=urn:none
            404 u GET    /{d}/study/cimxml
            400 u GET    /{d}/names/scada?mas=
            404 u GET    /{d}/names/none?mas=http://example.org/north
            404 M DELETE /{d}/names/none?mas=http://example.org/north
            400 M PUT    /{d}/names/scada?mas=http://example.org/north text/csv a;b;c
            400 a POST   /{d}/profiles                      text/turtle <urn:p> a <urn:q> .
            400 a POST   /{d}/profiles                      application/zip this is no archive
            400 a POST   /{d}/schemas                       application/zip this is no archive
            400 M POST   /{d}/cimxml                        application/zip this is no archive
            404 a POST   /{d}/supplied-profiles/none
            400 M POST   /{d}/cimxml?disable=urn:x          application/xml <a/>
            400 M POST   /{d}/cimxml?kind=x                 application/xml <a/>
            400 M POST   /{d}/cimxml?save=later             application/xml <a/>
            400 u GET    /{d}/version/commits/{id}/saving?wait=61
            400 M DELETE /{d}/version/branches/main
            404 M POST   /datasets/{d}/load?branch=none
            400 m POST   /session/notice                    application/json {"text":"x"}
            """;
    /** These lists come from the database of this service. It does not ask the store if the dataset exists. */
    private static final List<String> EMPTY_LISTS = List.of("GET /{d}/change-sets", "GET /{d}/projects", "GET /{d}/calculations");
    private static final String ID = new UUID(0, 1).toString();
    private static final String GUEST = LOGIN.token("guest", List.of());

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping mappings;

    private record Line(String roles, String method, String path, String type, String body) {

        static Line of(String text) {
            var items = text.split("\\s+", 5);
            return new Line(items[0], items[1], items[2].replace("{id}", ID), items.length > 3 ? items[3] : null,
                    items.length > 4 ? items[4].replace("{id}", ID).replace("{line}", "\n") : null);
        }

        /** The tokens of the users that can or cannot use the function. */
        List<String> users(boolean canUse) {
            var users = new ArrayList<String>();
            if (!roles.equals("*")) {
                Stream.of(READER, ANNA, MANAGER, ADMIN).filter(user -> roles.contains(letter(user)) == canUse).forEach(users::add);
            }
            if (roles.equals("*") == canUse) {
                users.add(GUEST);
            }
            return users;
        }

        private static String letter(String user) {
            return user == READER ? "u" : user == ANNA ? "m" : user == MANAGER ? "M" : "a";
        }

        @Override
        public String toString() {
            return method + " " + path;
        }
    }

    private static final List<Line> LINES = REQUESTS.lines().map(Line::of).toList();

    /** The rights of the role must be the only limit. Thus each role gets the permissions for all data. */
    @BeforeEach
    void load() throws Exception {
        grant(entries(entry("role:model-user", "*", "*", "[\"READ\"]", false), entry("role:modeler", "*", "*", ALL, false), entry("role:model-manager", "*", "*", ALL, true),
                entry("role:model-administrator", "*", "*", "[\"READ\"]", false)));
        loadSecret();
    }

    private HttpResponse<String> send(String user, Line line, String dataset) throws Exception {
        return send(user, line, dataset, line.body());
    }

    private HttpResponse<String> send(String user, Line line, String dataset, String body) throws Exception {
        var path = line.path().replace("{d}", dataset);
        if (body != null && body.equals("{schema}")) {
            try (var files = Files.list(Path.of("tests/nmm/resources/schemas/small"))) {
                body = Files.readString(files.sorted().findFirst().orElseThrow());
            }
        }
        return line.type() == null ? as(user, line.method(), path, body) : as(user, line.method(), path, body, "Content-Type", line.type());
    }

    /** What a request without a permission must not change. */
    private List<String> state() throws Exception {
        var state = new ArrayList<String>();
        for (var path : List.of("/datasets", "/" + dataset + "/version/refs", "/" + dataset + "/change-sets", "/" + dataset + "/projects", "/" + dataset + "/validations", "/permissions", "/notice",
                "/session?dataset=" + dataset)) {
            state.add(as(ADMIN, "GET", path, null).body());
        }
        return state;
    }

    // [utest->dsn~roles~2]
    @Test
    void aUserWithoutTheRightChangesAndReadsNothing() throws Exception {
        var before = state();
        for (var line : LINES) {
            for (var user : line.users(false)) {
                var response = send(user, line, dataset);
                assertThat(response.statusCode()).as(line + " " + response.body()).isEqualTo(403);
                assertProblem(response, 403, "forbidden");
            }
            assertThat(send(null, line, dataset).statusCode()).as(line.toString()).isEqualTo(401);
        }
        assertThat(state()).isEqualTo(before);
    }

    /** A new function must have a line in the list above. Then the other tests examine it also. */
    // [utest->dsn~roles~2]
    @Test
    void theListContainsEachFunction() {
        for (var mapping : mappings.getHandlerMethods().entrySet()) {
            if (mapping.getValue().getBeanType().getName().startsWith("org.springframework.")) {
                continue;
            }
            for (var pattern : mapping.getKey().getPathPatternsCondition().getPatterns()) {
                for (var method : mapping.getKey().getMethodsCondition().getMethods()) {
                    // The function for GET also answers HEAD.
                    var name = method.name().equals("HEAD") ? "GET" : method.name();
                    assertThat(LINES).as(name + " " + pattern).anyMatch(line -> line.method().equals(name)
                            && pattern.matches(PathContainer.parsePath(line.path().replaceFirst("\\?.*", "").replace("{d}", "grid"))));
                }
            }
        }
    }

    // [utest->dsn~error-responses~1]
    // [utest->dsn~official-data~2]
    @Test
    void aMissingDatasetIsAnError() throws Exception {
        var missing = "d" + UUID.randomUUID();
        for (var line : LINES) {
            if (!line.path().contains("{d}") || line.toString().equals("PUT /datasets/{d}")) {
                continue;
            }
            var response = send(line.users(true).getLast(), line, missing);
            if (EMPTY_LISTS.contains(line.toString())) {
                assertThat(response.body()).as(line.toString()).isEqualTo("[]");
            } else {
                assertThat(response.statusCode()).as(line + " " + response.body()).isEqualTo(404);
                assertProblem(response, 404, "not_found");
            }
        }
        assertThat(as(ADMIN, "GET", "/datasets", null).body()).contains(dataset).doesNotContain(missing);
    }

    // [utest->dsn~error-responses~1]
    @Test
    void incorrectInputGetsAnAnswerThatTheUserCanUnderstand() throws Exception {
        var before = state();
        for (var line : LINES) {
            if (JSON.equals(line.type())) {
                for (var body : List.of("", "[", "null", "[null]")) {
                    var response = send(line.users(true).getLast(), line, dataset, body);
                    assertThat(response.statusCode()).as(line + " " + body + " " + response.body()).isEqualTo(400);
                    assertProblem(response, 400, "invalid");
                }
            }
        }
        for (var text : INCORRECT.lines().toList()) {
            int status = Integer.parseInt(text.substring(0, 3));
            var line = Line.of(text.substring(4));
            var response = send(line.users(true).getFirst(), line, dataset);
            assertThat(response.statusCode()).as(line + " " + line.body() + " " + response.body()).isEqualTo(status);
            assertProblem(response, status, status == 404 ? "not_found" : "invalid");
        }
        assertThat(state()).isEqualTo(before);
    }
}
