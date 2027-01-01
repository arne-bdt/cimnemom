# Requirements: Pages for Changes

The general requirements are in [web-interface.md](web-interface.md).

### Edit Objects
`req~ui-edit~1`

Status: approved

The web interface must let a user change, create and delete objects in forms. The schema must supply the properties, the datatypes and the permitted values.

The form must show each property one time. It must reject a value that does not agree with the datatype. It must show which necessary values are absent.

Rationale: A user must not know the format of the files or the names of the properties.

Covers:
- `feat~web-interface~1`

Needs: dsn

### Deletion at All Times of a Study
`req~ui-study-deletion~2`

Status: approved

If a user deletes an object in a study, the web interface must also delete its values at all other times of the study. All of this must be one commit. The results of calculations must stay without a change at all times, also at the selected time. The system must then show them as out of date.

Before the deletion and before the user saves, the web interface must show the number of these values and times. One undo must bring back everything.

If the user does not have the permission for one of these values, nothing must change, and the user must get the reason. The web interface must not tell about data that the user cannot read.

If somebody else added values of the deleted object in the target branch, the web interface must tell this before the merge. The user must be able to delete these values too.

In a dataset that is not a study, the values at other times must stay.

Rationale: Values without their object are an error in each export and each calculation. The user cannot delete them one time after the other: a week with full hours has 168 times.

Covers:
- `feat~web-interface~1`
- `feat~studies~1`

Needs: dsn

### Copy Equipment with Its Parts
`req~ui-copy~2`

Status: approved

A user must be able to copy an object together with its parts, for example a transformer with its terminals, ends and limits. The user must see the parts before the copy, and must have a selection.

