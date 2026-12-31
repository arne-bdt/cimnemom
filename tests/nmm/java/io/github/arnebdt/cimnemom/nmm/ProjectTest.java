package io.github.arnebdt.cimnemom.nmm;

import java.net.http.HttpResponse;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.SpringBootTest;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/** Projects in branches: their status, their comparison with the parent and with other projects, and the grid of the future. */
@SpringBootTest(classes = NmmApplication.class, properties = {"spring.config.name=nmm",
        "nmm.schemas-directory=tests/nmm/resources/schemas/cgmes-3.0", "nmm.project-interval=300ms", "nmm.project-references=5"}, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ProjectTest extends GridTestBase {

    private static final String OLD = "cgmes:model:EQ:example.org_north:20260101T003000Z";
    private static final String NEW = "cgmes:model:EQ:example.org_north:20260101T013000Z";
    private static final String CIM = "http://iec.ch/TC57/CIM100#";
    private static final String STATION = "urn:uuid:aaaaaaaa-0000-4000-8000-000000000001";
    private static final String OTHER_STATION = "urn:uuid:aaaaaaaa-0000-4000-8000-000000000002";
    private static final String WIND = "urn:uuid:aaaaaaaa-0000-4000-8000-000000000003";

    @BeforeEach
    void loadGrid() throws Exception {
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "eq"));
        update("main", insert(OLD, station(STATION, "Station A") + station(OTHER_STATION, "Station B")));
    }

    private static String station(String id, String name) {
        return "<" + id + "> a cim:Substation ; cim:IdentifiedObject.name '" + name + "' . ";
    }

    private static String insert(String graph, String data) {
        return "INSERT DATA { GRAPH <" + graph + "> { " + data + " } }";
    }

    private static String set(String graph, String object, String property, String value) {
        return "DELETE { GRAPH <" + graph + "> { <" + object + "> cim:" + property + " ?o } } INSERT { GRAPH <" + graph + "> { <" + object + "> cim:" + property + " '" + value
                + "' } } WHERE { OPTIONAL { GRAPH <" + graph + "> { <" + object + "> cim:" + property + " ?o } } }";
    }

    private static String delete(String graph, String object) {
        return "DELETE WHERE { GRAPH <" + graph + "> { <" + object + "> ?p ?o } }";
    }

    private HttpResponse<String> tryUpdate(String branch, String update) throws Exception {
        return send("POST", "/" + dataset + "/update?branch=" + branch, "PREFIX cim: <" + CIM + "> " + update, "Content-Type", "application/sparql-update");
    }

    private void update(String branch, String update) throws Exception {
        var response = tryUpdate(branch, update);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
    }

    private static JsonNode json(HttpResponse<String> response) {
        assertThat(response.statusCode()).as(response.body()).isBetween(200, 299);
        return JsonMapper.shared().readTree(response.body());
    }

    private HttpResponse<String> post(String path, String body) throws Exception {
        return send("POST", "/" + dataset + path, body.replace('\'', '"'), "Content-Type", "application/json");
    }

    /** Make a project and return its identifier. The branch has the name of the title. */
    private String project(String title, String target, String more) throws Exception {
        return json(post("/projects", "{'title':'" + title + "','branch':'" + title + "','target':'" + target + "'" + more + "}")).get("id").asString();
    }

    /** The comparison with other projects is complete only if the service examined their newest versions. It does this in the background. */
    private JsonNode get(String id) throws Exception {
        for (int i = 0; ; i++) {
            var view = json(send("GET", "/" + dataset + "/projects/" + id, null));
            if (!view.has("checks") || !view.get("checks").get("isOld").asBoolean() && !view.get("checks").get("isWaiting").asBoolean()) {
                return view;
            }
            assertThat(i).as(view.toString()).isLessThan(400);
            Thread.sleep(50);
        }
    }

    private String head(String branch) throws Exception {
        return json(send("GET", "/" + dataset + "/version/branches/" + branch, null)).get("commit").asString();
    }

    private void agree(String id, String branch) throws Exception {
        assertThat(json(post("/projects/" + id, "{'status':'AGREED','commit':'" + head(branch) + "'}")).get("status").asString()).isEqualTo("AGREED");
    }

    private HttpResponse<String> merge(String branch) throws Exception {
        return post("/version/merge", "{'into':'main','from':'" + branch + "'}");
    }

    private String names(String graph, String branch) throws Exception {
        return query("PREFIX cim: <" + CIM + "> SELECT ?n { GRAPH <" + graph + "> { ?s cim:IdentifiedObject.name ?n } } ORDER BY ?n", "&branch=" + branch).replace("\n", " ").strip();
    }

    private static List<String> kinds(JsonNode view) {
        var kinds = new ArrayList<String>();
        view.get("checks").get("findings").forEach(finding -> kinds.add(finding.get("kind").asString()));
        return kinds;
    }

    /** The same grid one hour later, with a different name of its first object. */
    private void loadNewerModel() throws Exception {
        load(model(id('7'), "CoreEquipment", NORTH, T2, 2, "eq 2"));
        update("main", insert(NEW, station(STATION, "Station A") + station(OTHER_STATION, "Station B")));
    }

    // [utest->dsn~project-records~1]
    // [utest->dsn~project-status~3]
    @Test
    void aProjectHasABranchAndAStatus() throws Exception {
        var created = json(post("/projects", "{'title':' Windpark Süd / 1 ','target':'2030-06-30','type':'Wind','comment':'First idea'}"));
        var id = created.get("id").asString();
        assertThat(created.get("branch").asString()).isEqualTo("project-windpark-sud-1");
        assertThat(created.get("parent").asString()).isEqualTo("main");
        assertThat(created.get("status").asString()).isEqualTo("PLANNED");
        assertThat(json(post("/projects", "{'title':'Windpark Süd 1','target':'2030-06-30'}")).get("branch").asString()).isEqualTo("project-windpark-sud-1-2");
        assertProblem(post("/projects", "{'title':'x','branch':'project-windpark-sud-1','target':'2030-06-30'}"), 409, "exists");
        assertProblem(post("/projects", "{'title':'x','branch':'main','target':'2030-06-30'}"), 400, "invalid");
        assertProblem(post("/projects", "{'title':'x'}"), 400, "invalid");
        assertProblem(post("/projects", "{'title':'x','target':'2030-06-30','parent':'nothing'}"), 400, "invalid");

        var changed = json(post("/projects/" + id, "{'target':'2031-01-01','type':'','comment':'Later'}"));
        assertThat(changed.has("type")).isFalse();
        assertThat(changed.get("history").get(1).get("values").toString()).isEqualTo("{\"target\":\"2031-01-01\",\"type\":\"\"}");
        assertProblem(post("/projects/" + id, "{'status':'IN_OPERATION'}"), 412, "precondition_failed");
        assertProblem(post("/projects/" + id, "{'status':'AGREED'}"), 400, "invalid");
        var first = head("project-windpark-sud-1");
        agree(id, "project-windpark-sud-1");
        assertThat(get(id).get("isChangedAfterAgreement").asBoolean()).isFalse();
        update("project-windpark-sud-1", insert(OLD, station(WIND, "Wind")));
        assertThat(get(id).get("isChangedAfterAgreement").asBoolean()).isTrue();
        assertProblem(post("/projects/" + id, "{'status':'AGREED','commit':'" + first + "'}"), 412, "precondition_failed");

        assertThat(merge("project-windpark-sud-1").statusCode()).isEqualTo(200);
        var done = get(id).get("project");
        assertThat(done.get("status").asString()).isEqualTo("IN_OPERATION");
        assertThat(done.get("merged").asString()).isEqualTo(head("main"));
        assertProblem(tryUpdate("project-windpark-sud-1", set(OLD, WIND, "IdentifiedObject.name", "x")), 412, "precondition_failed");
        assertProblem(post("/projects/" + id, "{'title':'x'}"), 412, "precondition_failed");
        assertProblem(send("DELETE", "/" + dataset + "/projects/" + id, null), 412, "precondition_failed");
    }

    // [utest->dsn~project-status~3]
    @Test
    void aProjectCannotWaitForItself() throws Exception {
        var a = project("a", "2030-01-01", "");
        var b = project("b", "2030-01-01", ",'needs':['" + a + "']");
        var c = project("c", "2030-01-01", ",'parent':'b'");
        assertProblem(post("/projects/" + a, "{'needs':['" + b + "']}"), 400, "invalid");
        assertProblem(post("/projects/" + a, "{'parent':'c'}"), 400, "invalid");
        assertProblem(send("DELETE", "/" + dataset + "/projects/" + a, null), 412, "precondition_failed");

        // After the merge of the parent, the changes go into the next branch.
        update("b", insert(OLD, station(WIND, "Wind")));
        assertThat(merge("b").statusCode()).isEqualTo(200);
        assertThat(get(c).get("project").get("parent").asString()).isEqualTo("main");

        // The history of a project stays after the deletion of its branch. A new branch can have the same name.
        assertThat(send("DELETE", "/" + dataset + "/version/branches/c", null).statusCode()).isEqualTo(204);
        assertThat(get(c).get("project").get("status").asString()).isEqualTo("CANCELLED");
        assertThat(get(c).get("project").get("closed").asBoolean()).isTrue();
        project("c", "2030-01-01", "");
        json(post("/projects/" + a, "{'status':'CANCELLED'}"));
        assertThat(send("GET", "/" + dataset + "/projects/" + a, null).statusCode()).isEqualTo(200);
    }

    // [utest->dsn~project-transfer~3]
    // [utest->dsn~project-update~1]
    // [utest->dsn~project-checks~4]
    @Test
    void theChangesGoIntoANewerModelOfTheParent() throws Exception {
        var id = project("wind", "2030-01-01", "");
        update("wind", insert(OLD, station(WIND, "Wind")) + ";" + set(OLD, STATION, "IdentifiedObject.name", "Station A with wind") + ";" + delete(OLD, OTHER_STATION));
        agree(id, "wind");
        assertThat(kinds(get(id))).isEmpty();
        loadNewerModel();

        var view = get(id);
        assertThat(kinds(view)).containsExactly("NEWER_MODEL");
        assertThat(view.get("checks").get("findings").get(0).get("graph").asString()).isEqualTo(NEW);
        assertThat(view.get("checks").get("findings").get(0).get("from").asString()).isEqualTo(OLD);
        // A usual merge would change only the older model, and nobody would see the project in the newer one.
        assertProblem(merge("wind"), 412, "precondition_failed");

        assertThat(json(post("/projects/" + id + "/update", "{}")).get("isChanged").asBoolean()).isTrue();
        assertThat(names(NEW, "wind")).isEqualTo("n Station A with wind Wind eq 2");
        assertThat(names(OLD, "wind")).isEqualTo("n Station A Station B eq");
        view = get(id);
        assertThat(kinds(view)).isEmpty();
        assertThat(view.get("isChangedAfterAgreement").asBoolean()).isFalse();
        assertThat(json(post("/projects/" + id + "/update", "{}")).get("isChanged").asBoolean()).isFalse();

        assertThat(merge("wind").statusCode()).isEqualTo(200);
        assertThat(names(NEW, "main")).isEqualTo("n Station A with wind Wind eq 2");
        assertThat(get(id).get("project").get("status").asString()).isEqualTo("IN_OPERATION");
        // The new content is a new version of the model.
        assertThat(context("scenarioTime=" + T2 + "&mas=" + encode(NORTH)).toString()).contains(head("main"));
    }

    // [utest->dsn~project-transfer~3]
    // [utest->dsn~project-update~1]
    @Test
    void aPersonDecidesAboutConflicts() throws Exception {
        var id = project("wind", "2030-01-01", "");
        update("wind", set(OLD, STATION, "IdentifiedObject.name", "mine") + ";" + set(OLD, STATION, "IdentifiedObject.description", "free") + ";"
                + set(OLD, OTHER_STATION, "IdentifiedObject.name", "used"));
        update("main", set(OLD, STATION, "IdentifiedObject.name", "theirs") + ";" + delete(OLD, OTHER_STATION));
        var before = head("wind");
        var view = get(id);
        assertThat(kinds(view)).containsExactly("VALUE", "DELETED_IN_PARENT");
        var value = view.get("checks").get("findings").get(0);
        assertThat(value.get("before").get(0).get("value").asString()).isEqualTo("Station A");
        assertThat(value.get("project").get(0).get("value").asString()).isEqualTo("mine");
        assertThat(value.get("other").get(0).get("value").asString()).isEqualTo("theirs");
        assertThat(view.get("checks").get("counts").get("PARENT").get("CONFLICT").asInt()).isEqualTo(2);

        var problem = post("/projects/" + id + "/update", "{}");
        assertProblem(problem, 409, "merge_conflict");
        assertThat(JsonMapper.shared().readTree(problem.body()).get("conflicts").size()).isEqualTo(2);
        assertThat(head("wind")).isEqualTo(before);

        var choice = "{'graph':'" + OLD + "','subject':'%s','predicate':'%s','use':'%s'}";
        var type = "http://www.w3.org/1999/02/22-rdf-syntax-ns#type";
        json(post("/projects/" + id + "/update", "{'choices':[" + choice.formatted(STATION, CIM + "IdentifiedObject.name", "PARENT") + ","
                + choice.formatted(OTHER_STATION, type, "PROJECT") + "]}"));
        assertThat(names(OLD, "wind")).isEqualTo("n eq theirs used");
        assertThat(query("SELECT ?d { GRAPH <" + OLD + "> { ?s <" + CIM + "IdentifiedObject.description> ?d } }", "&branch=wind")).isEqualTo("d\nfree\n");
        assertThat(query("SELECT ?t { GRAPH <" + OLD + "> { <" + OTHER_STATION + "> a ?t } }", "&branch=wind")).contains("Substation");
        assertThat(kinds(get(id))).isEmpty();
        assertThat(merge("wind").statusCode()).isEqualTo(200);
    }

    // [utest->dsn~project-transfer~3]
    @Test
    void theParentDeletesWhatTheProjectUses() throws Exception {
        var id = project("wind", "2030-01-01", "");
        update("wind", insert(OLD, station(WIND, "Wind") + "<" + WIND + "> cim:Test.uses <" + OTHER_STATION + "> .") + ";" + delete(OLD, STATION));
        update("main", delete(OLD, OTHER_STATION) + ";" + insert(OLD, "<urn:uuid:new> a cim:Substation ; cim:Test.uses <" + STATION + "> ."));
        var view = get(id);
        assertThat(kinds(view)).containsExactlyInAnyOrder("MISSING_OBJECT", "STILL_USED");
        view.get("checks").get("findings").forEach(finding -> assertThat(finding.get("severity").asString()).isEqualTo("WARNING"));
        // These findings do not stop a merge.
        assertThat(merge("wind").statusCode()).isEqualTo(200);
    }

    /** Without these findings, a planner thinks that the check found no problem. */
    // [utest->dsn~project-transfer~3]
    // [utest->dsn~project-checks~4]
    @Test
    void theServiceTellsThatItDidNotExamineTheReferences() throws Exception {
        var others = new StringBuilder();
        for (int i = 0; i < 6; i++) {
            others.append(station("urn:uuid:bbbbbbbb-0000-4000-8000-00000000000" + i, "Other " + i));
        }
        update("main", insert(OLD, others.toString()));
        var uses = project("uses", "2030-01-01", "");
        var deletes = project("deletes", "2030-01-01", "");
        update("uses", insert(OLD, station(WIND, "Wind")));
        for (int i = 0; i < 6; i++) {
            assertThat(kinds(get(uses))).doesNotContain("MISSING_NOT_EXAMINED");
            assertThat(kinds(get(deletes))).doesNotContain("USED_NOT_EXAMINED");
            update("uses", insert(OLD, "<" + WIND + "> cim:Test.uses <urn:uuid:bbbbbbbb-0000-4000-8000-00000000000" + i + "> ."));
            update("deletes", delete(OLD, "urn:uuid:bbbbbbbb-0000-4000-8000-00000000000" + i));
        }
        assertThat(kinds(get(uses))).contains("MISSING_NOT_EXAMINED").doesNotContain("MISSING_OBJECT");
        var view = get(deletes);
        assertThat(kinds(view)).contains("USED_NOT_EXAMINED");
        var finding = view.get("checks").get("findings").get(kinds(view).indexOf("USED_NOT_EXAMINED"));
        assertThat(finding.get("severity").asString()).isEqualTo("WARNING");
        assertThat(finding.get("check").asString()).isEqualTo("PARENT");
        // The finding does not stop a merge.
        assertThat(merge("uses").statusCode()).isEqualTo(200);
    }

    // [utest->dsn~project-comparison~1]
    // [utest->dsn~project-checks~4]
    @Test
    void openProjectsAreComparedWithEachOther() throws Exception {
        var a = project("a", "2030-01-01", "");
        var b = project("b", "2031-01-01", "");
        var c = project("c", "2029-01-01", ",'needs':['" + a + "']");
        var child = project("child", "2032-01-01", ",'parent':'a'");
        update("a", set(OLD, STATION, "IdentifiedObject.name", "a"));
        update("b", set(OLD, STATION, "IdentifiedObject.name", "b") + ";" + insert(OLD, station(WIND, "Wind") + "<" + WIND + "> cim:Test.uses <" + OTHER_STATION + "> ."));
        update("c", delete(OLD, OTHER_STATION) + ";" + set(OLD, STATION, "IdentifiedObject.description", "c"));
        json(post("/projects/" + child + "/update", "{}"));
        update("child", set(OLD, STATION, "IdentifiedObject.name", "child"));
        for (var id : List.of(a, b, c, child)) {
            get(id);
        }
        var view = get(a);
        assertThat(kinds(view)).containsExactly("OTHER_VALUE", "SAME_OBJECT");
        assertThat(view.get("checks").get("findings").get(0).get("with").asString()).isEqualTo(b);
        assertThat(view.get("checks").get("findings").get(0).get("other").get(0).get("value").asString()).isEqualTo("b");
        assertThat(kinds(get(b))).containsExactlyInAnyOrder("OTHER_VALUE", "OTHER_VALUE", "OTHER_DELETES", "SAME_OBJECT");
        assertThat(kinds(get(c))).contains("OTHER_USES", "NEEDS_LATER");

        // The list contains only the numbers, and it can show the projects that change one object.
        var list = json(send("GET", "/" + dataset + "/projects", null));
        assertThat(list.size()).isEqualTo(4);
        assertThat(list.get(0).get("checks").has("findings")).isFalse();
        assertThat(list.get(0).get("checks").get("counts").get("PROJECTS").get("CONFLICT").asInt()).isEqualTo(1);
        assertThat(json(send("GET", "/" + dataset + "/projects?object=" + encode(WIND), null)).size()).isEqualTo(1);

        json(post("/projects/" + a, "{'status':'CANCELLED'}"));
        assertThat(kinds(get(b))).containsExactlyInAnyOrder("OTHER_VALUE", "OTHER_DELETES", "SAME_OBJECT");
        assertThat(kinds(get(c))).contains("NEEDS_CANCELLED").doesNotContain("NEEDS_LATER");
        assertThat(get(a).has("checks")).isFalse();

        json(post("/projects/" + b, "{'target':'" + LocalDate.now(ZoneOffset.UTC) + "'}"));
        assertThat(kinds(get(b))).contains("DUE");
    }

    // [utest->dsn~project-checks~4]
    @Test
    void theServiceExaminesProjectsInTheBackground() throws Exception {
        var id = project("wind", "2030-01-01", "");
        update("wind", set(OLD, STATION, "IdentifiedObject.name", "mine"));
        update("main", set(OLD, STATION, "IdentifiedObject.name", "theirs"));
        var end = System.nanoTime() + 20_000_000_000L;
        JsonNode checks;
        do {
            Thread.sleep(50);
            checks = json(send("GET", "/" + dataset + "/projects", null)).get(0).get("checks");
        } while ((checks.get("isOld").asBoolean() || checks.get("isWaiting").asBoolean()) && System.nanoTime() < end);
        assertThat(checks.get("commit").asString()).isEqualTo(head("wind"));
        assertThat(checks.get("counts").get("PARENT").get("CONFLICT").asInt()).as(id).isEqualTo(1);
    }

    // [utest->dsn~future-grid~2]
    @Test
    void theGridOfADateContainsTheAgreedProjects() throws Exception {
        var wind = project("wind", "2030-01-01", "");
        var transformer = project("transformer", "2031-01-01", "");
        var conflict = project("conflict", "2031-06-01", "");
        update("wind", insert(OLD, station(WIND, "Wind")) + ";" + set(OLD, STATION, "IdentifiedObject.name", "A with wind"));
        update("transformer", set(OLD, OTHER_STATION, "IdentifiedObject.name", "B with transformer"));
        update("conflict", set(OLD, STATION, "IdentifiedObject.name", "different"));
        agree(wind, "wind");
        agree(conflict, "conflict");
        var step = project("step", "2031-07-01", ",'parent':'conflict'");
        agree(step, "step");
        // The agreement does not apply to later changes.
        update("wind", set(OLD, WIND, "IdentifiedObject.name", "Wind without agreement"));
        // The projects also apply to a newer model.
        loadNewerModel();

        var grid = json(post("/projects/grid", "{'date':'2030-12-31'}"));
        assertThat(grid.get("projects").toString()).isEqualTo("[\"" + wind + "\"]");
        assertThat(names(NEW, grid.get("branch").asString())).isEqualTo("n A with wind Station B Wind eq 2");
        assertThat(json(post("/projects/grid", "{'date':'2030-06-30'}")).get("branch")).isEqualTo(grid.get("branch"));
        assertThat(json(post("/projects/grid", "{'date':'2029-12-31'}")).get("projects").isEmpty()).isTrue();

        grid = json(post("/projects/grid", "{'date':'2031-12-31','planned':true}"));
        assertThat(grid.get("projects").toString()).isEqualTo("[\"" + wind + "\",\"" + transformer + "\"]");
        assertThat(names(NEW, grid.get("branch").asString())).isEqualTo("n A with wind B with transformer Wind eq 2");
        assertThat(grid.get("leftOut").get(0).get("reason").asString()).isEqualTo("CONFLICT");
        assertThat(grid.get("leftOut").get(0).get("findings").get(0).get("kind").asString()).isEqualTo("VALUE");
        assertThat(grid.get("leftOut").get(1).get("reason").asString()).isEqualTo("NEEDS_OTHER");

        grid = json(post("/projects/grid", "{'projects':['" + step + "','" + conflict + "']}"));
        assertThat(grid.get("projects").toString()).isEqualTo("[\"" + conflict + "\",\"" + step + "\"]");
        assertProblem(post("/projects/grid", "{}"), 400, "invalid");
        assertThat(names(NEW, "main")).isEqualTo("n Station A Station B eq 2");
    }

    /** A complete model from a different program, with a later time than the model in the dataset. */
    private void importModel(String branch, String id, String time, String stations) throws Exception {
        var response = load(zip(model(id, "CoreEquipment", NORTH, time, 5, "eq")), "application/zip", "branch=" + branch);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
        update(branch, insert("cgmes:model:EQ:example.org_north:" + time.replaceAll("[-:]", ""), stations));
    }

    // [utest->dsn~project-complete-models~3]
    @Test
    void aCompleteModelIsAListOfChanges() throws Exception {
        var a = project("a", "2030-01-01", "");
        var b = project("b", "2031-01-01", "");
        importModel("a", id('8'), "2027-01-01T00:30:00Z", station(STATION, "A by a") + station(OTHER_STATION, "Station B") + station(WIND, "Wind"));
        importModel("b", id('9'), "2027-02-01T00:30:00Z", station(STATION, "Station A") + station(OTHER_STATION, "B by b"));
        // The two complete models have no conflict, because they change different objects.
        assertThat(kinds(get(a))).containsExactly("COMPLETE_MODEL");
        assertThat(kinds(get(b))).containsExactly("COMPLETE_MODEL");
        var grid = json(post("/projects/grid", "{'date':'2031-12-31','planned':true}"));
        assertThat(names(OLD, grid.get("branch").asString())).isEqualTo("n A by a B by b Wind eq");

        // A usual merge would hide this change of the parent.
        update("main", set(OLD, STATION, "IdentifiedObject.description", "new"));
        assertThat(kinds(get(a))).containsExactly("COMPLETE_MODEL_OLD");
        assertProblem(merge("a"), 412, "precondition_failed");
        json(post("/projects/" + a + "/update", "{}"));
        assertThat(kinds(get(a))).isEmpty();
        assertThat(names(OLD, "a")).isEqualTo("n A by a Station B Wind eq");
        assertThat(query("SELECT ?g { GRAPH ?g { <" + WIND + "> ?p ?o } } LIMIT 5", "&branch=a")).doesNotContain("2027");
        assertThat(merge("a").statusCode()).isEqualTo(200);

        // The parent now has the changes of the first project, and it gets a newer model.
        load(model(id('7'), "CoreEquipment", NORTH, T2, 2, "eq"));
        update("main", insert(NEW, station(STATION, "A by a") + station(OTHER_STATION, "B by main")));
        assertThat(kinds(get(b))).containsExactly("VALUE", "NEWER_MODEL", "COMPLETE_MODEL");
        assertProblem(merge("b"), 412, "precondition_failed");
        json(post("/projects/" + b + "/update", ("{'choices':[{'graph':'" + NEW + "','subject':'" + OTHER_STATION + "','predicate':'" + CIM + "IdentifiedObject.name','use':'PROJECT'}]}")));
        assertThat(names(NEW, "b")).isEqualTo("n A by a B by b eq");
    }

    // [utest->dsn~project-complete-models~3]
    @Test
    void otherDataFollowsTheChangesOfACompleteModel() throws Exception {
        var id = project("a", "2030-01-01", "");
        var time = "2027-01-01T00:30:00Z";
        var response = load(zip(model(id('8'), "CoreEquipment", NORTH, time, 5, "eq new"), model(id('9'), "SteadyStateHypothesis", NORTH, time, 5, "ssh new", id('8'))),
                "application/zip", "branch=a");
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
        update("a", insert("cgmes:model:EQ:example.org_north:20270101T003000Z", station(STATION, "Station A") + station(OTHER_STATION, "Station B")));
        update("main", set(OLD, STATION, "IdentifiedObject.description", "new"));
        json(post("/projects/" + id + "/update", "{}"));
        var info = query("SELECT ?o { GRAPH <cgmes:model-info:SSH:example.org_north:20270101T003000Z> { ?s <https://arne-bdt.github.io/cimnemom/vocabulary#uses> ?o } }", "&branch=a");
        assertThat(info).contains(OLD + "#" + head("a")).doesNotContain("EQ:example.org_north:2027");
    }

    private void putNameRule(String rules) throws Exception {
        assertThat(send("PUT", "/" + dataset + "/data?graph=" + encode("cgmes:shapes:names"), """
                @prefix sh: <http://www.w3.org/ns/shacl#> . @prefix cim: <http://iec.ch/TC57/CIM100#> .
                <http://example.org/Names> a sh:NodeShape ; sh:targetClass cim:Substation ; sh:property <http://example.org/Name> .
                <http://example.org/Name> sh:path cim:IdentifiedObject.name ; sh:pattern "^[^!]*$" ; sh:message "The name is bad." .
                """, "Content-Type", TURTLE).statusCode()).isBetween(200, 204);
        assertThat(send("PUT", "/" + dataset + "/rule-sets", rules.replace('\'', '"'), "Content-Type", "application/json").statusCode()).isEqualTo(201);
    }

    private JsonNode rules(String id) throws Exception {
        for (int i = 0; ; i++) {
            var checks = get(id).get("checks");
            var rules = checks.get("rules");
            if (!rules.get("isOld").asBoolean() && !rules.get("status").asString().equals("WAITING")) {
                return checks;
            }
            assertThat(i).as(rules.toString()).isLessThan(600);
            Thread.sleep(50);
        }
    }

    // [utest->dsn~project-rules~3]
    @Test
    void theRulesApplyToTheGridOfTheFuture() throws Exception {
        update("main", set(OLD, OTHER_STATION, "IdentifiedObject.name", "old problem!"));
        putNameRule("{'rules':[{'name':'names','title':'Names','shapes':['names'],'project':'BACKGROUND'}]}");
        var good = project("good", "2030-01-01", "");
        var bad = project("bad", "2031-01-01", "");
        var conflict = project("conflict", "2032-01-01", "");
        update("good", set(OLD, STATION, "IdentifiedObject.name", "good"));
        update("bad", insert(OLD, station(WIND, "bad!")));
        update("conflict", set(OLD, STATION, "IdentifiedObject.name", "other"));

        assertThat(rules(good).get("rules").get("status").asString()).isEqualTo("DONE");
        assertThat(kinds(get(good))).doesNotContain("RULE");
        var checks = rules(bad);
        assertThat(checks.get("rules").get("date").asString()).isEqualTo("2031-01-01");
        assertThat(checks.get("counts").get("RULES").get("WARNING").asInt()).isEqualTo(1);
        var finding = checks.get("findings").get(0);
        assertThat(finding.get("subject").asString()).isEqualTo(WIND);
        assertThat(finding.get("message").asString()).isEqualTo("The name is bad.");
        assertThat(finding.get("rules").asString()).isEqualTo("Names");
        assertThat(rules(conflict).get("rules").get("status").asString()).isEqualTo("LEFT_OUT");

        // A necessary project with a later date moves the project to this date.
        json(post("/projects/" + bad, "{'needs':['" + project("later", "2035-01-01", "") + "']}"));
        assertThat(rules(bad).get("rules").get("date").asString()).isEqualTo("2035-01-01");
        update("bad", set(OLD, WIND, "IdentifiedObject.name", "corrected"));
        assertThat(rules(bad).get("counts").has("RULES")).isFalse();

        putNameRule("{'rules':[{'name':'names','shapes':['names'],'project':'OFF'}]}");
        assertThat(rules(bad).get("rules").get("status").asString()).isEqualTo("OFF");
        assertProblem(send("PUT", "/" + dataset + "/rule-sets", "{\"rules\":[{\"name\":\"a\",\"project\":\"REQUIRED\"}]}", "Content-Type", "application/json"), 400, "invalid");
    }

    /** An address is a blank node, because it has no identifier in the file. */
    private static final String POSTAL_CODES = "SELECT ?c { GRAPH <" + OLD + "> { <" + STATION + "> <" + CIM + "Test.address> ?a . ?a <" + CIM + "Test.code> ?c } } ORDER BY ?c";

    // [utest->dsn~project-transfer~3]
    @Test
    void theUpdateReplacesAValueOfABlankNode() throws Exception {
        update("main", insert(OLD, "<" + STATION + "> cim:Test.address [ a cim:StreetAddress ; cim:Test.code 'old' ] ."));
        var id = project("address", "2030-01-01", "");
        update("address", "DELETE { GRAPH <" + OLD + "> { ?a cim:Test.code 'old' } } INSERT { GRAPH <" + OLD + "> { ?a cim:Test.code 'new' } } WHERE { GRAPH <" + OLD
                + "> { ?a cim:Test.code 'old' } }");
        assertThat(query(POSTAL_CODES, "&branch=address")).isEqualTo("c\nnew\n");
        // The parent changes a different object of the same model.
        update("main", set(OLD, OTHER_STATION, "IdentifiedObject.name", "other"));
        json(post("/projects/" + id + "/update", "{}"));
        assertThat(query(POSTAL_CODES, "&branch=address")).isEqualTo("c\nnew\n");
    }

    // [utest->dsn~project-transfer~3]
    @Test
    void theUpdateDeletesABlankNode() throws Exception {
        update("main", insert(OLD, "<" + STATION + "> cim:Test.address [ a cim:StreetAddress ; cim:Test.code 'old' ] ."));
        var id = project("address", "2030-01-01", "");
        update("address", "DELETE WHERE { GRAPH <" + OLD + "> { <" + STATION + "> cim:Test.address ?a . ?a ?p ?o } }");
        update("main", set(OLD, OTHER_STATION, "IdentifiedObject.name", "other"));
        json(post("/projects/" + id + "/update", "{}"));
        assertThat(query("SELECT ?p { GRAPH <" + OLD + "> { ?a <" + CIM + "Test.code> ?p } }", "&branch=address")).isEqualTo("p\n");
        assertThat(query(POSTAL_CODES, "&branch=address")).isEqualTo("c\n");
    }

    // [utest->dsn~project-complete-models~3]
    @Test
    void aCompleteModelKeepsTheBlankNodes() throws Exception {
        var address = "<%s> cim:Test.address [ a cim:StreetAddress ; cim:Test.code '%s' ] . ";
        update("main", insert(OLD, address.formatted(STATION, "old") + address.formatted(OTHER_STATION, "same")));
        var id = project("a", "2030-01-01", "");
        importModel("a", id('8'), "2027-01-01T00:30:00Z", station(STATION, "Station A") + station(OTHER_STATION, "Station B") + address.formatted(STATION, "new")
                + address.formatted(OTHER_STATION, "same"));
        update("main", set(OLD, STATION, "IdentifiedObject.description", "changed"));
        json(post("/projects/" + id + "/update", "{}"));
        assertThat(query("SELECT ?c { GRAPH <" + OLD + "> { ?s <" + CIM + "Test.address> ?a OPTIONAL { ?a <" + CIM + "Test.code> ?c } } } ORDER BY ?c", "&branch=a"))
                .isEqualTo("c\nnew\nsame\n");
    }

    // [utest->dsn~project-rules~3]
    @Test
    void incorrectRulesOfOneDatasetDoNotStopTheOthers() throws Exception {
        var good = new ArrayList<String>();
        project("bad", "2030-01-01", "");
        storeRuleSets("""
                @prefix v: <https://arne-bdt.github.io/cimnemom/vocabulary#> . <cgmes:rule-set:a> a v:RuleSet ; v:onProject "wrong" .
                """);
        var bad = dataset;
        try {
            // The sequence of the datasets is not known. Thus one dataset is not sufficient.
            for (int i = 0; i < 12; i++) {
                createDataset();
                loadGrid();
                good.add(dataset + " " + project("good", "2030-01-01", ""));
            }
            for (var item : good) {
                dataset = item.split(" ")[0];
                assertThat(rules(item.split(" ")[1]).get("rules").get("status").asString()).isEqualTo("OFF");
            }
        } finally {
            send("DELETE", "/datasets/" + bad, null);
        }
    }

    // [utest->dsn~project-transfer~3]
    @Test
    void aBlankNodeInANewerModelIsAConflict() throws Exception {
        var address = "<" + STATION + "> cim:Test.address [ a cim:StreetAddress ; cim:Test.code 'old' ] .";
        update("main", insert(OLD, address));
        var id = project("address", "2030-01-01", "");
        update("address", "DELETE { GRAPH <" + OLD + "> { ?a cim:Test.code 'old' } } INSERT { GRAPH <" + OLD + "> { ?a cim:Test.code 'new' } } WHERE { GRAPH <" + OLD
                + "> { ?a cim:Test.code 'old' } }");
        loadNewerModel();
        update("main", insert(NEW, address));
        // The newer model has a different blank node. Without a conflict, the change of the project would be lost.
        assertThat(kinds(get(id))).containsExactly("DELETED_IN_PARENT", "NEWER_MODEL");
        var problem = post("/projects/" + id + "/update", "{}");
        assertProblem(problem, 409, "merge_conflict");
        var subject = JsonMapper.shared().readTree(problem.body()).get("conflicts").get(0).get("subject").asString();
        json(post("/projects/" + id + "/update", "{'choices':[{'graph':'" + NEW + "','subject':'" + subject
                + "','predicate':'http://www.w3.org/1999/02/22-rdf-syntax-ns#type','use':'PARENT'}]}"));
        assertThat(query("SELECT ?c { GRAPH <" + NEW + "> { ?a <" + CIM + "Test.code> ?c } }", "&branch=address")).isEqualTo("c\nold\n");
    }

    /** Use the newest data of the parent, and take one side for all these graphs. */
    private HttpResponse<String> updateWith(String id, String side, String... graphs) throws Exception {
        var choices = new ArrayList<String>();
        for (var graph : graphs) {
            choices.add("{'graph':'" + graph + "','use':'" + side + "'}");
        }
        return post("/projects/" + id + "/update", "{'choices':[" + String.join(",", choices) + "]}");
    }

    private String values(String graph, String branch) throws Exception {
        return query("SELECT ?o { GRAPH <" + graph + "> { ?s ?p ?o } } ORDER BY ?o", "&branch=" + branch).replace("\n", " ").strip();
    }

    // [utest->dsn~project-transfer~3]
    // [utest->dsn~project-update~1]
    @Test
    void aGraphThatIsNotAModelIsOneConflict() throws Exception {
        update("main", insert("urn:x:notes", "<urn:a> cim:n 'old'") + ";" + insert("urn:x:same", "<urn:a> cim:n 'old'"));
        var id = project("notes", "2030-01-01", "");
        update("notes", insert("urn:x:notes", "<urn:b> cim:n 'mine'") + ";" + insert("urn:x:own", "<urn:a> cim:n 'own'"));
        update("main", insert("urn:x:same", "<urn:a> cim:n 'new'"));
        // Each side changed other graphs. This is no conflict.
        assertThat(kinds(get(id))).isEmpty();
        json(post("/projects/" + id + "/update", "{}"));
        assertThat(values("urn:x:notes", "notes")).isEqualTo("o mine old");
        assertThat(values("urn:x:same", "notes")).isEqualTo("o new old");
        assertThat(values("urn:x:own", "notes")).isEqualTo("o own");

        update("main", insert("urn:x:notes", "<urn:c> cim:n 'theirs'"));
        var before = head("notes");
        var finding = get(id).get("checks").get("findings").get(0);
        assertThat(finding.get("kind").asString()).isEqualTo("GRAPH");
        assertThat(finding.get("severity").asString()).isEqualTo("CONFLICT");
        assertThat(finding.get("graph").asString()).isEqualTo("urn:x:notes");
        assertProblem(post("/projects/" + id + "/update", "{}"), 409, "merge_conflict");
        // A decision about a different graph is not sufficient.
        assertProblem(updateWith(id, "PROJECT", "urn:x:own"), 409, "merge_conflict");
        assertThat(head("notes")).isEqualTo(before);
        json(updateWith(id, "PROJECT", "urn:x:notes"));
        assertThat(values("urn:x:notes", "notes")).isEqualTo("o mine old");

        update("notes", insert("urn:x:notes", "<urn:b> cim:n 'mine 2'"));
        update("main", insert("urn:x:notes", "<urn:c> cim:n 'theirs 2'"));
        json(updateWith(id, "PARENT", "urn:x:notes"));
        assertThat(values("urn:x:notes", "notes")).isEqualTo("o old theirs theirs 2");
        assertThat(values("urn:x:own", "notes")).isEqualTo("o own");
    }

    private void deleteModel(String branch) throws Exception {
        assertThat(send("DELETE", "/" + dataset + "/data?branch=" + branch + "&graph=" + encode(OLD), null).statusCode()).isBetween(200, 204);
    }

    // [utest->dsn~project-transfer~3]
    @Test
    void theDeletionOfAChangedModelIsAConflict() throws Exception {
        var keep = project("keep", "2030-01-01", "");
        deleteModel("keep");
        // Without a change in the parent, the deletion is only a change of the project.
        assertThat(kinds(get(keep))).isEmpty();
        update("main", set(OLD, STATION, "IdentifiedObject.name", "changed"));
        assertThat(kinds(get(keep))).containsExactly("GRAPH");
        assertProblem(post("/projects/" + keep + "/update", "{}"), 409, "merge_conflict");
        json(updateWith(keep, "PARENT", OLD));
        assertThat(names(OLD, "keep")).isEqualTo("n Station B changed eq");

        // A second project before this line would add its own findings to the first one at any time.
        var drop = project("drop", "2030-01-01", "");
        deleteModel("drop");
        update("main", set(OLD, STATION, "IdentifiedObject.name", "changed again"));
        assertProblem(post("/projects/" + drop + "/update", "{}"), 409, "merge_conflict");
        json(updateWith(drop, "PROJECT", OLD));
        assertThat(names(OLD, "drop")).isEqualTo("n");
        // The description of the model must also disappear.
        assertThat(json(send("GET", "/" + dataset + "/context?branch=drop", null)).get("models").isEmpty()).isTrue();
        assertThat(merge("drop").statusCode()).isEqualTo(200);
        assertThat(names(OLD, "main")).isEqualTo("n");
    }

    // [utest->dsn~project-transfer~3]
    @Test
    void aProjectCanRestoreAModelThatTheParentDeleted() throws Exception {
        var id = project("wind", "2030-01-01", "");
        update("wind", insert(OLD, station(WIND, "Wind")));
        assertThat(send("DELETE", "/" + dataset + "/data?graph=" + encode(OLD), null).statusCode()).isBetween(200, 204);
        assertThat(kinds(get(id))).containsExactly("GRAPH");
        json(updateWith(id, "PROJECT", OLD));
        assertThat(names(OLD, "wind")).isEqualTo("n Station A Station B Wind eq");
        assertThat(merge("wind").statusCode()).isEqualTo(200);
        assertThat(json(send("GET", "/" + dataset + "/context", null)).get("models").findValuesAsString("data")).containsExactly(OLD);
        assertThat(names(OLD, "main")).isEqualTo("n Station A Station B Wind eq");
    }

    // [utest->dsn~project-transfer~3]
    @Test
    void theTwoSidesCanMakeTheSameData() throws Exception {
        var graph = OLD.replace(":EQ:", ":SSH:");
        var id = project("wind", "2030-01-01", "");
        var mine = load(zip(model(SSH1, "SteadyStateHypothesis", NORTH, T1, 1, "mine", id('e'))), "application/zip", "branch=wind");
        assertThat(mine.statusCode()).as(mine.body()).isEqualTo(201);
        load(model(SSH2, "SteadyStateHypothesis", NORTH, T1, 1, "theirs", id('e')));
        assertThat(kinds(get(id))).containsExactly("GRAPH");
        json(updateWith(id, "PROJECT", graph));
        assertThat(names(graph, "wind")).isEqualTo("n mine");
        assertThat(kinds(get(id))).isEmpty();
    }

    /** The first model of the grid with a description in its header. */
    private static String described(char id, int version, String description) {
        return model(id(id), "CoreEquipment", NORTH, T1, version, "eq").replace("</md:FullModel>", "<md:Model.description>" + description + "</md:Model.description></md:FullModel>");
    }

    // [utest->dsn~project-transfer~3]
    @Test
    void theDescriptionOfAModelCanHaveAConflict() throws Exception {
        var info = OLD.replace("model:", "model-info:");
        var property = "http://iec.ch/TC57/61970-552/ModelDescription/1#Model.description";
        for (var side : List.of("PROJECT", "PARENT")) {
            createDataset();
            load(described('6', 1, "old"));
            var id = project("wind", "2030-01-01", "");
            // The two sides import a new version of the same model with the same objects.
            var mine = load(zip(described('8', 3, "mine")), "application/zip", "branch=wind");
            assertThat(mine.statusCode()).as(mine.body()).isEqualTo(201);
            assertThat(kinds(get(id))).isEmpty();
            load(described('7', 2, "theirs"));
            assertThat(kinds(get(id))).containsExactly("VALUE");
            var finding = get(id).get("checks").get("findings").get(0);
            assertThat(finding.get("graph").asString()).isEqualTo(info);
            assertThat(finding.get("predicate").asString()).isEqualTo(property);
            assertThat(finding.get("before").get(0).get("value").asString()).isEqualTo("old");
            assertThat(finding.get("project").get(0).get("value").asString()).isEqualTo("mine");
            assertThat(finding.get("other").get(0).get("value").asString()).isEqualTo("theirs");
            assertProblem(post("/projects/" + id + "/update", "{}"), 409, "merge_conflict");
            json(post("/projects/" + id + "/update", "{'choices':[{'graph':'" + info + "','subject':'" + OLD + "','predicate':'" + property + "','use':'" + side + "'}]}"));
            assertThat(query("SELECT ?d { GRAPH <" + info + "> { <" + OLD + "> <" + property + "> ?d } }", "&branch=wind")).isEqualTo(side.equals("PROJECT") ? "d\nmine\n" : "d\ntheirs\n");
        }
    }

    // [utest->dsn~project-status~3]
    @Test
    void aCancelledProjectDoesNotGoIntoItsParent() throws Exception {
        var id = project("wind", "2030-01-01", "");
        update("wind", insert(OLD, station(WIND, "Wind")));
        json(post("/projects/" + id, "{'status':'CANCELLED','comment':'No money'}"));
        var before = head("main");
        assertProblem(merge("wind"), 412, "precondition_failed");
        assertThat(head("main")).isEqualTo(before);
        json(post("/projects/" + id, "{'status':'PLANNED'}"));
        assertThat(merge("wind").statusCode()).isEqualTo(200);
        assertThat(get(id).get("project").get("status").asString()).isEqualTo("IN_OPERATION");
    }

    // [utest->dsn~project-records~1]
    // [utest->dsn~project-status~3]
    @Test
    void anIncorrectProjectGetsAnErrorAndMakesNoBranch() throws Exception {
        var unknown = "018f0000-0000-7000-8000-000000000000";
        assertProblem(post("/projects", "{'title':'x','branch':'x','target':'2030-01-01','status':'AGREED'}"), 400, "invalid");
        assertProblem(post("/projects", "{'title':'" + "x".repeat(201) + "','branch':'x','target':'2030-01-01'}"), 400, "invalid");
        assertProblem(post("/projects", "{'title':'x','branch':'x','target':'2030-01-01','needs':['" + unknown + "']}"), 404, "not_found");
        assertProblem(post("/projects", "{'title':'x','branch':'x','target':'2030-01-01','parent':'x'}"), 400, "invalid");
        assertProblem(send("GET", "/" + dataset + "/version/branches/x", null), 404, "not_found");
        assertThat(json(send("GET", "/" + dataset + "/projects", null)).isEmpty()).isTrue();

        var id = project("a", "2030-01-01", "");
        assertProblem(post("/projects/" + id, "{'branch':'other'}"), 400, "invalid");
        assertProblem(post("/projects/" + unknown, "{'title':'x'}"), 404, "not_found");
        assertThat(send("DELETE", "/" + dataset + "/version/branches/a", null).statusCode()).isEqualTo(204);
        // Without its branch, the project is only a part of the history.
        assertProblem(post("/projects/" + id, "{'status':'PLANNED'}"), 412, "precondition_failed");
        assertProblem(post("/projects/" + id + "/update", "{}"), 412, "precondition_failed");
        assertProblem(post("/projects/grid", "{'date':'2031-01-01','from':'nothing'}"), 404, "not_found");
        assertProblem(post("/projects/grid", "{'projects':['" + unknown + "']}"), 404, "not_found");
    }

    // [utest->dsn~project-checks~4]
    @Test
    void aBranchThatIsNotLoadedHasAReasonAndNotAResult() throws Exception {
        var a = project("a", "2030-01-01", "");
        var b = project("b", "2031-01-01", "");
        update("a", set(OLD, STATION, "IdentifiedObject.name", "a"));
        update("b", set(OLD, STATION, "IdentifiedObject.name", "b"));
        assertThat(send("POST", "/datasets/" + dataset + "/unload?branch=a", "").statusCode()).isEqualTo(204);
        update("main", set(OLD, OTHER_STATION, "IdentifiedObject.name", "new"));
        assertThat(get(a).get("checks").get("problem").asString()).contains("The branch a is not in memory");
        assertThat(get(b).get("checks").has("problem")).isFalse();
        assertThat(send("POST", "/datasets/" + dataset + "/load?branch=a", "").statusCode()).isEqualTo(204);
        // The result is correct again without a new commit.
        assertThat(get(a).get("checks").has("problem")).isFalse();
        assertThat(kinds(get(a))).containsExactly("OTHER_VALUE");
    }

    // [utest->dsn~future-grid~2]
    @Test
    void theServiceKeepsOnlyTheNewestGrids() throws Exception {
        var id = project("wind", "2030-01-01", "");
        var branches = new ArrayList<String>();
        for (int i = 0; i < 22; i++) {
            update("wind", set(OLD, STATION, "IdentifiedObject.name", "wind " + i));
            branches.add(json(post("/projects/grid", "{'projects':['" + id + "']}")).get("branch").asString());
        }
        assertThat(branches).doesNotHaveDuplicates();
        assertProblem(send("GET", "/" + dataset + "/version/branches/" + branches.get(0), null), 404, "not_found");
        assertProblem(send("GET", "/" + dataset + "/version/branches/" + branches.get(1), null), 404, "not_found");
        for (int i : new int[] {2, 21}) {
            assertThat(names(OLD, branches.get(i))).contains("wind " + i);
        }
        // Somebody can delete a result, or change it. Then the service calculates it again.
        assertThat(send("DELETE", "/" + dataset + "/version/branches/" + branches.get(21), null).statusCode()).isBetween(200, 204);
        var next = json(post("/projects/grid", "{'projects':['" + id + "']}")).get("branch").asString();
        assertThat(names(OLD, next)).contains("wind 21");
        update(next, set(OLD, STATION, "IdentifiedObject.name", "a test"));
        var last = json(post("/projects/grid", "{'projects':['" + id + "']}")).get("branch").asString();
        assertThat(last).isNotEqualTo(next);
        assertThat(names(OLD, last)).contains("wind 21");
    }

    // [utest->dsn~project-rules~3]
    @Test
    void aRuleSetWithoutItsShapesIsNotComplete() throws Exception {
        var more = "/" + dataset + "/data?graph=" + encode("cgmes:shapes:more");
        assertThat(send("PUT", more, "<urn:more> a <http://www.w3.org/ns/shacl#NodeShape> .", "Content-Type", TURTLE).statusCode()).isEqualTo(201);
        putNameRule("{'rules':[{'name':'names','title':'Names','shapes':['names','more'],'project':'BACKGROUND'}]}");
        assertThat(send("DELETE", more, null).statusCode()).isBetween(200, 204);
        var id = project("bad", "2031-01-01", "");
        update("bad", insert(OLD, station(WIND, "bad!")));
        var checks = rules(id);
        // The other shapes gave a result. But the user must see that the findings are not complete.
        assertThat(kinds(get(id))).containsExactly("RULE");
        assertThat(checks.get("rules").get("status").asString()).isEqualTo("INCOMPLETE");
    }

    private String statusOf(String id) throws Exception {
        return get(id).get("project").get("status").asString();
    }

    /** The name of a commit instead of the branch must not go around the checks. */
    // [utest->dsn~project-status~3]
    @Test
    void aMergeThatNamesACommitFindsItsProject() throws Exception {
        var id = project("wind", "2030-01-01", "");
        update("wind", insert(OLD, station(WIND, "Wind")));
        var first = head("wind");
        update("wind", set(OLD, WIND, "IdentifiedObject.name", "Wind 2"));
        var last = head("wind");
        json(post("/projects/" + id, "{'status':'CANCELLED','comment':'No money'}"));
        var before = head("main");
        assertThat(post("/version/tags", "{'name':'v1','from':'" + last + "'}").statusCode()).isEqualTo(201);
        for (var from : List.of(first, last, "v1")) {
            assertProblem(merge(from), 412, "precondition_failed");
        }
        assertThat(head("main")).isEqualTo(before);
        json(post("/projects/" + id, "{'status':'PLANNED'}"));
        // The branch contains more changes than the parent now. Thus the project continues.
        assertThat(merge(first).statusCode()).isEqualTo(200);
        assertThat(statusOf(id)).isEqualTo("PLANNED");
        assertThat(merge(last).statusCode()).isEqualTo(200);
        assertThat(names(OLD, "main")).contains("Wind 2");
        assertThat(statusOf(id)).isEqualTo("IN_OPERATION");
    }

    // [utest->dsn~project-status~3]
    @Test
    void aMergeThatNamesACommitAlsoNeedsTheNewestDataOfTheParent() throws Exception {
        project("wind", "2030-01-01", "");
        update("wind", insert(OLD, station(WIND, "Wind")));
        loadNewerModel();
        assertProblem(merge("wind"), 412, "precondition_failed");
        var rejected = merge(head("wind"));
        assertProblem(rejected, 412, "precondition_failed");
        assertThat(rejected.body()).contains("First use the newest data of the parent in the project.");
    }

    /** A different branch contains the changes of a cancelled project, but the commit does not belong to that project. */
    // [utest->dsn~project-status~3]
    @Test
    void aCancelledProjectDoesNotStopTheCommitsOfOtherBranches() throws Exception {
        var id = project("wind", "2030-01-01", "");
        update("wind", insert(OLD, station(WIND, "Wind")));
        assertThat(post("/version/branches", "{'name':'other'}").statusCode()).isEqualTo(201);
        update("other", insert(OLD, station("urn:uuid:aaaaaaaa-0000-4000-8000-000000000009", "Other")));
        var other = head("other");
        assertThat(post("/version/merge", "{'into':'wind','from':'other'}").statusCode()).isEqualTo(200);
        json(post("/projects/" + id, "{'status':'CANCELLED','comment':'No money'}"));
        assertThat(merge(other).statusCode()).isEqualTo(200);
        assertThat(statusOf(id)).isEqualTo("CANCELLED");
        assertThat(names(OLD, "main")).contains("Other").doesNotContain("Wind");
    }

    /** If the project has no own commit, the merge of a different branch only moves its branch. The commits still belong to the other branch. */
    // [utest->dsn~project-status~3]
    @ParameterizedTest
    @ValueSource(strings = {"PLANNED", "CANCELLED"})
    void aCommitOfADifferentBranchChangesNoProject(String status) throws Exception {
        assertThat(post("/version/branches", "{'name':'other'}").statusCode()).isEqualTo(201);
        var id = project("wind", "2030-01-01", "");
        update("other", insert(OLD, station("urn:uuid:aaaaaaaa-0000-4000-8000-000000000009", "Other")));
        var other = head("other");
        assertThat(post("/version/merge", "{'into':'wind','from':'other'}").statusCode()).isEqualTo(200);
        assertThat(head("wind")).isEqualTo(other);
        if (status.equals("CANCELLED")) {
            json(post("/projects/" + id, "{'status':'CANCELLED','comment':'No money'}"));
        }
        assertThat(merge(other).statusCode()).isEqualTo(200);
        assertThat(statusOf(id)).isEqualTo(status);
        assertThat(names(OLD, "main")).contains("Other");
    }

    /** A branch that starts from the project later does not take its commits away. */
    // [utest->dsn~project-status~3]
    @Test
    void aLaterBranchDoesNotTakeTheCommitsOfAProject() throws Exception {
        var id = project("wind", "2030-01-01", "");
        update("wind", insert(OLD, station(WIND, "Wind")));
        assertThat(post("/version/branches", "{'name':'later','from':'wind'}").statusCode()).isEqualTo(201);
        json(post("/projects/" + id, "{'status':'CANCELLED','comment':'No money'}"));
        assertProblem(merge(head("later")), 412, "precondition_failed");
        json(post("/projects/" + id, "{'status':'PLANNED'}"));
        assertThat(merge(head("wind")).statusCode()).isEqualTo(200);
        assertThat(statusOf(id)).isEqualTo("IN_OPERATION");
    }
}
