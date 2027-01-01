# Requirements: Pages for Deliveries

The general requirements are in [web-interface.md](web-interface.md). The [requirements of the archive](delivery-archive.md) tell which data it keeps.

### Overview of the Deliveries
`req~ui-deliveries~1`

Status: approved

For an archive, the web interface must show the state of each time for each authority. The usual view is one week with one cell for each hour. A user must be able to select a different day, a shorter period and a shorter step.

The view must show at once where data is absent, incomplete, in a conflict, from an older delivery, or uncertain. A state must have a symbol or a shape, and a text. The view must tell if imports exist that it cannot show, because they are open, failed, or contain files without a known time.

A user must be able to use the view with the keyboard and with a screen reader.

Rationale: 35 authorities deliver up to 168 hours in a week, and the imports overlap. An engineer wants to see the few hours with a problem.

Covers:
- `feat~delivery-archive~1`
- `feat~web-interface~1`

Needs: dsn

### Deliveries of One Hour
`req~ui-delivery~1`

Status: approved

For one authority and one time, the web interface must show all deliveries of the different imports. It must tell which one applies, and why the others do not. For each delivery, it must show its files with the values of their headers, the absent files, and the files of a different time. A user must be able to get each original file.

Rationale: If a delivery is not complete, the engineer must tell the sender which file is absent.

Covers:
- `feat~delivery-archive~1`
- `feat~web-interface~1`

Needs: dsn

### Imports of Deliveries
`req~ui-imports~1`

Status: approved

The web interface must list the imports of an archive with their state, author, times, and numbers of new, known and rejected files. For each import, it must show the message of each rejected file.

A user with the permission must be able to delete an import. Before the deletion, the web interface must tell its effect.

Covers:
- `feat~delivery-archive~1`
- `feat~web-interface~1`

Needs: dsn

### Upload of Deliveries
`req~ui-uploads~1`

Status: approved

A user with the permission must be able to send ZIP archives and CIMXML files to an archive as one import. The web interface must show the progress of each file and a result with each problem. If a file does not arrive, the user must be able to send it again without the others.

Rationale: The files of one import can be large. An import without a file looks complete if nobody tells the user.

Covers:
- `feat~delivery-archive~1`
- `feat~web-interface~1`

Needs: dsn

### Administration of the Archives
`req~ui-archives~1`

Status: approved

An administrator must be able to make, change and delete an archive in the web interface, and to select an archive for a permission. Before a new archive exists, the web interface must tell the administrator which users can use it immediately.

Only a user who can see or make an archive must see the pages for deliveries in the menu.

Rationale: A permission for all datasets also applies to a new archive. The files in it can be secret for some users.

Covers:
- `feat~delivery-archive~1`
- `feat~web-interface~1`

Needs: dsn
