# Glossary

This file is the project dictionary. `tools/docs.py` finds each word from the "Do not use" column.

## Project terms

| Term | Meaning | Do not use |
|---|---|---|
| attempt | One try to do a step of a workflow run | - |
| boundary | A small model with the common points of two or more grids | - |
| branch | A name for a commit that moves to each new commit | - |
| change set | The changes of a branch that a user proposes for a different branch, with a title and a status | - |
| client | A program that connects to the server | consumer |
| commit | One version of a dataset, with its author, time and message | changeset |
| common data | The objects that all grids use and that no single grid owns, for example base voltages | - |
| conflict | A property or a graph that two sides of a merge changed in different ways | - |
| connector | A module that gets files from one other system | - |
| context | The working data that applies to one request, selected with authorities and a scenario time | - |
| data contract | The list of the schema versions that a module needs | - |
| dataset | A set of graphs with one common history | - |
| delivered set | The models of one import for one authority and one time, with their EQ. The web interface calls it "delivery" | - |
| delivery | One model file from a different system, with its header and time of arrival. On the pages of the web interface, it is a delivered set | - |
| delivery archive | The place for original files from other systems. The word "archive" alone also means a ZIP file in some documents | - |
| delivery run | One import into the archive: one attempt of a connector or a user to send new deliveries | - |
| difference model | A CIMXML file that contains only the changes between two models | - |
| event | A new commit, or a change of a branch or a tag, that the store never changes | - |
| finding | Something that a check found in a project, for example a conflict | - |
| future grid | A branch together with the projects up to a date, as a temporary branch | - |
| full model | A CIMXML file that contains all data of a model | - |
| external name | The name or the number that a different system uses for an object | - |
| header | The data about a model, for example its identifier, profiles and time | - |
| input | Working data that a person or a different system supplies, for example EQ and SSH | - |
| link | The information that working data uses other working data at one commit | - |
| loaded branch | A branch whose newest data must be in the memory of the server | - |
| package | A part of the web interface with its own entry point and version, for example the map | - |
| package contract | The list of the classes and properties that each function of a package needs | - |
| shared diagram | A diagram that shows the grids of more than one authority and is common data | - |
| temporary branch | A branch that only one server knows. It disappears if this server stops | - |
| migration | A change of models and schemas to a new version of the schemas, in one commit | - |
| master data | A dataset with structural data and projects, and without times in its data | - |
| module | A program that uses the network models for one task, for example a power flow calculation | - |
| NMM service | The service for network models, their headers and their files | - |
| operating data | Data of the types Schedule and Market Time Unit | - |
| operator | The person who installs and configures the server | - |
| permission | An entry that lets a role, a group, a user or a workflow do operations on the data of an authority and a profile | - |
| project | A plan for a change of the grid, with a target date and a branch of its own | - |
| profile | A selection of CIM classes and properties for one purpose | - |
| protected branch | A branch that only a model manager can change | - |
| quality gate | A rule set that tells if data is ready for one task, for example for a power flow | - |
| register | The list that connects each exchanged model with its working data and its commit | - |
| result | Working data that a calculation supplies, for example SV, and TP in a grid with connectivity nodes | - |
| role | A set of rights for a type of user, for example a modeler | - |
| rule set | Sets of shapes for one task, together with the severities of their rules and the actions that start their validation | - |
| schema | One version of the vocabulary of a profile, as an RDFS file or in a dataset | - |
| server | A program that supplies a service: the store or the NMM service | backend |
| shapes | The SHACL rules for a validation | - |
| snapshot | A complete copy of one graph at one commit in the database | - |
| state | All data of a dataset at one commit | - |
| step | One part of a workflow with one task | - |
| store | The service that keeps all versions of RDF datasets | - |
| structural data | Data that describes the grid and not its operation at one time | - |
| study | A dataset with its own copy of the data for a period, for example for one week. Older documents call it "scenario". The official term "scenario time" has a different meaning: it is the time that a model describes. The files in `docs/studies` are analyses and concepts, and not studies. | - |
| tag | A name for a commit that never moves | - |
| task | Work that the service or a module does for one step of a workflow | - |
| time resolution | The length of the time slots of a profile: global, daily, hourly or quarter-hourly | - |
| time slot | A period in which the same data of a profile applies | - |
| trigger | The reason for the start of a workflow run | - |
| type of a profile | Structural, Schedule or Market Time Unit. It tells in which type of dataset the data of a profile can be | - |
| union graph | A graph that shows the statements of more than one other graph | - |
| view | Names for graphs from one or more commits, for one request to the store | - |
| vocabulary | The RDF description of the classes and properties of a profile | - |
| working data | The data of one authority, one profile and one scenario time, in all its versions | - |
| workflow | A definition of steps that the service does in a sequence or in parallel | - |
| workflow run | One execution of a workflow for one branch | - |

## General words

| Term | Meaning | Do not use |
|---|---|---|
| must | It is mandatory | shall, should, has to, have to |
| can | It is possible or permitted | is able to, are able to |
| use | To operate with something | utilize, leverage |
| before | Earlier than | prior to |
| after | Later than | subsequent to |
| to | For the purpose of | in order to |
