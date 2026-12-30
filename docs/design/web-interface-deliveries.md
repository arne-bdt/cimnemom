# Design: Pages for Deliveries

The requirements are in [web-interface-deliveries.md](../requirements/web-interface-deliveries.md). The general design is in [web-interface.md](web-interface.md). The pages use only the [HTTP interface of the archives](delivery-archive.md#http-interface-of-the-archives).

The pages use three simple words. A **delivery** is one [set](delivery-archive.md#sets-of-an-import): all files of one authority for one time in one import. An **import** is everything that one user or program sent together. An **archive** keeps the imports. The help of the page "Deliveries" explains these words.

The archive is not a dataset. Thus the selected dataset does not change these pages. The address contains the archive, the first day, the period, the step, the authority and the time.

### Page with the Week
`dsn~ui-deliveries~1`

Status: approved

Each row is an authority, and each day has a small cell for each step. The page uses the characters of the [overview](delivery-archive.md#overview-of-a-period):

| Character | Text on the page |
|---|---|
| `C` | complete |
| `O` | older delivery |
| `P` | only a part of the time |
| `I` | incomplete |
| `X` | conflict |
| `-` | missing, or nothing |
| `V` in `marks` | with a file that also exists with different content |
| `T` in `marks` | with a file of a different time |
| `S` in `marks` | with a file for an older version |
| `L` in `marks` | for an assumed period |

Each mark has its own sign and a line at the bottom of the cell. The sign of a mark replaces the sign of the state, because the color also shows the state.

The page divides the character `-`, because a week usually contains hours in the future. A cell is "missing" if the authority has deliveries before and after it in this period. It is also "missing" if more than half of the authorities have a delivery for this time. All other cells are "nothing". A line at the top of a cell shows more than one delivery.

**Period.** It has 1, 3 or 7 days, and a cell has 60, 30, 15 or 5 minutes. A combination with more cells than `nmm.archive.max-times` is not active. Without a day in the address, the page selects the days that contain data. It reads the days around today, and takes the period with today that has the most days with a delivery. If there is no data near today, the period ends with the newest complete import.

**Time zone.** A day is a day in the time zone of the browser. The page finds its first minute, because the clocks can change at midnight. Thus a day can have 23 or 25 hours.

**Names.** The rows omit the start and the end that the names of all authorities have together. The complete name is visible at the pointer, in the table and on the page of the hour.

**Drawing.** The cells are simple elements without own functions, and one function finds the cell of a click. Thus 35 authorities with 168 hours stay quick. The drawing is one stop for the Tab key. The arrow keys move the cursor, Ctrl with an arrow key moves it by one day, and Enter opens the hour. A screen reader gets the text of the present cell. A table below the drawing has the same information, with equal cells together. The page makes this table only after the user opened it.

**Data that is not in the week.** A message above the drawing counts the open imports, the failed imports, and the imports with rejected files. An import belongs to a period through the times of its files. Without such a time, its start decides. A second message links to the [newer imports with unknown files](delivery-archive.md#newer-imports-with-unknown-files), also from before this period. The page reads only the newest 100 imports for this, and it tells if they are not sufficient.

Covers:
- `req~ui-deliveries~1`

Needs: impl, utest

### Page of One Hour
`dsn~ui-delivery~1`

Status: approved

The page shows the deliveries of an authority for one step of the week, with the newest first. The delivery that applies and the newest one are open. The page tells the reason with the members `isApplied`, `isOlder` and `status` of the [set](delivery-archive.md#lists-of-imports-and-sets).

The service tells what applies at the start of the requested period. Many times are in the middle of an hour. Then the page asks a second time, with the start of the first delivery that is as long as the step. This is the same rule as in the [overview](delivery-archive.md#overview-of-a-period). Deliveries with different periods are in different sections. If a part of a delivery is only an [assumption](delivery-archive.md#marks-for-assumptions), this part does not count for its length.

Each delivery names its marks, with the reason and the files, and the newer imports with unknown files.

The table with the files has a link to each original file. A file that is only there because a different file names it has a mark. A file that arrived after its scenario time also has one.

Covers:
- `req~ui-delivery~1`

Needs: impl, utest

### Pages of the Imports
`dsn~ui-imports~1`

Status: approved

The page "Imports" lists 100 imports, and a button reads older ones. The filter "With rejected files" includes the results `CONFLICT`, `UNREADABLE` and `DAMAGED`. The member `IGNORED` is not a problem, because an archive can also contain other files.

The page of one import first shows only the files with a message, if there are any. The button for the deletion is visible if the member `canDelete` is true. The question before the deletion tells how many deliveries disappear, and that the next complete one applies.

Covers:
- `req~ui-imports~1`

Needs: impl, utest

### Upload of an Import
`dsn~ui-uploads~1`

Status: approved

All files of one selection are one import. The page starts an import, sends the files, and ends it with the number of files. It sends as many files at the same time as `nmm.archive.max-uploads` permits. If the user goes to a different page of the web interface, the upload continues. The browser asks before it closes the window.

If a file does not arrive, the page does not end the import. After a [problem that can disappear](web-interface.md#messages-about-problems), the user can send the absent files again. The user can also end the import without them. Without a decision, the service closes the import after `nmm.archive.run-timeout`.

The result shows the number of deliveries with each status, each rejected file with its message, and the files of a different time. The upload is visible if the member `canSend` of the archive is true.

Covers:
- `req~ui-uploads~1`

Needs: impl, utest

### Page of the Archives
`dsn~ui-archives~1`

Status: approved

A user with the right "Configure" sees this page. The form has the name, the profiles of a complete delivery, and the longest period in minutes. The question before the deletion tells that the archive must be empty.

With a login, a user with the right "Grant" also sees the entries of the [permissions](delivery-archive.md#permissions-of-an-archive) with a star for the dataset. They apply to each new archive.

The entry "Deliveries" is in the menu if the user can see an archive, or has the right "Configure". The [page for permissions](web-interface.md#permissions-page) lets the administrator select an archive by its name.

Covers:
- `req~ui-archives~1`

Needs: impl, utest
