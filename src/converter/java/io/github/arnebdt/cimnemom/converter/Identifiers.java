package io.github.arnebdt.cimnemom.converter;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.UUID;

/** Calculates identifiers. Equal input always gives an equal identifier (rules I2, I6 and H10). */
// [impl->dsn~conversion-identifiers~1]
final class Identifiers {
    /** The namespace of all calculated UUIDs. It must never change. */
    static final UUID NAMESPACE = UUID.fromString("5f3c8f0e-6d0b-5c1d-8a43-6f1d0c0b7e24");

    private Identifiers() {
    }

    static boolean isUuid(String id) {
        if (id.length() != 36) {
            return false;
        }
        for (int i = 0; i < 36; i++) {
            char c = id.charAt(i);
            boolean correct = i == 8 || i == 13 || i == 18 || i == 23 ? c == '-'
                    : c >= '0' && c <= '9' || c >= 'a' && c <= 'f' || c >= 'A' && c <= 'F';
            if (!correct) {
                return false;
            }
        }
        return true;
    }

    static boolean isIri(String id) {
        return id.contains("://") || id.startsWith("urn:");
    }

    /** @return the identifier for version 3.0. A UUID and an IRI stay the same */
    static String forVersion3(String id) {
        return isUuid(id) || isIri(id) ? id : uuid(id);
    }

    /** @return the identifier of an object that a rule makes from a different object */
    static String derived(Rule rule, String id) {
        return uuid("rule " + rule + " " + forVersion3(id));
    }

    /** @return the identifier of an object that a rule makes from two different objects */
    static String derived(Rule rule, String id, String other) {
        return uuid("rule " + rule + " " + forVersion3(id) + " " + forVersion3(other));
    }

    /** @return a UUID of version 5 */
    static String uuid(String name) {
        try {
            var digest = MessageDigest.getInstance("SHA-1");
            digest.update(ByteBuffer.allocate(16).putLong(NAMESPACE.getMostSignificantBits())
                    .putLong(NAMESPACE.getLeastSignificantBits()).array());
            var bytes = ByteBuffer.wrap(digest.digest(name.getBytes(StandardCharsets.UTF_8)));
            long high = bytes.getLong() & 0xffffffffffff0fffL | 0x5000L;
            long low = bytes.getLong() & 0x3fffffffffffffffL | 0x8000000000000000L;
            return new UUID(high, low).toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** @return the part of an IRI or of a local name that identifies the object */
    static String strip(String text) {
        if (text.startsWith("#")) {
            text = text.substring(1);
        }
        if (text.startsWith("urn:uuid:")) {
            text = text.substring(9);
        }
        return text.startsWith("_") ? text.substring(1) : text;
    }

    /** @return the attribute for an object or for a reference */
    static String reference(String id) {
        return isIri(id) ? id : "#_" + id;
    }
}
