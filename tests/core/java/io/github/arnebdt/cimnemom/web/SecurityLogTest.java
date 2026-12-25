package io.github.arnebdt.cimnemom.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;

/** The transport of the security log to a syslog server. */
class SecurityLogTest {

    private static String receive(DatagramSocket socket) throws Exception {
        var packet = new DatagramPacket(new byte[65_000], 65_000);
        socket.receive(packet);
        return new String(packet.getData(), 0, packet.getLength(), StandardCharsets.UTF_8);
    }

    // [utest->dsn~security-log-transport~1]
    // [utest->dsn~security-events~1]
    // [utest->dsn~security-event-fields~1]
    @Test
    void sendsTheEventsToASyslogServer() throws Exception {
        try (var socket = new DatagramSocket(0, InetAddress.getLoopbackAddress())) {
            socket.setSoTimeout(5000);
            try (var context = new SpringApplicationBuilder(SecurityLogConfiguration.class).web(WebApplicationType.NONE)
                    .run("--spring.application.name=test-service", "--security-log.syslog=127.0.0.1:" + socket.getLocalPort())) {
                assertThat(context.isActive()).isTrue();
                // The facility authpriv has the number 10, and the level INFO has the number 6.
                assertThat(receive(socket)).startsWith("<86>").contains("Security event: event.action=\"start\" event.outcome=\"success\"")
                        .containsPattern("test-service: " + Instant.now().toString().substring(0, 13) + ":\\d\\d:\\d\\d\\.\\d{3}Z Security event");

                var fields = new HashMap<String, Object>(Map.of("url.path", "/a\nSecurity event: event.action=\"login\"\u2028\u202E", "http.response.status_code", 403));
                fields.put("event.reason", null);
                SecurityLog.write("access-denied", false, fields);
                assertThat(receive(socket)).startsWith("<84>").contains("url.path=\"/a Security event: event.action='login'  \"", "http.response.status_code=\"403\"")
                        .doesNotContain("\n", "\u2028", "\u202E", "event.reason");
                SecurityLog.write("x", true, Map.of("user.name", "u".repeat(1000)));
                assertThat(receive(socket)).contains("u".repeat(300) + "…\"").doesNotContain("u".repeat(301));
            }
            assertThat(receive(socket)).contains("event.action=\"stop\"");
            // After the stop, the service sends nothing.
            SecurityLog.write("late", true, Map.of());
            socket.setSoTimeout(200);
            assertThatThrownBy(() -> receive(socket)).isInstanceOf(java.net.SocketTimeoutException.class);
        }
    }

    // [utest->dsn~security-log-transport~1]
    @Test
    void anUnknownServerStopsTheStart() {
        assertThatThrownBy(() -> new SecurityLogConfiguration("test", "unknown.invalid:514")).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("unknown host unknown.invalid");
    }
}
