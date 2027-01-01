package io.github.arnebdt.cimnemom.core.api;

import java.util.Map;
import javax.sql.DataSource;

/** What the core supplies to one component. */
public interface Host {

    /** The data that the user component:NAME/ROLE can read and change. */
    Grids grids(String role);

    /** Register a type of job. Its complete name is NAME/KIND. */
    <I extends Record> void job(String kind, Class<I> input, Job<I> job);

    /** Register an address below /api/components/NAME. */
    <I extends Record> void route(String path, Class<I> input, Route<I> route);

    void check(String name, Check check);

    Files files();

    /** The own schema in the database, with an own database role. */
    DataSource tables();

    /** The own file with settings. */
    Map<String, String> settings();
}
