# Requirements: Names, Units and Profiles

The general requirements are in [web-interface.md](web-interface.md).

### Names from the Schemas
`req~ui-terms~1`

Status: approved

The web interface must show the names of classes and properties in a form that is easy to read. It must supply the description, the unit, the type, the profiles and the CIM name at the location of each name.

The description must be available with a mouse, a keyboard and a touch screen. The web interface must let a user select the CIM names as the usual names.

Rationale: Planners know the grid but not the names of CIM. Experts for CIM need the exact names.

Covers:
- `feat~web-interface~1`

Needs: dsn

### Units
`req~ui-units~1`

Status: approved

The web interface must show the unit of each value with a unit in the schema. In a table with objects, the unit must be in the header of the column.

Rationale: A number without a unit can be misunderstood, for example MW and kW.

Covers:
- `feat~web-interface~1`

Needs: dsn

### Values in per Unit
`req~ui-per-unit~1`

Status: approved

The web interface must show the electrical values of an object also in per unit. The user must be able to select one base power for all values.

Rationale: Values in per unit are easy to compare between different voltages, and many calculation programs use them.

Covers:
- `feat~web-interface~1`

Needs: dsn

### Profile of Each Property
`req~ui-profiles~1`

Status: approved

The web interface must show the keyword of the profile next to each property, for example EQ or SSH. It must do this in lists, tables, forms, previews and lists of changes.

Rationale: The profile tells who supplies a value and how frequently it changes.

Covers:
- `feat~web-interface~1`

Needs: dsn

### Objects without a Name
`req~ui-names~2`

Status: approved

If an object has no name, the web interface must show a text that helps the user to recognize the object. The user must see that this text is not a name. The search and the sequence of the changes must also use this text.

Rationale: Many objects have only an identifier, for example the results of a power flow and the targets of time series.

Covers:
- `feat~web-interface~1`

Needs: dsn

### Columns of a Table
`req~ui-columns~1`

Status: approved

A table with objects of one type must first show the properties that most users need. The web interface must let a user select other columns and sort the table. It must keep the selected columns for each type.

Rationale: Some types have more than 30 properties. A user usually compares only some of them.

Covers:
- `feat~web-interface~1`

Needs: dsn

### Preview of an Object
`req~ui-preview~1`

Status: approved

The web interface must show the most important values of an object at each link to this object, without a new page.

Rationale: A user frequently needs only one value of the other object.

Covers:
- `feat~web-interface~1`

Needs: dsn

### Equal Decimals in a Column
`req~ui-decimals~1`

Status: approved

In a table with objects, the numbers of one column must have the same number of decimals. The user must be able to see all digits.

Rationale: Numbers are easy to compare only if their decimal points are below each other.

Covers:
- `feat~web-interface~1`

Needs: dsn
