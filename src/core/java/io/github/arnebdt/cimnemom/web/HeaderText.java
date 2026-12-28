package io.github.arnebdt.cimnemom.web;

import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Base64;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/** JSON in an HTTP header, compressed with gzip and encoded with Base64. */
final class HeaderText {

    /** The servers accept headers of 256 KB. The other headers need some space also. */
    private static final int MAX_LENGTH = 200_000;
    /** A small header can become a very large text. */
    private static final int MAX_CONTENT = 20_000_000;
    private static final JsonMapper JSON = JsonMapper.shared();

    private HeaderText() {
    }

    static String encode(Object content, String tooLarge) {
        var bytes = new ByteArrayOutputStream();
        try (var zip = new GZIPOutputStream(bytes)) {
            zip.write(JSON.writeValueAsBytes(content));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        var text = Base64.getEncoder().encodeToString(bytes.toByteArray());
        if (text.length() > MAX_LENGTH) {
            throw new VersionException(Code.INVALID, tooLarge);
        }
        return text;
    }

    static <T> T decode(String name, String header, Class<T> type) {
        try (var zip = new GZIPInputStream(new ByteArrayInputStream(Base64.getDecoder().decode(header)))) {
            var bytes = zip.readNBytes(MAX_CONTENT + 1);
            if (bytes.length > MAX_CONTENT) {
                throw new VersionException(Code.INVALID, "The header " + name + " is too large.");
            }
            var content = JSON.readValue(bytes, type);
            if (content == null) {
                throw new VersionException(Code.INVALID, "The header " + name + " is not correct: It has no content.");
            }
            return content;
        } catch (IOException | IllegalArgumentException | JacksonException e) {
            throw new VersionException(Code.INVALID, "The header " + name + " is not correct: " + e.getMessage());
        }
    }
}
