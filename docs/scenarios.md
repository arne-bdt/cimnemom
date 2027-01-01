# Scenarios

These scenarios are the acceptance tests. A function is complete when its scenario passes in an automatic test. The data comes from the grid of the book. The [plan](plan.md) tells when each scenario must pass.

Ada and Ben are engineers, Rosa reviews, Ines is the administrator, and Carla has no right to read SSH.

## 1. Two correct changes disconnect a substation

- **Given** a study with EQ and SSH. Two lines connect the substation Hammarvattnet. Ada and Ben both started a change from the same state.
- **When** Ada opens the breaker `FS50-ST3_L1-S` and saves. Then Ben opens the breaker `FS50-ST3_L2-S`.
- **Then** Ben's preview shows no conflict. But it tells that Hammarvattnet loses its connection to the other substations, and that Ada opened the other breaker, with the time. If Ines made this check a required one, Ben cannot save.
- **Examines** `core` and the component `supply`.

## 2. Two people save at the same moment

- **Given** scenario 1 with the required check.
- **When** both press "Save" at the same moment, 1,000 times in a test.
- **Then** exactly one save succeeds each time. The other person sees the finding, and the unsaved change stays.
- **Examines** `core/store`, `core/grid`.

## 3. Two values for one generator

- **Given** Ada sets the injection of a generator to −2.5 MW and saves. Ben sets it to −3.5 MW from the same state. In CGMES, a negative value means generation. Both set a load to 0.9 MW, one of them as `0.90`.
- **When** Ben opens the preview.
- **Then** he sees one conflict with the old value, Ada's value and his value. The load is no conflict. He decides, and then he saves.
- **Examines** `core/store`.

## 4. Undo makes a result current again

- **Given** a study with a result of a calculation.
- **When** Ada saves a change of the grid, and later she undoes it.
- **Then** the result is outdated after the change and current after the undo. The history shows both steps. Later changes of other people stay.
- **Examines** `core/store`, `core/grid`.

## 5. The server stops at a bad moment

- **Given** an import and a save operate.
- **When** the test stops the process with `kill -9`, at random moments and directly after the commit of the database.
- **Then** after the restart, each save is complete or absent. Each save that got a positive answer exists. A repeated request with the same key does not save two times. Only unsaved changes are lost. No empty study stays.
- **Examines** `core/store`, `core/server`.

## 6. The same export two times

- **Given** a grid with imported and changed models.
- **When** a program exports it two times, and then imports the export.
- **Then** both exports are equal byte for byte, also after a restart and for a later date. The import makes no new version. A full model and a difference model give the same grid. After a change, an export and "undo", the next export supersedes the last one.
- **Examines** `core/exchange`.

## 7. An import replaces edits

- **Given** Ada changed 12 values of an EQ model by hand.
- **When** the operator sends a new full model, and Ben opens the preview of the import.
- **Then** he reads that the file replaces 12 values from Ada. After the save, the file applies, and the history still contains Ada's change.
- **Examines** `core/exchange`, `core/grid`.

## 8. A secret profile

- **Given** two equal systems. Only the first one contains SSH, with its schema, changes, projects, results and errors. Also, one imported file contains EQ and a second secret profile.
- **When** Carla calls each address and each page of both systems.
- **Then** all answers are equal, except random identifiers and times. The test reads the list of addresses from the server, so it also examines new components.
- **Examines** `core/grid`, `core/server` and all components.

## 9. A time without a file

- **Given** a study of 24 hours. One SSH file applies for one hour, and the file for 14:00 is missing.
- **When** Ada opens the study and 14:00.
- **Then** the overview shows the gap. 14:00 has no SSH data, and it does not silently use 13:00 or the master data. A calculation refuses 14:00 and calculates the other hours.
- **Examines** `core/grid`, later also the component for power flow.

## 10. A component is absent

- **Given** the complete repository.
- **When** the build uses no component, each single component, and all of them. Then a component with saved data and a waiting job disappears.
- **Then** the rest builds, passes its tests and starts with the same database. Menus and pages have no empty places. If Ines required a check of this component, a save tells that the check is not available. Ines can delete this requirement.
- **Examines** each component.

## 11. A component is broken

- **Given** a test component that fails at its start, answers never, throws errors in its check and breaks its page.
- **When** Ada uses the pages of the core.
- **Then** all pages of the core operate. The page of the component shows an error. The check ends after its time limit. Only a required check prevents a save. Other people can save at the same time.
- **Examines** `core/server`, `core/ui`.

## 12. A large day and many people

- **Given** 35 large grids with EQ, SSH, TP and SV for 24 hours.
- **When** a program imports everything into a study. Then 300 people look, search and save.
- **Then** the times are inside the limits of the [plan](plan.md#the-measure).
- **Examines** `core`.

## 13. The grid in May 2031

- **Given** four agreed projects before May 2031, one later project and one without an agreement. Two of them change the same transformer.
- **When** Ben opens the grid of 1 May 2031.
- **Then** he sees which projects are in it, which are not, and why. The conflict names both projects. The later project takes the grid at its date, and Ben decides. Then the grid is complete. Nothing in the master data changed.
- **Examines** `core/grid`.

## 14. A change needs an agreement

- **Given** Ada can change projects, but not the master data.
- **When** she edits the grid of today and presses "Ask for an agreement". Rosa sends it back with a reason, Ada corrects it, and Rosa agrees and puts it into the grid. In a second test, Ada takes the grid of today into the project and then undoes this.
- **Then** the master data contains exactly the changes that Rosa saw. No change of another person disappears, also in the second test. If Ada changes the project after the agreement, this new change is not a part of it.
- **Examines** `core/grid`, `core/ui`.

## 15. A correction returns to the master data

- **Given** Ada imports a corrected EQ into her study. Then she corrects a line impedance and a load. Only EQ is in the master data.
- **When** she selects "Propose for the master data".
- **Then** a project contains only the impedance. Changes in the master data since the start of the study stay.
- **Examines** `core/grid`.

## 16. A profile is new, or has a new version

- **Given** the system knows nothing about a profile, or a new version renames one of its properties.
- **When** Ines loads the schema. She decides where the profile belongs, or starts the migration.
- **Then** the system refuses files of this profile before her decision and tells where to decide. The migration changes schema and data in one save. An earlier state still shows its old names, and open projects still merge correctly.
- **Examines** `core/grid`, later also the component for migration.
