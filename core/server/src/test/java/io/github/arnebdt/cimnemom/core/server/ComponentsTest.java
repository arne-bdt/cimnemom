package io.github.arnebdt.cimnemom.core.server;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** A wrong component stops only itself. */
class ComponentsTest {

    private static void component(Path all, String name, String start) throws IOException {
        var classes = all.resolve(name).resolve("target/classes");
        var service = Files.createDirectories(classes.resolve("META-INF/services")).resolve("io.github.arnebdt.cimnemom.core.api.Component");
        Files.writeString(service, name + ".Main");
        var source = Files.writeString(all.resolve(name).resolve("Main.java"), """
                package %s;
                import io.github.arnebdt.cimnemom.core.api.*;
                public class Main implements Component {
                    public record Question(GridRef grid, String text) {}
                    public String name() { return "%s"; }
                    public void start(Host host) {
                        host.check("check", (before, after) -> java.util.List.of());
                        host.route("answer", Question.class, (question, grids) -> question);
                        %s
                    }
                }
                """.formatted(name, name, start));
        assertThat(ToolProvider.getSystemJavaCompiler().run(null, null, null, "-proc:none", "-cp", System.getProperty("java.class.path"), "-d", classes.toString(), source.toString())).isZero();
    }

    @Test
    void onlyACorrectStartRegistersSomething(@TempDir Path folder) throws IOException {
        var all = Files.createDirectories(folder.resolve("components"));
        component(all, "error", "if (true) throw new StackOverflowError();");
        component(all, "good", "");
        component(all, "slow", "while (true) { Thread.onSpinWait(); }");
        try (var server = TestServer.start(folder.resolve("files"), all, "--check.time=2s")) {
            var ada = server.person("Ada");
            assertThat(ada.get("/api/components").valueStream().map(line -> line.get("name").asString())).containsExactly("good");
            assertThat(ada.get("/api/admin/checks").valueStream().map(line -> line.get("check").asString())).containsExactly("good/check");
            assertThat(ada.get("/api/components/good/answer?grid=study:1&text=x").get("text").asString()).isEqualTo("x");
            assertThat(ada.ask("GET", "/api/components/error/answer?grid=study:1&text=x", null).status()).isEqualTo(404);
            for (var address : List.of("?grid=study:1", "?text=x", "")) {
                var answer = ada.ask("GET", "/api/components/good/answer" + address, null);
                assertThat(answer.status()).isEqualTo(400);
                assertThat(answer.json().get("code").asString()).isEqualTo("wrong-request");
            }
            assertThat(ada.ask("PUT", "/api/admin/checks", Map.of()).status()).isEqualTo(400);
        }
    }
}
