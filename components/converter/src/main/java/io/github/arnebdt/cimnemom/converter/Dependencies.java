package io.github.arnebdt.cimnemom.converter;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The other files and records that a conversion uses. The object never changes.
 *
 * @param files   the files that belong to the converted one: EQ, SSH and TP of the same grid and hour, and the boundary
 * @param records the records of earlier conversions. They contain the original identifiers and values
 * @param models  the identifiers of models that a different conversion already gave: first the source, then the target
 */
public record Dependencies(List<FileIndex> files, List<ConversionRecord> records, Map<String, String> models) {
    public static final Dependencies NONE = new Dependencies(List.of(), List.of(), Map.of());

    public Dependencies {
        files = List.copyOf(files);
        records = List.copyOf(records);
        models = Map.copyOf(models);
    }

    public static Dependencies of(FileIndex... files) {
        return new Dependencies(List.of(files), List.of(), Map.of());
    }

    public Dependencies with(List<ConversionRecord> records) {
        return new Dependencies(files, records, models);
    }

    /** @return the files of a kind, with the file itself first if it has this kind */
    List<FileIndex> all(ModelKind kind, FileIndex own) {
        var found = new ArrayList<FileIndex>();
        if (own != null && own.kind == kind) {
            found.add(own);
        }
        files.stream().filter(file -> file.kind == kind && file != own).forEach(found::add);
        return List.copyOf(found);
    }
}
