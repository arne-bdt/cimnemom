package io.github.arnebdt.cimnemom.nmm;

import eu.neverblink.jelly.convert.jena.riot.JellyLanguage;
import java.io.ByteArrayOutputStream;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFParser;
import org.apache.jena.riot.RDFWriter;
import org.apache.jena.sparql.core.DatasetGraphFactory;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/** Tests imports, changes and exports of the same data one after the other. */
@SpringBootTest(classes = NmmApplication.class, properties = {"spring.config.name=nmm",
        "nmm.schemas-directory=tests/nmm/resources/schemas/cgmes-3.0"}, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ExchangeTest extends GridTestBase {

    private static final String BORDER = "http://example.org/border";
    private static final String T0 = "2025-12-01T00:00:00Z";

    private void edit(String profile, String name) throws Exception {
        var property = "<http://iec.ch/TC57/CIM100#IdentifiedObject.name>";
        var graph = "GRAPH <cgmes:model:" + profile + ">";
        var response = update("DELETE { %1$s { ?s %2$s ?n } } INSERT { %1$s { ?s %2$s '%3$s' } } WHERE { %1$s { ?s %2$s ?n } }".formatted(graph, property, name));
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
    }

    private String export(String profile) throws Exception {
        var response = send("GET", "/" + dataset + "/cimxml?graph=cgmes:model:" + profile, null);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        return response.body();
    }

    private static String find(String xml, String pattern) {
        var match = Pattern.compile(pattern).matcher(xml);
        assertThat(match.find()).as(xml).isTrue();
        return match.group(1);
    }

    private static String identifier(String xml) {
        return find(xml, "FullModel rdf:about=\"urn:uuid:([^\"]*)\"");
    }

    private static String version(String xml) {
        return find(xml, "<md:Model.version>([^<]*)");
    }

    /** Make a branch from the first commit. It contains no models. */
    private void createBranch(String name, String from) throws Exception {
        var body = "{\"name\":\"" + name + "\",\"from\":\"" + from + "\"}";
        assertThat(send("POST", "/" + dataset + "/version/branches", body, "Content-Type", "application/json").statusCode()).isEqualTo(201);
    }

    private String temporaryBranch() throws Exception {
        return find(send("POST", "/" + dataset + "/version/branches", "{\"from\":\"main\",\"temporary\":true}", "Content-Type", "application/json").body(), "\"name\":\"([^\"]*)\"");
    }

    private String head() throws Exception {
        return find(send("GET", "/" + dataset + "/version/branches/main", null).body(), "\"commit\":\"([^\"]*)\"");
    }

    // [utest->dsn~model-import~5]
    // [utest->dsn~model-register~3]
    @Test
    void anOldModelDoesNotReplaceNewerChanges() throws Exception {
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "v1"));
        edit("EQ", "edit A");
        var second = export("EQ");
        assertThat(version(second)).isEqualTo("2");
        edit("EQ", "edit B");
        assertThat(load(zip(second), "application/zip").statusCode()).isEqualTo(204);
        assertThat(select("EQ", "").body()).contains("edit B");
        export("EQ");
        // A model that is older than the last export is also older than the branch.
        load(model(id('9'), "CoreEquipment", NORTH, T1, 2, "late"));
        assertThat(select("EQ", "").body()).contains("edit B");
        assertThat(select("EQ", "&model=" + id('9')).body()).contains("late");
        load(model(id('8'), "CoreEquipment", NORTH, T1, 4, "next"));
        assertThat(select("EQ", "").body()).contains("next");
    }

    /** The receiver missed an exchange. One file must bring it to the newest version, with the same identifier as for all others. */
    // [utest->dsn~difference-model-export~6]
    // [utest->dsn~model-register~3]
    @Test
    void aDifferenceCanStartFromAnyEarlierVersion() throws Exception {
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "v1"));
        edit("EQ", "v2");
        var second = modelOf(export("EQ"));
        edit("EQ", "v3");
        var third = export("EQ");
        var parameters = "?graph=cgmes:model:EQ&difference=true&base=";
        var difference = send("GET", "/" + dataset + "/cimxml" + parameters + "urn:uuid:" + EQ, null).body();
        assertThat(difference).contains("dm:DifferenceModel rdf:about=\"" + modelOf(third)).contains("Supersedes rdf:resource=\"urn:uuid:" + EQ).doesNotContain(second).contains(">v1<").contains(">v3<");
        assertThat(send("GET", "/" + dataset + "/cimxml?graph=cgmes:model:EQ&difference=true", null).body()).contains(second).contains(">v2<");
        // The receiver has the newest model already, or the server does not know its model.
        assertThat(send("GET", "/" + dataset + "/cimxml" + parameters + modelOf(third), null).statusCode()).isEqualTo(204);
        assertProblem(send("GET", "/" + dataset + "/cimxml" + parameters + "urn:uuid:" + id('f'), null), 404, "not_found");
        assertProblem(send("GET", "/" + dataset + "/cimxml" + parameters + "urn:uuid:" + EQ + "&base=" + second, null), 400, "invalid");
        assertProblem(send("GET", "/" + dataset + "/cimxml?base=" + second, null), 400, "invalid");
        // A branch without the later versions is the receiver. The complete model is the same one.
        createBranch("receiver", first());
        assertThat(load(zip(difference), "application/zip", "branch=receiver").statusCode()).isEqualTo(201);
        assertThat(select("EQ", "&branch=receiver").body()).contains("v3");
        assertThat(load(zip(third), "application/zip", "branch=receiver").statusCode()).isEqualTo(204);
    }

    /** Two receivers get different exports. The server knows what each of them has. */
    // [utest->dsn~receivers~1]
    @Test
    void theDifferenceForAReceiverStartsFromItsLastExport() throws Exception {
        loadNorth();
        var path = "/" + dataset + "/cimxml?graph=cgmes:model:EQ&receiver=";
        var all = send("GET", path + "Centre%20A", null).body();
        edit("EQ", "eq 2");
        assertThat(send("GET", path + "B", null).body()).contains("eq 2");
        edit("EQ", "eq 3");
        // The last exchanged version is the one of B, but A does not have it.
        assertThat(send("GET", path + "Centre%20A&difference=true", null).body()).contains("Supersedes rdf:resource=\"" + modelOf(all)).contains(">eq<").contains(">eq 3<");
        assertThat(send("GET", path + "B&difference=true", null).body()).contains(">eq 2<").contains(">eq 3<");
        assertThat(send("GET", path + "B&difference=true", null).statusCode()).isEqualTo(204);
        assertThat(JsonMapper.shared().readTree(send("GET", "/" + dataset + "/cimxml/log", null).body()).get(0).get("result").asString()).isEqualTo("NO_CHANGE");
        // A new receiver gets the complete model.
        assertThat(send("GET", path + "C&difference=true", null).body()).contains("md:FullModel");
        assertProblem(send("GET", path + "x".repeat(201), null), 400, "invalid");
        assertThat(send("GET", "/" + dataset + "/cimxml/log", null).body()).contains("\"receiver\":\"Centre A\"");
    }

    private JsonNode log() throws Exception {
        return JsonMapper.shared().readTree(send("GET", "/" + dataset + "/cimxml/log", null).body());
    }

    /** The log knows what a receiver had after an exchange, also if the exchange contained only a part of it. */
    // [utest->dsn~receivers~1]
    @Test
    void aDifferenceCanStartFromAnExchange() throws Exception {
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "a"), model(id('9'), "CoreEquipment", NORTH, T1, 2, "b"));
        load(model(SSH1, "SteadyStateHypothesis", NORTH, T1, 1, "ssh", id('9')));
        var path = "/" + dataset + "/cimxml?difference=true&exchange=";
        // The first archive contained two versions of the same data. The newer one counts.
        edit("EQ", "c");
        assertThat(send("GET", path + log().get(1).get("id").asLong() + "&graph=cgmes:model:EQ", null).body()).contains("Supersedes rdf:resource=\"urn:uuid:" + id('9')).contains(">b<", ">c<");
        send("GET", "/" + dataset + "/cimxml?receiver=A", null);
        edit("SSH", "ssh 2");
        send("GET", "/" + dataset + "/cimxml?difference=true&receiver=A", null);
        long second = log().get(0).get("id").asLong();
        assertThat(log().get(0).get("models")).hasSize(1);
        edit("SSH", "ssh 3");
        send("GET", "/" + dataset + "/cimxml?difference=true&receiver=A", null);
        // The last file did not arrive. The receiver still has the EQ from the first export.
        assertThat(send("GET", path + second + "&graph=cgmes:model:EQ", null).statusCode()).isEqualTo(204);
        assertThat(send("GET", path + second + "&graph=cgmes:model:SSH", null).body()).contains(">ssh 2<", ">ssh 3<");
        assertProblem(send("GET", path + "999999999", null), 404, "not_found");
        assertProblem(send("GET", path + second + "&base=urn:uuid:" + EQ, null), 400, "invalid");
    }

    private static final String OLD = "<cim:Breaker rdf:ID=\"_" + id('d') + "\"><cim:IdentifiedObject.name>old object</cim:IdentifiedObject.name></cim:Breaker>";

    private static String version(String xml, int version) {
        return xml.replaceFirst("<md:Model.profile>.*?</md:Model.profile>", "<md:Model.version>" + version + "</md:Model.version>");
    }

    /** The register knew the lost model, but nobody has its content. A difference that only adds data must not replace the grid. */
    // [utest->dsn~difference-model-import~10]
    @Test
    void aDifferenceCannotStartFromAModelThatDisappeared() throws Exception {
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "eq"));
        var lost = temporaryBranch();
        assertThat(load(zip(version(CimXmlTest.difference(id('7'), EQ, "eq", "seven"), 2)), "application/zip", "branch=" + lost).statusCode()).isEqualTo(201);
        discardInStore(lost);
        var next = version(CimXmlTest.difference(id('8'), id('7'), "x", "y"), 3).replaceAll("(?s)<rdf:Description.*?</rdf:Description>", "");
        assertProblem(load(zip(next), "application/zip"), 409, "model_conflict");
        assertThat(export("EQ")).contains(">eq<");
    }

    /** A full model can name a lost model as its previous version. */
    // [utest->dsn~difference-model-export~6]
    @Test
    void aDifferenceDoesNotStartFromUnknownContent() throws Exception {
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "eq"));
        var lost = temporaryBranch();
        load(zip(version(CimXmlTest.difference(id('7'), EQ, "eq", "seven"), 2)), "application/zip", "branch=" + lost);
        discardInStore(lost);
        load(model(id('8'), "CoreEquipment", NORTH, T1, 3, "eight").replace("</md:FullModel>", "<md:Model.Supersedes rdf:resource=\"urn:uuid:" + id('7') + "\"/></md:FullModel>"));
        assertThat(send("GET", "/" + dataset + "/cimxml?graph=cgmes:model:EQ&difference=true", null).body()).contains("md:FullModel");
    }

    /** One model of the archive starts from an earlier version, and the other one fits. No change of the two must disappear. */
    // [utest->dsn~difference-model-import~10]
    @Test
    void aUserCanCombineACompleteArchive() throws Exception {
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "eq"));
        load(model(SSH1, "SteadyStateHypothesis", NORTH, T1, 1, "ssh", EQ).replace("</rdf:RDF>", OLD + "</rdf:RDF>"));
        load(version(CimXmlTest.difference(id('9'), EQ, "eq", "mine"), 2).replaceAll("<cim:Breaker (?s:.*?)</cim:Breaker>", ""));
        var eq = version(CimXmlTest.difference(id('7'), EQ, "eq", "eq"), 2).replaceAll("(?s)<rdf:Description.*?</rdf:Description>", "");
        var ssh = version(CimXmlTest.difference(id('8'), SSH1, "a", "b"), 2).replaceAll("(?s)<dm:reverseDifferences.*</dm:forwardDifferences>",
                "<dm:reverseDifferences rdf:parseType=\"Statements\">" + OLD + "</dm:reverseDifferences><dm:forwardDifferences rdf:parseType=\"Statements\"/>");
        var problem = load(zip(eq, ssh), "application/zip");
        assertThat(problem.statusCode()).isEqualTo(409);
        createBranch("combine", find(problem.body(), "\"start\":\"([^\"]*)\""));
        assertThat(load(zip(eq, ssh), "application/zip", "branch=combine").statusCode()).isEqualTo(201);
        var merge = send("POST", "/" + dataset + "/version/merge", "{\"into\":\"main\",\"from\":\"combine\"}", "Content-Type", "application/json");
        assertThat(merge.statusCode()).as(merge.body()).isLessThan(300);
        assertThat(export("SSH")).doesNotContain("old object");
        assertThat(export("EQ")).contains(">mine<");
        // The branch contains these models now. The same file has no effect.
        assertThat(load(zip(eq, ssh), "application/zip").statusCode()).isEqualTo(204);

        // With a full model, or with two earlier versions from different times, there is no such commit.
        load(version(CimXmlTest.difference(id('c'), id('8'), "ssh", "ssh 2"), 3).replaceAll("<cim:Breaker (?s:.*?)</cim:Breaker>", ""));
        var full = model(id('a'), "CoreEquipment", NORTH, T1, 9, "nine");
        var late = version(CimXmlTest.difference(id('b'), id('8'), "a", "b"), 3).replaceAll("(?s)<rdf:Description.*?</rdf:Description>", "");
        assertThat(load(zip(full, late), "application/zip").body()).doesNotContain("\"start\"").contains("send each file separately");
    }

    private static String rename(char id, String base, int version, String oldName, String newName) {
        return version(CimXmlTest.difference(id(id), base, oldName, newName), version).replaceAll("<cim:Breaker (?s:.*?)</cim:Breaker>", "");
    }

    /** After a user combined two sources, the next file of one source must not remove the changes of the other one. */
    // [utest->dsn~difference-model-import~10]
    @Test
    void theChangesOfASourceStayAfterACombination() throws Exception {
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "eq").replace("</rdf:RDF>", OLD + "</rdf:RDF>"));
        load(rename('7', EQ, 2, "eq", "one"));
        var other = version(CimXmlTest.difference(id('8'), EQ, "a", "b"), 2).replaceAll("(?s)<dm:reverseDifferences.*</dm:forwardDifferences>",
                "<dm:reverseDifferences rdf:parseType=\"Statements\">" + OLD + "</dm:reverseDifferences><dm:forwardDifferences rdf:parseType=\"Statements\"/>");
        var problem = load(zip(other), "application/zip");
        assertProblem(problem, 409, "model_conflict");
        createBranch("combine", find(problem.body(), "\"start\":\"([^\"]*)\""));
        assertThat(load(zip(other), "application/zip", "branch=combine").statusCode()).isEqualTo(201);
        assertThat(send("POST", "/" + dataset + "/version/merge", "{\"into\":\"main\",\"from\":\"combine\"}", "Content-Type", "application/json").statusCode()).isLessThan(300);
        assertThat(export("EQ")).contains(">one<").doesNotContain("old object");
        assertThat(load(zip(rename('9', id('7'), 3, "one", "two")), "application/zip").body()).contains("its changes would disappear", id('8'), "\"start\"");
        assertThat(load(zip(rename('a', id('8'), 3, "eq", "three")), "application/zip").body()).contains("its changes would disappear", id('7'), "\"start\"");
        assertThat(export("EQ")).contains(">one<").doesNotContain("old object");
    }

    /** A user changed the data before the merge. Then the last imported model of the branch stays the common start of the two sources. */
    // [utest->dsn~difference-model-import~10]
    @Test
    void theChangesOfASourceStayAfterAMergeWithTheChangesOfAUser() throws Exception {
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "eq").replace("</rdf:RDF>", OLD + "</rdf:RDF>"));
        createBranch("other", head());
        var other = version(CimXmlTest.difference(id('8'), EQ, "a", "b"), 2).replaceAll("(?s)<dm:reverseDifferences.*</dm:forwardDifferences>",
                "<dm:reverseDifferences rdf:parseType=\"Statements\">" + OLD + "</dm:reverseDifferences><dm:forwardDifferences rdf:parseType=\"Statements\"/>");
        assertThat(load(zip(other), "application/zip", "branch=other").statusCode()).isEqualTo(201);
        var added = "INSERT DATA { GRAPH <cgmes:model:EQ> { <urn:x> <http://iec.ch/TC57/CIM100#IdentifiedObject.name> 'added' } }";
        assertThat(send("POST", "/" + dataset + "/update", added, "Content-Type", "application/sparql-update").statusCode()).isEqualTo(201);
        assertThat(send("POST", "/" + dataset + "/version/merge", "{\"into\":\"main\",\"from\":\"other\"}", "Content-Type", "application/json").statusCode()).isLessThan(300);
        var merge = head();
        // More changes than one answer of the store contains.
        for (int i = 0; i < 101; i++) {
            send("POST", "/" + dataset + "/update", added.replace("'added'", "'added " + i + "'"), "Content-Type", "application/sparql-update");
        }
        var next = rename('9', EQ, 3, "eq", "two");
        assertThat(load(zip(next), "application/zip").body()).contains("its changes would disappear", id('8'), "\"start\"");

        // After a user cancelled the merge, there is no other source.
        var answer = send("POST", "/" + dataset + "/version/revert", "{\"commit\":\"" + merge + "\"}", "Content-Type", "application/json");
        assertThat(answer.statusCode()).as(answer.body()).isLessThan(300);
        load(next);
        assertThat(export("EQ")).contains(">two<", "old object").doesNotContain("added");
    }

    private static String modelOf(String xml) {
        return find(xml, "Model rdf:about=\"([^\"]*)");
    }

    /** The commit with the first model. */
    private String first() throws Exception {
        var entries = JsonMapper.shared().readTree(send("GET", "/" + dataset + "/cimxml/log", null).body());
        return entries.get(entries.size() - 1).get("commit").asString();
    }

    /** The register knows the model of a temporary branch, but its commit exists only in the memory of the store. */
    // [utest->dsn~model-export~6]
    @Test
    void anExportDoesNotSupersedeAModelThatDisappeared() throws Exception {
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "v1"));
        var branch = temporaryBranch();
        assertThat(load(zip(model(id('9'), "CoreEquipment", NORTH, T1, 5, "lost")), "application/zip", "branch=" + branch).statusCode()).isEqualTo(201);
        discardInStore(branch);
        edit("EQ", "v2");
        assertThat(export("EQ")).contains("Supersedes rdf:resource=\"urn:uuid:" + EQ).doesNotContain(id('9'));
    }

    // [utest->dsn~model-import~5]
    @Test
    void theSequenceInAnArchiveIsNotImportant() throws Exception {
        var first = head();
        var v1 = model(EQ, "CoreEquipment", NORTH, T1, 1, "v1");
        var v2 = model(id('9'), "CoreEquipment", NORTH, T1, 2, "v2");
        load(v1);
        load(v2);
        createBranch("known", first);
        assertThat(load(zip(v2, v1), "application/zip", "branch=known").statusCode()).isEqualTo(201);
        assertThat(select("EQ", "&branch=known").body()).contains("v2");
        // The branch gets the content from a different branch. A change after this must also stay.
        var change = "INSERT DATA { GRAPH <cgmes:model:EQ> { <urn:x> <http://iec.ch/TC57/CIM100#IdentifiedObject.name> 'edited' } }";
        assertThat(send("POST", "/" + dataset + "/update?branch=known", change, "Content-Type", "application/sparql-update").statusCode()).isEqualTo(201);
        assertThat(load(zip(v2), "application/zip", "branch=known").statusCode()).isEqualTo(204);
        assertThat(select("EQ", "&branch=known").body()).contains("edited");
        createBranch("mixed", first);
        assertThat(load(zip(v2, model(id('8'), "CoreEquipment", NORTH, T1, 1, "other v1")), "application/zip", "branch=mixed").statusCode()).isEqualTo(201);
        assertThat(select("EQ", "&branch=mixed").body()).contains("v2");
    }

    // [utest->dsn~model-import~5]
    @Test
    void twoAuthoritiesWithTheSameShortNameAreAnError() throws Exception {
        var none = "<md:Model.modelingAuthoritySet>" + NORTH + "</md:Model.modelingAuthoritySet>";
        var one = model(EQ, "CoreEquipment", NORTH, T1, 1, "one").replace(none, "");
        var two = model(id('9'), "CoreEquipment", NORTH, T1, 2, "two").replace(none, "");
        assertThat(load(zip(one), "application/zip", "mas=" + encode("http://example.org/a b")).statusCode()).isEqualTo(201);
        assertProblem(load(zip(two), "application/zip", "mas=" + encode("http://example.org/a/b")), 409, "model_conflict");
        assertProblem(load(zip(model(EQ, "CoreEquipment", SOUTH + "/a", T1, 1, "one"), model(id('9'), "CoreEquipment", SOUTH + "_a", T1, 1, "two")),
                "application/zip"), 409, "model_conflict");
    }

    // [utest->dsn~model-import~5]
    // [utest->dsn~revision-update~3]
    @Test
    void anIncorrectTimeDoesNotEnterTheDataset() throws Exception {
        var data = CimXmlTest.dataset(id('6'), "DL", "diagram");
        assertProblem(load(zip(data.replace("<dcat:keyword>", "<dcat:endDate>2027-01-01</dcat:endDate><dcat:keyword>")), "application/zip"), 400, "invalid");
        load(data);
        var name = "DL:example.org_border:20260101T000000Z";
        assertProblem(update("INSERT DATA { GRAPH <cgmes:model-info:" + name + "> { <cgmes:model:" + name
                + "> <http://www.w3.org/ns/dcat#endDate> 'soon' } }"), 400, "invalid");
        assertThat(context("").get("models")).hasSize(1);
    }

    // [utest->dsn~exact-dependencies~2]
    @Test
    void anExportedModelKeepsTheDependenciesOfItsHeader() throws Exception {
        loadNorth();
        edit("EQ", "new eq");
        assertThat(send("GET", "/" + dataset + "/cimxml", null).statusCode()).isEqualTo(200);
        var eq = identifier(export("EQ"));
        var ssh = export("SSH");
        assertThat(ssh).contains("DependentOn rdf:resource=\"urn:uuid:" + eq);
        // The content of the SSH did not change, but its header refers to the new EQ.
        assertThat(select("EQ", "&model=" + identifier(ssh)).body()).contains("new eq");
        assertThat(versions(context("version=2" + mas(NORTH)).get("models"))).containsExactly("EQ 1", "EQ 2", "SSH 2");
        assertThat(versions(context("start=SV" + mas(NORTH)).get("models"))).containsExactly("EQ 1", "EQ 1", "SSH 1", "SV 1", "TP 1");
        assertThat(context(mas(NORTH)).get("models").toString()).doesNotContain("\"outdated\":true");
        // A tool calculates new results from the two exported models.
        load(model(id('5'), "Topology", NORTH, T1, 2, "tp 2", identifier(ssh)),
                model(id('6'), "StateVariables", NORTH, T1, 2, "sv 2", id('5'), identifier(ssh)));
        assertThat(versions(context(mas(NORTH)).get("models"))).containsExactly("EQ 1", "EQ 2", "SSH 2", "SV 2", "TP 2");
        assertThat(select("EQ", "&start=SV").body()).contains("new eq");
        assertThat(send("GET", "/" + dataset + "/models", null).body()).doesNotContain("\"outdated\":true");
        // The next change of the EQ makes the results incorrect again.
        edit("EQ", "newest eq");
        assertThat(versions(context(mas(NORTH)).get("leftOut"))).containsExactly("SV 2", "TP 2");
        assertThat(send("GET", "/" + dataset + "/models", null).body().split("\"edited\":false,\"outdated\":true", -1)).hasSize(4);
        assertThat(select("EQ", "&start=SV").body()).contains("new eq");
    }

    // [utest->dsn~revision-update~3]
    // [utest->dsn~exact-dependencies~2]
    @Test
    void aChangeOfAResultUsesTheNewestVersionsOfAllItsInputs() throws Exception {
        loadNorth();
        edit("EQ", "new eq");
        assertProblem(select("TP", ""), 409, "model_conflict");
        var response = send("POST", "/" + dataset + "/update?start=TP", "INSERT DATA { GRAPH <cgmes:model:TP> { <urn:x> <urn:p> 1 } }",
                "Content-Type", "application/sparql-update");
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
        assertThat(select("TP", "").body()).contains("tp");
        assertThat(select("EQ", "&start=TP").body()).contains("new eq");
    }

    // [utest->dsn~model-export~6]
    @Test
    void anExportContainsEachNewModelThatItNeeds() throws Exception {
        load(model(SSH1, "SteadyStateHypothesis", NORTH, T1, 1, "ssh", EQ));
        // The EQ arrives later than the SSH that needs it.
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "eq"));
        edit("EQ", "new eq");
        var response = client.send(request("GET", "/" + dataset + "/cimxml?graph=cgmes:model:SSH", new byte[0]), java.net.http.HttpResponse.BodyHandlers.ofByteArray());
        assertThat(response.headers().firstValue("Content-Type")).contains("application/zip");
        var ssh = export("SSH");
        assertThat(version(ssh)).isEqualTo("2");
        assertThat(ssh).contains("DependentOn rdf:resource=\"urn:uuid:" + identifier(export("EQ")));
        assertThat(export("SSH")).isEqualTo(ssh);
    }

    // [utest->dsn~model-export~6]
    @Test
    void anExportNeverUsesAVersionTwoTimes() throws Exception {
        var version = "<md:Model.version>1</md:Model.version>";
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "a").replace(version, ""));
        edit("EQ", "b");
        assertThat(version(export("EQ"))).isEqualTo("1");
        load(model(id('9'), "CoreEquipment", NORTH, T1, 1, "c").replace(version, ""));
        edit("EQ", "d");
        assertThat(version(export("EQ"))).isEqualTo("2");
    }

    // [utest->dsn~context-resolution~5]
    @Test
    void aResultThatAnInputUsesMustAlsoAgree() throws Exception {
        loadNorth();
        load(model(id('5'), "DiagramLayout", NORTH, T1, 1, "dl", TP));
        assertThat(select("TP", "").body()).contains("tp");
        loadSecondSsh();
        assertThat(versions(context("").get("leftOut"))).containsExactly("SV 1", "TP 1");
        // The user must know that the file does not contain them.
        assertThat(send("GET", "/" + dataset + "/cimxml", null).headers().firstValue("Cimnemom-Left-Out")).contains("2");
        assertProblem(select("TP", ""), 409, "model_conflict");
    }

    // [utest->dsn~context-resolution~5]
    @Test
    void theDependenciesOfReplacedInputsAreNotInTheContext() throws Exception {
        load(model(id('a'), "EquipmentBoundary", BORDER, T0, 1, "old border"), model(id('b'), "EquipmentBoundary", BORDER, T1, 1, "new border"),
                model(EQ, "CoreEquipment", NORTH, T0, 1, "old eq", id('a')), model(id('9'), "CoreEquipment", NORTH, T1, 1, "new eq", id('b')),
                model(SSH1, "SteadyStateHypothesis", NORTH, T1, 1, "ssh", EQ));
        var context = context("scenarioTime=" + T1 + mas(NORTH));
        // The time and not the replaced equipment selects the boundary.
        assertThat(context.get("models").toString()).contains("cgmes:boundary:EQ:example.org_border:20260101T003000Z")
                .doesNotContain("cgmes:boundary:EQ:example.org_border:20251201T000000Z");
        assertThat(context.get("notes")).hasSize(1);
        assertThat(context.get("leftOut")).hasSize(1);
        assertThat(select("EQ", "&scenarioTime=" + T1).body()).contains("old eq").doesNotContain("new eq");
    }

    // [utest->dsn~context-resolution~5]
    @Test
    void deletedDataIsMissing() throws Exception {
        loadNorth();
        assertThat(send("DELETE", "/" + dataset + "/data?graph=" + encode("cgmes:model:EQ:example.org_north:20260101T003000Z"), null).statusCode()).isEqualTo(201);
        assertThat(context("").get("missing").toString()).contains("cgmes:model:EQ:example.org_north");
        assertProblem(select("EQ", ""), 409, "model_conflict");
        assertThat(select("EQ", "&start=SV").body()).contains("eq");
    }

    // [utest->dsn~context-neighbours~2]
    // [utest->dsn~context-report~3]
    @Test
    void theReportContainsTheMissingModelsOfAllData() throws Exception {
        loadNorth();
        load(CimXmlTest.dataset(id('6'), "DL", "diagram").replace("</dcat:Dataset>", "<dcterms:requires rdf:resource=\"urn:uuid:" + EQ
                + "\"/><dcterms:requires rdf:resource=\"urn:uuid:" + id('7') + "\"/></dcat:Dataset>"));
        for (var parameters : List.of("", mas(NORTH), "&start=SV")) {
            assertThat(context("scenarioTime=" + T1 + parameters).get("missing").toString()).as(parameters).contains(id('7'));
        }
    }

    // [utest->dsn~context-queries~1]
    @Test
    void theFormOfAQueryDoesNotChangeItsContext() throws Exception {
        loadNorth();
        var form = send("POST", "/" + dataset + "/sparql", "query=" + encode(NAME.formatted("EQ")) + "&branch=main",
                "Content-Type", "application/x-www-form-urlencoded", "Accept", "text/csv");
        assertThat(form.statusCode()).as(form.body()).isEqualTo(200);
        assertThat(form.body()).contains("eq");
        var comment = "SELECT DISTINCT ?g { GRAPH # comment\n ?g { ?s a <http://iec.ch/TC57/CIM100#Breaker> } }";
        assertThat(query(comment, "")).contains("cgmes:model:EQ\n").doesNotContain("example.org_north");
    }

    // [utest->dsn~managed-change~3]
    @Test
    void theServiceSelectsTheCommitsItself() throws Exception {
        for (var parameter : List.of("beside=true", "id=" + id('c'))) {
            assertProblem(send("POST", "/" + dataset + "/version/commits?" + parameter, "TX .\nA <urn:a> <urn:b> <urn:c> <urn:g> .\nTC .\n",
                    "Content-Type", "text/rdf-patch"), 400, "invalid");
        }
    }

    // [utest->dsn~shared-data~1]
    @Test
    void commonDataForTwoGridsSurvivesAnExportAndAnImport() throws Exception {
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "north"), model(id('5'), "CoreEquipment", SOUTH, T1, 1, "south"));
        var graph = "cgmes:common:DL:example.org_region:20260101T003000Z";
        var md = "http://iec.ch/TC57/61970-552/ModelDescription/1#";
        var own = "https://arne-bdt.github.io/cimnemom/vocabulary#";
        // The web interface makes a shared diagram with these statements.
        var response = update(("INSERT DATA { GRAPH <%1$s> { <urn:uuid:1> a <http://iec.ch/TC57/CIM100#Diagram> ; <http://iec.ch/TC57/CIM100#IdentifiedObject.name> 'shared' } "
                + "GRAPH <%2$s> { <%1$s> a <%3$sFullModel> ; <%3$sModel.scenarioTime> '%4$s' ; <%3$sModel.modelingAuthoritySet> 'http://example.org/region' ; "
                + "<%3$sModel.profile> 'http://iec.ch/TC57/ns/CIM/DiagramLayout-EU/3.0' ; <%5$suses> <cgmes:model:EQ:example.org_north:20260101T003000Z> , "
                + "<cgmes:model:EQ:example.org_south:20260101T003000Z> } }").formatted(graph, graph.replace("common", "common-info"), md, T1, own));
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
        var exported = send("GET", "/" + dataset + "/cimxml?graph=cgmes:common:DL" + mas(NORTH) + mas(SOUTH), null).body();
        assertThat(exported).contains("DependentOn rdf:resource=\"urn:uuid:" + EQ, "DependentOn rdf:resource=\"urn:uuid:" + id('5'), ">http://example.org/region<");
        // The header does not contain the purpose of the data, but the server knows the model.
        assertThat(load(zip(exported), "application/zip").statusCode()).isEqualTo(204);
        var next = exported.replace(identifier(exported), id('9')).replace(">shared<", ">next<").replaceAll("(<md:Model.version>)[^<]*", "$12")
                .replace("</md:FullModel>", "<md:Model.Supersedes rdf:resource=\"urn:uuid:" + identifier(exported) + "\"/></md:FullModel>");
        load(next);
        var names = send("GET", "/" + dataset + "/data?graph=" + encode(graph), null).body();
        assertThat(names).contains("next").doesNotContain("shared");
        assertThat(send("GET", "/" + dataset + "/models", null).body()).doesNotContain("cgmes:model:DL");
    }

    // [utest->dsn~model-export~6]
    @Test
    void exportsAtTheSameTimeUseTheSameIdentifier() throws Exception {
        loadNorth();
        for (int round = 0; round < 3; round++) {
            edit("EQ", "edit " + round);
            var tasks = Collections.nCopies(8, (Callable<String>) () -> export("EQ"));
            var found = new ArrayList<String>();
            try (var threads = Executors.newFixedThreadPool(tasks.size())) {
                for (var each : threads.invokeAll(tasks)) {
                    found.add(identifier(each.get()) + " " + version(each.get()));
                }
            }
            assertThat(found).containsOnly(found.getFirst());
            assertThat(found.getFirst()).endsWith(" " + (round + 2));
        }
    }

    // [utest->dsn~model-register~3]
    @Test
    void oneIdentifierCannotHaveTwoContentsInOneArchive() throws Exception {
        var before = head();
        var one = model(EQ, "CoreEquipment", NORTH, T1, 1, "one");
        var response = load(zip(one, model(EQ, "CoreEquipment", NORTH, T1, 1, "two")), "application/zip");
        assertProblem(response, 409, "model_conflict");
        assertThat(response.body()).contains("urn:uuid:" + EQ, "different content");
        assertThat(head()).isEqualTo(before);
        // The server did not keep the identifier. The same file two times is no problem.
        load(one, one);
    }

    // [utest->dsn~period-export~1]
    // [utest->dsn~exchange-log~4]
    @Test
    void theLogTellsThatAnArchiveIsNotComplete() throws Exception {
        loadNorth();
        loadSecondSsh();
        var response = client.send(request("GET", "/" + dataset + "/cimxml?scenarioTime=" + T1 + "&until=" + T1, new byte[0]), HttpResponse.BodyHandlers.ofByteArray());
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(textOf(response.body())).contains("ssh 2").doesNotContain(">sv<", ">ssh 1<");
        assertThat(send("GET", "/" + dataset + "/cimxml/log?limit=1", null).body()).contains("does not contain", "do not agree with the other data");
    }

    /** A difference model for a different time than its base. */
    private static String change(String id, String base, String time, String oldName, String newName) {
        return CimXmlTest.difference(id, base, oldName, newName).replace("http://example.org/TestEquipment/1.0", "http://iec.ch/TC57/ns/CIM/SteadyStateHypothesis-EU/3.0")
                .replaceAll("(?s)<cim:Breaker .*?</cim:Breaker>", "")
                .replace("<md:Model.Supersedes", "<md:Model.modelingAuthoritySet>" + NORTH + "</md:Model.modelingAuthoritySet><md:Model.version>1</md:Model.version><md:Model.scenarioTime>"
                        + time + "</md:Model.scenarioTime><md:Model.Supersedes");
    }

    // [utest->dsn~import-links~1]
    // [utest->dsn~import-differences~1]
    // [utest->dsn~created-graphs~1]
    @Test
    void aChainOverManyTimesGivesOneGraphForEachTime() throws Exception {
        var full = model(id('1'), "SteadyStateHypothesis", NORTH, "2026-01-01T00:00:00Z", 1, "v0");
        var documents = new ArrayList<String>();
        for (int hour = 8; hour > 0; hour--) {
            documents.add(change(id((char) ('1' + hour)), id((char) ('0' + hour)), "2026-01-01T0" + hour + ":00:00Z", "v" + (hour - 1), "v" + hour));
        }
        documents.add(full);
        load(documents.toArray(String[]::new));
        for (int hour = 0; hour < 9; hour++) {
            assertThat(select("SSH:example.org_north:20260101T0" + hour + "0000Z", "").body()).contains("v" + hour).doesNotContain("v" + (hour + 1));
        }
        // The server knows all models.
        assertThat(load(zip(documents.toArray(String[]::new)), "application/zip").statusCode()).isEqualTo(204);
        // The next delivery starts from a time in the middle.
        load(change(id('a'), id('5'), "2026-01-01T09:00:00Z", "v4", "v9"));
        assertThat(select("SSH:example.org_north:20260101T090000Z", "").body()).contains("v9");
        // A change of the last time has no effect on the others, although their contents refer to it.
        var update = "DELETE WHERE { GRAPH <cgmes:model:SSH:example.org_north:20260101T080000Z> { ?s ?p ?o } }";
        assertThat(send("POST", "/" + dataset + "/update", update, "Content-Type", "application/sparql-update").statusCode()).isEqualTo(201);
        assertThat(select("SSH:example.org_north:20260101T030000Z", "").body()).contains("v3");
    }

    // [utest->dsn~import-problems~2]
    @Test
    void theAnswerNamesEachIncorrectFile() throws Exception {
        var before = head();
        var inner = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(inner)) {
            zip.putNextEntry(new ZipEntry("North_SSH.XML"));
            zip.write("<a/>".getBytes(StandardCharsets.UTF_8));
        }
        var body = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(body)) {
            zip.putNextEntry(new ZipEntry("correct.xml"));
            zip.write(model(EQ, "CoreEquipment", NORTH, T1, 1, "eq").getBytes(StandardCharsets.UTF_8));
            zip.putNextEntry(new ZipEntry("Delivery.zip"));
            zip.write(inner.toByteArray());
            zip.putNextEntry(new ZipEntry("unfinished.xml"));
            zip.write(model(SSH1, "SteadyStateHypothesis", NORTH, T1, 1, "ssh").replace("</rdf:RDF>", "").getBytes(StandardCharsets.UTF_8));
        }
        var response = load(body.toByteArray(), "application/zip");
        assertProblem(response, 400, "invalid");
        var problem = JsonMapper.shared().readTree(response.body());
        assertThat(problem.get("problemCount").asInt()).isEqualTo(2);
        assertThat(problem.get("problems").get(0).get("file").asString()).isEqualTo("Delivery.zip/North_SSH.XML");
        assertThat(problem.get("problems").get(0).has("model")).isFalse();
        assertThat(problem.get("problems").get(1).get("file").asString()).isEqualTo("unfinished.xml");
        assertThat(problem.get("problems").get(1).get("model").asString()).isEqualTo("urn:uuid:" + SSH1);
        assertThat(problem.get("detail").asString()).startsWith("2 of 3 files have a problem. The first one is Delivery.zip/North_SSH.XML: ");
        assertThat(head()).isEqualTo(before);
    }

    /** One file in the format Jelly can contain many models. The numbers in the text must agree. */
    // [utest->dsn~import-problems~2]
    @Test
    void theAnswerCountsTheModelsOfAJellyFile() throws Exception {
        var text = new StringBuilder("PREFIX md: <http://iec.ch/TC57/61970-552/ModelDescription/1#> ");
        for (int i = 1; i < 4; i++) {
            text.append("GRAPH <urn:g%1$d> { <urn:uuid:%2$s> a md:FullModel ; md:Model.profile \"http://example.org/unknown/%1$d\" ; md:Model.modelingAuthoritySet \"%3$s\" ; md:Model.scenarioTime \"%4$s\" } "
                    .formatted(i, id((char) ('0' + i)), NORTH, T1));
        }
        var data = DatasetGraphFactory.create();
        RDFParser.fromString(text.toString(), Lang.TRIG).parse(data);
        var jelly = new ByteArrayOutputStream();
        RDFWriter.source(data).lang(JellyLanguage.JELLY).output(jelly);
        var response = load(jelly.toByteArray(), JellyLanguage.JELLY.getHeaderString());
        assertThat(response.statusCode()).isBetween(400, 409);
        var problem = JsonMapper.shared().readTree(response.body());
        assertThat(problem.get("problemCount").asInt()).isEqualTo(3);
        assertThat(problem.get("detail").asString()).startsWith("3 of 3 models have a problem. The first one is urn:uuid:");
    }

    // [utest->dsn~import-problems~2]
    @Test
    void theAnswerContainsAMaximumOf100Problems() throws Exception {
        var documents = new String[120];
        Arrays.fill(documents, "text");
        var response = load(zip(documents), "application/zip");
        assertProblem(response, 400, "invalid");
        var problem = JsonMapper.shared().readTree(response.body());
        assertThat(problem.get("problemCount").asInt()).isEqualTo(120);
        assertThat(problem.get("problems")).hasSize(100);
    }
}
