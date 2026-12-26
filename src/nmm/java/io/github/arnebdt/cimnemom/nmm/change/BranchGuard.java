package io.github.arnebdt.cimnemom.nmm.change;

import java.util.UUID;

/** Stops changes of a branch that nobody can change now, and learns about merges and deletions. */
public interface BranchGuard {

    /** Give an error if nobody can change the branch. */
    void beforeChange(String dataset, String branch);

    /** Give an error if a merge would lose changes of the branch. */
    void beforeMerge(String dataset, String branch, String into);

    void merged(String dataset, String branch, String into, UUID commit, String author);

    void branchDeleted(String dataset, String branch, String author);

    void datasetDeleted(String dataset);
}
