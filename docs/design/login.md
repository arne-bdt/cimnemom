# Design: Login and Permissions

The requirements are in [login.md](../requirements/login.md).

### Login with OpenID Connect
`dsn~login~1`

Status: approved

The NMM service uses only OpenID Connect ([ADR 19](../adr/0019-log-in-with-keycloak.md)). The setting `NMM_LOGIN_ISSUER` starts the login. The file `compose.login.yaml` adds Keycloak with the realm `cimnemom` from the directory `login`. Google, Microsoft and directories are connections in Keycloak, and cimnemom does not know them.

At the first login with Google or Microsoft, Keycloak gives the role `model-user`. It does this only one time, thus an administrator can take the role away. The realm limits Google to one domain and Microsoft to one tenant. Thus the operator must enter these names.

A browser uses the authorization code flow with PKCE. A program sends a token in the header `Authorization`. The service examines the signature, the issuer, the audience `cimnemom` and the time of the token. The roles are in the claim `roles`, and the groups are in the claim `groups`.

Only the health, the metrics and the return from the login server operate without a login. If a browser opens a page, the service sends it to the login server. All other requests get the status 401.

Without the setting, all requests have all rights. The store has no login. Only the NMM service can connect to it.

Covers:
- `req~single-login~1`
- `req~program-login~1`
- `req~no-login~1`
- `req~first-role~1`

Needs: impl, utest

### Sessions of a Browser
`dsn~login-session~2`

Status: approved

The tokens stay in the memory of the service. The browser only gets a session cookie with `HttpOnly` and `SameSite=Lax`. A script in the page cannot read it, and a different web page cannot use it for a change ([browser protection](local-operation.md)).

An access token is valid for 5 minutes. Then the service gets a new one, and its roles apply immediately. If the login server closed the session, the user must log in again. `POST /logout` ends the session in the two services and returns the next address as JSON.

A session ends after 30 minutes without a request. The setting `SERVER_SERVLET_SESSION_TIMEOUT` changes this period. The login server has its own period: if its session is still open, the next login needs no password.

A session exists in one instance of the NMM service. After a restart, a user must log in again, but Keycloak usually does this without a question.

Covers:
- `req~session-end~2`

Needs: impl, utest

### Notice for a Session
`dsn~login-notice~1`

Status: approved

| Request | Function |
|---|---|
| `GET /notice` | The text of the notice, or an empty text |
| `PUT /notice` | Change the text. This needs the right "Configure". The maximum is 5,000 characters. |
| `POST /session/notice` | The user confirms the text in the body. The [security log](security-log.md) contains this. |

`GET /session` returns the text in the member `notice` until the user confirmed it. The session keeps the confirmed text. Thus a new text or a new login shows the notice again. The web interface then shows only the notice, "I accept" and "Log out".

A program with a token has no session, thus it gets no notice. The notice gives information. It does not replace a permission.

Covers:
- `req~login-notice~1`

Needs: impl, utest

### Author of a Change
`dsn~login-author~1`

Status: approved

The service replaces the header `SPARQL-VC-Author` in each request with the login name. Background tasks keep the name of the user who started them.

Covers:
- `req~login-author~1`

Needs: impl, utest

### Rights of the Roles
`dsn~roles~2`

Status: approved

Each function of an interface names the right that it needs. If a function names none, the service rejects all requests to it, also without a login. Thus a test finds the error.

| Role | Read | Edit | Approve | Configure | Rules | Grant |
|---|---|---|---|---|---|---|
| `model-user` | yes | | | | | |
| `modeler` | yes | yes | | | | |
| `model-manager` | yes | yes | yes | | | |
| `model-administrator` | yes | | | yes | yes | yes |

