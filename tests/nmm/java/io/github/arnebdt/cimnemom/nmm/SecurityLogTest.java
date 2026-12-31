package io.github.arnebdt.cimnemom.nmm;

import java.net.CookieManager;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** The events that the service writes for the operator. */
class SecurityLogTest extends PermissionTestBase {

    // [utest->dsn~security-events~2]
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
        // The editor for workflows examines a draft after each input. This changes nothing, but a request without the right is in the log.
        var examination = path + "/workflows/draft/examination";
        assertThat(events(() -> assertThat(as(ADMIN, "POST", examination, "{}", "Content-Type", JSON).statusCode()).isEqualTo(200))).isEmpty();
        assertThat(events(() -> as(ANNA, "POST", examination, "{}", "Content-Type", JSON))).containsExactly("access-denied failure anna " + examination + " 403");
        assertThat(events(() -> as(ADMIN, "PUT", "/permissions", GRANTS, "Content-Type", JSON, "If-Match", "\"0\""))).hasSize(1).first().asString()
                .startsWith("permission-change failure admin /permissions 412");
        grant(entries(entry("user:anna", dataset, "EQ", ALL, false)));
        // The user gets the answer that the dataset does not exist. The log tells more.
        assertThat(events(() -> as(READER, "GET", path + "/context", null))).containsExactly("access-denied failure rita " + path + "/context 404");
    }

    // [utest->dsn~security-events~2]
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
}
