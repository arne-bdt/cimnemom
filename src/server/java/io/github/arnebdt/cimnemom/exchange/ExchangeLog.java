package io.github.arnebdt.cimnemom.exchange;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/** The permanent list of all imports and exports of one dataset. */
// [impl->dsn~exchange-log~1]
public final class ExchangeLog {

    /**
     * One import or export.
     *
     * @param commit the new commit of an import, or the exported commit, or null if there is none
     * @param models the identifiers of the models that the server read or wrote
     * @param detail the cause of a failure, or null
     */
    public record Entry(Instant time, Type type, Result result, String author, UUID commit, List<String> models, String detail) {
    }

    public enum Type { IMPORT, EXPORT }

    public enum Result { DONE, NO_CHANGE, FAILED }

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final Path file;

    public ExchangeLog(Path directory) {
        file = directory.resolve("exchange.jsonl");
    }

    public synchronized void add(Entry entry) {
        try {
            // Start with a new line. Thus an entry that is not complete cannot damage the next one.
            Files.writeString(file, "\n" + JSON.writeValueAsString(entry), StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The entries from new to old. */
    public synchronized List<Entry> entries(int limit) {
        if (!Files.exists(file)) {
            return List.of();
        }
        try {
            // Do not use a strict decoder: an interruption can damage one character.
            var lines = new String(Files.readAllBytes(file), StandardCharsets.UTF_8).lines().toList();
            var result = new ArrayList<Entry>();
            for (int i = lines.size() - 1; i >= 0 && result.size() < limit; i--) {
                if (!lines.get(i).isBlank()) {
                    try {
                        result.add(JSON.readValue(lines.get(i), Entry.class));
                    } catch (JacksonException e) {
                        // The server stopped while it wrote this entry.
                    }
                }
            }
            return result;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
