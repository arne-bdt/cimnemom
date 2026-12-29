# Design: Names, Units and Profiles

The requirements are in [web-interface-names.md](../requirements/web-interface-names.md). The general design is in [web-interface.md](web-interface.md).

### Names and Their Description
`dsn~ui-terms~1`

Status: approved

The page makes a readable name from the CIM name: `Switch.normalOpen` becomes "Normal open". Symbols from electrical engineering stay, for example `r` and `bch`. If two properties of one list get the same name, both also show their class.

A name with a dotted line opens a card with the description from the schema. The card opens below the pointer, or if the user selects the name. The key Escape closes it. If profiles describe a name in different ways, the card shows each description with its profiles. The page of an object shows the description from the profile of the value. There is one card for the complete page, and the page reads the descriptions of all its names with one query.

The [setting](settings.md#settings-in-the-service) `names` selects the readable names or the CIM names.

Covers:
- `req~ui-terms~1`

Needs: impl, utest

### Units and Numbers
`dsn~ui-units~2`

Status: approved

The unit comes from the parts `unit` and `multiplier` of the datatype in the schema. The page shows its usual symbol, for example `Ω` for `ohm`.

In a table with objects, the header contains the unit. If all values of a column are very small or very large, the page selects a different prefix, for example mS for S. This prefix applies to the complete column. For one value on a page, the unit is next to the number. The field of a form always uses the unit of the schema, because the user enters the stored value. If the tables show a different prefix, the text below the field shows the same value with this prefix.

Numbers are at the right side of their column.

Covers:
- `req~ui-units~1`

Needs: impl, utest

### Values in per Unit
`dsn~ui-per-unit~1`

Status: approved

The page of an object shows a value in per unit next to the physical value. The unit in the schema selects the base value:

| Unit | Base value |
|---|---|
| W, VA, var | The base power S |
| V | The base voltage U |
| Ω | U² / S |
| S | S / U² |
| A | S / (√3 · U) |

The base power is a [setting](settings.md) of the user. Its initial value is 100 MVA. If it is 0, the page shows no values in per unit.

The base voltage is the nominal voltage of the `BaseVoltage` to which the object leads. If the object has no own link, the page follows the links to its voltage level, its node or its equipment. A transformer has a different base voltage for each winding, thus only its ends have values in per unit for impedances. If there is no base voltage, only powers have a value in per unit. The tooltip contains the base values.

These values are only for reading. Forms, tables, files and queries use the physical values.

Covers:
- `req~ui-per-unit~1`

Needs: impl, utest

### Keywords of the Profiles
`dsn~ui-profiles~1`

Status: approved

The keyword is next to the name of the property. It comes from the graph that contains the value. If the profile that creates the object contains the property, its keyword applies. If no object of the page has a value, the page shows all profiles whose schema contains the property.

The form has one group for each profile, thus its fields have no keyword of their own. The heading of the group stays visible while the user moves through its fields.

In the list of the types, a gray keyword names a profile that only describes these objects.

Covers:
- `req~ui-profiles~1`

Needs: impl, utest

### Labels for Objects without a Name
`dsn~ui-names~2`

Status: approved

The page makes a label from the type and the name of an object to which this object refers. An example is "Sv voltage of North 110". The label is in italics. If there is no such object, the page shows the identifier.

If the object also refers to a [property of a schema](web-interface-editing.md#input-for-a-property), the label contains all of its links. An example is "Number target of Load 1 (p, PLAN.1)". The first name is the object that has the property.

The page makes these labels for 400 objects at most, because a drawing or a report can contain thousands of them. In a list of changes, the search and the sequence use the labels of 1,000 objects at most. With more objects, only the visible rows have a label.

Data without a time does not tell which grid contains the names. The page then reads the newest data of the same authority.

Covers:
- `req~ui-names~2`

Needs: impl, utest

### Usual Columns
`dsn~ui-columns~1`

Status: approved

The file `src/ui/lib/keys.js` contains a list of properties in the sequence of their importance. A table shows the first six of them that the schema contains for the type. If the list contains none of them, it shows the first properties of the schema.

This list is only a proposal. It is the only location in the pages that names properties of CIM. All other properties are also available.

The [setting](settings.md#settings-in-the-service) `columns` keeps the selection of the user for each type. The service sorts all objects of the type, and not only the visible page.

Covers:
- `req~ui-columns~1`

Needs: impl, utest

### Card with the Values of an Object
`dsn~ui-preview~1`

Status: approved

The card of a link shows the name, the type and the first seven [usual properties](#usual-columns). It opens a short time after the user moves the pointer to the link. If only the page moves below the pointer, no card opens, because it can cover the content. The page reads the values only then. Previews in the same context use the same information about the context.

Covers:
- `req~ui-preview~1`

Needs: impl, utest

### Decimals of a Column
`dsn~ui-decimals~1`

Status: approved

All numbers of a column get the same number of decimals. The largest number of the page gets five digits, and there are never more decimals than in the data. For example, a column with 749.661 and 56.2244 shows 749.66 and 56.22.

A small number that would become zero keeps its own digits. If a number has more than seven digits before the decimal point, all numbers keep their own decimals.

The switch "Show all digits" shows the numbers without this limit. The complete number is also visible when the pointer is on it. A field for an input always contains the complete number.

Covers:
- `req~ui-decimals~1`

Needs: impl, utest
