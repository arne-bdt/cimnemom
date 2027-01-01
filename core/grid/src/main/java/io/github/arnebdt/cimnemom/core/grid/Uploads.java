package io.github.arnebdt.cimnemom.core.grid;

import io.github.arnebdt.cimnemom.core.api.Files;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Files that wait for an import. At this time, they end with the process. */
public final class Uploads {

    private record Upload(String who, String name, Path path, Instant at) {
    }

    private final Path folder;
    private final Settings settings;
    private final Map<UUID, Upload> uploads = new ConcurrentHashMap<>();

    Uploads(Path folder, Settings settings) {
        this.folder = folder;
        this.settings = settings;
        try {
            java.nio.file.Files.createDirectories(folder);
            try (var old = java.nio.file.Files.list(folder)) {
                for (var path : old.toList()) {
                    java.nio.file.Files.delete(path);
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    Own of(String who) {
        return new Own(who);
    }

    void deleteOld(Instant end) {
        uploads.forEach((id, upload) -> {
            if (upload.at().isBefore(end) && uploads.remove(id, upload)) {
                delete(upload.path());
            }
        });
    }

    private static void delete(Path path) {
        try {
            java.nio.file.Files.deleteIfExists(path);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The files of one person. */
    public final class Own implements Files {

        private final String who;

        private Own(String who) {
            this.who = who;
        }

        @Override
        public UUID put(String name, InputStream content) {
            var id = UUID.randomUUID();
            var path = folder.resolve(id.toString());
            try {
                copy(content, path);
            } catch (IOException e) {
                delete(path);
                throw new UncheckedIOException(e);
            } catch (Problem e) {
                delete(path);
                throw e;
            }
            uploads.put(id, new Upload(who, name, path, Instant.now()));
            return id;
        }

        private void copy(InputStream content, Path path) throws IOException {
            try (var out = java.nio.file.Files.newOutputStream(path)) {
                var buffer = new byte[1 << 16];
                long size = 0;
                for (int length = content.read(buffer); length >= 0; length = content.read(buffer)) {
                    size += length;
                    if (size > settings.upload()) {
                        throw new Problem("too-large", Map.of("bytes", Long.toString(settings.upload())));
                    }
                    out.write(buffer, 0, length);
                }
            }
        }

        private Upload upload(UUID file) {
            var upload = uploads.get(file);
            if (upload == null || !upload.who().equals(who)) {
                throw new NoSuchElementException("file " + file);
            }
            return upload;
        }

        public String name(UUID file) {
            return upload(file).name();
        }

        @Override
        public InputStream open(UUID file) {
            try {
                return java.nio.file.Files.newInputStream(upload(file).path());
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
    }
}
