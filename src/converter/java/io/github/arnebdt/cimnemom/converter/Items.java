package io.github.arnebdt.cimnemom.converter;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The classes, properties and enumeration values of both versions. They are in the file items.tsv, which never changes
 * while the program operates.
 */
// [impl->dsn~conversion-items~1]
final class Items {
    /**
     * @param in24 the profiles of version 2.4.15, empty if the version does not contain the item
     * @param in30 the profiles of version 3.0
     */
    record Item(String name, String parent, Set<String> in24, Set<String> in30, Rule rule) {
        Set<String> in(CgmesVersion version) {
            return version == CgmesVersion.V3_0 ? in30 : in24;
        }

        boolean existsIn(CgmesVersion version) {
            return !in(version).isEmpty();
        }
    }

    static final String ABSTRACT = "abstract";
    private static final Map<String, Item> CLASSES = new HashMap<>();
    private static final Map<String, Item> PROPERTIES = new HashMap<>();
    private static final Map<String, Item> VALUES = new HashMap<>();
    private static final Map<String, Set<String>> ANCESTORS = new HashMap<>();

    static {
        try (var in = Items.class.getResourceAsStream("items.tsv")) {
            for (var line : new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\n")) {
                if (line.startsWith("#") || line.isBlank()) {
                    continue;
                }
                var cells = line.split("\t");
                var item = new Item(cells[1].intern(), cells[2], profiles(cells[3]), profiles(cells[4]), Rule.valueOf(cells[5]));
                (switch (cells[0]) {
                    case "class" -> CLASSES;
                    case "property" -> PROPERTIES;
                    default -> VALUES;
                }).put(item.name(), item);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        for (var name : CLASSES.keySet()) {
            var ancestors = new HashSet<String>();
            for (var item = CLASSES.get(name); item != null; item = CLASSES.get(item.parent())) {
                ancestors.add(item.name());
            }
            ANCESTORS.put(name, ancestors);
        }
    }

    private Items() {
    }

    private static Set<String> profiles(String cell) {
        return cell.equals("-") ? Set.of() : Set.copyOf(List.of(cell.split(" ")));
    }

    static Item type(String name) {
        return CLASSES.get(name);
    }

    static Item property(String name) {
        return PROPERTIES.get(name);
    }

    static Item value(String name) {
        return VALUES.get(name);
    }

    static boolean isA(String type, String ancestor) {
        return ANCESTORS.getOrDefault(type, Set.of()).contains(ancestor);
    }

    /** @return true if an object of the class has a name and an mRID in this version */
    static boolean isIdentified(String type, CgmesVersion version) {
        return isA(type, "cim:IdentifiedObject") && (version == CgmesVersion.V3_0 || !type.equals("cim:TieFlow"))
                || type.equals("eu:EnergySchedulingType");
    }

    static Iterable<Item> all() {
        var all = new java.util.ArrayList<Item>(CLASSES.values());
        all.addAll(PROPERTIES.values());
        all.addAll(VALUES.values());
        return all;
    }

    static Set<String> classes() {
        return CLASSES.keySet();
    }

    static Set<String> properties() {
        return PROPERTIES.keySet();
    }
}
