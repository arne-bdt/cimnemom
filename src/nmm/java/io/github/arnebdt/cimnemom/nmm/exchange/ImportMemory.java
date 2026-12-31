package io.github.arnebdt.cimnemom.nmm.exchange;

import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.util.TreeMap;

/**
 * Limits the bytes of all imports together. If the limit is full, only the oldest import continues. It never waits, and it can also be larger
 * than the limit. Thus two imports cannot stop each other.
 */
// [impl->dsn~import-reading~2]
final class ImportMemory {

    private final long limit;
    private long used;
    private long lastImport;
    /** The bytes of each import. The oldest import is the first one. */
    private final TreeMap<Long, Long> imports = new TreeMap<>();

    ImportMemory(long limit) {
        this.limit = limit;
    }

    synchronized long start() {
        imports.put(++lastImport, 0L);
        return lastImport;
    }

    /** Add bytes of an import. The method can wait until a different import ends. */
    synchronized void add(long id, long bytes) {
        while (imports.firstKey() != id && used + bytes > limit) {
            try {
                wait();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new VersionException(Code.BUSY, "The server stops.");
            }
        }
        used += bytes;
        imports.merge(id, bytes, Long::sum);
    }

    synchronized void end(long id) {
        used -= imports.remove(id);
        notifyAll();
    }

    /** Add bytes of something that is not an import. This never waits. The other object must release the bytes. */
    synchronized boolean addIfFree(long bytes) {
        if (used + bytes > limit) {
            return false;
        }
        used += bytes;
        return true;
    }

    synchronized void release(long bytes) {
        used -= bytes;
        notifyAll();
    }

    synchronized long used() {
        return used;
    }
}
