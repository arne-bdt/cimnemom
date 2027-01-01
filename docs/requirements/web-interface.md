# Requirements: Web Interface

The terms are in the [glossary](../glossary.md). The decision is in [ADR 18](../adr/0018-use-svelte-and-carbon-for-the-web-interface.md).

More requirements of the web interface:

- [Names, Units and Profiles](web-interface-names.md)
- [Pages with Data](web-interface-data.md)
- [Pages for Changes](web-interface-editing.md)
- [Pages for Moves](web-interface-moves.md)
- [History and Undo](web-interface-history.md)
- [Pages for the Validation](web-interface-validation.md)
- [Diagrams and Map](web-interface-diagrams.md)
- [Page for Time Series](web-interface-series.md)
- [Pages for Deliveries](web-interface-deliveries.md)
- [Settings of the Users](settings.md)

### Web Interface in the Browser
`req~ui-browser~1`

Status: approved

The server must supply the web interface to a browser without the installation of other software.

Rationale: The user starts one system and opens one address.

Covers:
- `feat~web-interface~1`

Needs: dsn

### Address of a View
`req~ui-address~1`

Status: approved

The web interface must show the same selection again if a user opens the same address again.

Rationale: Users send links to each other.

Covers:
- `feat~web-interface~1`

Needs: dsn

### Way Back to a List
`req~ui-way-back~1`

Status: approved

If a user goes back to a page, the web interface must show it as the user left it. This applies to the button "Back" of the browser and to a link to the list from which the user came. The filter, the sequence, the page of the list and the position must be the same. The line that the user selected must have the focus.

The web interface must not lose input that is not saved without a question.

Rationale: A user often opens many objects of one list, one after the other. To find the line again each time costs more time than the work with the object.

Covers:
- `feat~web-interface~1`

Needs: dsn

### Local Time
`req~ui-local-time~2`

Status: approved

The web interface must show each time in the time zone of the user. Each page must show the name of this time zone one time. If a local time occurs two times, the web interface must also show its difference from UTC.

Rationale: The services use only UTC. Users plan their work in local time. In a table, the same difference in each cell makes the times difficult to read.

Covers:
- `feat~web-interface~1`

Needs: dsn

### Light and Dark Appearance
`req~ui-appearance~1`

Status: approved

The web interface must let the user select a light or a dark appearance, or the setting of the computer.

Rationale: The best appearance depends on the light in the room.

Covers:
- `feat~web-interface~1`

Needs: dsn

### Logo
`req~logo~1`

Status: approved

The web interface and the book must show the logo of the project. The browser must show an icon of the project for these pages.

Rationale: A user with many open pages finds the correct one faster.

Covers:
- `feat~web-interface~1`

Needs: dsn

### User in the Browser
`req~ui-user~1`

Status: approved

The web interface must show the name of the user and let the user log out. It must not offer a function that the roles of the user do not permit.

Covers:
- `feat~web-interface~1`
- `feat~login~1`

Needs: dsn

### Permissions in the Browser
`req~ui-permissions~5`

Status: approved

