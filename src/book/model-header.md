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

Do not confuse the two times. A forecast for tomorrow 10:30 can be created today at 16:00.

## Follow the chain

A power flow result alone is a list of voltages at unknown places. It needs the topology, which needs the equipment, which needs the boundary. Start at the result and collect everything:

<cim-example src="follow-dependencies.rq"></cim-example>

The plus sign in `md:Model.DependentOn+` means "one or more steps". You get the complete shopping list, no matter how long the chain is.

::: tip Try it
Look at the description of the third row: "State, first try". Suspicious. Replace `"Power flow"` with `"State, corrected"` and run it again. What does the corrected state need? And does any other model in this delivery need the corrected state?
:::

## The result that is too old

At 11:05, somebody corrected the switch positions and sent a new state. The new header says honestly which model it replaces. But nobody calculated the power flow again.

<cim-example src="outdated-input.rq"></cim-example>

Both rows are a warning. Topology and power flow are perfectly valid files, and they describe a grid that nobody believes in any more. If you combine them with the corrected state, the numbers do not fit together, and no single file looks wrong.

This is why "take the newest file of each profile" is not a safe rule. Start at the result, follow `DependentOn`, and then look for `Supersedes`.

## Good to know

- A changed model gets a new identifier, not only a new version number. Otherwise, the references cannot tell the old model from the new one.
- One file can contain more than one profile. Then the header has several `md:Model.profile` values, for example Core Equipment and Short Circuit. A query for the profile then returns several rows for one model.
- A property path stays inside one graph. If each header is in its own named graph, merge the graphs with `FROM` before you walk. [One grid, many profiles](./profiles) shows how.

*Sources: IEC 61970-552; the header vocabulary in the ENTSO-E Application Profiles, version 3.0.2; ENTSO-E CGM Building Process Implementation Guide, version 2.0, on assembling a model from its dependencies.*

Next: [Is the switch open?](./switch-state)
