# Concept: Views over Time

Date: 2026-12-28

This concept describes tables, diagrams and forms that show and change the values of a study at all its times. An agent wrote it. It is not a specification. All content is a **proposal**, except the [idea of the project owner](#the-idea-of-the-project-owner) and the answers in the [open questions](#open-questions). The table of the [steps](#steps) tells what is complete.

"Study" is the new name of a scenario. See the concept for [master data and studies](master-data-and-scenarios.md).

## The idea of the project owner

- Views and forms can be different in master data and in a study, because master data has no time axis.
- Tables or diagrams for all times are possibly necessary. The user selects full hours or also quarter hours.

The [rules for a study](master-data-and-scenarios.md#rules-of-the-project-owner) also apply: its period has any length, and each profile has its own times.

## Summary

1. **One new page and five extensions are sufficient.** The new page shows one property of many objects at all times. The other views are parts of present pages.
2. **Two shared parts are sufficient.** One is a table with times as columns. The other is a short text for a list of times, for example "06:00 to 14:00 (8)".
3. **Master data gets no time control.** The controls are absent and not disabled.
4. **The present services are quick enough for one authority.** One property of 5,000 loads needs 0.1 s for 24 times and 0.4 s for 96 times. The number of columns that the browser draws is the first limit.
5. **The first step needs no new query.** The page "Calculation" already receives the violated limits of each time.

## Tasks and views

| Task of a grid engineer | Today | Proposed view |
|---|---|---|
| Find the time with the highest loading, and see how long a limit is violated | One row for each time | **A. Critical times**, on the page of a calculation |
| See all values of one object | One visit for each time | **B. Object over time**, on the page of an object |
| Change several properties of one object for a period | One form for each time | **C. Form for several times** |
| Check all changes before saving | One row for each time | **D. One row for all times**, on the page "Your changes" |
| Find patterns and gaps. Reduce a power station by 20 % from 08:00 to 12:00. See and enter outages | Not possible without SPARQL or files | **E. Values over time**, the new page |
| Compare two versions of a study | Two selected times | **F. Compare over time**, on the page "Compare" |

### A. Critical times

This view is available. Its [design](../design/web-interface-data.md#critical-times) contains the details and applies where it is different.

- A line shows the highest loading at all times, with its limit. A gap in the line is a time without a solution.
- Below it, each object with a violated limit has bars. A bar shows the start, the end and the worst value.
- The table of the key figures starts at the worst time and not at midnight.
- The key figure for the duration is in hours. A number of times would change its meaning between hours and quarter hours.
- The result of a module contains [50 violated limits at most](../design/power-flow.md) for each time. If a time has more of them, the page must tell that a bar can be incomplete.
- No bar does not mean "low loading". The list of a module contains no loading below the limit. The page [Results](../design/web-interface-data.md#results-of-a-power-flow) shows them from the data.

### B. Object over time

- Properties that change have one row, with the smallest and the largest value, the time and a small line. All others are in a second table with one value.
- After the selection of a property, a large diagram shows it.

### C. Form for several times

- Each profile with times has the choice "Apply the changed fields to": this time, all times, or a period.
- Only the changed fields go to the other times. All other values stay.
- If different values become equal, the form shows a warning with the old range.
- A profile without times has the text "applies to the complete study". The master data does not change.

### D. Your changes

- One row contains one property of one object, with its times, the old and the new range, and the largest difference.
- "Undo" of a row takes back all its times.
- Above 10,000 changed values, the page shows a summary for each step: operation, number of objects and values, and the largest change of the sum.

### E. Values over time

This is a second view of the page with many objects as a table. The first view shows many properties at one time.

| Form | Use |
|---|---|
| Numbers | Read, copy and edit exact values |
| Colors | See a complete day in quarter hours or a complete week, without scrolling |
| Lines | Compare four objects or groups at most. Each line has a color, a pattern and a name |
| Bars | See properties with the values true and false, for example "In service" |

- **Selection:** type, property, name, region or substation. For outages, the type "All equipment" shows lines, transformers and machines together.
- **Groups:** sums for each region or substation, only for powers. A separate row shows the number of missing values.
- **Edit:** the user selects objects and a period, then an operation. The operations are "set", "add", "change by a percentage", "shift" and "paste". The number of values and the change of the sum are visible before the user adds the changes.
- **Paste:** if the text has more values than the table has times, nothing changes, and the page tells the numbers.
- **Generation is negative** in CIM. "Largest value" thus means farthest from zero, and the page explains the sign. A percentage is correct for both signs, but "add 20" reduces the generation.
- **Outages:** a dialog asks for the object, the value, the start and the end. The end is not a part of the period.

### F. Compare over time

- The first part answers if the grid is better: the highest loading and the duration of violated limits for the two versions, with two lines. Two versions can have the same highest loading, but a different duration.
- The second part shows which data is different, and at which times. After that, one row for each property tells the number of objects and the largest difference.
- The first part reads the loadings of each version from its [present data](../design/web-interface-data.md#results-of-a-power-flow). Thus no stored report is necessary, and each user who can read the two versions sees it. If the results (SV) of a version are absent or outdated, the page tells the times and offers a calculation.

## Rules for all views

1. The columns are the times that exist. Days with 23 or 25 hours need no special case. A repeated hour also shows its difference from UTC.
2. The times are in the time zone of the browser, as on the present pages. The service uses UTC.
3. A view in hours must not hide a worse quarter hour. For inputs, a mark ▲ shows a quarter hour that is clearly higher than the two hours next to it. For results, each hour shows its worst quarter hour.
4. Bars always show the exact start and end. An outage until 11:30 must not look like an outage until 12:00.
5. A value covers its real length. An hourly value covers four quarter hours, and a value without times covers all columns.
6. A gap is never zero. An outdated result has a mark in the header of its time.
7. With more than 200 columns, the page shows hours and tells it. The user selects one day for its quarter hours.
8. Each state has a sign and a word, and each negative color also has a pattern. The unit is in the header, and each property has the keyword of its profile.
9. One press of the Tab key enters a table, and the next one leaves it. The arrow keys move between the cells and the names. Each operation with the mouse also has fields.

## Master data and a study

| Part | Study | Master data |
|---|---|---|
| Bar at the top | Period and step, or one time | No choice of a time |
| Table of many objects | Many properties at one time, or one property over time | Many properties |
| Page of an object | At one time, or over time | One view |
| Form | Applies to one time, a period or all times | One value for each field |
| Your changes, conflicts, history | With times | Without times |
| Critical times | Yes | No, because master data has no power flow |
| Operations on many cells | On objects and times | On one column, for example new limits for 40 lines |

The type of the dataset decides. For a dataset without a type, the number of its times decides. Dates in the content, for example the target date of a project, are normal fields.

A study with one single time shows no period, no step and no smallest or largest value.

## Data access

Each time of a profile has its own graph. The proposed way is:

1. The service tells which graph applies at each time, and if it is outdated. Today, a context answers this only for one time.
2. The browser reads the 50 objects of the page with one query.
3. It then reads the property for all objects, with one CSV query for each time and six queries in parallel. One query for all times was approximately 2 times slower as CSV, and 18 to 21 times slower as JSON.
4. The browser keeps the numbers. Sorting, sums, colors and pages need no further query.

### Measured cost

One authority with 5,000 loads and 25,000 terminals, without a login. The two services had 4 processors each, and other programs used the computer. All loads changed at each time.

| Operation | 24 times | 96 times |
|---|---:|---:|
| One object, all properties of SSH | 0.03 s | 0.03 s |
| 50 objects, one property | 0.09 s | 0.15 s |
| 5,000 objects, one property, one query for each time | 0.10 s | 0.43 s |
| The same with one query for all times, as JSON | 2.1 s | 7.9 s |
| Compare the versions of all graphs of two branches | – | 0.04 s |
| Change one object | 1.2 s | 2.9 s |
| Change 50 objects | 2.4 s | 2.3 s |
| Change 5,000 objects, with each value in the request | 30 s | Rejected, because 83 MB is above the limit |
| Change 5,000 objects with one rule | 6 s | 10 s |

The changes used different data, with 20,000 switches more. They had only 3 processors at the lowest priority. Their times are thus upper limits, and each one is a single measurement.

**Calculated and not measured:**

| Operation | Estimate |
|---|---|
| One property of 5,000 objects at 672 times | 3 s |
| One property of 35 authorities at 24 times | 4 s and 230 MB |

Thus the page keeps 1 million values at most. Above this limit, it starts with one row for each authority, with sums from the server.

In the mockup, 50 rows needed 0.1 s for 24 columns, 0.2 s for 96 columns and 2 s for 672 columns. This is the reason for the limit of 200 columns.

### Small and large changes

- **Up to 10,000 values:** the request contains each old and new value, as today.
- **More values:** the request contains one rule, for example "change by 5 %". The service calculates the values. The request is only valid for the version that the user saw. In a test, all 120,000 values were correct.
- **Paste:** 100,000 values at most. An import is better for more.
- One operation makes one step in the history, and the undo takes back all times.

Large changes that nobody saves stay in the memory of the store for up to 24 hours. With 2 GB, several of them filled the memory. Step VT6 must measure this again.

## Mockups and their test

An agent made mockups of all views with invented data, for one time, 24 hours, 25 hours, 96 quarter hours and a week. A second agent tried real tasks with them. It found these errors and corrected them in the mockups:

| Task | Error |
|---|---|
| Highest loading | The table started at midnight, and the worst time was not visible |
| Power station | Generators were absent, also a search for a name. "Largest value" was incorrect for negative values |
| Outage | An outage until 11:30 appeared as an outage until 12:00 |
| Two versions | The page showed different data, but not the effect on the grid |
| Quarter hours | The sum was empty in the view with colors |
| Keyboard | 50 presses of the Tab key were necessary to leave a table, and a changed selection lost the focus |
| Color blindness | The limit and the second version looked almost the same |

The mockups are not in the repository.

## Steps

The sizes are rough estimates: S is small, M is medium, L is large. The place in the sequence is in [Sequence of the next work](next-steps.md#h-views-over-time).

| Step | Content | After it, the user can | Size | Needs |
|---|---|---|:-:|---|
| VT1 (complete) | View A | Find the worst time and the duration of each problem | S | – |
| VT2 | The table with times, the answer of the service for several times, view B | See one object at all times | M | – |
| VT3 | Views C and D | Change one object for a period with one form | M | VT2 |
| VT4 | View E for reading: numbers, colors, lines, sums and gaps. The [results over time](../design/web-interface-data.md#table-of-the-results-over-time) are the first part, with a limit of 100 columns | Find patterns and missing values | M | VT2 |
| VT5 | View E with bars and the dialog for a period | See and enter outages | M | VT3, VT4 |
| VT6 | View E for editing, with rules for large changes | Reduce a power station, or paste a curve | L | VT3, VT4 |
| VT7 | View F | See if a version is better, and when | M | VT1, VT4 |
| VT8 (complete) | The page [Results](../design/web-interface-data.md#results-of-a-power-flow) reads all loadings from the data. The modules do not change | See which object is near its limit | M | VT1 |

**Complete:** the [deletion of an object](../design/web-interface-editing.md#deletion-at-all-times-of-a-study) in a study also deletes its values at all other times (question 5). This part does not need a step of the table.

VT1 to VT3 have the largest benefit for their size. The absence of time controls in master data belongs to step TY4 of the concept for [master data and studies](master-data-and-scenarios.md#steps).

## Open questions

| Number | Question | Recommendation |
|---|---|---|
| 1 | Is the sequence VT1 to VT8 correct for you? | Yes. The project owner agreed to start with VT1, and it is complete |
| 2 | Which view of many objects is the first one in a study: at one time, or over time? | At one time, as today. After that, the last choice of the user |
| 3 | What does an hour show if the data has quarter hours? | The value at the full hour with the mark ▲. For results, the worst quarter hour. A mean is a number that is not in the data |
| 4 | Is the default of the form "only this time"? | Yes. For a new object, all times, because an object without operating data is an error |
| 5 | Must the deletion of an object in a study also delete its values at all times? | **Decided:** yes. This is complete, see [Steps](#steps) |
| 6 | Does an outage also open switches, or set a power to zero? | No. A rule can report a machine that is not in service but has a power |
| 7 | Is a planned outage always in SSH in your work, or also in a schedule of the network code profiles? | Start with SSH. Show the schedules when there is real data |
| 8 | Must the modules report loadings below the limit? | No. A page reads them from the data |
| 9 | Must the results of a calculation stay after a restart, and can other users see them? | The project owner told that a report comes only from SV, thus it is not necessary to store it. The agent decided that the pages read the data when they open. Only outages and the capacity need a new calculation |
| 10 | Is an operation "change to a given sum" necessary, for example all loads of a region to 500 MW? | Only if you need it. It is small after VT6 |

These defaults apply if there is no other wish:

- An empty cell in a paste changes nothing.
- After a shift, the first times keep their old values.
- The mark ▲ needs a difference of 5 % of the largest value in the row.

## What is not necessary

- A separate page for each form, an animation of the day, or own formulas in cells
- Curves that the user draws with the mouse. They are not exact, and a keyboard cannot do it
- A system for outages with approvals and resources. The concept for [workflows](workflows-and-modules.md) connects such a system
- A new database for time series

## Not tested

- 35 authorities, RealGrid, a period of a week, many users at the same time, and a login with permissions
- The real drawing time in the product, a screen reader, and browsers other than Chromium
- The views "Object over time" and "Compare over time" on a narrow screen
