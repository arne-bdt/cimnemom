package io.github.arnebdt.cimnemom.core.server;

import io.github.arnebdt.cimnemom.core.grid.Settings;
import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.unit.DataSize;

/** The content of settings.properties. The folders are texts, because Spring first searches for a path in the resources of the program. */
@ConfigurationProperties
record Options(Database database, String folder, String components, int threads, Upload upload, Unsaved unsaved, CheckTime check, Save save, Answer answer, Login login) {

    record Database(String url, String user, String password) {
    }

    record Upload(DataSize size) {
    }

    record Unsaved(Duration life) {
    }

    record CheckTime(Duration time) {
    }

    record Save(int repetitions) {
    }

    record Answer(int objects) {
    }

    record Login(List<String> test) {
    }

    int usedThreads() {
        return threads > 0 ? threads : Runtime.getRuntime().availableProcessors();
    }

    Settings settings() {
        return new Settings(usedThreads(), upload.size().toBytes(), unsaved.life(), check.time(), save.repetitions());
    }
}
