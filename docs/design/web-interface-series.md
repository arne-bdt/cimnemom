# Design: Page for Time Series

The requirements are in [web-interface-series.md](../requirements/web-interface-series.md). The general design is in [web-interface.md](web-interface.md).

The page "Time series" is in the menu only if the dataset contains the [supplied profile](schemas.md#supplied-profiles). The file `src/ui/lib/seriesnames.js` is the only file of the web interface that contains names from this profile. All types and properties of the grid come from the mapping and from the schemas.

The page reads all data with SPARQL. It uses the names of the stored graphs, because only they tell the authority of an object.

### Problems of the Mapping
`dsn~ui-series-problems~1`

Status: approved

The page reads the complete mapping of the selected data, and examines it in the browser. It uses the checks of the [rule set](schemas.md#supplied-profiles). It also examines points that the rule set cannot know:

| Point | Error if |
|---|---|
| Object | The selected data does not contain it |
| Authority | The object is in the data of a different authority than the mapping |
| Entry | The data of the profile has no entry for the object at the selected time |
| Property | A user cannot enter it, or the type of the object or the profile does not have it |
| Provider | A different provider of the same group and authority has the same name |

A sum of the shares below 100 % is a warning. All other problems are errors. A problem of a series is in the list one time, and not for each of its targets. All targets of an incorrect series or provider also count as incorrect.

The errors are before the warnings. The list shows 20 problems on each page, for all groups.

The page reads 20,000 series and 20,000 targets at most. If there are more, it tells that the numbers are not correct. The user can then select one authority.

Covers:
- `req~ui-series-problems~1`

Needs: impl, utest

### Coverage of a Group
`dsn~ui-series-coverage~1`

Status: approved

The first group in the alphabet applies until the user selects a different one. The table has one line for each type and property that a target of this group names. Thus a type also has a line if all its targets have errors.

One query for each profile counts the objects and adds their absolute values. An absolute value is necessary, because generation is negative. The browser then subtracts the connected objects. If an object has an entry but no value, it counts only if it has a series.

A query looks for a value only in the data of the authority of the object. This is also the rule for a target. Without it, the service would look for each object in each grid.

We measured a dataset with 20 copies of the grid Svedala: 100 models and 5,540 targets. The coverage was visible after 4 seconds, and a line with 8,780 breakers after 5 seconds. The page sent 10 queries for the coverage.

An object has a series only if all its targets for this property and group are correct. The sum is visible only for units of a power.

On request, the table also contains the other types with the same properties.

Covers:
- `req~ui-series-coverage~1`

Needs: impl, utest

### Gaps of a Type
`dsn~ui-series-gaps~1`

Status: approved

If the user selects a line of the coverage, the page shows two tables below it. The first one has a line for each region, with the largest sum first. If the user selects a region, the second table contains only its objects.

The second table contains the objects without a series, with the largest absolute value first. For true and false, the names decide the sequence. A page has 50 objects.

- The region comes from the links of the container of an object. The package `@cimnemom/hierarchy` knows these links. If no object has a region, the first table is absent.
- The property `Equipment.inService` tells if an object is out of service. If the schemas do not contain it, the filter is absent.
- A query cannot leave out the connected objects without a long list of them. Thus it reads more objects, by the number of the connected ones. The browser then leaves these out.

Covers:
- `req~ui-series-gaps~1`

Needs: impl, utest

### Connect an Object
`dsn~ui-series-connect~1`

Status: approved

"Connect" opens the [form](web-interface-editing.md#form) of a new target. The address contains pairs of a property and its value: the object, the property and the profile. The form uses them as if the user had entered them.

The address also names the mapping of the authority of the object. If this authority has no mapping, the form makes the [first data](web-interface-editing.md#first-data-of-an-independent-profile). The type of the property decides if the target is for a number or for true and false.

Covers:
- `req~ui-series-gaps~1`

Needs: impl, utest

### Values from Series on the Page of an Object
`dsn~ui-series-object~1`

Status: approved

If a target names the object, its page has the section "Values from series". A line contains the series, the property, the group, the share and the sum of all shares of this series for the same property. A sum that is not 100 % has a mark.

One query finds the targets, and one query adds the shares. Without the profile in the schemas, the page sends no query for this.

Covers:
- `req~ui-series-object~1`

Needs: impl, utest

### Series in the Form of an Object
`dsn~ui-series-form~1`

Status: approved

The [form](web-interface-editing.md#form) of an object has the section "Values from series" below the groups of the profiles. It contains one block for each target of this object. The fields and the rules for the values are the same as in the form of a target. The object itself is not a field, because the page already knows it.

- **Visible:** the type must have a number, or a value with true or false, that a user can enter. The section is also visible if a target exists. If the selected data leaves out the mapping of the authority, the section is absent for an object without targets.
- **New target:** it goes to the mapping of the authority of the object. The user selects one of the series in the same mapping.
- **First mapping:** if the authority has no mapping, the page makes the [first data](web-interface-editing.md#first-data-of-an-independent-profile) with the first target. A new mapping contains no series, thus the user can select the series only later. The page tells this.
- **Delete a target:** it stays visible until the user adds the changes, and "Keep" brings it back.
- **Permission:** without a permission for the [internal profile](login.md#internal-profiles), the section shows only the values and the reason.

The page sends the changes of the object and of its targets as one SPARQL update. The service makes one commit for each update, thus it needs no change. An incorrect value of a target also stops the changes of the object.

If the user deletes the object, an option also deletes its targets in the same update. It is initially selected. Without the permission, the option is absent, and the page tells that the targets stay.

Covers:
- `req~ui-series-form~1`

Needs: impl, utest
