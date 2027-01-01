# Design: Web Interface

The code is in `src/ui`. The web interface uses the same HTTP interfaces as other clients. For objects, it uses SPARQL. Thus each user can do the same queries in a different program. The pages contain no list of classes or profiles: all of this information comes from the schemas of the dataset. There are three exceptions. A list proposes the [usual columns](web-interface-names.md#usual-columns). The [packages for the views](web-interface-diagrams.md#packages-for-the-views) know some classes, and their contracts name them. The [page for time series](web-interface-series.md) knows the profile that cimnemom supplies.

More designs of the web interface:

- [Names, Units and Profiles](web-interface-names.md)
- [Pages with Data](web-interface-data.md)
- [Pages for Changes](web-interface-editing.md)
- [Pages for Moves](web-interface-moves.md)
- [History and Undo](web-interface-history.md)
- [Pages for the Validation](web-interface-validation.md)
- [Diagrams and Map](web-interface-diagrams.md)
- [Page for Time Series](web-interface-series.md)
- [Pages for Deliveries](web-interface-deliveries.md)
- [Pages for Workflows](web-interface-workflows.md)
- [Settings of the Users](settings.md)

### Delivery of the Web Interface
`dsn~ui-delivery~3`

Status: approved

The NMM service supplies static files at the address `/`. The command `npm run ui:build` makes them from Svelte components. The page permits only scripts, styles and requests of its own service. The development server of `npm run ui:dev` also permits styles in the text of the page. The build does not contain this exception. The styles of Carbon contain links to fonts on a server of IBM, and the build deletes these links.

A name of one part, for example `/index-1a2b.js`, is a file. All functions of a dataset have a minimum of two parts. The page and its scripts must have the same version. Thus the browser always asks for the newest page. The build adds a hash of the content to the names of the scripts and styles, and such a file never changes. The browser keeps these files for the time in [`nmm.file-cache-time`](../server-settings.md#nmm-service).

The service sends these files with gzip. It does not compress data and [messages about changes](contexts.md#messages-about-changes): a message must arrive immediately, and data can contain a secret. The service itself does this, because it also operates without the [proxy](../arc42/07-deployment.md).

A user can follow a link from a different web page to the start page, because this page contains no data. The [filter](local-operation.md) rejects all other requests from different web pages.

Covers:
- `req~ui-browser~1`

Needs: impl, utest

### Selection in the Address
`dsn~ui-address~2`

Status: approved

The address of the page contains the complete selection as parameters. The parameters of a context have the same names as in the [HTTP interface](contexts.md). The buttons of the browser for the previous and the next page operate as usual.

The address also contains the selected time in the diagram of the loading over time. For a diagram and the map, it contains the selected object. These two change the address of the present step. Thus the button "Back" does not stop at each of them.

Covers:
- `req~ui-address~1`

Needs: impl, utest

### Way Back
`dsn~ui-way-back~2`

Status: approved

Each entry in the history of the browser is one step. The web interface remembers these parts of each step:

- the position of the page and of the areas that move inside of it
- the link or the button that the user selected last, and its height in the window
- the parts that the user opened or closed
- the choices that are not in the address, for example the text of a filter, "Show all" or the visible area of a drawing

**Return:** the page shows its data first. During this time, it goes to the position again after each change. Then the same link has the same height in the window as before, also if the list has more lines now. The link gets the focus, and its line has a mark until the next action of the user. If a different element got the focus during the load, it keeps the focus. The page finds a field by its label. An element without a name does not get the focus. The mark is a line at the side and a color. Each input of the user stops the return immediately.

**Link to the list:** a link inside a page can lead to the list from which the user came. An example is the link from an object to all objects of its type. Then the filter, the sequence, the page and the position are also the same. The version, the authorities and the time come from the link, because the user possibly changed them. The first change of an object makes a new version with the changes of the user, and the list is still the same one. The link with the focus is also the same if only its version or its context changed. The entries of the menu open a page from its start.

**Storage:** the steps are in the memory of the page. When the page unloads, the browser window keeps them in its session storage. Thus they also survive a reload. No other window and no service gets them.

A page with unsaved input [asks](web-interface-validation.md#question-before-the-user-leaves-a-page) before the user leaves it. The step stays the same if the user stays.

Covers:
- `req~ui-way-back~1`

Needs: impl, utest

### Length of the Texts
`dsn~ui-short-text~1`

Status: approved

Each text of a page belongs to one of these groups:

| Text | Place |
|---|---|
| Name of a button or a field | One to three words. A longer name for a screen reader is permitted if the visible words alone are not clear there. |
| Facts of the data | One line, with the values first |
| Explanation for one field or value | Behind the sign "?" next to it |
| Explanation of the page | Behind the sign "?" in the bar |
| Loss of data, missing results, conflicts and secret data | Always visible, as words |
| Reason why a button is not active | Next to the button, always visible |

The sign "?" next to a field opens its text with a click or with the keyboard, and Escape closes it. The text is in the page and not in a tooltip, thus it is also available on a touch screen. The name of the sign contains its subject.

A legend contains only the signs that the page shows at this moment.

Covers:
- `req~ui-short-text~1`

Needs: impl, utest

### Sequence of a Page
`dsn~ui-result-first~1`

Status: approved

These pages show the parts in this sequence:

| Page | Sequence |
|---|---|
| Your changes | Problems that need an answer, changed objects, other data, quality gates, "Save" and "Discard" |
| Commit | Message, facts, changed objects, quality gates, details |
| Review | Title, facts, changed objects, quality gates, reports, comments and the buttons for the decision |
| Undo | Changed objects, then the form for the commit |
| Calculations | Result, with the form closed above it. Without a result, the form is open. |

On the page "Your changes", the area with "Save" stays visible at the lower edge of the window. If the save finds a problem or a conflict, the focus moves to it at the top.

If a quality gate is open or not passed, the review page tells this directly above the buttons for the decision.

Covers:
- `req~ui-result-first~1`

Needs: impl, utest

### Sizes and Colors of the Text
`dsn~ui-text~1`

Status: approved

The web interface has only five sizes of text:

| Size (rem) | Use |
|---|---|
| 0.75 | Labels, keywords and notes in a line |
| 0.875 | Texts and tables |
| 1 | Headings in a page |
| 1.25 | Title of a page |
| 1.75 | Key figures |

Each text has a contrast of 4.5 to 1 or more on its background, in the light and in the dark appearance. This also applies to the row below the pointer and to a selected row.

A link in a running text has a line below it. In a table, a path or a list of links, the place already tells that it is a link. There, the line appears only with the pointer or the focus. A link there is 24 points high or more.

Covers:
- `req~ui-pages~1`

Needs: impl, utest

### Times
`dsn~ui-local-time~3`

Status: approved

The browser supplies the time zone. The bar above each page shows its name one time, after the scenario time. The times on the page do not repeat it.

One hour occurs two times when the summer time ends. Only in this hour, a time also has its difference from UTC, for example `2026-10-25 02:30 +01:00`. For each other time, this difference is visible when the pointer is on the time. The requests to the service always contain UTC.

Covers:
- `req~ui-local-time~2`

Needs: impl, utest

### Appearance
`dsn~ui-appearance~2`

Status: approved

The page uses the themes `white` and `g100` of Carbon. The selection is a [setting](settings.md#settings-in-the-service) of the user. The browser keeps a copy. The page reads this copy before it draws anything, thus there is usually no flash of the wrong theme. Other tabs of the same browser follow a change immediately.

All colors that are not from Carbon have a separate value for each theme in `src/ui/style.css` or in the styles of a [package](web-interface-diagrams.md#packages-for-the-views).

Covers:
- `req~ui-appearance~1`

Needs: impl, utest

### Drawing of the Logo
`dsn~logo~1`

Status: approved

The name of the project sounds like "cinnamon". The logo shows three cinnamon buns that are connected in the middle. They are the coils of three phases in a star connection, and also a small RDF graph. The icon of the browser is one bun, because the logo is not clear with 16 pixels.

The program `tools/logo.js` draws the files `logo.svg` and `icon.svg` for the web interface and for the book. A test finds a file that is different from the program. The colors are visible on a light and on a dark page.

Covers:
- `req~logo~1`

Needs: impl, utest

### User in the Header
`dsn~ui-session~2`

Status: approved

The application reads [`/session`](login.md) before all other data, and again after a change. The header contains the name of the user and "Log out". A user without a role sees an explanation and can also log out.

If a request gets the status 401, the application loads the page again. The service then opens the login, and the browser returns to the same address. If the page has [input that is not saved](web-interface-validation.md#question-before-the-user-leaves-a-page), the page does not load again, because this would delete the input. A message then tells the user to log in in a new window and to try again.

With a login, the pages have no field for the name of the user.

Covers:
- `req~ui-user~1`

Needs: impl, utest

### Wide Tables
`dsn~ui-wide-tables~2`

Status: approved

If a table is wider than the page, the user can move it. The first column stays visible, because it contains the name of the row. A shadow at the edge shows that there are more columns. A long name in the first column uses a second line before the table becomes wider than the page.

On a wide screen, a table is only as wide as its content, with a lower limit. Texts and search fields have an upper limit for their width. Thus the user finds the value next to its name.

All tables with links use the same component, thus this applies to all pages.

Covers:
- `req~ui-pages~1`

Needs: impl, utest

### Pages of a List
`dsn~ui-paging~1`

Status: approved

All lists with more than one page have the same line below the table. It shows the position, for example "51 to 100 of 107 objects", and the buttons "Previous" and "Next". If all rows are on one page, there is no such line.

Covers:
- `req~ui-pages~1`

Needs: impl, utest

### Bar with the Selected Data
`dsn~ui-context-bar~6`

Status: approved

The bar above each page contains the dataset and the version. For master data, it also contains the [date of the grid](#date-of-the-grid-in-master-data). On a page with data of a [context](contexts.md), it also contains the authorities and the scenario time. The list of the pages tells which pages these are.

The bar has one line. If the values do not fit, it uses more lines. No field covers a different one. The names of the fields are visible with the pointer or the focus, and a screen reader always tells them.

- The type of the data is always next to the dataset. The mark of a study is filled. Thus a user sees that a [study](studies.md) is not the official data. Next to it, a quiet link opens the master data of the study, if the user can see this dataset. The way back is the page "Studies".
- If the version is not the branch main, its field has a colored line. The name tells the version, also without the color.
- Only the names of the dataset and of the version get shorter, and only if they do not fit. They use the free space of the bar. With the pointer or the focus, the complete name is visible. The type of the data, the mark of the changes, the authorities and the time are always complete.
- The button "?" opens the help.

- Without a selected authority, all authorities apply. The list stays open while the user selects more than one.
- The bar always shows a real [scenario time](#scenario-time-of-a-page), and tells if [authorities have no data](#authorities-without-data-at-a-time) at this time.
- The page "Context" can also limit the data to a start or to an exchanged version. The bar then shows this limit on all pages, and a button ends it.

The page "Import and export" has the same selection in the form for the export, because the import does not use it. The form for an object shows no selection, because the object already decides it.

Covers:
- `req~ui-context-bar~1`

Needs: impl, utest

### Date of the Grid in Master Data
`dsn~ui-later-date~3`

Status: approved

For the branch main of master data, the bar shows "Today". A list offers the later target dates of the open projects, with their titles, and a field for a different later date. The day of the user decides what "Today" is. A project whose date is over is still a part of each later date. Thus the list then offers the next day, with the words "1 project is late". Without an open project, each date has the same grid, and the bar shows only the quiet text "Today".

- **Grid:** the page gets the [future grid](projects.md#calculation-of-the-future-grid) with all open projects one time, and then reads its temporary branch as each other version. The service supplies the same branch again while no project changes.
- **Address:** it contains `date`, and `agreed=1` if the user wants only agreed projects. It does not contain the temporary branch, because this branch disappears. Thus a link stays valid, and it shows the grid with the data of its opening.
- **Pages:** only pages that read data keep the date. The list of the pages tells which ones these are. All other pages show the data of today. Some of these pages read the grid, for example for an export. Then the bar tells in words that this is not the grid of the date. The address keeps the date, and the next page that can show it uses it again. The page "Studies" uses the date as its proposal.
- **Sign:** each page shows one line with the words "Future grid", the number of the projects, the number of the planned ones and "Read only". If a project is not in the grid, the line tells this and the reason: a conflict, or a necessary project that is absent. After a click, the line shows the projects with their dates, and where the user can edit: in the project. A link makes a [study of this grid](#pages-that-need-a-study).
- **Problem:** if the grid does not load, the page shows the reason and a link to the grid of today. During the calculation, the page shows no old data.
- **Change:** the service sends no message about a future grid, because a change of a project makes a different branch. Thus the page asks for the grid again when the user opens a different page or comes back to the window. It then repeats this after a fixed time ([`nmm.ui.grid-check-seconds`](operation.md#limits-of-the-pages)). If the grid is different, the usual notice appears, or the automatic reload operates. For an unchanged grid, the answer needs approximately 20 ms.
- **No change by the user:** no page offers an edit or an [undo](web-interface-history.md#undo-of-a-saved-commit) for this grid.

A study has no such date. The page then ignores the parameter.

Covers:
- `req~ui-later-date~1`

Needs: impl, utest

### Scenario Time of a Page
`dsn~ui-scenario-time~2`

Status: approved

If the address contains a scenario time, this time applies. If not, the page selects one from the times of the selected authorities. The first of these rules that gives a time applies:

1. The time of now: the time whose period contains the present moment.
2. The time that this user looked at last in this dataset. The browser remembers it.
3. The first time.

The period of a time comes from the member `applies` of the [models](contexts.md#interface-for-contexts), thus from the [time slots](studies.md#time-slots) of the service. If its data [applies exactly to its time](studies.md#choices-for-the-profiles), a time is only valid for exactly this time. For the rule 1, it stands for its hour. If more than one period contains the present moment, the shortest one applies. Of equal periods, the last time that is not after now applies, and otherwise the first one. Data for all times has no time of now.

All data at the time of now must also apply at the present moment. If not, this time is not the time of now. For example, a daily EQ belongs to 00:00. Without the SSH of the present hour, "Now" would show the switches of midnight.

The list offers the time of now first, as "Now (HH:MM)". If its period is a day or longer, or if it is on a different day, the text also contains the date. All other times have their date. Data with a period only gives a time if there is no other data, as in the [service](contexts.md#resolution-of-a-context).

**Address:** the page puts the real time and the dataset into the address. This makes no new step for the button "Back". Thus a link shows the same time tomorrow. An address without a time stays valid. This applies to each page with data of one time. Some of them have no time in the bar, for example "Start" and "Models".

**Next period:** if the page shows the time of now and the next period starts, the page does not change. A short notice offers the new time. The two times in it have their date if one of them is on a different day.

**One function:** `contextParameters` makes the parameters of a context for all pages, exports, queries and messages about changes. It needs the data of the page and always adds the time. Thus a page cannot forget it. The default of the HTTP interface applies only to other programs.

Covers:
- `req~ui-scenario-time~1`

Needs: impl, utest

### Authorities without Data at a Time
`dsn~ui-absent-authorities~3`

Status: approved

An authority has data at a time if the member `applies` of one of its models contains this time. This is the rule of the [service](studies.md#time-slots).

- The bar adds the number, for example "All authorities (1 of 2 with data)". If all authorities have data, it adds nothing.
- An empty list or an empty search names the authorities without data. For each one, a link leads to its nearest time.
- If no selected authority has data, the page shows only these names and links, and sends no request.
- The service rejects a request with an authority without data. Thus the requests contain only the other selected authorities.
- An export of a period contains each selected authority with data at one of its times. The page names the others.
- A comparison names the authorities without data for each of the two states. Without this, their data looks like new or missing equipment.
- A validation of an edit also examines the branch before the edit. This second request contains only the authorities with data in the branch. If there are none, the page does not send it.

Covers:
- `req~ui-absent-authorities~1`

Needs: impl, utest

### Permissions Page
`dsn~ui-permissions~8`

Status: approved

Each user sees the own roles and permissions, with the dataset and the permission to approve own changes. A user with the right "Grant" also sees all permissions and the history.

Each change sends the complete list with the version that the user read. If a different administrator made a change before, the page shows the newest version and keeps the input.

For a [workflow](workflows.md#rights-of-a-run), the form asks for its short name and does not offer the approval of own changes. The history also names new and ended [approvals](workflows.md#approval-of-definitions) of definitions. "Restore" does not change them.

"Change" in a row puts the entry into the form. An empty field in the form is a star in the entry. A problem is visible only after the user changed the form.

If an [archive of deliveries](delivery-archive.md#permissions-of-an-archive) exists, the form also offers it in place of a dataset, with a list of the names. The tables show "archive NAME" for such an entry.

The form warns about an unknown name, because a wrong letter gives an entry without an effect. The datasets are complete. The authorities and the profiles come from the open dataset. An unknown name is permitted, because the data can come later.

For an entry with all profiles, the table and the form tell that it permits only the reading of [internal profiles](login.md#internal-profiles). If no entry permits the change of an internal profile, the page shows a warning.

"Delete" needs a confirmation. The history shows the differences between two versions. "Restore" sends the entries of an old version as a new version, after the page showed the differences.

The section "Right for the rules" has a checkbox for each role that can get the [right "Rules"](login.md#right-for-the-rules). The checkbox of the model administrator is always on. A text warns if the user selects the role model user, because a [login server can give this role to each new user](login.md). "Save the roles" sends them with the present entries. If a different administrator changed the permissions, the page keeps only the roles that the user changed, and does not undo the other change. A form for an entry stays open while the user saves the roles. The history names the roles that got or lost the right, and "Restore" also restores them.

An administrator cannot lose the right "Grant" on this page. The right comes from the [role](login.md) in the login server, and not from an entry.

Covers:
- `req~ui-permissions~5`

Needs: impl, utest

### Reload after a Change
`dsn~ui-refresh~4`

Status: approved

A page subscribes to the [messages about changes](contexts.md#messages-about-changes) of its data:

| Page | Messages |
|---|---|
| Models, history | All working data of the branch |
| Types, objects, tables, grid structure, context, diagrams, map | The selected context |

A tag, a commit and a temporary branch have no messages. The pages for the exchange, datasets, rules, validation, reviews and changes also have none, because the user enters data there.

The page sends the commit of the data that it shows. Thus it also learns about a change between the reading and the subscription.

After a change, a notice names the profiles. It has the buttons "Reload", "Always reload this view automatically" and "Not now". The last button closes the notice until the next change.

The [settings](#settings-page) contain the choice for each type of page. If the automatic reload is on, the page reloads without a notice. The bar then shows the words "Automatic reload", with a link to the settings. With the pointer or the focus, it also shows the time of the last reload. There are 5 seconds or more between two automatic reloads, and a reload waits until the page is complete.

The choice is a [setting](settings.md#settings-in-the-service) of the user, for each type of page. It applies to all datasets.

During a reload, the old content stays until the new content is ready. A drawing keeps its visible area.

A browser permits only a small number of connections to one service. Thus a hidden page closes its subscription. When it becomes visible, it gets all changes that it missed.

The browser connects again after an interruption. After an answer with an error status, the page tries again after 30 seconds. If an interruption continues for 10 seconds, the bar tells the user.

Covers:
- `req~ui-refresh~2`

Needs: impl, utest

### Settings Page
`dsn~ui-settings~3`

Status: approved

The page "Settings" shows each setting of the user. The mark "Changed" tells that it is different from the default. With one button, the default applies again. A model administrator also sees the defaults for all users.

Some controls on the other pages change the same settings. These are the button for the automatic reload, the selection of the columns, and the groups of the [menu](#entries-of-the-menu). If an administrator does not permit a change, the controls are not active, and the page tells the reason.

The application reads the settings one time, before it shows the first page. It shows a change immediately and then sends it. If this fails, it shows the error and the value of the service.

Without a login, the browser puts its own values over the defaults of the service.

Covers:
- `req~user-settings~1`
- `req~default-settings~1`

Needs: impl, utest

### Menu, Help and Search
`dsn~ui-pages~1`

Status: approved

The file `src/ui/lib/views.js` is the only list of the pages. It contains the name, the help and the chapter of the book for each page. The menu has the groups "Work", "Check" and "Manage". The page with the [unsaved changes](web-interface-editing.md#link-to-the-unsaved-changes) is in the header and not in the menu.

The search in the header operates on all pages. The key `/` moves the cursor to it. On a small screen, a button opens the menu.

The page "Data" contains the [types](web-interface-data.md#list-of-the-types) and the [grid structure](web-interface-data.md#grid-structure).

Covers:
- `req~ui-pages~1`

Needs: impl, utest

### Names of the Versions
`dsn~ui-version-names~2`

Status: approved

The selection of the version, the comparison, the studies and the list of the branches show these names. The technical name is in parentheses.

| Version | Name |
|---|---|
| Branch `main` | "Official data", "Study data" or "Current data", as the [type of the data](studies.md) tells |
| Branch of an open project | "Project" and the title of the project |
| Branch with an open change set | "Changes" and the title of the change set |
| Other branch | "Branch" and its name |
| Tag, commit or time | "Marked state", "State of one change" or "State of" |

The page does not wait for the titles. If the service cannot supply them, the page shows the names of the branches.

Covers:
- `req~ui-version-names~1`

Needs: impl, utest

### Selection of the First Dataset
`dsn~ui-first-dataset~1`

Status: approved

The browser keeps the name of the last dataset that is not a study. If the address contains no dataset, the page opens this one. If the user cannot open it, the first dataset with official data applies, and then the first one with test data. A study opens only if there is no other dataset.

To know the type of the data, the page reads the session for each dataset. It does this only if it does not know the last dataset.

Covers:
- `req~ui-first-dataset~1`

Needs: impl, utest

### Messages about Problems
`dsn~ui-problems~2`

Status: approved

The title of a message names the content that did not load, or the action that was not successful. The text below it is the reason from the service.

The button "Try again" does the same again. It is visible after an interruption, after an error of the service, and after an error in the page. If the service rejects a request with a status from 400 to 499, a second try usually cannot help. Then there is no button. The exceptions are the statuses 408 and 429.

Parts of a page share data, for example the classes and the descriptions of the schemas. The page keeps an answer, but not a failure. Thus "Try again" asks the service again. Without the descriptions, a page stays usable, and it asks for them again if the user opens a different page or the data loads again. A file with units is different: if the units do not load, the page saves no file and tells it.

If a main button is not active, a text next to it tells what is absent.

Covers:
- `req~ui-problems~1`

Needs: impl, utest

### Entries of the Menu
`dsn~ui-menu~8`

Status: approved

The [list of the pages](#menu-help-and-search) contains the rights for which a page is useful:

| Page | Rights |
|---|---|
| Calculations | Edit |
| Datasets | Edit or Configure |
| Rules | Edit, Configure or Rules |

The list also tells if only one type of dataset has a use for a page:

| Page | Type |
|---|---|
| Projects | Master data |
| Results | Study |
| Compare: studies | Study |

Without a dataset, the menu shows the pages of the two types. "Calculations" stays in the menu of master data, because its page shows the [way to a study](#pages-that-need-a-study).

The page "Time series" is visible only if the dataset contains the [profile for the mapping](web-interface-series.md). The page "Deliveries" has its [own rule](web-interface-deliveries.md#page-of-the-archives). All other pages are visible for each user. If a user opens a page with its address, the menu also shows its entry. The page "Permissions" is visible for each user, because it contains the own permissions.

**Closed group:** the group "Manage" shows only its title until the user opens it, because most users seldom need its pages. The web interface remembers this choice as a [setting](settings.md#settings-in-the-service). If the user opens the group before the settings load, the choice stays, and the page saves it after the load. On a page of this group, the group is always open. If the user closes it there, this applies only until the user goes to a different group.

Some entries have more than one page. Links above the content connect these pages. If only one page remains, there are no links:

| Entry | Pages |
|---|---|
| Data | All types, grid structure |
| Calculations | Calculation, your calculations |
| Compare | Versions and times, studies |
| Deliveries | Week, imports, archives |

Covers:
- `req~ui-menu~2`
- `req~ui-user~1`

Needs: impl, utest

### Pages that Need a Study
`dsn~ui-needs-study~1`

Status: approved

A power flow is for one time, and master data has no times. Thus in master data, the pages "Calculations" and "Results" show only the sentence "A power flow needs a study." Below it are a button for a new study and a link to the studies. The pages have no form, no table and no selection of authorities or times. The button is absent without the right "Edit".

The part "Your calculations" stays, because it lists the calculations of all datasets.

The list of the pages contains the sentence. Thus the page does not load, and it sends no requests.

Each link to a new study opens the page "Studies" with the [open dialogue](web-interface-editing.md#studies-page). The address contains `mode=new`, and the version or the date for the proposal. The page deletes `mode` from the address after it opened the dialogue. Thus a new load of the page does not open the dialogue again. In a study, or without the right, the dialogue stays closed.

Covers:
- `req~ui-menu~2`
- `req~ui-studies~2`

Needs: impl, utest
