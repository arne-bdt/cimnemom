package io.github.arnebdt.cimnemom.core.api;

import java.time.LocalDate;

/**
 * A project that exists after the save of its first change. It starts from the grid of today.
 *
 * @param target the day when the change becomes real, or null
 */
public record NewProject(String title, LocalDate target) {
}
