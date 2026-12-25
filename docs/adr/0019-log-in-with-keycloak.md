# 19. Log in with Keycloak and OpenID Connect

Date: 2026-12-25

## Status

Accepted

## Context

Users must log in with accounts from Google, from Microsoft or from a directory (`req~single-login~1`), and programs need the same permissions (`req~program-login~1`). The project owner selected Keycloak.

## Options

1. The NMM service uses only OpenID Connect, and Keycloak connects all sources of accounts. The disadvantage is one more service with its own database.
2. The NMM service connects to Google, Microsoft and LDAP itself, with Spring Security. The disadvantage is that cimnemom then sees passwords, and each source needs its own code and settings.
3. A proxy before the service does the login. The disadvantage is that the service must trust headers. If the network has an error, each client can write them.

For the browser, the tokens can be in the page or in the service. In the page, an incorrect script can read them.

## Decision

We will use option 1. The tokens stay in the NMM service, and the browser gets a session cookie. The login is a part that an operator adds. Without it, one person can use cimnemom on one computer.

## Consequences

- Rules for passwords, a second factor and limits for login attempts are settings of Keycloak.
- A different server with OpenID Connect can replace Keycloak if it supplies the claims `roles` and `groups`.
- A person who logs in with Google or Microsoft for the first time has no role, and thus sees nothing. An administrator must give a role.
- In a network, a proxy must add TLS before the two services.
- A session exists in the memory of one instance. After a restart, the browser logs in again without a new password.
