# Read the label: the model header

You receive six files by email. Their names are `final.xml`, `final2.xml` and so on. Which ones belong together?

Do not trust the file names. Each CIMXML file starts with a header, like the label on a jar. It is defined in IEC 61970-552:

| Property | Meaning |
|---|---|
| `md:Model.profile` | The profile of the content, with its version |
| `md:Model.scenarioTime` | The moment that the model describes |
| `md:Model.created` | The moment when somebody wrote the file |
| `md:Model.version` | A number for people. It goes up when the content changes. |
| `md:Model.modelingAuthoritySet` | Who is responsible for this part of the model |
| `md:Model.DependentOn` | The models that this one needs |
| `md:Model.Supersedes` | The models that this one replaces |

The identifier of the header is the identifier of the model. It is a UUID again. `DependentOn` and `Supersedes` point to it.

A header talks about a model, and not about a grid. So it has its own graph here, for example `cgmes:header:EQ`.

## Follow the chain

A power flow result alone is a list of voltages at unknown places. It needs the topology, which needs the state, which needs the equipment. Start at the result and collect everything:

<cim-example src="follow-dependencies.rq"></cim-example>

The plus sign in `md:Model.DependentOn+` means "one or more steps". You get the complete shopping list, no matter how long the chain is. Each header is in a graph of its own, and a path [cannot leave its graph](./profiles#folders-or-one-pile). So the five `FROM` lines put the headers on one pile. Then the path can walk from one header to the next.

::: tip Try it
Change `"/StateVariables-EU/3.0"` to `"/Topology-EU/3.0"`. The list gets one row shorter. Which model is not in it any more?
:::

## Two strangers in the list

Two rows have no description, only an identifier. Is something missing? The equipment model needs these two models, so let us look for them in all graphs:

<cim-example src="who-is-missing.rq"></cim-example>

There they are: the two boundary models. We did not find their names because their headers speak a different language. They use `dcat:Dataset` and `dcterms:description`, words from the general vocabulary for data catalogues. ENTSO-E describes this newer kind of header in its own specification. For some time, you will meet both. The page about [boundaries](./boundaries) shows what is in these two models.

When you write software that reads headers, plan for both.

## The result that is too old

Now the coordination centre Jotunheim has updated the state of Svedala. This is its new SSH model. The header says honestly which model it replaces:

<cim-example src="outdated-input.rq"></cim-example>

The row is a warning. The topology is a perfectly valid file, but it was made from a state that is no longer the current one. The voltages, in turn, were made from this topology. If you combine them with the new state, the numbers do not fit together, and no single file looks wrong.

This is why "take the newest file of each profile" is not a safe rule. Start at the result, follow `DependentOn`, and then look for `Supersedes`. The [boundary](./assembly#the-boundary-is-an-exception) is an exception: a merge uses its official version, and not the one in the header.

## Good to know

- A changed model gets a new identifier, not only a new version number. Otherwise, the references cannot tell the old model from the new one.
- One file can contain more than one profile. Then the header has several `md:Model.profile` values, for example Core Equipment and Short Circuit. A query for the profile then returns several rows for one model.

*Sources: IEC 61970-552; ENTSO-E Metadata for Dataset and Distribution Specification, version 2.4.0; ENTSO-E CGM Building Process Implementation Guide, version 2.0.*

Next: [Is the switch open?](./switch-state)
