package io.github.arnebdt.cimnemom.nmm;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/** A small login server for tests, with the addresses of a realm in Keycloak. */
final class LoginServer {

    static final String CLIENT = "cimnemom";

    private final HttpServer server;
    private final RSAKey key;
    /** The user of the next login in a browser. */
    volatile String user = "anna";
    volatile List<String> roles = List.of("modeler");
    volatile String nonce;
    volatile int seconds = 300;
    volatile boolean isClosed;
    final AtomicInteger refreshes = new AtomicInteger();

    LoginServer() {
        try {
            key = new RSAKeyGenerator(2048).keyID("test").generate();
            server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        } catch (IOException | JOSEException e) {
            throw new IllegalStateException(e);
        }
        server.createContext("/realms/test/protocol/openid-connect/certs", exchange -> send(exchange, 200, new JWKSet(key.toPublicJWK()).toString()));
        server.createContext("/realms/test/protocol/openid-connect/token", exchange -> {
            var form = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            if (form.contains("grant_type=refresh_token")) {
                refreshes.incrementAndGet();
            }
            if (isClosed) {
                send(exchange, 400, "{\"error\":\"invalid_grant\"}");
                return;
            }
            send(exchange, 200, "{\"token_type\":\"Bearer\",\"expires_in\":" + seconds + ",\"scope\":\"openid profile\",\"refresh_token\":\"r\",\"access_token\":\""
                    + token(user, roles) + "\",\"id_token\":\"" + token(user, roles) + "\"}");
        });
        server.start();
    }

    private static void send(HttpExchange exchange, int status, String json) throws IOException {
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        var bytes = json.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    String issuer() {
        return "http://localhost:" + server.getAddress().getPort() + "/realms/test";
    }

    /** The token is valid for longer than all tests together, because the tests of all classes share some tokens. */
    String token(String user, List<String> roles, String... groups) {
        return token(user, roles, List.of(groups), issuer(), CLIENT, Instant.now().plusSeconds(3600));
    }

    String token(String user, List<String> roles, List<String> groups, String issuer, String audience, Instant end) {
        try {
            var claims = new JWTClaimsSet.Builder().issuer(issuer).audience(audience).subject("id-" + user).claim("preferred_username", user)
                    .claim("name", "User " + user).claim("roles", roles).claim("groups", groups).claim("nonce", nonce)
                    .issueTime(new Date()).expirationTime(Date.from(end)).build();
            var token = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID("test").build(), claims);
            token.sign(new RSASSASigner(key));
            return token.serialize();
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }
}
