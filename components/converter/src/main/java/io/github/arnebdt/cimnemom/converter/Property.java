package io.github.arnebdt.cimnemom.converter;

/**
 * One statement about an object.
 *
 * @param name      with the prefix cim: or eu: for both versions, or {namespace}name
 * @param value     a text, an identifier without "#_", a name such as cim:PhaseCode.A, an IRI, or elements
 *                  with the prefixes cim: and eu: for an address
 * @param attribute the language or the datatype of a text, for example "xml:lang=en", or null
 */
public record Property(String name, Kind kind, String value, String attribute) {
    public enum Kind { TEXT, OBJECT, NAME, IRI, XML }

    static Property text(String name, String value) {
        return new Property(name, Kind.TEXT, value, null);
    }

    static Property object(String name, String id) {
        return new Property(name, Kind.OBJECT, id, null);
    }

    static Property name(String name, String value) {
        return new Property(name, Kind.NAME, value, null);
    }

    Property withValue(String other) {
        return new Property(name, kind, other, attribute);
    }

    Property withName(String other) {
        return new Property(other, kind, value, attribute);
    }
}
