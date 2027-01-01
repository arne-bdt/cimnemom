package io.github.arnebdt.cimnemom.core.api;

import java.time.ZoneId;

/**
 * A study that exists after the save of its first change.
 *
 * @param zone   tells when a day of the study starts
 * @param origin the grid that the study copies
 */
public record NewStudy(String title, Period period, ZoneId zone, GridRef origin) {
}
