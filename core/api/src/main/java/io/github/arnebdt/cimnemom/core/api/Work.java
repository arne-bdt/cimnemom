package io.github.arnebdt.cimnemom.core.api;

/** One run of a job. */
public interface Work {

    /** The data that both the component and the person who started the job can use. */
    Grids grids();

    Files files();

    /** @param part from 0 to 1 */
    void progress(double part);

    /** A person stopped the job. It must end soon. */
    boolean stopped();

    /** The same for each repetition of this job. An external process can use it for its requests. */
    String key();
}
