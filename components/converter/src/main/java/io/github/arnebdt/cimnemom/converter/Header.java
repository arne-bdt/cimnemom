package io.github.arnebdt.cimnemom.converter;

import java.util.ArrayList;
import java.util.List;

/** The header of a file: md:FullModel. */
record Header(String id, List<Property> properties) {
    static final String PROFILE = "md:Model.profile";
    static final String DEPENDENT_ON = "md:Model.DependentOn";
    static final String SUPERSEDES = "md:Model.Supersedes";
    static final String CREATED = "md:Model.created";
    static final String SCENARIO_TIME = "md:Model.scenarioTime";
    static final String AUTHORITY = "md:Model.modelingAuthoritySet";

    Header {
        properties = List.copyOf(properties);
    }

    List<String> values(String name) {
        var values = new ArrayList<String>();
        for (var property : properties) {
            if (property.name().equals(name)) {
                values.add(property.value());
            }
        }
        return values;
    }

    /** @return the first value without spaces at its ends, or an empty text */
    String value(String name) {
        var values = values(name);
        return values.isEmpty() ? "" : values.getFirst().strip();
    }
}
