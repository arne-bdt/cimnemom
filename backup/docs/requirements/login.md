# Requirements: Login and Permissions

### Login with the Service of the Organization
`req~single-login~1`

Status: approved

A user must log in with an account of the organization, of Google or of Microsoft. A user must also log in with an account from a directory (LDAP, Active Directory). cimnemom must not see or keep passwords.

Rationale: Each organization already has a service for its accounts.

Covers:
- `feat~login~1`

Needs: dsn

### First Role
`req~first-role~1`

Status: approved

A user who logs in with Google or Microsoft for the first time must get the role model user automatically.

Covers:
- `feat~login~1`

Needs: dsn

### Login of Programs
`req~program-login~1`

Status: approved

A program must log in without a browser, with the same roles and permissions as a user.

Rationale: The permissions must be the same for all interfaces.

Covers:
- `feat~login~1`

Needs: dsn

### End of a Session
`req~session-end~2`

Status: approved

The session of a user must end after a logout, after a period without activity, or when an administrator ends it. An operator must select the period. The default is 30 minutes.

After an administrator changes the roles of a user, the change must have an effect in 5 minutes or less.

Covers:
- `feat~login~1`

Needs: dsn

### Notice after the Login
`req~login-notice~1`

Status: approved

A model administrator can write a notice. After a login, the server must show it to each user of the web interface. The user can continue only after a confirmation.

If the administrator changes the text, each user must read the new text, also in an open session.

Covers:
- `feat~login~1`

Needs: dsn

### Author from the Login
`req~login-author~1`

Status: approved

If the user has a login, the server must record this user as the author of each change. It must not accept a different name from the client.

Covers:
- `feat~login~1`

Needs: dsn

### Operation without a Login
`req~no-login~1`

Status: approved

Without a login service, the server must give all permissions to each user, and accept connections only from the same computer by default.

Rationale: One person can then use and test cimnemom without more services.

Covers:
- `feat~login~1`

Needs: dsn

### Roles
`req~roles~1`

Status: approved

The system must have the roles model user, modeler, model manager and model administrator:

- A model user can read data.
- A modeler can also change data in branches.
- A model manager can also approve changes, thus put them into a protected branch.
- A model administrator can configure schemas, rules, datasets and permissions, but cannot change network models.

A user can have more than one role.

Covers:
- `feat~permissions~1`

Needs: dsn

### Permissions for Authorities and Profiles
`req~data-permissions~3`

Status: approved

An administrator must give permissions to a role, a group, a user or a [workflow](workflows.md#rights-of-a-workflow). Each permission applies to one dataset or to all, to one authority or to all, and to one profile or to all. It permits to read, create, change or delete objects.

Covers:
- `feat~permissions~1`

Needs: dsn

### Secret Profiles
`req~secret-profiles~2`

Status: approved

Without a permission for a profile, a user must not get access to its data.

The server must not disclose the data, the names or the number of statements of data that the user cannot read. This applies to all interfaces, to old versions and to error messages.

Covers:
- `feat~permissions~1`

Needs: dsn

### Internal Profiles
`req~internal-profiles~1`

Status: approved

The operator must be able to select profiles whose data must not leave the system without a decision of a user. The code must not contain the name of such a profile.

A permission for all profiles must permit only the reading of this data. A change of the data must need a permission that names the profile. The web interface must tell a user who does not have this permission.

Rationale: Internal data can contain the names of systems and series of an organization. Without this rule, each usual export sends them to partners.

Covers:
- `feat~permissions~1`

Needs: dsn

### Permissions in the Context
`req~context-permissions~1`

Status: approved

The context must contain only data that the user can read. The report must tell the user that the permissions limit the context.

Rationale: Otherwise, a user makes conclusions from incomplete data.

Covers:
- `feat~permissions~1`

Needs: dsn

### Approval of Changes
`req~change-approval~2`

Status: approved

The operator must select protected branches. Only a model manager can change a protected branch or approve changes for it.

An administrator must select who can approve own changes. For all other users, a different model manager must approve the change.

Covers:
- `feat~permissions~1`

Needs: dsn

### History of Permissions
`req~permission-history~1`

Status: approved

The server must keep all versions of the permissions, with their author and time.

Covers:
- `feat~permissions~1`

Needs: dsn

### Right for Rules
`req~rules-right~2`

Status: approved

A change of rule sets and quality gates, with their own severities, must need a separate right. The right to configure schemas and datasets is not sufficient. This applies to all interfaces. At first, only the role model administrator has the right.

An administrator must be able to give this right to other roles, and to take it away again. The change must apply without a new login. A role must get no other right with it. The role model administrator must always keep the right.

After an update of the server, each model administrator must have the right without more work.

Rationale: A changed severity can hide an error in the data.

Covers:
- `feat~permissions~1`
- `feat~validation~1`

Needs: dsn
