package io.github.arnebdt.cimnemom.core.grid;

import io.github.arnebdt.cimnemom.core.grid.Study.Applies;

/** The decision of the administrator about one profile. */
public record ProfileSetting(String profile, Applies applies) {
}
