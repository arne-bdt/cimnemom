# The ten rules of the system

The project owner approves this page. All other documents and the code follow it. Status: waits for the approval.

1. **The core is small, and you can delete each component.**
   Example: without the component for power flow, you can still import, change and compare grids.
2. **Saved data never changes.** A change makes a new version, and the old version stays.
   Example: you can open the grid of last March exactly as it was.
3. **A grid is a list of versions.** For each grid operator and each profile, the list tells which version applies. In a study, it also tells when.
   Example: EQ of operator A, version 12, for the complete day.
4. **You see the effects of each change before you save it.** This applies to edits, imports, projects and "undo". The checks examine all data that you can read.
5. **The system saves all of a change or nothing.** Until then, only you can see it.
6. **Each result tells which data it used.** If this data is not the newest, the page shows the result as outdated.
7. **Looking at data never changes it, and the system never fills a gap silently.**
   Example: if the file for 14:00 is missing, you see a gap and not the values of 13:00.
8. **The master data is the grid of today.** Projects contain the later grid. Studies contain the values for each time, and only studies contain results.
9. **The administrator decides which profiles the master data contains.** The administrator also decides how long one file applies in a study, for example one hour.
10. **The system does not show you that hidden data exists.** You do not see its names, and no number and no message includes it.
    There is one exception. If a project contains hidden data, you cannot agree to it or complete it. The system then says that another person must do this.

A new basic concept or a new exception needs the agreement of the project owner.
