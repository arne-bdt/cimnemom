package io.github.arnebdt.cimnemom.nmm.change;

import java.util.List;
import java.util.UUID;

/** Stops changes of a branch that nobody can change now, and learns about merges and deletions. */
public interface BranchGuard {

    /** Give an error if nobody can change the branch. */
    void beforeChange(String dataset, String branch);

    /** Tell if the branch contains the changes of a project. */
    boolean hasProject(String dataset, String branch);

    /**
     * The branches whose changes a merge of one commit brings into a different branch.
     *
     * @return only branches with a rule for their merges
     */
    List<String> branchesOf(String dataset, UUID commit, String into);

    /**
     * Give an error if a merge would lose changes of the branch.
     *
     * @param commit the commit of the branch that the client merges
     */
    void beforeMerge(String dataset, String branch, UUID commit, String into);

    /**
     * Tell if the target of a merge must keep its last exchanged models. This applies to a project, and to each commit that brings a model for a later time
     * into master data. Then {@link #changesOfProject} calculates the merge.
     */
    boolean keepsExchangedModels(String dataset, String from, UUID commit, String into);

    /**
     * The changes that a branch gets from a project, or from a different commit with a model for a later time.
     *
     * @param head the newest commit of the branch
     * @throws io.github.arnebdt.cimnemom.version.VersionException if the two sides changed the same data in different ways
     */
    // [impl->dsn~master-data-projects~3]
    ModelChanges.Content changesOfProject(String dataset, UUID commit, UUID head);

    void merged(String dataset, String branch, String into, UUID commit, String author);

    void branchDeleted(String dataset, String branch, String author);

    void datasetDeleted(String dataset);
}
