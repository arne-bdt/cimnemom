# Requirements: Archive of Delivered Grid Models

The reasons and the later steps are in the [concept](../studies/delivery-archive.md). The words "import" and "set" have the meaning of "delivery run" and "delivered set" in the [glossary](../glossary.md).

### Keep the Original Files
`req~archive-original-files~1`

Status: approved

The server must keep each delivered CIMXML file without a change of one byte. A user must be able to get the file again. The files can have CGMES 2.4.15 or CGMES 3.0, and a full model or a difference model.

The server must also keep a file whose header nobody can read, and tell the problem.

Rationale: The file is the evidence of what the other authority sent.

Covers:
- `feat~delivery-archive~1`

Needs: dsn

### Imports without an Effect on Datasets
`req~archive-import~1`

Status: approved

A client must be able to send an import as one or more ZIP archives or CIMXML files. An import into an archive must change no dataset. Its size must not depend on the memory of the server.

An import that stops before its end must never look complete. Two servers can receive the same import at the same time. The result must be the same as with one server.

Covers:
- `feat~delivery-archive~1`

Needs: dsn

### Sets of Models
`req~archive-sets~1`

Status: approved

The server must combine the models of one import, one authority and one time to a set, together with the models that their headers name. These models can come from an earlier import. Each set must tell if it is complete, or what is missing, or which conflict it has.

An import can contain one time, some hours or a week. Each profile can have its own time step.

If the header of a model names a model of a different profile, for example a TP its SSH, the two models belong together. A set must not combine it with a model of a different time.

If a set rests on an assumption, each answer about the set must show it. Examples are a model of a different time and a period that no header tells. If a time is absent between other times, it must be visible. If a file for a time arrived but nobody can read it, no other file must take its place.

One incorrect file, or the files of one authority, must never prevent the sets of the others.

Covers:
- `feat~delivery-archive~1`

Needs: dsn

### Newest Complete Set
`req~archive-newest-set~1`

Status: approved

Imports overlap. For each authority and time, the server must tell which set is the newest complete one. The creation time in the headers must decide, and not the time of arrival. If a newer set is not usable, the older one must apply, and the answer must show this. This also applies if the newer import only has an unreadable file for this time.

If the server does not know the authority or the time of a newer file, the answers must name its import. If a file arrives again with different content, the answers must show the sets that use the old content.

The server must not combine models of different imports for the same time automatically, if no header tells it.

Covers:
- `feat~delivery-archive~1`

Needs: dsn

### Contents of an Archive
`req~archive-contents-list~1`

Status: approved

A user must be able to see the imports with their files, and the sets of a period. One small answer must show the states of all authorities and hours of a week.

Covers:
- `feat~delivery-archive~1`

Needs: dsn

### Delete an Import
`req~archive-deletion~1`

Status: approved

A user with the necessary permission must be able to delete an import. The server must keep the files that other imports need. After the deletion, the older set must apply again.

Covers:
- `feat~delivery-archive~1`

Needs: dsn

### Permissions for an Archive
`req~archive-permissions~1`

Status: approved

An administrator must be able to give permissions for one archive, one authority and one profile. No answer must contain data that the user cannot read, or tell how much of it exists. The author of an import can add files to it and end it. A different user must need the permission to write all data of the archive for this.

Covers:
- `feat~delivery-archive~1`

Needs: dsn
