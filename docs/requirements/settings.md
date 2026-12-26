# Requirements: Settings of the Users

The page for the settings is a part of the [web interface](web-interface.md).

### Settings of a User
`req~user-settings~1`

Status: approved

The server must keep the settings of each user for the web interface. The same settings must apply on each computer of the user.

Without a login, the server does not know the user. Then the browser must keep the settings.

Covers:
- `feat~web-interface~1`

Needs: dsn

### Defaults for All Users
`req~default-settings~1`

Status: approved

A model administrator must select the default of each setting, and if users can change it.

If users cannot change a setting, the default must apply to all users. The server must keep the own values of the users, and use them again when an administrator permits changes.

Covers:
- `feat~web-interface~1`
- `feat~permissions~1`

Needs: dsn
