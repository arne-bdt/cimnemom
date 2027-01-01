package io.github.arnebdt.cimnemom.core.grid;

import java.time.Duration;

/**
 * The limits of this module. The file settings.properties of the program contains the defaults.
 *
 * @param threads     for the comparison of large graphs, and for the checks of one preview
 * @param upload      the largest file in bytes
 * @param life        an unsaved change or a file ends after this time without a request
 * @param checkTime   all checks of one preview together can use this time
 * @param repetitions how often a save starts again if other people save at the same time
 */
public record Settings(int threads, long upload, Duration life, Duration checkTime, int repetitions) {
}
