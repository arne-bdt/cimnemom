package io.github.arnebdt.cimnemom.nmm;

import java.net.CookieManager;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** The login of programs and browsers, and the roles. */
class LoginTest extends PermissionTestBase {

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

    // [utest->dsn~roles~2]
    @Test
    void aUserWithoutARoleCanDoNothing() throws Exception {
        var guest = LOGIN.token("guest", List.of("offline_access"));
        assertThat(json(as(guest, "GET", "/session", null)).get("rights")).isEmpty();
        assertDenied(as(guest, "GET", "/datasets", null));
        assertThat(as(guest, "GET", "/" + dataset + "/data", null).body()).contains("You have no role");
    }

    // [utest->dsn~login~1]
    // [utest->dsn~login-session~2]
    @Test
    void aBrowserGetsASession() throws Exception {
        var browser = HttpClient.newBuilder().cookieHandler(new CookieManager()).build();
        LOGIN.user = "anna";
        LOGIN.roles = List.of("modeler");
        LOGIN.seconds = 5;
        LOGIN.isClosed = false;
        var start = get(browser, "/?dataset=a", "Accept", "text/html");
        assertThat(start.headers().firstValue("Location").orElseThrow()).endsWith("/oauth2/authorization/keycloak");
        assertThat(start.headers().firstValue("Content-Security-Policy").orElse("")).contains("default-src 'none'");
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
        // [utest->dsn~login-notice~1]
        assertThat(json(get(browser, "/session")).get("notice").isNull()).isTrue();
        assertThat(as(ANNA, "PUT", "/notice", "{\"text\":\"x\"}", "Content-Type", JSON).statusCode()).isEqualTo(403);
        assertThat(as(ADMIN, "PUT", "/notice", "{\"text\":\"" + "x".repeat(5001) + "\"}", "Content-Type", JSON).statusCode()).isEqualTo(400);
        try {
            for (var text : List.of("Only for work <b>", "A new text")) {
                var body = "{\"text\":\"" + text + "\"}";
                assertThat(as(ADMIN, "PUT", "/notice", body, "Content-Type", JSON).statusCode()).isEqualTo(200);
                assertThat(json(get(browser, "/session")).get("notice").asString()).isEqualTo(text);
                var answer = browser.send(HttpRequest.newBuilder(uri("/session/notice")).header("Content-Type", JSON).POST(HttpRequest.BodyPublishers.ofString(body)).build(),
                        HttpResponse.BodyHandlers.ofString());
                assertThat(answer.statusCode()).as(answer.body()).isEqualTo(204);
                assertThat(json(get(browser, "/session")).get("notice").isNull()).isTrue();
            }
            // A program has no session, thus it gets no notice.
            assertThat(json(as(ANNA, "GET", "/session", null)).get("notice").isNull()).isTrue();
        } finally {
            as(ADMIN, "PUT", "/notice", "{\"text\":\"\"}", "Content-Type", JSON);
        }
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

    // [utest->dsn~login-session~2]
    @Test
    void aValidAccessTokenNeedsNoNewOne() throws Exception {
        var browser = HttpClient.newBuilder().cookieHandler(new CookieManager()).build();
        LOGIN.user = "anna";
        LOGIN.roles = List.of("modeler");
        LOGIN.seconds = 300;
        LOGIN.isClosed = false;
        login(browser);
        var before = LOGIN.refreshes.get();
        // The login server can have a short interruption. The user continues the work until the end of the token.
        LOGIN.isClosed = true;
        try {
            for (int i = 0; i < 3; i++) {
                assertThat(get(browser, "/session").body()).contains("\"user\":\"anna\"");
            }
            assertThat(LOGIN.refreshes.get()).isEqualTo(before);
        } finally {
            LOGIN.isClosed = false;
            LOGIN.nonce = null;
        }
    }

    /** With the login, the default headers for security forbid a copy in the browser. They must not replace the headers of the files. */
    // [utest->dsn~ui-delivery~3]
    @Test
    void theLoginDoesNotChangeTheCacheOfTheFiles() throws Exception {
        assertThat(as(ANNA, "GET", "/page-Ab12_cd9.js", null).headers().allValues("Cache-Control")).containsExactly("max-age=31536000, immutable");
        assertThat(as(ANNA, "GET", "/index.html", null).headers().firstValue("Cache-Control").orElseThrow()).contains("no-cache").doesNotContain("immutable");
        assertThat(as(ANNA, "GET", "/datasets", null).headers().firstValue("Cache-Control").orElseThrow()).contains("no-store");
        assertThat(as(null, "GET", "/page-Ab12_cd9.js", null).headers().firstValue("Cache-Control").orElseThrow()).contains("no-store");
    }
}