The copy must not contain data of an [internal profile](login.md#internal-profiles), unless this profile contains the object itself. The web interface must tell the user about this data.

The copy must have new identifiers. If other scenario times contain values for the object, the copy must also be possible for them.

A user must also be able to add a new part to an object. The new part must then already have the link to the object.

Rationale: New equipment is usually similar to equipment that exists. Without this function, a new line needs many forms.

Covers:
- `feat~web-interface~1`

Needs: dsn

### Save All Changes Together
`req~ui-save~1`

Status: approved

The web interface must keep the changes of a user apart from the branch until the user saves them. Before that, it must show all changes, and it must let the user undo the changes of one object or discard all of them.

Rationale: Other users must not see incomplete work.

Covers:
- `feat~web-interface~1`
- `feat~parallel-work~1`

Needs: dsn

### Incorrect Links after a Change
`req~ui-broken-links~1`

Status: approved

Before the user saves, the web interface must show the links that refer to objects that do not exist after the changes.

Rationale: If a user deletes an object, the objects that refer to it are then incorrect.

Covers:
- `feat~web-interface~1`

Needs: dsn

### Solve Conflicts in the Browser
`req~ui-conflicts~1`

Status: approved

If a different client changed the same data, the web interface must show the values of the two sides. It must let the user select one of them for each conflict.

The other changes of the two sides must stay.

Rationale: Only a person can select the correct value.

Covers:
- `feat~web-interface~1`
- `feat~parallel-work~1`

Needs: dsn

### Studies in the Browser
`req~ui-studies~2`

Status: approved

The web interface must let a user make a study from master data, see the origin of each study, and delete a dataset. For a new study, the user must be able to select the grid, the period and the source of the data with times. The grid is a version or the grid at a later date. It must delete a dataset only after the user entered its name.

Rationale: Each study starts from master data, and a calculation usually also needs data with times. Nobody can bring back a deleted dataset.

Covers:
- `feat~web-interface~1`
- `feat~studies~1`

Needs: dsn

### Missing Data of a Study in the Browser
`req~ui-missing-inputs~1`

Status: approved

On the start page of a study and before a calculation, the web interface must tell if data is missing. It must name the missing data, with links to the places where the user can complete it.

Rationale: A user must see this before the calculation, and not from its error.

Covers:
- `feat~web-interface~1`
- `feat~studies~1`

Needs: dsn

### Comparison of Studies
`req~ui-compare~1`

Status: approved

The web interface must show the changes in a study since its start. It must also show the differences between two studies with the same source.

Rationale: A study usually compares different solutions for the same problem.

Covers:
- `feat~web-interface~1`
- `feat~studies~1`

Needs: dsn

### Types in the Browser
`req~ui-dataset-types~2`

Status: approved

The web interface must show the type of the dataset. A user who makes a dataset must select its type, without a default.

Rationale: A user must see if a dataset is master data or a study before the user works with it.

Covers:
- `feat~web-interface~1`
- `feat~studies~1`

Needs: dsn

### Choices for the Profiles in the Browser
`req~ui-profile-choices~1`

Status: approved

The web interface must show the [decisions about each profile](studies.md#choices-for-a-profile) and the time zone of the dataset in one place. It must show the profiles without a decision first. A model administrator must be able to change many of them together.

Rationale: These decisions control which data is in the master data, and which data belongs to a scenario time.

Covers:
- `feat~web-interface~1`
- `feat~studies~1`

Needs: dsn

### Change Many Objects in a Table
`req~ui-table~2`

Status: approved

The web interface must show the objects of one type in a table. It must let the user change the cells and paste cells from a spreadsheet.

The rules for the values must be the same as in the form. The columns must stay the same when the user starts to edit. A link must show the name of its object. The reason for an incorrect value must be at its cell.

Rationale: A user frequently changes the same property of many objects.

Covers:
- `feat~web-interface~1`

Needs: dsn

### Exchange Tables with CSV Files
`req~ui-csv~2`

Status: approved

The web interface must export the objects of one type as a CSV file, and it must import such a file. This must operate for each type of data. An import of a file without changes must change nothing.

- The import must add, change and delete objects. A missing line must not delete an object.
- For the first objects of a type, the web interface must supply an empty file with all columns.
- A user must be able to use files with a decimal comma.
- Before the import, the web interface must show all changes and the number of the deleted values. It must warn if the import possibly makes the same objects again.
- If a value is incorrect, it must import nothing. It must show each error with its line and its column.

Rationale: Many tools for the preparation of data use CSV files.

Covers:
- `feat~web-interface~1`
- `feat~model-exchange~1`

Needs: dsn

### Review of a Branch
`req~ui-review~2`

Status: approved

The web interface must show all changes of a branch before a model manager merges it into the branch `main`.

It must show all change sets with their status. It must let a user do all steps of a review in the browser: propose, comment, approve and reject.

If a user cannot change the original branch, "Save" must put the changes into a new branch.

Covers:
- `feat~web-interface~1`
- `feat~permissions~1`

Needs: dsn

### Changed Fields
`req~ui-changed-fields~1`

Status: approved

The form must mark each changed field, and it must show the old value next to it. The web interface must let a user go back to the old value of one field.

Rationale: A user sees an incorrect input before the user saves it.

Covers:
- `feat~web-interface~1`

Needs: dsn

### Find Unsaved Changes Again
`req~ui-own-edits~1`

Status: approved

While a user has unsaved changes, each page must show a link to them. With a login, the user must also find them in a different browser. No other user must see them in a list.

Rationale: Unsaved work that nobody finds is lost work.

Covers:
- `feat~web-interface~1`
- `feat~parallel-work~1`

Needs: dsn

### Simple Way to Save
`req~ui-save-form~1`

Status: approved

The page that saves changes must propose a name for a new branch. The page for a review must propose a title.

Rationale: The name of a branch is not important for most users, and it must not stop them.

Covers:
- `feat~web-interface~1`

Needs: dsn

### Mark for a Large Change
`req~ui-large-change~1`

Status: approved

The web interface must mark a changed number that is very different from the old one. The user must be able to save it all the same.

Rationale: A decimal point in the wrong position gives a correct number with a wrong value.

Covers:
- `feat~web-interface~1`

Needs: dsn

### First Data of a Profile without a Time
`req~ui-first-data~1`

Status: approved

A user must be able to make the first data of an [independent profile](schemas.md#data-that-applies-to-all-times) for each authority of a grid. No file must be necessary for this.

Rationale: The first mapping of time series does not come from a different program.

Covers:
- `feat~web-interface~1`

Needs: dsn

### Select a Property of a Schema
`req~ui-property-input~1`

Status: approved

If a value refers to a property of a schema, the form must offer the properties of the selected object. It must offer only those that a user can enter. The import of a CSV file must also accept the short name of the property.

Rationale: A person cannot write the address of a property without errors. A target with an incorrect property would never get a value.

Covers:
- `feat~web-interface~1`

Needs: dsn
