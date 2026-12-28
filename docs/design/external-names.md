# Design: Names in Other Systems

The requirements are in [external-names.md](../requirements/external-names.md).

### Graphs with External Names
`dsn~external-names~1`

Status: approved

Each list is one graph with the name `cgmes:names:SYSTEM:AUTHORITY`, for example `cgmes:names:GIS:example.org_north`. The authority has the [same short form](model-exchange.md#names-of-graphs) as in the names of the working data. Each external name is one statement:

```turtle
<urn:uuid:7b87dfc6-4aa5-474d-939c-f6769c447758> dcterms:identifier "4711" .
```

The statement does not use a class of CIM, thus it stays correct with each version of the schemas. A list is a part of the dataset. It has a history, it can be different in a branch, and a scenario contains a copy. A list belongs to no scenario time. Each context shows all lists that the user can read, and an export of models does not contain them.

The table is a CSV file in UTF-8 with the columns `Identifier` and `External name`. The separator can be a comma, a semicolon or a tab. Other columns and lines without an external name have no effect. Thus a user can export a table of objects, add one column, and load it. An identifier can be a UUID with or without its prefix, or an IRI. An external name has 500 characters at most. A spreadsheet can execute some texts as a formula. In the file, such a text gets an apostrophe, and the server ignores it when it reads the file. A number with a minus sign stays the same.

Covers:
- `req~external-names~1`
- `req~external-names-exchange~1`

Needs: impl, utest

### HTTP Interface for External Names
`dsn~external-names-interface~2`

Status: approved

| Request | Result |
|---|---|
| `GET /{dataset}/names/{system}?mas=AUTHORITY` | The list as a CSV file |
| `PUT /{dataset}/names/{system}?mas=AUTHORITY` | One commit that replaces the complete list. If nothing changed, there is no commit |
| `DELETE /{dataset}/names/{system}?mas=AUTHORITY` | One commit without the list |

The [parameters for the version](versions.md) apply. If the working data with the same short name belongs to a different authority, the answer is an error. Otherwise, one authority could replace the list of the other one.

A list always replaces the complete old list, because the other system then sends its state and not its changes. The commit contains only the differences. For all other questions, a client uses SPARQL.

For a [permission](login.md), the name of the system has the position of the profile. An entry with a star for the profile includes all systems. If a system has the same name as a profile, the entries of this profile also apply to it.

Covers:
- `req~external-names-exchange~1`
- `req~external-names-permissions~1`

Needs: impl, utest

### External Names on the Pages
`dsn~ui-external-names~2`

Status: approved

The search sends a second query for the external names, with the same rules for wildcards. Objects that it finds are first in the list, and a column shows the system and the name. The query returns only objects of the selected context.

The page of an object shows each external name with its system. The page "Import and export" shows all lists with their numbers. For each list, one number tells how many names have no object in the selected data. Another number tells how many names have more than one object. The store counts them, thus the numbers are correct for a list of each size. Below the lists, the page shows the first 100 names of each group. A name with more than one object can be correct, for example for a line with many segments. Thus the page shows it, but does not call it an error.

Covers:
- `req~ui-external-names~1`

Needs: impl, utest