"Configure" applies to schemas, time resolutions, shapes and datasets. "Rules" applies to the [rule sets](#right-for-the-rules), and an administrator can also give it to other roles. "Grant" applies to the permissions. An administrator who also changes models gets a second role.

Covers:
- `req~roles~1`

Needs: impl, utest

### Right for the Rules
`dsn~rules-right~2`

Status: approved

The right "Rules" is necessary for each change of the graph `cgmes:rule-sets`. This includes the [quality gates](validation.md#quality-gates) and all members of a rule set. The reason is that a changed selection of shapes or a deleted gate can hide an error in the same way as a changed severity.

The rule is a part of the [permissions for graphs](#permissions-for-graphs). Thus the store examines the difference that each commit makes, and no interface can avoid it:

| Way | Effect without the right |
|---|---|
| `PUT /{dataset}/rule-sets` | Status 403 before the service reads the request |
| SPARQL Update, graph store, RDF Patch | Status 403 if the difference contains the graph |
| Merge, approval of a change set, update of a project | Status 403 if the merge changes the graph in the target. Data from a protected branch can always go into a different branch. |
| Revert | Status 403 if the commit or the result changes the graph |
| New branch from an old commit | It is permitted, and it contains the old rule sets. A merge into another branch does not bring them back. |
| New protected branch | Status 403 if its rule sets are different from those of the branch `main` |
| New study | It is permitted. The study gets the rule sets of the selected version without a change, also with the authors and the reasons. |
| Import and copy of a time | They cannot change the graph |
| Modules for calculations | Their [keys](power-flow.md#keys-for-calculations) do not permit such a request |

The operator can [restore](operation.md#restore) a backup, and this brings back its rule sets. This work uses the database and no right of cimnemom.

"Configure" is still sufficient to add and delete sets of shapes, because this role installs new publications. The history shows this. If a rule set names a missing set, its validation gives an error, and a quality gate is not passed.

**More roles with the right:** a user with the right "Grant" can give the right "Rules" to the roles model user, modeler and model manager. No other right has this function.

- The member `rulesRoles` of the [permissions](#permissions) contains these roles, for example `["modeler"]`. `PUT /permissions` replaces it together with the entries. Without the member, only the model administrator has the right.
- Each change makes a [version of the permissions](#versions-of-the-permissions) and an event `permission-change` in the [security log](security-log.md). If an administrator restores an old version, its roles apply again.
- The service reads the newest version for each request. Thus a change applies immediately, also in open sessions and for old tokens. `GET /session` shows the right to the user.
- The program contains the right of the model administrator. The service leaves this role out of the list, and nobody can take its right away.
- The right does not include "Edit", "Approve" or "Configure". A user with it can change the rule sets directly in a protected branch, as an administrator can. No approval is necessary. All other data of this branch stays protected, and a merge into it still needs the right "Approve".
- A user still needs a permission for the dataset. The right does not make a hidden dataset or hidden data visible.
- Without a login, all users have all rights. The service stores the roles, but they apply only after the operator adds the login.
- The [backup](operation.md#backup) contains the table with the versions, and thus also these roles.

**Update of an existing system:** the program contains the first rights of the roles, and the old versions of the permissions contain no `rulesRoles`. Thus only each model administrator has the right after the update, and the operator changes nothing.

Covers:
- `req~rules-right~2`

Needs: impl, utest

### Permissions
`dsn~grants~6`

Status: approved

A permission has a subject (`role:modeler`, `group:/Planning`, `user:anna` or `workflow:prepare-study`), a dataset, an authority, a profile and operations. The member `approveOwn` permits the [approval of own changes](#approval-of-own-changes). The value `*` means all. Each permission contains the operation to read. All permissions of a user apply together, and no entry forbids something. An entry for a [workflow](workflows.md#rights-of-a-run) applies only to its runs, and no other entry applies to them. It cannot contain `approveOwn`.

A secret profile needs no special setting. A user without a permission for it cannot see it. An entry with the profile `*` also includes secret and future profiles. But for an [internal profile](#internal-profiles), it permits only the reading. Thus an administrator who has secret data gives each role only the profiles that it needs.

For the [names in other systems](external-names.md), the name of the system has the position of the profile. For example, an entry with the profile `GIS` permits the list `GIS` of its authority.

A permission without a dataset applies to all datasets. Before the first change, each role has the operations of its name for all data, and a model manager can approve own changes.

A client reads the permissions with `GET /permissions`, and replaces them with `PUT /permissions` and the header `If-Match`. The answer also contains the [approvals](workflows.md#approval-of-definitions) of definitions. `PUT` does not change them, but a workflow without an entry loses them.

A user who can read an internal profile possibly cannot change it. Then the message of the status 403 names the profile and the necessary permission.

Covers:
- `req~data-permissions~3`
- `req~secret-profiles~2`
- `req~internal-profiles~1`

Needs: impl, utest

### Internal Profiles
`dsn~internal-profiles~1`

Status: approved

The setting `nmm.internal-profiles` contains the short names of profiles, for example `TSM`. It is empty by default. The service distinguishes upper and lower case, and it does not start with an incorrect name.

Inside the system, this data is usual data. SPARQL, the graph store, the comparison, the history, the messages about changes and a new study contain it. The [permissions](#permissions) for reading apply. The [backup](operation.md#backup) is complete.

| Function | Effect of the setting |
|---|---|
| Export of [models](model-exchange.md#cimxml-interface), of a [study](studies.md#archive-of-a-study) and of a [view](model-exchange.md#file-for-other-databases) | Contains internal data only after an explicit selection |
| [Calculation](power-flow.md#keys-for-calculations) | The module gets no internal data |
| [Change of data](#permissions) and [own approval](#approval-of-own-changes) | Need a permission that names the profile |
| [Copy of an object](web-interface-editing.md#copy-of-an-object-with-its-parts) | Leaves internal data out |

The header of a usual model never names an internal model. If a client makes such a link, the service ignores it for the versions of usual data and for exports. The headers in a view for export or for a module also do not contain the link. The service cannot find a link to a model that it never received. Thus a change of internal data does not change a usual model.

An administrator can always give the necessary permission. The right "Grant" comes from the [role](#rights-of-the-roles) in the login server, and not from a permission for data.

Covers:
- `req~internal-profiles~1`
- `req~export-internal~1`
- `req~calculation-internal~1`

Needs: impl, utest

### Permissions for Datasets
`dsn~dataset-permissions~1`

Status: approved

If a user has no permission for a dataset, it does not exist for this user. The list of datasets does not contain it, and all requests get the status 404. A user with the right "Configure" sees all datasets.

A study has the permissions of its first source, also if a study comes from a study. The table `dataset_source` keeps this name. Thus the answer stays the same if somebody deletes the source or unloads the data. The names of datasets do not distinguish upper case and lower case. The name of a study gives no permission, because its creator selects the name. A new dataset with the name of a hidden one gets an error. Thus a user who can make datasets can find such a name.

Covers:
- `req~data-permissions~3`

Needs: impl, utest

### Versions of the Permissions
`dsn~grant-history~2`

Status: approved

Each change adds a row to the table `grant_version`. The service never changes a row. `GET /permissions/history` returns the newest versions. The last entry has the number 0 and contains the initial permissions, thus an administrator can restore them.

Covers:
- `req~permission-history~1`

Needs: impl, utest

### Permissions for Graphs
`dsn~graph-permissions~1`

Status: approved

The store knows no users. The NMM service sends the header `SPARQL-VC-Access` with patterns for the names of graphs and their operations. The most specific pattern does not win: a graph is available if one rule permits it. An exception in a rule excludes graphs, for example those with names of CIM data in the rule for all other graphs. The same rules apply to the graphs for headers and for information.

A graph that the user cannot read does not exist in the view. Thus a query, a validation, a history and a list of changes show nothing of it. For a change, the store compares the objects before and after it. Each new object needs the operation to create, each deleted object the operation to delete, and all others the operation to change. One incorrect object rejects the complete commit with the status 403. The same applies to a trial and to a statement without an effect.

Covers:
- `req~data-permissions~3`
- `req~secret-profiles~2`

Needs: impl, utest

### Permissions in all Interfaces
`dsn~permission-enforcement~1`

Status: approved

The service first selects the context with all data. Then it leaves out the data that the user cannot read. Thus two users with the same parameters see the same versions. The report has the value `limited`, and its reasons contain no hidden names. If a link goes to data that the user cannot read, the answer is the same with and without this data. This also applies to error messages.

A request that names hidden data gets the status 403. The answer is the same if the data does not exist.

An import needs the permission for each model in the file. The service examines it before it compares the model with its own content. A difference model for a hidden model gets the same answer as for an unknown model. An export contains only data of the filtered context. The service shows the report of a validation only if the user can read all data that it used. If a report does not tell its data, only its author and users with access to all data see it.

Errors about a context name only authorities, times and models that the user can read. If a user cannot read one of the changed graphs of a commit, the commit has no numbers of statements.

Covers:
- `req~secret-profiles~2`
- `req~context-permissions~1`

Needs: impl, utest

### Protected Branches
`dsn~protected-branches~1`

Status: approved

The setting `NMM_LOGIN_PROTECTED_BRANCHES` contains the names. The default is `main`. A commit, a merge, a revert, a deletion and a move of such a branch need the right "Approve". A merge also needs the permissions for all data that it changes. It needs the right also if it changes no data, because it can hide a later change.

A modeler can merge the branch `main` into the own branch without permission for all of its data, because a manager approved that data. A study has no protected branch.

Covers:
- `req~change-approval~2`

Needs: impl, utest

### Approval of Own Changes
`dsn~own-approval~2`

Status: approved

A permission with `approveOwn` lets a model manager approve the own changes of its data. Without it, a different model manager must approve them. The author of a commit is the [login name](#author-of-a-change).

Before a merge into a protected branch, the service reads the [new commits](versions.md#commits-since-a-version) of this user in the store. This includes the commits of merged branches. If one of them changed data without `approveOwn`, the merge gets the status 403. The permission must contain all operations for this data.

A direct commit, an import or a revert in a protected branch is also an own change. A merge that the service calculates is not an own change. The table `automatic_merge` contains these merges. The commits on the two sides stay in the history, and the service examines each of them.

A new protected branch needs `approveOwn` for all data. This includes a permission for each [internal profile](#internal-profiles). The same applies if a client merges itself, and this merge comes into a protected branch. Such a client can leave out changes, and no graph shows this. An administrator can still change schemas and rules directly.

One person with two accounts is two users for the service.

Covers:
- `req~change-approval~2`

Needs: impl, utest

### Permissions for Studies
`dsn~study-permissions~2`

Status: approved

A study contains only the data that its creator can read. If a [workflow](workflows.md#rights-of-a-run) makes it, it contains the data that the workflow can read. Its creator can delete it, also after a failed copy if the study is empty. All other permissions apply as in the master data.

Covers:
- `req~secret-profiles~2`
- `req~data-permissions~3`

Needs: impl, utest

### Data about the Session
`dsn~session-interface~4`

Status: approved

`GET /session` returns the user, the roles, the rights, the permissions and the [internal profiles](#internal-profiles). For a dataset, it returns the protected branches, the [content](studies.md#mark-for-official-data) and the facts about its [type](studies.md#selection-of-a-type). The web interface uses them to hide functions. The service always examines the permissions itself.

Covers:
- `req~roles~1`
- `req~context-permissions~1`
- `req~internal-profiles~1`

Needs: impl, utest
