package io.github.arnebdt.cimnemom.nmm.exchange;

import io.github.arnebdt.cimnemom.nmm.model.CimXml.Model;
import io.github.arnebdt.cimnemom.nmm.model.Part;
import io.github.arnebdt.cimnemom.nmm.model.WorkingData;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.TreeSet;
import java.util.stream.Stream;

/** Tells a person what an import contained. After a failed save, this person must find the files again. */
// [impl->dsn~import-saving~3]
final class ImportText {

    private static final int MOST = 5;

    private ImportText() {
    }

    /**
     * @param authority the authority of the models whose headers contain none, or null
     * @param files     the names of the files. A name can be null.
     */
    static String of(Collection<Model> models, String authority, List<String> files) {
        var authorities = new TreeSet<String>();
        var profiles = new TreeSet<String>();
        var times = new TreeSet<Instant>();
        for (var model : models) {
            var form = model.form();
            var own = WorkingData.value(model.header(), model.model(), form.identity());
            Stream.of(own == null || own.isEmpty() ? authority : own).filter(Objects::nonNull).forEach(authorities::add);
            profiles.add(model.part().profile());
            Stream.of(form.start(), form.end()).filter(Objects::nonNull).map(property -> WorkingData.value(model.header(), model.model(), property))
                    .filter(Objects::nonNull).map(Part::parseTime).forEach(times::add);
        }
        var text = new StringBuilder("Number of models: " + models.size() + ".");
        add(text, "Authorities", authorities);
        add(text, "Profiles", profiles);
        if (!times.isEmpty()) {
            text.append(" Period: ").append(times.first()).append(times.size() == 1 ? "" : " to " + times.last()).append('.');
        }
        add(text, "Files", files.stream().filter(Objects::nonNull).distinct().toList());
        return text.toString();
    }

    private static void add(StringBuilder text, String title, Collection<String> values) {
        if (!values.isEmpty()) {
            text.append(' ').append(title).append(": ").append(String.join(", ", values.stream().limit(MOST).toList()))
                    .append(values.size() > MOST ? " and " + (values.size() - MOST) + " more" : "").append('.');
        }
    }
}
