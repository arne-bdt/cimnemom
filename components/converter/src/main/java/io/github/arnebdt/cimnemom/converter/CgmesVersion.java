package io.github.arnebdt.cimnemom.converter;

/** The two versions of CGMES that the converter knows, with their namespaces. */
public enum CgmesVersion {
    V2_4_15("2.4.15", "http://iec.ch/TC57/2013/CIM-schema-cim16#", "http://entsoe.eu/CIM/SchemaExtension/3/1#"),
    V3_0("3.0", "http://iec.ch/TC57/CIM100#", "http://iec.ch/TC57/CIM100-European#");

    final String text;
    final String cim;
    final String european;

    CgmesVersion(String text, String cim, String european) {
        this.text = text;
        this.cim = cim;
        this.european = european;
    }

    public CgmesVersion other() {
        return this == V3_0 ? V2_4_15 : V3_0;
    }

    /** @return the version with this text, or null */
    public static CgmesVersion of(String text) {
        for (var version : values()) {
            if (version.text.equals(text)) {
                return version;
            }
        }
        return null;
    }

    @Override
    public String toString() {
        return text;
    }
}
