package io.github.arnebdt.cimnemom.converter;

/** Hash values for the detection of equal content. They give no protection against intentional changes. */
final class Hash {
    private long first;
    private long second;

    static long of(String text) {
        return of(text, 0x9e3779b97f4a7c15L);
    }

    private static long of(String text, long seed) {
        long hash = seed ^ text.length();
        for (int i = 0; i < text.length(); i++) {
            hash = (hash ^ text.charAt(i)) * 0x100000001b3L;
            hash ^= hash >>> 29;
        }
        return mix(hash);
    }

    private static long mix(long hash) {
        hash = (hash ^ hash >>> 30) * 0xbf58476d1ce4e5b9L;
        hash = (hash ^ hash >>> 27) * 0x94d049bb133111ebL;
        return hash ^ hash >>> 31;
    }

    /** Adds all statements of an object. The sequence of the objects and of the statements has no effect. */
    void add(ModelObject object) {
        long one = of(object.id);
        long two = of(object.id, 77);
        first += mix(one + of(object.type));
        second += mix(two + of(object.type, 77));
        for (var property : object.properties) {
            long name = of(property.name()) * 31 + property.kind().ordinal() + (property.attribute() == null ? 0 : mix(of(property.attribute())));
            first += mix(one ^ mix(name + of(property.value())));
            second += mix(two ^ mix(name + of(property.value(), 77)));
        }
    }

    @Override
    public String toString() {
        return "%016x%016x".formatted(first, second);
    }
}
