# The ten rules of the system

The project owner approves this page. All other documents and the code follow it. Status: waits for the approval.

1. **The core is small, and everything else is a component that you can delete.**
   Reason: a complex solution must not make the others complex.
2. **A version of a model never changes and has its own identifier.**
   Reason: a study, a result and an export can name exactly the data that they use.
3. **A grid is a list that tells which version applies for each authority, profile and period.**
   Reason: nobody must guess later which data belongs together.
4. **Each change goes the same way: prepare it, see its effects, save it.**
   Reason: edits, imports, merges and "undo" then behave equally, and checks see the complete grid before the save.
5. **A save is complete and permanent, or it did not occur, and before the save only its author sees the data.**
   Reason: nobody works with data that can disappear.
6. **Each result names the versions that it used.**
   Reason: the system can tell if a result is still correct.
7. **Reading never changes anything, and a missing time stays a visible gap.**
   Reason: the same question gives the same answer, and no calculation uses a silent substitute.
8. **The master data has no times: the later grid comes only from projects, and power flow occurs only in studies.**
   Reason: history, planning and operation are three different questions about time.
9. **The administrator decides for each profile if the master data contains it, and how long one file applies in a study.**
   Reason: the program knows no list of profiles, so new profiles need no new program.
10. **A person never learns from names, counts or errors that data exists which this person cannot read.**
    Reason: some profiles are secret, also their existence.

A new basic concept or an exception from a rule needs the agreement of the project owner.
