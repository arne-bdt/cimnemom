# Requirements: Page for Time Series

The general requirements are in [web-interface.md](web-interface.md). The [concept for time series](../studies/time-series.md#what-the-mapping-covers) contains an example with numbers.

### Problems of a Mapping
`req~ui-series-problems~1`

Status: approved

For the mapping of time series in the selected data, the web interface must show each problem that stops a value or makes it incorrect. For each problem, it must name the object, the reason and the group. The errors must come first.

Rationale: An incorrect target gives no value. Without a list, a user finds this only after an import.

Covers:
- `feat~web-interface~1`

Needs: dsn

### Coverage of a Mapping
`req~ui-series-coverage~1`

Status: approved

For one group of providers, the web interface must show how many similar objects have a series and how many do not. It must show this for each type and property. For a power, it must also show the sum without a series.

An object is similar if it has the same type as an object of the mapping and a value for the same property. An object has a series only if its target has no error.

Rationale: A user must see if a mapping is complete. A sum of the power shows how important a gap is.

Covers:
- `feat~web-interface~1`

Needs: dsn

### Objects without a Series
`req~ui-series-gaps~1`

Status: approved

The web interface must list the similar objects without a series, with the largest value first. If the data contains regions, it must also show the gaps for each region. A user must be able to hide objects that are out of service.

From this list, a user must be able to open the form of a new target for an object. The form must already contain the object and the property.

Rationale: The largest gap is usually the next task. An absent region shows a different error than one absent machine.

Covers:
- `feat~web-interface~1`

Needs: dsn

### Series of an Object
`req~ui-series-object~1`

Status: approved

The page of an object must show the series that supply its values. For each series, it must show the share of this object and the sum of all shares.

Rationale: A person who looks at a machine must see where its values come from.

Covers:
- `feat~web-interface~1`

Needs: dsn

### Change an Object with Its Series
`req~ui-series-form~1`

Status: approved

In the form of an object, a user must be able to add, change and delete the targets of this object. The changes of the object and of its targets must be one commit. This must also be possible for a new object.

If a user deletes an object that has targets, the web interface must offer to delete them in the same commit.

A user without the permission to change the mapping must see the targets and the reason.

Rationale: With two commits, other users can see a machine without its series, or a target without its object.

Covers:
- `feat~web-interface~1`

Needs: dsn
