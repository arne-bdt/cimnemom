# Requirements: Supplied Workflows

cimnemom contains a workflow for studies and two small modules for it. They are examples for own workflows and modules. The general requirements are in [workflows.md](workflows.md).

### Workflows of the Product
`req~supplied-workflows~1`

Status: approved

The product must contain workflows that each dataset shows without a preparation. This must also apply to datasets that exist. The server must not change a dataset for this.

The operator must be able to change, replace and switch off these workflows without a new version of the program. A workflow that a user saved must have priority over a supplied one with the same name.

With a login, a supplied workflow must have no permission and no approval until an administrator gives them. If a module of a workflow is not available in the configuration, the server must show the reason and reject the start.

Covers:
- `feat~workflows~1`

Needs: dsn

### Basic Steps for a Study
`req~basic-study~1`

Status: approved

One supplied workflow must do these steps in a study:

1. Copy the data, if the study is new.
2. Examine the data with the rules of its profiles.
3. Find if the study contains CGMES 3.0, CGMES 2.4.15 or something else.
4. For CGMES, find if each scenario time has a result of a power flow that agrees with the present data.
5. If not, calculate the power flow for all scenario times with PowSyBl.

A result agrees only if it uses the present data of its time and contains voltages. If a result does not tell which data it used, the workflow must keep it and tell this with a remark.

Errors of the validation must not stop the next steps. The run must then end with a remark.

Rationale: The project owner asked for a workflow that shows the basic functions and how easy it is to exchange a step.

Covers:
- `feat~workflows~1`
- `feat~power-flow~1`
- `feat~validation~1`

Needs: dsn

### Example Modules
`req~example-modules~1`

Status: approved

Two external modules must do step 3 and step 4 of the [basic steps](#basic-steps-for-a-study). They must show how to write a module with little work:

- Each module is one short file without a library.
- One or two SPARQL queries do the work. All communication uses the standards of the W3C and JSON.
- A person can copy a file, change the query, and use the new module in a workflow.
- A tutorial explains each step, and tests examine its commands.

The services must contain no name or address of a CGMES profile for these checks.

Each module must operate in its own container. The container must have no rights of an administrator, no files that it can change, and no access to other networks. The project must examine it for known vulnerabilities as its other containers.

Covers:
- `feat~workflows~1`

Needs: dsn
