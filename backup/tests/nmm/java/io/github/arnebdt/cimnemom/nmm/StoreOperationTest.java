package io.github.arnebdt.cimnemom.nmm;

import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

import static org.assertj.core.api.Assertions.assertThat;

/** The interface of the store for changes that a client saves only one time. */
// [utest->dsn~named-operations~1]
// [utest->dsn~version-interface~9]
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class StoreOperationTest extends ServerTestBase {

    private static final String OPERATION = "SPARQL-VC-Operation";
    private static final String PATCH = "text/rdf-patch";

    private HttpResponse<String> toStore(String method, String path, String body, String... headers) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + storePort() + path)).method(method, HttpRequest.BodyPublishers.ofString(body));
        if (headers.length > 0) {
            request.headers(headers);
        }
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> open(String name, int attempt) throws Exception {
        return toStore("PUT", "/" + dataset + "/version/operations/" + name, "{\"attempt\":" + attempt + "}", "Content-Type", "application/json");
    }

    private HttpResponse<String> patch(String value, String parameters, String operation) throws Exception {
        return toStore("POST", "/" + dataset + "/version/commits?branch=main" + parameters, "TX .\nA <urn:a> <urn:b> \"" + value + "\" <urn:g> .\nTC .\n", "Content-Type", PATCH, OPERATION, operation);
    }

    @Test
    void theStoreSavesAChangeOnlyOneTime() throws Exception {
        assertThat(open("workflow/7/copy/0", 1).body()).isEqualTo("{}");
        var saved = patch("1", "", "workflow/7/copy/0;attempt=1");
        assertThat(saved.statusCode()).as(saved.body()).isEqualTo(201);
        assertProblem(patch("2", "", "workflow/7/copy/0;attempt=1"), 409, "old_attempt");
        assertThat(open("workflow/7/copy/0", 2).body()).isEqualTo("{\"commit\":\"" + id(saved) + "\"}");
        assertProblem(open("workflow/7/copy/0", 1), 409, "old_attempt");

        assertProblem(patch("2", "&trial=true", "x;attempt=1"), 400, "invalid");
        assertProblem(patch("2", "&beside=true", "x;attempt=1"), 400, "invalid");
        assertProblem(patch("2", "", "x"), 400, "invalid");
        assertProblem(open("x", 0), 400, "invalid");
        assertProblem(toStore("PUT", "/" + dataset + "/version/operations/x", "{}", "Content-Type", "application/json"), 400, "invalid");
    }

    @Test
    void theStoreMakesADatasetOnlyOneTime() throws Exception {
        dataset = dataset + "-copy";
        assertThat(open("a", 1).statusCode()).isEqualTo(200);
        for (int i = 0; i < 2; i++) {
            assertThat(toStore("PUT", "/datasets/" + dataset, "", OPERATION, "a;attempt=1").statusCode()).isEqualTo(201);
        }
        assertProblem(toStore("PUT", "/datasets/" + dataset, ""), 409, "exists");
        open("a", 2);
        assertProblem(toStore("PUT", "/datasets/" + dataset, "", OPERATION, "a;attempt=1"), 409, "old_attempt");
    }

    /** A client could complete the operation of a workflow with a different change. */
    @Test
    void aClientOfTheServiceCannotUseAnOperation() throws Exception {
        assertProblem(put(":a :b 1", OPERATION, "a;attempt=1"), 400, "invalid");
        assertProblem(send("POST", "/" + dataset + "/version/merge", "{\"into\":\"main\",\"from\":\"main\"}", "Content-Type", "application/json", OPERATION, "a;attempt=1"), 400, "invalid");
        assertThat(send("PUT", "/" + dataset + "/version/operations/a", "{\"attempt\":1}", "Content-Type", "application/json").statusCode()).isEqualTo(405);
    }
}
