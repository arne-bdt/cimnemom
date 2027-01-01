package io.github.arnebdt.cimnemom.converter;

import java.util.ArrayList;
import java.util.List;

/** One object of a file, or a part of it. The names are the same for both versions. */
final class ModelObject {
    String type;
    final String id;
    /** true for rdf:ID, false for rdf:about. */
    final boolean defined;
    final List<Property> properties;

    ModelObject(String type, String id, boolean defined) {
        this(type, id, defined, new ArrayList<>());
    }

    ModelObject(String type, String id, boolean defined, List<Property> properties) {
        this.type = type;
        this.id = id;
        this.defined = defined;
        this.properties = properties;
    }

    ModelObject copy() {
        return new ModelObject(type, id, defined, new ArrayList<>(properties));
    }

    Property get(String name) {
        for (var property : properties) {
            if (property.name().equals(name)) {
                return property;
            }
        }
        return null;
    }

    /** @return the first value of the property, or null */
    String value(String name) {
        var property = get(name);
        return property == null ? null : property.value();
    }

    boolean has(String name) {
        return get(name) != null;
    }

    /** The rule M9: XML has two texts for each of the two values, and permits spaces. @return null for a different text */
    static Boolean truth(String text) {
        return switch (text == null ? "" : text.strip()) {
            case "true", "1" -> Boolean.TRUE;
            case "false", "0" -> Boolean.FALSE;
            default -> null;
        };
    }

    static boolean isFalse(String text) {
        return Boolean.FALSE.equals(truth(text));
    }

    boolean isTrue(String name) {
        return Boolean.TRUE.equals(truth(value(name)));
    }

    boolean isFalseValue(String name) {
        return isFalse(value(name));
    }

    ModelObject add(Property property) {
        properties.add(property);
        return this;
    }

    ModelObject text(String name, String value) {
        if (value != null) {
            properties.add(Property.text(name, value));
        }
        return this;
    }

    ModelObject object(String name, String id) {
        if (id != null) {
            properties.add(Property.object(name, id));
        }
        return this;
    }

    /** Puts a value at the place of the old one. */
    void set(String name, String value) {
        for (int i = 0; i < properties.size(); i++) {
            if (properties.get(i).name().equals(name)) {
                properties.set(i, properties.get(i).withValue(value));
                return;
            }
        }
        properties.add(Property.text(name, value));
    }

    void rename(String name, String other) {
        properties.replaceAll(property -> property.name().equals(name) ? property.withName(other) : property);
    }

    void remove(String name) {
        properties.removeIf(property -> property.name().equals(name));
    }
}
