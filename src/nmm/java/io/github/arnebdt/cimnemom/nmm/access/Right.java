package io.github.arnebdt.cimnemom.nmm.access;

/** What a user can do, independent of the authorities and the profiles. */
// [impl->dsn~roles~2]
public enum Right {
    /** Read data. The grants tell which data. */
    READ,
    /** Change data in branches. The grants tell which data. */
    EDIT,
    /** Change protected branches, make tags, and delete commits. */
    APPROVE,
    /** Set schemas, shapes, descriptions of profiles and the decisions about profiles. Make and delete datasets. Set the defaults for the settings of users. */
    CONFIGURE,
    /** Change the rule sets and the quality gates, with their own severities. An administrator can give this right to more roles. */
    // [impl->dsn~rules-right~2]
    RULES,
    /** Change the grants. */
    GRANT
}
