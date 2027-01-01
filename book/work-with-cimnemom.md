# Work with cimnemom

**A new cimnemom is being built, and this page still describes the first version.**

This book talks about versions, merges, contexts and results that are too old. [cimnemom](https://github.com/arne-bdt/cimnemom) is the server that belongs to it, and it does these things every day. This page is a tour through its web interface. You do not need it to read the book.

It is a young project and not ready for productive use. So take the tour with sample data.

## Start the demo

You need Docker with Compose and a copy of the [repository](https://github.com/arne-bdt/cimnemom). This command builds and starts everything. The first time needs patience.

```sh
docker compose -f backup/compose.demo.yaml up --build --wait
```

Open `http://localhost:8080`. The demo has two datasets, and you need both:

| Dataset | What it contains |
|---|---|
| `demo` | **Master data**: how the grids of Svedala and Belgovia are built, and three projects that change them. No loads, no times. |
| `demo-study` | A **study** of these grids: the loads, the generation and the voltages of one summer night. This is where you calculate. |

It also has some rules and four users. The [README](https://github.com/arne-bdt/cimnemom/blob/main/backup/docs/first-system.md#try-the-demo) lists them with their password.

| User | Role | On this tour |
|---|---|---|
| `uma` | Model user | Reads |
| `mona` | Modeler | Changes data in branches, and asks for a review |
| `max` | Model manager | Approves changes for the branch `main` |
| `ada` | Model administrator | Manages schemas, rules, datasets and permissions |

Start as `mona`. To be `max` at the same time, open a private window.

::: warning The demo and the examples of this book
The demo has a login, and this book never sends a password or a token. So **Use my endpoint** does not work with the demo. To [ask your own grid](./own-data), start cimnemom without a login on your computer.
:::

## Find your way

The menu groups the pages by the type of work. Above each page, you select the **Dataset** and the **Version**. "Current data (main)" is the version that all users share. The other versions have the names of projects and changes, with the name of the branch in parentheses. The button "?" explains the page and links to a chapter of this book.

The rest of the bar depends on the type of the dataset:

- **Master data** shows "Today". A substation does not change from hour to hour, so there is no time to select. But you can select a later date, and then you see [the grid of the future](#plan-the-grid-of-the-future).
- **A study** shows its time and its time zone, and the master data that it comes from. Its usual version is called "Study data (main)".

If you are lost, go to "Start". It shows how many substations, lines and loads the grid has, your open work, the reviews that wait for you, the problems in the data, and the last changes.

## Bring in your data

*The problem: a CIMXML file does not say which values are numbers, and models depend on each other.*

In the demo, this step is complete. For your own grid, use an installation without a login, where you have all rights. Go to "Datasets", in the group "Manage" of the menu, for the first three steps, and to "Import and export" for the others:

1. **A dataset.** Enter a name, select the type "Master data", and then "New dataset". It is a container with a history of its own.
2. **Schemas.** Select "Add schemas" and take the RDFS files of your profiles from [ENTSO-E](https://github.com/entsoe/CGMES-AP). They are the [dictionary](./dictionary): from them, the server knows types and units.
3. **Profiles.** You decide what belongs in the master data, and not the server. The table "Profiles" asks two questions for each profile. Is it in the master data? And what does one file apply to in a study: the whole study, one day, one hour, 15 minutes, or exactly its time? Usually, EQ is in the master data and applies to the whole study, and SSH is only in studies.
4. **Common data and boundaries.** These are the objects that [all grids share](./boundaries).
5. **Grids.** EQ, and all other files for the master data.
6. **A study.** SSH, TP and SV tell how the grid operates at one time. They go into a study.

Is everything in one ZIP archive? Take it as it is. The page finds the files that are not for the master data, imports nothing, and asks you. Select "Import only the files for the master data". Then select "Import this file into a study". The page for the new study opens, with your archive and the correct days already filled in. Did you forget to decide about a profile? Then the page asks for it here, and the import continues.

And if a file is for next year? Then the page asks: "Does this file contain a planned change?" Master data is always the grid of today. If you answer yes, the file goes into a [project](#plan-the-grid-of-the-future).

For steps 4 and 5, use "Import models". Look at the field "Content" first. The usual value is "as the header tells". A CGMES 3.0 boundary with the older header `md:FullModel` can look like a grid. For such a file, select "boundary". For common data with this header, select "common data".

Each file or archive becomes one **commit**: a version with an author, a time and a message. Nothing is overwritten. The page "History" lists all commits, and "Models" shows which model exists for which time.

**When can you delete your files?** The page shows the state of each one. First, the server reads the file. Then the file is *readable*: you and your colleagues can already work with the data, while the server still writes it to its disk. Only *saved* means that the data also survives a power cut. So keep your files until then. You can leave the page in the meantime, but wait until the server has all files.

Sometimes a save fails, for example if the server stops at the wrong moment. The data then disappears again, and the file is *not saved*. The page tells you why, and your start page reminds you for a week. Send the same files again, and the reminder is gone. Does your ZIP archive contain incorrect files? Then nothing is imported, and a table names each of them with its problem.

What if two colleagues each send a [difference](./differences), and both started from the same version? With the usual rule "the last file wins", the work of the first one disappears without a message. Here, the server stops the second file. Select "Combine the changes", and you see what the file contains. "Save into main" puts the two together. Only if both changed the same value, you must decide.

**An import overrides.** Did you correct a line in `main`, and then the next delivery arrives without your correction? The new data applies, and your correction is only in the history. The server does not warn you. So do not make your own changes where the deliveries arrive. Work in this sequence:

1. Make your changes in a branch of their own. A [project](#plan-the-grid-of-the-future) is the best choice.
2. Import new data into the parent branch, which is usually `main`.
3. In the project, select "Update from main". This puts your changes on top of the new data. If both sides changed the same value, you decide.
4. Merge the project into the parent. Now the newest data contains your changes.

Why a project, and not only a branch? For a small correction, a branch is enough. Master data has no times, so your correction also applies next week. A project has more: a date, the button "Update from main", and a warning if somebody else plans something with the same objects.

No data for tomorrow yet? At the end of the page "Models" of a study, you can copy the inputs of one time to a new scenario time. The loads of today are a good start for tomorrow.

## Find and understand data

*The problem: one breaker is in several files, and none of them tells the whole story.*

There are three ways to an object:

- **Search** for a name, a type or an identifier. While you write, you see the first proposals: "line" gives you all line segments. A star replaces any text, for example `T1*`. The key `/` starts the search on each page.
- **Data** starts with the usual equipment and its numbers, and then lists all types. A general type contains its special ones: "Energy consumer" also has the conform loads. Select a type to see its objects. "Show as a table" gives you the columns that you want.
- **Grid structure**, a view of "Data", goes from a region to its substations and voltage levels.

Your colleagues with the map system do not say "T1". They say "4711". Under "Import and export", you can load a list of such names for each system. The search then also finds the transformer under 4711, and its page shows both names. The list tells you even more: a name without an object is a gap between the two systems.

The page of an object puts the [profiles](./profiles) together again. The first table, usually "Core Equipment", is from the profile that creates the object, and the others add more values. A keyword such as EQ or SSH stands next to each value. Names with a dotted line have a description from the schema. At the end, you see which objects refer to this one.

"Diagrams" shows the same objects as a picture, if the data contains [DL or GL](./exchange#a-drawing-and-a-map). With "Make a diagram", you get a new one from the connections in the data.

## Change and save

*The problem: a half-complete change must not disturb the others.*

Open a line as `mona` and select "Edit". You now work in a private copy. Change the resistance and select "Add to your changes". The old value stays visible next to the new one. If the new one is very different, it gets a mark. A decimal point in the wrong place is a mistake that everybody makes once. Change as many objects as you need. For many equal changes, "Show as a table" is faster. For hundreds of objects, [use a spreadsheet](#work-with-a-spreadsheet).

Does something not exist yet? While you edit, the page of a substation has the list "Add a part". Select what you need, for example a voltage level. The new object is then already connected to its substation.

The header now shows "Your changes" with their number, on each page. With a login, you find them in a different browser too. Select this link when you are ready. The page "Your changes" shows each changed object. You can undo each of them, or select "Discard …" for all. When you are satisfied, write a message and select "Save into main". All changes together become one commit.

Only a model manager can change `main`. So the changes of `mona` go into a new branch, and the page proposes a name for it. A [branch](./parallel-plans#do-it-every-day) is a line of versions with a name, next to `main`.

What if somebody changed the same value before you saved? The server saves nothing and shows the two sides. You select the correct value. This is the [three-way merge](./parallel-plans#put-the-changes-together) with a person for the difficult part.

Did you make a mistake in one step? The page "History" shows each step before you save it, and you can undo the newest steps there completely. A saved commit stays in the history, because other users possibly work with it. Select "Undo" next to it: the page first shows what the undo changes, and then makes a new commit with the opposite changes. If a later commit changed the same value, you decide which value is correct.

## Work with a spreadsheet

*The problem: two hundred new loads are in a list, and nobody wants to fill in two hundred forms.*

Open a type under "Data" and select "Show as a table". The group "CSV file" connects this table with your spreadsheet:

1. Select "Export". Are there no objects of this type yet? Then take "Empty file": it has all columns that the schema knows.
2. Change the file in your spreadsheet.
3. Select "Edit", and then "Import".

What you write in the file decides what happens:

| You want to | Write |
|---|---|
| Change a value | The new value in its cell |
| Delete a value | Nothing: empty the cell |
| Add an object | A new line with an empty `Identifier` |
| Delete an object | `delete` in the column `Action` |

A line that you remove from the file deletes nothing. So you can keep only the ten lines that interest you.

A new load must belong to a voltage level. You can write the name of the level instead of its identifier, if only one level has this name. The columns that start with "Name of" are only there to help you read. The import ignores them.

Does your spreadsheet write `0,5` and not `0.5`? Select "Decimal comma" before the export and before the import. The page then rejects a number such as `1.500`. Is it one and a half, or one thousand five hundred? A guess would be wrong half of the time.

Before anything changes, you see a preview: how many objects are new, changed, deleted or equal, and each change in a table. If one cell is wrong, nothing is imported, and the page names its line and its column. "Add to your changes" puts everything into your private copy, as one step.

Be careful with a file that contains new lines. If you import it a second time, you get the same loads twice. The page warns you. To change the new loads later, export the table again: now they have identifiers.

## Validate

*The problem: a value can have the correct type and still be nonsense.*

Go to "Validation", select a rule set, and then "Validate the data". A **rule set** is a group of [SHACL shapes](./validate-the-breakers) for one task. The report groups the results, and each one leads to its object.

The demo has a few example rules. One of them says that a limit for a short time must not be lower than the permanent one. You know this problem from [Numbers that lie](./numbers#is-the-line-overloaded).

On the page "Rules", a model administrator adds the shapes of ENTSO-E or other ones. There you also select when a rule set runs. It can run in the background, or it can stop an action if it finds an error.

A report without results does not mean that the grid is correct. It means that [these rules](./validity) found nothing.

## Quality gates

*The problem: "Is the grid good enough?" Good enough for what?*

A grid without data for short circuits is useless for a protection study, and still perfect for a power flow. So one answer for all purposes is not enough. A **quality gate** answers the question for one purpose. It is a rule set with a mark, for example "Ready for power flow".

The demo has one gate for each type of data. "Structure of the grid" examines the master data and the projects. "Ready for power flow" examines the study: does each load have a power? In the master data of the demo, this question makes no sense, because no load has one there. The field "Applies to" of a gate decides this.

The pages "Start", "Validation", "Your changes", "Review" and the page of a commit show each gate with one of these answers:

| Status | What it tells you |
|---|---|
| ✔ Passed | The rules of this gate found nothing that stops you. The page also tells how many sets of shapes operated, and how many rules are off. |
| ✖ Not passed | A rule found a problem, a rule gave an error, or necessary data is not there. That includes a boundary that your EQ refers to and that nobody imported. |
| ▲ Out of date | There is a report, but the data or the rules changed after it. |
| ○ Not examined | Nobody validated this data, or there are no rules for it. |
| … Running | Wait a moment. |
| – You cannot read all data of this gate | Some data is hidden from you. So nobody can promise you that all is well. |

"Validate" examines all gates without a current answer. Does your dataset contain more than one grid? Then each grid has its own line. Does it have many times? On the page "Validation", open "All authorities and times" to see each of them.

### Make a gate

You need the right "Rules" for this. A model administrator always has it, and can give it to your role on the page "Permissions". Go to "Rules". Below the rule sets, there are two drafts: one for a power flow and one for a short circuit. Both are for studies, because they need data for a time. A draft selects the shapes in your dataset by their profiles. It knows nothing about your work, and it does nothing before you save it. Examine it like a proposal of a new colleague.

At first, a gate from a draft waits for you: it has a new answer only after somebody selects "Validate". Do you want to see the answer after each change? Open the settings of the gate, and set "Each commit on a branch" to "in the background". The server then does the work while you continue.

If the dataset has no shapes for the necessary profiles, the page tells you which ones are missing. The few rules of the demo are an example of this. Add the shapes of ENTSO-E first.

### When a rule is too strict

Published rules are for everybody. Sometimes, one of them stops you for a reason that does not matter to you. Do not change the file. Give the rule **its own severity** in your gate:

- For one rule, open a report. Next to each group of results, there is a field with the severity. Select a different one, write why, and save.
- For many rules, open the rule set on the page "Rules". Filter the list, select the rules, and set the severity for all of them.

"Warning" and "Info" keep the results visible, but they stop nothing if the gate looks only for violations. "Off" goes further: the server does not even look. Then a problem stays unknown. That is why the gate always tells how many rules are off, and the report names them.

You must give a reason, and each report shows it next to the published severity, with your name. In two years, somebody will ask why this rule does not count. That person could be you.

Do you need a stricter and a more relaxed variant? "Copy" makes a second gate with the same severities.

## Ask a second person

*The problem: nobody finds their own mistakes.*

After `mona` saves into her new branch, she sees the page "Review". It lists all changes of the branch. The title is already there, taken from her message. She selects "Ask for a review". This makes a **change set**: a proposal with a status and a history of comments.

Now it is the turn of `max`. The change set waits on his page "Start". He reads the changes and has two choices:

- "Approve and merge" brings the changes into `main`.
- "Reject" sends them back. It needs a comment with the reason.

If `mona` changes her branch in the meantime, the page says so. Nobody approves something that they did not see.

## Plan the grid of the future

*The problem: a new substation is ready in three years. Its data must exist now, but not in the grid of today.*

A **project** is a plan with a target date and a branch of its own. Go to "Projects" and look at the time line of the demo. The table compares each project with the other data. Two of its columns:

- "Parent": did somebody change the same data in `main`?
- "Other projects": do two plans change the same objects? In the demo, two projects give the substation Alfavik different names. Open one of them: the page tells who must agree, and how you can solve the conflict.

Select "New project" for a plan of your own. It gets a new branch, or you select a branch that already contains your changes. On its page, "Edit the grid" leads to this branch, and there you edit as usual. If `main` gets a newer model, use "Update from main". A model manager selects "Agree", and merges it later, when the plan becomes real.

And what does the grid look like on a certain day? In the bar above each page, select "Today", and then a later date. The list already contains the dates of the projects. The server takes `main` and adds all projects up to this date, also those that are only planned. You then walk through the grid of the future with the usual pages, but you cannot change it. Nothing in `main` changes either. The bar tells how many projects are in it, and which ones did not fit, with the reason. Do you trust only plans that somebody agreed to? Select "Show only agreed projects".

"Future grid" on the page "Projects" does the same calculation, and from there you can validate the result.

The server deletes this grid after some time. If you need it again, calculate it again.

## Connect the grid with time series

*The problem: the forecast calls a generator `PLAN.NORTH.P`, the grid calls it G1, and only one colleague knows that the two names belong together.*

Plans, forecasts and measurements are usually in a different database. Their series have names of their own. A **mapping** writes down which series belongs to which value in the grid. It is normal data in cimnemom, with the keyword `TSM`. So you edit it, review it and see its history, like a line or a load.

A model administrator prepares this once. On the page "Datasets", there is a line for `TSM` below "Profiles from cimnemom". One button adds the profile and its rules. After that, the menu has the page "Time series".

A mapping has three types of objects:

| Object | What it tells | Example |
|---|---|---|
| Provider | Which system has the series | `PLANS`, in the group `forecast` |
| Series | The exact name in this system | `PLAN.NORTH.P` |
| Target | Which property of which object gets the value | The active power of G1 |

A target can take a part of a series. If one plan is for a power plant with two equal machines, each machine gets the share 0.5. The factor changes the unit or the sign. A plan with positive numbers for generation needs the factor −1, because in CIM [generation is negative](./numbers#the-sign-is-a-direction).

The page "Time series" then asks the useful questions. What is wrong? A series with shares of 0.5 and 0.4 loses a tenth of its power. What is missing? For each type, you see how many objects have a series. In a study, you also see how much power has none. Select a line, and the largest gap is at the top. "Connect" opens a new target for it.

There is a second way: the form of a load or a machine has the section "Values from series". So a new machine and its plan enter the grid together, in one commit.

An object without a series is not always an error. But a machine with 500 MW that nobody planned is worth a question.

::: info Not complete yet
cimnemom does not read the values from the other database yet. Today, the mapping is documentation that a computer can examine.
:::

## Try something without a risk

*The problem: "what if" questions need many changes that nobody wants to keep.*

A **study** is a separate copy of the grid for a period. It is a dataset of its own. Select the master data, go to "Studies", and select "New study …". You answer two questions:

- **Which grid?** The one of today, the one of a project, or the one of a later date.
- **Which data with times?** From files, from a delivery, or from a different study. In the demo, select "From a different study" and `demo-study`. Without this data, nobody knows how much the loads consume. Does your master data contain typical loads? Then the study uses them for each time without values of its own, and the pages tell you so with a ▲.

The page proposes the period and the name. Look at them, and select "Make the study". With "Only a part of the data", you can limit it to some authorities, or leave out profiles.

The start page of the study then tells what is missing for a calculation. "Ready for a calculation" means: nothing. If not, a list names the missing files and the objects without values, and each name leads to the place where you can add them.

Change what you like. The study has no effect on its source, and new data in the source has no effect on the study. "Compare" shows what you changed since the start, or what is different in a second study. On the page "Compare", you find this below "Studies".

If you delete an object in a study, its values disappear at all other times too, for example its power in each hour. Before you select "Delete", the page shows how many values and times this concerns. One "Undo" brings everything back. The results of calculations stay, also those at the selected time, but the server knows that they are out of date. Calculate again to get new ones.

So when do you use what?

| You want to | Use |
|---|---|
| Correct or change the grid of today | A branch and a review |
| Prepare a change for a later date | A project |
| Try other assumptions for a day or a week | A study |
| Calculate a power flow | A study, also for a project |

## See which versions belong together

*The problem: "take the newest file of each profile" [gives an incorrect picture](./model-header#the-result-that-is-too-old).*

Master data makes this easy: it has one current version of each model. But a study can hold many grids, hours and versions. The **context** is the part that applies to you now. The bar above each page with data shows the authorities and the scenario time, and you can change them there. If the study contains the present hour, the page starts with it, and the list calls it "Now". If not, you continue at the time that you looked at last. The address always contains the time, so a link that you send today still shows the same data tomorrow. The server then does this:

1. It takes the newest inputs for this time, for example EQ and SSH.
2. It follows their links to the other models that they need, such as the boundary.
3. It adds a result, such as TP or SV, only if it was made from exactly these inputs.

The boundary has [a rule of its own](./assembly#the-boundary-is-an-exception). The server takes the version that is valid at the scenario time, even if a header names an older one. The page "Context" then shows a note. It becomes a problem only if a grid uses an object that this version no longer contains.

If you change a load, the old SV disappears from the context. That is not an error. It is a voltage for a [state that nobody assumes any more](./power-flow#a-result-has-an-expiry-date). The page then warns you: "The data is not complete." The link "Show the reasons" opens the page "Context". It shows the selected models, those that were left out, those that are missing, and why.

Do you want to see the old result with its old inputs? Select "Start from the newest SV" there. The server then starts at the result and takes exactly the versions that it used.

## Calculate a power flow

*The problem: the data changed, and the result does not fit any more.*

Only a study can have a power flow. In the demo, select the dataset `demo-study` in the bar. If you are in the master data, the page "Calculations" offers you to make a study.

Go to "Calculations". Select one grid and a time, and look at the parameters. If the page already shows a result, "New calculation" opens the form. The usual values are a good start. Then select "Calculate". The calculation runs in a separate program, a **module**. cimnemom comes with a module for PowSyBl, an open-source library for grid calculations. An operator can add a second module for [Sparlectra](https://github.com/Welthulk/Sparlectra.jl). Then you can calculate the same grid with both and compare the results.

If the calculation [converged](./power-flow#did-it-converge), you read: "The power flow has a solution." The large numbers below it answer the next question: is the grid safe? The table "Violated limits" then names each line that carries too much, and each voltage outside of its limits.

Select "Show" in a row, and you see the object on a diagram, with colours for the loading. Your data has no diagram of this substation? Then the page draws one from the data.

At first, only you see the result.

- "Open" shows it with all the usual pages.
- "Adopt into …" brings it into your changes, your branch or a new branch.
- "Discard" forgets it.

The duration, the parameters and other numbers are below "Details".

To examine the [failure of single elements](./power-flow#what-if-a-line-fails), select "Outages (N-1)" as the calculation. The result is a list with the most serious outages first. It changes no data. While the module works, a bar shows how many outages are complete.

If there is no solution, the page shows the reason. If the data has many scenario times, one calculation can include some or all of them. One failure does not stop the other times.

After a power flow for many times, a second question is: how long? A curve shows the highest loading at each time. Below it, each object with a violated limit has bars from the start to the end of the problem, with the worst value. The table of the times begins with the worst one, not with midnight. Click on the curve, or move with the arrow keys, and open the grid at this time.

One warning. If a time has more than 50 problems, only the largest ones are in the list. The page then says that the bars are not complete.

And what is *near* its limit? An object without a bar can still be at 99 %. Below the bars, a table has one row for each object and one column for each hour. It starts with the violated limits. Select "near the limit" to see who is next. An hour shows its worst value, thus a short peak cannot hide in it. Click on the hour, and you see all its quarter hours. The small drawing next to the largest problems shows where they are: five problems around one substation often have one cause.

You do not need a calculation of your own for this. The page "Results" shows the same from the data, also if the results came with a file from somebody else. No result for a time, or only an old one? The page tells you which times these are, and their cells are hatched. No violated limit and no result are very different things. For the same reason, the page counts the objects that it could not compare, for example a line without a flow in the file.

A whole day needs some time, and you do not have to wait on this page. The tab "Your calculations" lists everything that you started, in all datasets: what waits, what runs, what failed and why. You can also stop a calculation there, for example because you selected the wrong day.

### Would a second transformer help?

In `demo-study`, the table names the transformer CT31_T401 of Svedala with more than 100 % of its limit. Open it, select "Copy", and enter a name. The page lists what belongs to it: two terminals, two ends, two sets of limits. They all get new identifiers, and the copy has the same connections. That is what "in parallel" means in the data. Calculate again: the overload is gone.

That was a quick test, and it stays in the study. For a real plan, the transformer must be in the master data. In the demo, somebody already did this: go to `demo` and open the project "Second transformer in Stenforsen". Select "Make a study …", take the data with times from `demo-study`, and calculate. The highest loading falls from about 127 % to 89 %, and no limit is violated.

The study also tells you that some objects have no values yet. That is correct: nobody has measured a transformer that does not exist. The calculation still has a solution. But before you order the transformer, complete the values.

### Where is space for a solar park?

Somebody wants to connect 20 MW. Where can the grid carry it? Select "Capacity for connections" as the calculation, and "GENERATION" as the new connection. The module tries each voltage level: it adds power until the first line, transformer or voltage leaves its limits. The table shows the free capacity in megawatts, and what stops you.

Usually this is a line, a transformer or a voltage. "Also without the connection" means that the limit is already violated today, and your park makes it worse. There can be other reasons:

- **The generators have no more reserve.** Somebody must supply the power for a new load. If all generators are at their maximum, the place itself is not the problem.
- **No solution with more power.** The calculation finds no state of the grid with more power. Look at the voltages near this place.
- **The largest examined power.** The search ended at the value that you entered. The place can carry this power, and possibly more.

A grid without limits in its data always gives the largest examined power. That is not good news, it is missing data. The numbers are also not exact to the last megawatt: the search ends when it is within 2 %.

Read the numbers with care. Each one assumes that nobody else connects anything. Two parks that each fit alone possibly do not fit together. And all elements are in service: with one [failed line](./power-flow#what-if-a-line-fails), there is less space.

### What changed since the last hour?

Yesterday's calculation had a solution, and today's has none. Go to "Compare" and select the two times below "Versions and times". The first table names each property that is different: the active power of 73 loads, for example, with a sum of +2,084 MW. Select the line, and the largest changes are at the top. This is usually where the search ends.

The same page compares two versions, or the results of two calculations. Change one parameter, calculate again, and select "Compare".

### Where the numbers come from

The history keeps the module, its version, the parameters that you changed, and the version of the inputs. So next year, you can still say where the numbers come from.

## Let a workflow do the routine

*The problem: copy, validate, calculate. Every morning, the same three steps, and one of them is always forgotten.*

A **workflow** is a list of steps that the server does for you. You start it and close the browser. The server continues, also after a restart. You find your workflows on the page "Workflows".

There are two types, because the two types of data are different:

| Data | What its workflows can do |
|---|---|
| Master data: the grid without a day of its own | Validate it, on `main` or on the branch of a project |
| A study: a copy for a period | Make the copy, validate it, and calculate power flows, outages or free capacity |

You see only the workflows that fit your dataset. So nobody can calculate a power flow with master data by accident. There is no load in it that belongs to a time.

Every dataset already shows one workflow for studies: "Basic steps for a study". It copies the master data and validates it. Then it asks two small programs a question. The first one tells which version of CGMES the study contains. The second one tells whether every time already has a voltage result. Only if a result is missing does the workflow calculate the power flow.

In the demo, a workflow may do nothing until an administrator agrees. So let `ada` open the page of this workflow, add the permission that is missing, and approve the definition.

Now be `mona` and make a study of `demo`, with the data with times from `demo-study`. In the field "After the copy", the workflow is already selected. Choose the authority of the result and select "Make the study". You land on the page of the **run**: one execution of the workflow. Every step tells you what it does, how long it needs and what it found, with a link to its commit, its reports or its calculation. Until the run is complete, each page of the study reminds you that the data can still change.

The new study got the loads of the other one, but not its results. They belong to a different copy of the grid. So the workflow calculates the power flow. Now start the same workflow again in the new study, on the page "Workflows". This time, the row of the power flow says "not necessary", and it tells you why: each scenario time has a result. Change a load, start it a third time, and the server calculates again. The old result no longer counts.

A run can also be **successful, with remarks**. Then something happened that you should read, for example an error in the data that did not stop the other steps.

### Your own steps

`ada` can add more workflows. "Example for master data" and "Example for studies" save two small JSON files. "Add files" brings them into the dataset. Change them before that, if you like. You can do the same with "Basic steps for a study": take the validation out, or let Sparlectra calculate the power flow in place of PowSyBl. The second change is one word in the file, and the [tutorial](https://github.com/arne-bdt/cimnemom/blob/main/backup/docs/module-tutorial.md#exchange-or-delete-a-step) shows both. If something is wrong, nothing is saved, and a table names every problem together with its step.

A step can also ask a program of your own. The two supplied ones have about a hundred lines each, and most of a new one is a single SPARQL query. The [tutorial](https://github.com/arne-bdt/cimnemom/blob/main/backup/docs/module-tutorial.md) builds one with you.

### When a run fails

A run stops at the first step that fails, and it tells you why. Usually, the data is the reason. A power flow is not worth much if a line has a negative resistance.

Correct the data and select "Continue". The steps that were complete stay complete, and the others use your corrected data. Do you want to repeat a step that was successful? "Do again" starts it, together with everything after it. Before anything starts, you see the list of these steps.

"Continue" keeps what you entered at the start. If you chose the wrong authority, select "Start a new run with different inputs" instead. The form still contains your old values, and the study stays the same.

"Runs" shows the runs of all datasets that you can see. You can cancel your own runs there. The data of the complete steps stays.

## Send it to somebody

*The problem: the receiver must know exactly what you sent.*

Go to "Import and export" and look at "Export". Select the authorities, in a study also the time, and then "Export". You get an archive with CIMXML files for all models of the context. If the data has many scenario times, you can select a whole day: one archive then contains all hours.

Some data is only for your own colleagues, for example the names of internal systems. The operator can mark such profiles as internal. An export then leaves them out, and the page names them. Can the receiver have this data? Then select it for this file. The next export leaves it out again.

For all hours of a study, go to "Studies" and select "Export …". You decide about size and safety. Full models give the largest file, but each hour operates without the others. If each hour is the difference from the hour before, the file is usually the smallest, but one lost hour makes all hours after it useless. Differences from the first hour are between the two: only the first hour of each authority must not get lost.

Only an export gives a changed model a new identifier and a new version number. Your twenty small commits before it are your own business. If nothing changed, you get the same models again, with the same identifiers.

With "Only differences", you get [difference models](./differences). Do you send data to more than one place? Enter the name of the receiver for each export. The server then remembers who has what, and a file contains exactly what this receiver does not have. Did a file get lost on the way? Then select the last export that arrived. One file brings the receiver to the newest version, and all that you send later fits again. If the data is for a different RDF database, select JSON-LD or Jelly as the format.

## Stop the demo

```sh
docker compose -f backup/compose.demo.yaml down
```

Your changes stay for the next start. With the option `--volumes`, the command also deletes them.

*Source: the [documentation of cimnemom](https://github.com/arne-bdt/cimnemom/tree/main/backup/docs). The ideas of versions, change sets and projects are also in the ENTSO-E CIM-based Network Model Management Implementation Guide, version 1.0.*
