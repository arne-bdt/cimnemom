# Design: Settings of the Users

The requirements are in [settings.md](../requirements/settings.md).

### Settings in the Service
`dsn~user-settings~5`

Status: approved

| Request | Function |
|---|---|
| `GET /settings` | All settings of the user: the value, the default, and if the user can change it |
| `PUT /settings/{name}` | Select an own value. The body is the value as JSON. |
| `DELETE /settings/{name}` | Use the default again |
| `PUT /settings/{name}/default` | Select the default. The body is `{"value":…,"canChange":true}`. |

| Setting | Values | Initial default |
|---|---|---|
| `appearance` | `system`, `light`, `dark` | `system` |
| `automatic-reload` | The list of the pages that reload after a change | empty |
| `names` | `readable`, `cim` | `readable` |
| `columns` | The selected properties for each type: 200 types and 50 properties for each type at most | empty |
| `base-power` | The base power for [values in per unit](web-interface-names.md#values-in-per-unit) in MVA, from 0 to 1,000,000 | 100 |
| `calculation` | The last module, and the changed parameters of each [module](power-flow.md#modules-in-the-configuration) | empty |
| `menu` | The groups of the [menu](web-interface.md#entries-of-the-menu) that stay open: 10 groups at most | empty |

The service accepts no other settings and no other values. Each user can change only the own settings. The last request needs the right CONFIGURE, and the [security log](security-log.md) contains it.

If `canChange` is false, the service rejects own values with the status 403. It does not delete the existing ones.

Without a login, the service has only the defaults. It rejects own values.

Covers:
- `req~user-settings~1`
- `req~default-settings~1`

Needs: impl, utest
