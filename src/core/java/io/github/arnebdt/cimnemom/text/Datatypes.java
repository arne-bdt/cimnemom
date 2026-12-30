package io.github.arnebdt.cimnemom.text;

import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.util.Iterator;
import java.util.concurrent.ConcurrentHashMap;
import org.apache.jena.datatypes.BaseDatatype;
import org.apache.jena.datatypes.RDFDatatype;
import org.apache.jena.datatypes.TypeMapper;

/**
 * The datatypes of all literals in this process. Jena keeps each unknown datatype until the end of the process. Thus the memory would grow with each request that contains a
 * new name. This class forgets an unknown datatype when no literal uses it.
 */
// [impl->dsn~name-growth~1]
public final class Datatypes extends TypeMapper {

    /** An unknown datatype that a literal possibly still uses. */
    private static final class Unknown extends WeakReference<RDFDatatype> {
        private final String uri;

        Unknown(RDFDatatype type, ReferenceQueue<RDFDatatype> unused) {
            super(type, unused);
            uri = type.getURI();
        }
    }

    private final TypeMapper known;
    private final ConcurrentHashMap<String, Unknown> unknown = new ConcurrentHashMap<>();
    private final ReferenceQueue<RDFDatatype> unused = new ReferenceQueue<>();

    private Datatypes(TypeMapper known) {
        this.known = known;
    }

    /** Use this class for all literals from now on. */
    public static void install() {
        if (!(TypeMapper.getInstance() instanceof Datatypes)) {
            TypeMapper.setInstance(new Datatypes(TypeMapper.getInstance()));
        }
    }

    @Override
    public RDFDatatype getSafeTypeByName(String uri) {
        var type = getTypeByName(uri);
        if (type != null || uri == null) {
            return type;
        }
        for (var old = unused.poll(); old != null; old = unused.poll()) {
            unknown.remove(((Unknown) old).uri, old);
        }
        // Without the variable, the datatype could disappear before the return.
        var result = new BaseDatatype(uri);
        var found = unknown.compute(uri, (name, present) -> present == null || present.get() == null ? new Unknown(result, unused) : present).get();
        return found == null ? result : found;
    }

    @Override
    public RDFDatatype getTypeByName(String uri) {
        var type = known.getTypeByName(uri);
        if (type != null || uri == null) {
            return type;
        }
        var present = unknown.get(uri);
        return present == null ? null : present.get();
    }

    @Override
    public RDFDatatype getTypeByValue(Object value) {
        return known.getTypeByValue(value);
    }

    @Override
    public Iterator<RDFDatatype> listTypes() {
        return known.listTypes();
    }

    @Override
    public RDFDatatype getTypeByClass(Class<?> type) {
        return known.getTypeByClass(type);
    }

    @Override
    public void registerDatatype(RDFDatatype type) {
        known.registerDatatype(type);
    }

    @Override
    public void unregisterDatatype(RDFDatatype type) {
        known.unregisterDatatype(type);
    }

    /** The number of unknown datatypes in memory */
    int unknown() {
        return unknown.size();
    }
}
