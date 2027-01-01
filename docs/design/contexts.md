# Design: Contexts

The requirements are in [contexts.md](../requirements/contexts.md). The decision is in [ADR 13](../adr/0013-separate-working-data-from-exchanged-models.md).
The code is in the module `nmm`. The names of the graphs are in [model-exchange.md](model-exchange.md#names-of-graphs).

### Working Data
`dsn~working-data~3`

Status: approved

A graph such as `cgmes:model-info:EQ:belgovia.bo_CGMES:20220616T233000Z` contains the information about the working data. Its subject is the name of the graph with the objects. It has these properties, with the namespace `https://arne-bdt.github.io/cimnemom/vocabulary#`:

| Property | Meaning |
|---|---|
| `revision` | The commit that contains this content for the first time |
| `uses` | Other working data and its commit, in the form `<graph#commit>` |
| `usesIndirectly` | An [exact commit](#exact-dependencies) below the used data |
| `needsModel` | A model that this data needs and that the server does not know |
| `importedModel`, `importedVersion` | The last imported model and its version |
| `exchangedInSource` | Only in a study: the [last exchanged model of the source](studies.md#versions-that-only-the-source-has), if it is not the last imported model |

It also contains the properties of the header that stay the same for each exchange, for example the authority, the profile and the description. After an import, it contains the received header until the data changes.

Only the service changes the last three properties of the table. A change by a user is an error with the code `invalid`, because these properties decide about the next imports and exports. Two cases are possible:

- A deletion of the complete data.
- A change that brings back an exchanged model of the same data with its version. Examples are the undo of this deletion and a merge in the client.

A commit never changes. Thus the NMM service keeps the information of the last used commits [in memory](../server-settings.md#caches-of-the-nmm-service).

Covers:
- `req~working-data~1`
- `req~links~1`

Needs: impl, utest

### Update of the Revision
`dsn~revision-update~3`

Status: approved

If a change has an effect on working data or on its information, the NMM service sets the new commit as the revision. The links of this data then refer to the newest commits of the used data. The links of other data stay. Thus the server knows for which content that data was made.

A link to a boundary or to common data also stays, because [the scenario time selects the version](#versions-of-boundaries-and-common-data) and not the link. Thus the server can still find [missing objects](#missing-objects-of-a-boundary) after an edit.

New data needs information with the class `md:FullModel` or `dcat:Dataset`. If a client deletes all objects, the information also disappears. A change that makes the information unreadable is an error, for example an incorrect time.

Covers:
- `req~links~1`
- `req~model-identity~1`

Needs: impl, utest

### Exact Dependencies
`dsn~exact-dependencies~2`

Status: approved

An export can give a new model to data that did not change, because the used data changed. An example is an SSH after a change of its EQ. The SSH keeps its commit, and its link refers to the old EQ. Only the header of the exported SSH refers to the new EQ.

If the server imports a model that uses this exported SSH, it also records the commit of the new EQ as `usesIndirectly`. The commits in a header of an exported model apply in the same way if a client selects this model.

If a client changes data, the server records the newest commit of each indirect dependency whose link is older. The client saw the newest versions.

A link from usual data to an [internal profile](login.md#internal-profiles) does not count. Thus a change of internal data does not make a result old.

An exact commit is more important than the links below it. If more than one level gives an exact commit, the highest level applies.

Covers:
- `req~links~1`
- `req~context-dependencies~1`
- `req~context-exchanged~1`

Needs: impl, utest

### Merge of the Information
`dsn~info-merge~2`

Status: approved

This applies to branches without a project. For a project, the [transfer](master-data.md#projects-in-master-data) applies.

The store merges the objects, and the NMM service merges the information. The service reads only the information that the two sides changed. It ignores the revision, the commits in the links and the imported model. There is a conflict in these cases:

- The two sides changed the same property in different ways.
- The two sides changed the data, and the forms of their headers are different.
- One side deleted the data, and the other side changed it.

If only the other side changed the data, it keeps its revision. Otherwise, the merge is the new revision.

Covers:
- `req~merge~1`
- `req~merge-conflict~2`

Needs: impl, utest

### Parameters of a Context
`dsn~context-parameters~1`

Status: approved

| Parameter | Meaning |
|---|---|
| `mas` | An authority. A client can repeat it. Without it, the context contains all authorities. |
| `scenarioTime` | The scenario time. Without an offset, it is in UTC. |
| `start` | The profile whose newest data is the start, for example `SV` |
| `version` | The version of the exchanged models |
| `model` | The identifier of an exchanged model. A client can repeat it. |

The [version parameters](versions.md#version-parameters) select the commit, for example `asOf` for an earlier time. A request can contain only one of `start`, `version` and `model`. The parameter `model` selects the context alone, without `mas` and `scenarioTime`. If the data has more than one scenario time, the parameter `scenarioTime` is mandatory. The error contains the last ten times.

Covers:
- `req~context~1`
- `req~context-as-of~1`

Needs: impl, utest

### Resolution of a Context
`dsn~context-resolution~5`

Status: approved

The [time slots](studies.md#time-slots) tell at which times data is valid.

Without a start, the service takes the newest inputs. It follows their links and takes the newest content of the linked data. The authority and the time do not limit linked data. For boundaries and common data, a [different rule](#versions-of-boundaries-and-common-data) selects the version. Then it adds each result whose direct and indirect links agree with the selected commits. This also applies to a result that an input uses.

A link can replace an input at the scenario time with data for a different time. The dependencies of the replaced input are then not in the context. If a client deleted linked data, the data is missing. If this branch never contained it, the service uses the commit in the link.

With `start`, the service takes the newest data of this profile. Each link to a grid then selects its exact commit. With `version` or `model`, the [register](model-exchange.md#register-of-the-exchanged-models) gives the commits, and each link to a grid also selects its exact commit.

If an authority has only results and they do not agree with the newest data, the service returns an error. If the selected data needs two versions of the same other data, it also returns an error.

If a model arrives after the data that needs it, the register connects them. A new commit is not necessary.

The setting `nmm.result-profiles` contains the profiles of the results. The default is TP and SV. All other profiles are inputs. A TP can also be an input, see the [role of a topology](#role-of-a-topology).

An input topology without a time applies to all times. In CGMES 3.0, it names the SSH for which somebody made it. Such a link cannot select or replace data for a different time. This applies to all grid data with a time, and to its [substitutes](studies.md#values-from-the-master-data). The service uses the link as follows:

- It follows the links of this data to the equipment. In CGMES 3.0, this is the only path from TP to EQ.
- If nothing else in the context supplies this data, the scenario time selects it. Thus the context of an authority that has only a TP is complete. For a start with exact versions, the link itself selects it.
- A result agrees with the context only if its data for the time agrees. If the result does not name this data, the link of the topology tells it.

Covers:
- `req~context~1`
- `req~context-dependencies~1`
- `req~newest-inputs~1`
- `req~context-start~1`
- `req~context-exchanged~1`
- `req~context-as-of~1`

Needs: impl, utest

### Versions of Boundaries and Common Data
`dsn~shared-versions~1`

Status: approved

A link to a boundary or to common data tells that this data is necessary. It does not select the version. The context contains the newest content of the version that is valid at the scenario time, also with `start` and `version`. This is the version with the last start before or at the scenario time. The first version also applies before its start. After the end of the period of this version, no version is valid until the next one starts. An earlier version never applies again.

- **A different version in the header:** this is a note in the [report](#report). The version is not missing, no data is `outdated` because of it, and a gate can pass.
- **No valid version:** the boundary is missing, as each other model. This also applies to a gap between two versions.
- **Results:** a link to a different version of a boundary does not cause the service to leave out a result.
- **Explicit models:** with `model`, a boundary that the client selects has priority. If all selected models name the same known version, the context contains this version, also after its end. For an exported model, the version in the header of the export counts. If they name different ones, the scenario time decides.

A header can also name a model that the server does not know. Nobody can then read its purpose. The service uses the valid boundaries and the valid common data in its place in these cases:

- The header of a known boundary or of known common data names the unknown model as superseded.
- A boundary needs the unknown model.
- Grid data with a profile in the setting [`nmm.boundary-users`](../server-settings.md#nmm-service) needs the unknown model. In addition, there must be a valid boundary that this data does not name. Common data alone is not sufficient. Headers of these profiles usually name only boundaries and common data.

In all other cases, the unknown model is missing. For example, this applies to an unknown EQ of an SSH.

[Common data for some grids](#common-data-for-some-grids) keeps its own rule. Its links to grids are exact.

Covers:
- `req~shared-versions~1`

Needs: impl, utest

### Missing Objects of a Boundary
`dsn~missing-shared-objects~2`

Status: approved

The service examines a context if the links of its data name a different version than the context contains. These links stay after an edit and after an export. Thus an object stays in the report until the data does not use it, or until the boundary contains it.

- **The server knows the named version:** the service finds the objects of this version that the context does not contain. Such an object is missing if data of the context has a link to it or a statement about it. This applies to all data of the context, also if its own header does not name the boundary. An example is a TP that reaches the boundary only through SSH and EQ.
- **The server does not have the content of the named version:** the service examines the data with this link, and all data above it. Each link to an object that the context does not contain counts. A statement about such an object counts only if the valid boundaries contain objects of the same class. The schemas tell which properties are links.

An object counts as present if a boundary, common data or grid data with the same profile as the named version creates it. For an unknown version, the profiles of the examined data and of the data that it uses apply. A profile does not create an object if its schema has the stereotype `Description` for the class. For example, TP only describes connectivity nodes.

If the user cannot read all data, the service does not examine unknown versions, because the hidden data can contain the objects.

A [study](studies.md) does not contain the earlier commits of its source. If a boundary got a new content after the header of its user, the study examines this user as for an unknown version.

The service examines the objects only for the report and for a [quality gate](validation.md#quality-gates), and not for each query. The answers stay in memory, because a version never changes. New schemas give new answers. The settings [`nmm.missing-objects`](../server-settings.md#nmm-service) and [`nmm.cache.missing-objects`](../server-settings.md#caches-of-the-nmm-service) limit the answer and the memory.

Covers:
- `req~shared-versions~1`

Needs: impl, utest

### Role of a Topology
`dsn~topology-role~1`

Status: approved

In a grid with connectivity nodes, a program calculates the topology (TP). In a grid without them, TP is an input. The reasons are in [ADR 29](../adr/0029-find-the-role-of-the-topology-in-the-data.md).

A topology is an input if it connects at least one terminal that has no connection in the inputs that the topology uses. The service finds these inputs through the links, also through other inputs. It uses their newest content. Without them, the topology is a result. One topology can belong to more than one authority.

| Setting | Value for CGMES | Meaning |
|---|---|---|
| `nmm.input-if.TP.property` | `Terminal.TopologicalNode` | The property in the topology |
| `nmm.input-if.TP.replaces` | `Terminal.ConnectivityNode` | The property that the equipment does not contain |
| `nmm.input-if.TP.of` | `Terminal.ConductingEquipment` | A property of each terminal in the equipment |

The names are without a namespace. The service takes the namespace from the schema of the equipment. Without these settings for a profile, all its data is a result.

1. The service first asks for terminals without a connection in the equipment. In a grid with connectivity nodes, there are none. Then the service does not read the topology.
2. Only for the other grids, it asks if the topology connects one of these terminals.

The answers stay in memory for each version of the two graphs, because a version never changes. A test used a grid with 26,000 terminals. After a change of the equipment, the first context needed between 0.1 s and 0.3 s, and the next one 0.02 s.

The class `Roles` decides for all functions: the resolution of a context, the [copy to a different time](#copy-to-a-different-time), the list of models, and the [projects](projects.md).

Known limits:

- One terminal without a connection changes the role of the complete topology. Other parts of it can then be old. The reason in the [report](#report) tells that the topology is an input. The PowSyBl module then [cannot store some results](power-flow.md#mixed-grids-in-powsybl).
- A TP in CGMES 2.4.15 does not name SSH. Thus in a grid with connectivity nodes, an old TP stays in the context after a change of the switches.
- A result of a power flow contains the topology of all node-breaker grids in one TP. For the same reason, an old TP of a different authority can stay next to it. Then some terminals have two nodes. A context with `start=SV` contains only the correct TP.

Covers:
- `req~input-topology~1`
- `req~newest-inputs~1`

Needs: impl, utest

### Data That Refers to the Grid
`dsn~context-neighbours~2`

Status: approved

Contingencies and remedial actions often have an authority of their own. The service adds data with a period if it is an input, and if all its links refer to selected data. Without the parameter `mas`, the context contains all data that is valid at the scenario time, all boundaries and all common data. [Common data for some grids](#common-data-for-some-grids) is an exception.

Covers:
- `req~context~1`

Needs: impl, utest

### Common Data for Some Grids
`dsn~shared-data~1`

Status: approved

Common data can have links to grids, for example a [diagram of more than one authority](web-interface-diagrams.md#shared-diagrams). A context contains it only if it contains exactly the linked grids, with or without the parameter `mas`. Thus it does not add a grid of a different time. If a linked grid is absent, or if the user cannot read it, the report does not name the common data.

The header `md:FullModel` does not tell that a model is common data. If the server knows the model or a model that it supersedes, an import uses the same purpose. A different server needs the parameter `kind=common`. A `dcat:Dataset` has the keyword `CD`.

Covers:
- `req~shared-diagrams~1`

Needs: impl, utest

### Requests in a Context
`dsn~context-queries~1`

Status: approved

A request uses a context if it contains a parameter of the context or a name such as `cgmes:model:EQ`. `GRAPH ?g` also uses a context if the service can resolve one. The service finds the names in the parsed query, thus a prefix is possible. It sends the names as a [view](sparql-access.md#views) to the store. The context applies to queries, updates, validations and the Graph Store Protocol. An export uses the same parameters.

The response has a header `Link` with the relation `describedby`. It refers to the report for exactly this commit.

A client can change data in a context if each name shows the newest content of one grid. For each new attempt, the service resolves the context again.

Covers:
- `req~context~1`
- `req~one-boundary-graph~1`

Needs: impl, utest

### Report
`dsn~context-report~4`

Status: approved

The report contains five lists: the selected data, the data that was left out, the missing models, the notes, and the missing objects. Each entry has the data, its commit, its exchanged model and the reason. An entry is marked as `edited` if the data changed after its last exchange. A link is marked as `outdated` if the context contains a different commit of the linked data. An entry is marked as `outdated` if this applies to one of its direct or indirect links. If the same content has more than one exchanged model, the report shows the model whose dependencies agree with the context.

A link can hide newer data. For example, an ER refers to an EQ, and an EQ for a later time arrives without a new ER. The context then contains the older EQ, because somebody made the ER for it. The entry for the newer EQ is in the list of the data that was left out. It has the member `newer` with the value `true`. The reason names the data with the link, and tells the user to import a version of it that refers to the newer data.

If the selected data is a [substitute from the master data](studies.md#values-from-the-master-data), its member `substitute` is true.

The list `notes` contains each header that names a [different version of a boundary or of common data](#versions-of-boundaries-and-common-data). Its members are the data with the header (`neededBy`), the named version or the unknown model (`named`), the data in the context (`used`), and a text. The list `missingObjects` contains the [missing objects](#missing-objects-of-a-boundary) (`object`), the data that uses them (`neededBy`), its exchanged model (`model`), and the version that contained the object or the unknown model (`named`).

A query can read the same facts from the graph `cgmes:context`, but not the member `newer` and not the missing objects. There, the property `names` contains the notes. The names of its properties are in the namespace of the [working data](#working-data).

Covers:
- `req~context-report~1`
- `req~substitute~1`

Needs: impl, utest

### Errors Instead of Gaps
`dsn~context-gaps~1`

Status: approved

The service returns the status 409 if a request names a graph whose result was left out. The message contains the reason and the parameter `start` that selects this result. It also returns an error if the named graph is empty and a dependency is missing. A query with `GRAPH ?g` names no graph. Thus it gets an answer without an error, and only the report shows the gap.

Covers:
- `req~context-gaps~1`

Needs: impl, utest

### Interface for Contexts
`dsn~context-interface~7`

Status: approved

`GET /{dataset}/context` returns the report as JSON. For each selected model, `result` tells if a calculation makes this data. `GET /{dataset}/models` returns all working data of a commit. Each entry contains its purpose, its links, the value `result` and all its exchanged models from new to old. The member `scenarioTime` of an exchanged model is the scenario time or the start in its header. The value `period` is true if the data is valid for a period. In [master data](master-data.md#names-and-information-in-master-data), it is always false. The list `missing` contains the unknown models. If a valid boundary or common data takes the place of an unknown model, it is in the list `notes` and not in `missing`.

The member `applies` of each entry tells the times to which the data applies. It has the members `from` and `until` in UTC, from the period of the data or from its [time slot](studies.md#time-slots). The end is not a part of it. Without `from` there is no start, and without `until` there is no end. Boundaries and common data apply to all times after their start. If the two are equal, the data applies only to this time. A client cannot calculate the end itself, because the length of a day depends on the time zone of the dataset.

Covers:
- `req~context-report~1`
- `req~model-register~1`

Needs: impl, utest

### Differences between Two Contexts
`dsn~context-differences~3`

Status: approved

`GET /{dataset}/context/differences?scenarioTime=…&with=…` compares the context of the address with a second one. The parameter `with` contains the encoded parameters of the second context.

| Member | Content |
|---|---|
| `graphs` | The state of each graph: `SAME`, `DIFFERENT`, `ADDED` (only in the first context) or `MISSING` (only in the second context) |
| `groups` | One entry for each property with different values, and for each class with new or missing objects. For numbers, `largest` is the largest difference, and `sum` is the sum of all differences. |
| `items` | The objects of one group with their values. The parameters `graph`, `kind` and `name` select the group. `offset` and `limit` select a part. |

- **No work for equal data:** if the two contexts use the same version of a graph, the server does not read it. Usually, this applies to EQ.
- **The store compares:** a query for each side finds the statements that the other side does not contain. Thus only the differences go to the service. With more of them than [`nmm.comparisons.max-statements`](../server-settings.md#comparisons-projects-and-events), the service returns the status 413. The message tells the setting.
- **Numbers:** the values 1 and 1.0 are equal. A difference is the first value minus the second value, as a decimal number.
- **Objects:** an object is new if only the first context contains its class. Its properties are then not in the groups.
- **Objects without an identity:** some objects have no `IdentifiedObject`, for example the voltage of a node in SV. Each program gives them new identifiers. Two of them are the same object if they have the same class and the same links. The links must be unique in each context.
- **Permissions:** the service first finds the two contexts for the user. Thus the result contains only data that the user can read.
- **Memory:** the service keeps some results, because a user opens more than one group. The settings `nmm.comparisons.kept` and `nmm.comparisons.cache-statements` limit them.

For two grids with 95 MB, the first answer needs approximately 2 to 4 seconds.

Covers:
- `req~compare-states~1`

Needs: impl, utest

### Copy to a Different Time
`dsn~time-copy~3`

Status: approved

`POST /{dataset}/context/copy` with `{"scenarioTime": "2033-01-01T00:30:00Z"}` copies data in one commit. The parameters `branch`, `mas` and `scenarioTime` of the address select the data. The user needs the right "Edit".

| Data of the context | Copy |
|---|---|
| Inputs, for example EQ and SSH, and an [input topology](#role-of-a-topology) | Yes. The information about the copy contains the new time. A period keeps its length. |
| Data that already applies at the new time, for example an EQ for all times | No. The other copies use this data. |
| Boundaries and common data | No |
| Results, for example SV | No. A calculation makes them again. |
| Data of an [internal profile](login.md#internal-profiles) that the user can read but not change | No. The header `Cimnemom-Left-Out-Internal` names these profiles. |

A link to other copied data goes to its copy. A copy has no exchanged version. Thus the first export gives it a new identifier and the version 1.

If there is already data for the slot of the new time, or if nothing needs a copy, the service returns the status 409. In [master data](master-data.md#names-and-information-in-master-data), this function is an error.

Covers:
- `req~time-copy~1`

Needs: impl, utest

### Messages about Changes
`dsn~context-events~3`

Status: approved

`GET /{dataset}/context/events` starts a subscription. It uses the same parameters as the [context](#interface-for-contexts), but not `commit`, `tag`, `asOf` and `model`, because such a context cannot change. The answer uses Server-Sent Events. Browsers support them with `EventSource`.

| Event | Data | Meaning |
|---|---|---|
| `start` | `{"commit":"…","scenarioTime":"…","graphs":[]}` | The subscription started at this commit |
| `change` | `{"commit":"…","scenarioTime":"…","graphs":["cgmes:model:SSH"]}` | At this commit, these names show different data |
| `end` | `{"reason":"…"}` | The branch does not exist any more, or it is not in memory. The client must close the connection |

If a client gives no `scenarioTime` and the data has more than one, the subscription follows the newest one. The messages contain the scenario time that applies. The client uses it to read the data.

`GET /{dataset}/models/events` starts a subscription to all working data of a branch. The events are the same, but without a scenario time. The names are those of the working data, for example `cgmes:model:SSH:example.org_north:20260101T003000Z`. Only the parameters `branch` and `since` are permitted.

A client first subscribes and then reads the data. If it already has data, it sends the commit of this data in the parameter `since`. After an interruption, a browser sends the commit of the last message automatically. In the two cases, the service compares the two commits and sends one message with all differences.

The service compares the data that each name shows, before and after a commit. Thus the message also contains indirect effects. For example, after a new SSH model, the old results leave the context, and the message contains `cgmes:model:SV`. If a commit does not change the context, there is no message.

The service examines the branches each second, one time for each dataset. The setting is `nmm.event-interval`. Thus it also finds the changes that a different server made. A slow client gets one message for more than one commit. A client that does not read its messages does not stop the others, also at the end of its subscription.

A message contains only names that the user can read. A subscription ends together with the session or the token of the user, and also after the time in `nmm.events.longest`. The browser then connects again, and the service reads the permissions again. The service sends an empty comment regularly (`nmm.events.heartbeat`), thus it finds clients that are not there any more. The setting [`nmm.events.max-clients`](../server-settings.md#comparisons-projects-and-events) limits the subscriptions. The next client gets the status 503.

Covers:
- `req~context-events~2`

Needs: impl, utest

### Messages about Saves
`dsn~saving-events~1`

Status: approved

The two subscriptions for [changes](#messages-about-changes) also send the event `saving`. Its data is `{"commit":"…","state":"SAVING"}`, with the states of the [store](versions.md#state-of-a-save). A client gets one message for each new state of an [import in the background](model-exchange.md#save-an-import-in-the-background). A new subscription first gets the open imports.

If a save fails, the branch goes back to an earlier commit. The subscription then sends the event `change` with all names of the context, because the service cannot compare the lost commit. The same applies if the parameter `since` contains a lost commit.

Covers:
- `req~background-import~1`

Needs: impl, utest
