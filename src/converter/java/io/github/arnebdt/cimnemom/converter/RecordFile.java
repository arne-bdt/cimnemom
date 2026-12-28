package io.github.arnebdt.cimnemom.converter;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.List;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.json.JsonMapper;

/** Reads and writes the records of a delivery as JSON, and writes them as a text for people. */
// [impl->dsn~conversion-record~1]
public final class RecordFile {
    private static final String FORMAT = "cimnemom conversion record 1";
    private static final JsonMapper MAPPER = JsonMapper.builder().disable(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY).build();
    /** The text shows only the first objects of an entry. The JSON file contains all of them. */
    private static final int SHOWN = 5;

    private record Content(String format, List<ConversionRecord> records) {
    }

    private RecordFile() {
    }

    public static void write(List<ConversionRecord> records, OutputStream out) throws IOException {
        try {
            MAPPER.writeValue(out, new Content(FORMAT, records));
        } catch (JacksonException e) {
            throw new IOException(e);
        }
    }

    public static List<ConversionRecord> read(String name, InputStream in) {
        Content content;
        try {
            content = MAPPER.readValue(in, Content.class);
        } catch (JacksonException e) {
            throw new ConversionException(null, name, "the file is not a conversion record: " + e.getOriginalMessage(), e);
        }
        if (content == null || !FORMAT.equals(content.format()) || content.records() == null) {
            throw new ConversionException(null, name, "the file is not a conversion record, or a different version wrote it");
        }
        return content.records();
    }

    /** @return the text for people: for each file, first what is lost */
    public static String text(List<ConversionRecord> records) {
        var text = new StringBuilder();
        for (var record : records) {
            text.append(record.file()).append(" (").append(record.kind()).append(", ").append(record.from()).append(" to ").append(record.to());
            text.append(record.target() == null ? ", no output)\n" : ")\n");
            for (var entry : record.entries()) {
                text.append("  ").append(entry.kind()).append(", rule ").append(entry.rule()).append(", ").append(entry.count()).append(" x: ")
                        .append(entry.message()).append('\n');
                for (var item : entry.items().subList(0, Math.min(SHOWN, entry.items().size()))) {
                    text.append("      ").append(item.object());
                    if (item.property() != null) {
                        text.append(' ').append(item.property());
                    }
                    if (item.before() != null || item.after() != null) {
                        text.append(": ").append(item.before() == null ? "(no value)" : item.before());
                        if (!java.util.Objects.equals(item.before(), item.after())) {
                            text.append(" -> ").append(item.after() == null ? "(no value)" : item.after());
                        }
                    }
                    text.append('\n');
                }
                if (entry.items().size() > SHOWN) {
                    text.append("      and ").append(entry.items().size() - SHOWN).append(" more\n");
                }
            }
            if (!record.restore().isEmpty()) {
                text.append("  The record contains the original values of ").append(record.restore().size()).append(" objects for the way back.\n");
            }
            text.append('\n');
        }
        return text.toString();
    }
}
