package io.github.arnebdt.cimnemom.core.server;

import io.github.arnebdt.cimnemom.core.grid.Period;
import io.github.arnebdt.cimnemom.core.grid.Problem;
import java.time.Instant;
import java.util.Map;

/** Examines the fields of a request. */
final class Form {

    private Form() {
    }

    static void require(String field, Object value) {
        if (value == null || value instanceof String text && text.isBlank()) {
            throw new Problem("wrong-request", Map.of("field", field));
        }
    }

    static Period period(Instant from, Instant until) {
        require("from", from);
        require("until", until);
        if (!from.isBefore(until)) {
            throw new Problem("wrong-request", Map.of("field", "until"));
        }
        return new Period(from, until);
    }
}
