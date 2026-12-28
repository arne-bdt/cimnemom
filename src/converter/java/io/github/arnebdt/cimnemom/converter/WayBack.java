package io.github.arnebdt.cimnemom.converter;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Compares the source with the way back, object by object. It keeps only the differences in the memory.
 * Thus a value that a rule loses without an entry also comes into the record.
 */
// [impl->dsn~conversion-way-back~1]
final class WayBack {
    private final Map<String, ConversionRecord.Restore> differences = new LinkedHashMap<>();
    private final Map<String, ModelObject> absent = new LinkedHashMap<>();

    /** @param back all objects that the way back gives for this object */
    void compare(ModelObject source, List<ModelObject> back) {
        ModelObject same = null;
        for (var object : back) {
            if (!object.id.equals(source.id)) {
                extra(object);
            } else if (same == null) {
                same = object;
            } else {
                same.properties.addAll(object.properties);
            }
        }
        if (same == null) {
            absent.put(source.id, source);
            differences.put(source.id, new ConversionRecord.Restore(source.id, source.type, source.defined, true, List.copyOf(source.properties), List.of()));
        } else {
            difference(source, same);
        }
    }

    /** An object of the way back that has no equal object in the source, or that comes at the end of the file. */
    void extra(ModelObject object) {
        var source = absent.remove(object.id);
        if (source != null) {
            differences.remove(object.id);
            difference(source, object);
        } else {
            differences.put(object.id, new ConversionRecord.Restore(object.id, null, object.defined, false, List.of(), List.copyOf(object.properties)));
        }
    }

    private void difference(ModelObject source, ModelObject back) {
        boolean type = source.type.equals(back.type);
        if (type && Restorer.sameStatements(source.properties, back.properties)) {
            return;
        }
        var original = new ArrayList<>(source.properties);
        var computed = new ArrayList<>(back.properties);
        for (var property : source.properties) {
            if (computed.remove(property)) {
                original.remove(property);
            }
        }
        // A property with several values must be complete on both sides.
        for (var property : source.properties) {
            if (!original.contains(property) && names(original, computed, property.name())) {
                original.add(property);
                computed.add(property);
            }
        }
        if (!type) {
            original.add(Property.name(Restorer.TYPE, source.type));
            computed.add(Property.name(Restorer.TYPE, back.type));
        }
        differences.put(source.id, new ConversionRecord.Restore(source.id, source.type, source.defined, false, List.copyOf(original), List.copyOf(computed)));
    }

    private static boolean names(List<Property> one, List<Property> two, String name) {
        return one.stream().anyMatch(property -> property.name().equals(name)) || two.stream().anyMatch(property -> property.name().equals(name));
    }

    List<ConversionRecord.Restore> result() {
        return List.copyOf(differences.values());
    }
}
