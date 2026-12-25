package io.github.arnebdt.cimnemom.web;

import java.util.LinkedHashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Writes the events that are important for the security of the system. The names of the fields come from the Elastic Common Schema. */
// [impl->dsn~security-event-fields~1]
public final class SecurityLog {

    public static final String NAME = "security";
    private static final Logger LOG = LoggerFactory.getLogger(NAME);
    private static final int MAX_LENGTH = 300;

    private SecurityLog() {
    }

    /**
     * Write one event.
     *
     * @param action what happened
     * @param fields more fields. The event does not contain a field whose value is null.
     */
    public static void write(String action, boolean isSuccess, Map<String, ?> fields) {
        var all = new LinkedHashMap<String, Object>();
        all.put("event.action", action);
        all.put("event.outcome", isSuccess ? "success" : "failure");
        all.putAll(fields);
        var event = isSuccess ? LOG.atInfo() : LOG.atWarn();
        var text = new StringBuilder("Security event:");
        for (var field : all.entrySet()) {
            if (field.getValue() != null) {
                var value = field.getValue() instanceof Number number ? number : clean(field.getValue().toString());
                event = event.addKeyValue(field.getKey(), value);
                text.append(' ').append(field.getKey()).append("=\"").append(value).append('"');
            }
        }
        event.log(text.toString());
    }

    /** A user must not write a false line or a false field into the log. */
    private static String clean(String text) {
        var clean = text.replaceAll("[\\p{Cntrl}\\p{Cf}\\u2028\\u2029]", " ").replace('"', '\'');
        return clean.length() <= MAX_LENGTH ? clean : clean.substring(0, MAX_LENGTH) + "…";
    }
}