An administrator must see and change the permissions in the web interface, and see their history. This includes the roles with the [right for rules](login.md#right-for-rules). The administrator must be able to restore an old version from the history.

The web interface must ask before it deletes a permission. It must warn if a name in a permission is unknown. It must tell which permissions do not include changes of [internal profiles](login.md#internal-profiles).

Covers:
- `feat~web-interface~1`
- `feat~permissions~1`

Needs: dsn

### Changes While a Page Is Open
`req~ui-refresh~2`

Status: approved

If the data of an open view changes, the web interface must tell the user which profiles changed. The user must get these options: reload the view, always reload this view automatically, or continue with the old data.

The web interface must remember the automatic reload for each user and each view. If the automatic reload is on, the view must show this. The settings must show the choice for each view, and the user must be able to change it there.

A reload must keep the position in the view and the text that the user entered. The web interface must not reload a page on which the user edits data.

Rationale: Other users and automatic imports change the data at all times. One user wants to see each change immediately, and a different user wants to read without interruptions.

Covers:
- `feat~web-interface~1`

Needs: dsn

### Way through the Pages
`req~ui-pages~1`

Status: approved

The web interface must have a menu with groups for the different types of work. On each page, it must supply help about this page. It must let a user search for an object from each page.

All functions must be available on a small screen and with the keyboard.

Rationale: Users with different tasks use different pages. A new user must find the next step without a course.

Covers:
- `feat~web-interface~1`

Needs: dsn

### Selected Data on a Page
`req~ui-context-bar~1`

Status: approved

Each page with data of a context must show the dataset, the version, the authorities and the scenario time of this data. All pages must show them at the same place, and the user must be able to change them there.

Rationale: A value has a meaning only together with its grid, its version and its time.

Covers:
- `feat~web-interface~1`
- `feat~contexts~1`

Needs: dsn

### Later Date of Master Data
`req~ui-later-date~1`

Status: approved

On the pages that read master data, a user must be able to select a later date in the bar. The pages must then show the [grid of the future](projects.md#grid-of-the-future) at this date, with all open projects. The dates of the projects must be the offered choices, and each other later date must be possible.

Each page must tell that this is not the present grid, and name conflicts and missing projects as words. A user must not be able to edit this grid. The page must tell where to edit.

Rationale: Master data has no times, but a planner must see the grid in which a change will operate.

Covers:
- `feat~web-interface~1`
- `feat~projects~1`

Needs: dsn

### Scenario Time of a Page
`req~ui-scenario-time~1`

Status: approved

A page with data of a context must always show one specific scenario time. If the data contains the present moment, the web interface must offer its time with the name "Now". A page without a selected time must then open this time, and otherwise the time that the user looked at last. The address must contain the time. A page must not change its time without the user.

Rationale: A user always looks at one specific time. The newest time of a dataset has no meaning for this work. A link must show the same data tomorrow.

Covers:
- `feat~web-interface~1`
- `feat~contexts~1`

Needs: dsn

### Authorities without Data at a Time
`req~ui-absent-authorities~1`

Status: approved

If a selected authority has no data at the scenario time, the web interface must tell this. It must also offer a time with data of this authority.

Rationale: Without this information, a user thinks that an object or a grid does not exist.

Covers:
- `feat~web-interface~1`
- `feat~contexts~1`

Needs: dsn

### Readable Names for Versions
`req~ui-version-names~1`

Status: approved

The web interface must name each version by its purpose, for example the project of a branch. The technical name must also be visible.

Rationale: A user knows the project, but not the name of its branch. Other programs need the technical name.

Covers:
- `feat~web-interface~1`

Needs: dsn

### First Dataset
`req~ui-first-dataset~1`

Status: approved

If the address does not contain a dataset, the web interface must open the last dataset of the user, or official data. It must not open a study if the user can open other data.

Rationale: A user must not take the data of a study for the official data.

Covers:
- `feat~web-interface~1`

Needs: dsn

### Explanation of a Problem
`req~ui-problems~1`

Status: approved

If something fails, the web interface must tell what failed and why. If a second try can help, the web interface must offer it. If a main button is not active, the reason must be visible.

Rationale: A user must know the next step.

Covers:
- `feat~web-interface~1`

Needs: dsn

### Menu for a Role
`req~ui-menu~2`

Status: approved

The menu must contain only the pages that are useful for the rights of the user and for the type of the dataset. If a page has no content for master data, it must tell this and show the way to a study. The address of each page must operate for all users.

Rationale: A short menu is quicker to read. A link from a different user must open the page and show the reason if something is not permitted.

Covers:
- `feat~web-interface~1`

Needs: dsn

### Short Texts
`req~ui-short-text~1`

Status: approved

A page must show a short text for each function. The explanation that a user reads one time must be available in the help of the page or behind a sign next to the function.

A warning about these cases must always be visible as words: loss of data, missing results, conflicts and secret data.

Rationale: Long texts that never change hide the values that change.

Covers:
- `feat~web-interface~1`

Needs: dsn

### Result Before the Form
`req~ui-result-first~1`

Status: approved

A page with a result and a form must show the result first. A button that can cause damage must come after the facts that the user needs for the decision.

Rationale: The user opens the page to see what is new. A decision before the facts is a risk.

Covers:
- `feat~web-interface~1`

Needs: dsn
