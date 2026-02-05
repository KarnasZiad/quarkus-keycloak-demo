# keycloak-quarkus-demo

End-to-end security practice project:

- Browser **Frontend** authenticates users with **Keycloak** (OIDC + PKCE)
- **order-service** (Quarkus) validates the user token and enforces RBAC
- **order-service** calls **payment-service** using a **client_credentials** token (service-to-service)
- **order-service** and **payment-service** call **profile-service** for user profile rules (service-to-service and/or user token)
- Optional lab: **OpenLDAP + phpLDAPadmin** and Keycloak **User Federation** (LDAP)

This repo is designed to be runnable locally on Windows.

---

## Architecture

Request flow:

1. User logs in from `frontend/` → gets an access token from Keycloak
2. Frontend calls `GET /orders/pay` on `order-service` with `Authorization: Bearer <user-token>`
3. `order-service` enforces role `ORDER_CALL`, then obtains a **service token** via OIDC client (`client_credentials`)
4. `order-service` calls `GET /pay` on `payment-service` with `Authorization: Bearer <service-token>`
5. `payment-service` enforces role `PAYMENT_CALL`

Roles are read from the Keycloak access token claim path:

- `realm_access.roles`

---

## Multi-environments: dev/test/prod with multiple realms

This demo supports the common approach “**one realm per environment**”:

- `quarkus-realm` (dev)
- `quarkus-test`
- `quarkus-prod`

Why:

- clean separation of users/clients/roles between environments
- easier testing of realm-level config (mappers, IdP, flows) without impacting prod

### A) Import the 3 realms in Keycloak

In [infra/docker-compose.yml](infra/docker-compose.yml), Keycloak starts with `--import-realm` and mounts:

- `infra/realm-export.json` (realm `quarkus-realm`)
- `infra/realm-test.json` (realm `quarkus-test`)
- `infra/realm-prod.json` (realm `quarkus-prod`)

Important (Keycloak behavior):

- import creates a realm only if it does not exist yet
- it will not overwrite an existing realm (so you can keep your local changes)

### B) Switch realm in Quarkus services

All services accept these environment variables:

- `KEYCLOAK_URL` (default: `http://localhost:8080`)
- `KEYCLOAK_REALM` (default: `quarkus-realm`)

Example (PowerShell) to run services against the test realm:

```powershell
$env:KEYCLOAK_REALM = "quarkus-test"
cd order-service; .\mvnw.cmd quarkus:dev
```

Do the same for `payment-service` and `profile-service` if you run them separately.

### C) Switch realm in the frontend

The frontend can select the realm via URL query parameter:

- `http://localhost:5500/?realm=quarkus-test`

It also stores the selected realm in `localStorage` (`kc_realm`) so you don’t have to retype it.

---

## External IdP: Google login + photo (picture)

Keycloak can act as a broker: users authenticate with Google, and Keycloak issues the tokens used by the frontend and services.

Important:

- Identity Providers are configured **per realm**.
- This repository does not store the Google client secret in Git, so the Google IdP is **not** included in the realm import JSON files.
- If you recreated Keycloak with a fresh database/volume, you must re-apply the Google IdP config.

Helper script (uses env vars, no secrets committed):

```powershell
$env:GOOGLE_CLIENT_ID = "..."
$env:GOOGLE_CLIENT_SECRET = "..."
cd infra
./configure-google-idp.ps1 -Realm quarkus-realm
```

Run it again for `quarkus-test` / `quarkus-prod` if you want Google login in those realms.

### A) Create OAuth credentials on Google Cloud

1. Google Cloud Console → APIs & Services
2. Configure OAuth consent screen (if not done)
3. Credentials → Create Credentials → OAuth client ID
4. Application type: **Web application**
5. Add **Authorized redirect URI**:

`http://localhost:8080/realms/quarkus-realm/broker/google/endpoint`

> If your IdP alias is not `google`, replace it in the URL.

You will get a **Client ID** and a **Client Secret**.

### B) Configure the Google Identity Provider in Keycloak

Keycloak Admin Console → Realm `quarkus-realm` → **Identity providers** → **Google**:

- Client ID / Client Secret: from Google Cloud
- Default scopes: `openid profile email`
- (Recommended) First login flow: keep default

After saving, you should see the “Sign in with Google” option on the Keycloak login page.

### C) Import the profile picture into a user attribute

To receive a photo URL, Google provides the standard OIDC claim `picture` (requires `profile` scope).

In Keycloak: Identity providers → Google → **Mappers** → Add mapper:

- Mapper type: **Attribute Importer**
- Claim: `picture`
- User Attribute Name: `picture`

Now Keycloak stores the picture URL as a user attribute on first login.

### D) Expose `picture` to the frontend (two options)

Option 1 (recommended): call Keycloak **UserInfo** from the frontend.

- Endpoint:
  - `GET http://localhost:8080/realms/quarkus-realm/protocol/openid-connect/userinfo`
- Header:
  - `Authorization: Bearer <access-token>`

This repo includes a **Fetch UserInfo** button in the frontend which will display the JSON and set the avatar if `picture` is present.

Important: for `picture` to appear in **UserInfo**, Keycloak must map the stored user attribute into a claim for the `frontend` client.

- Keycloak → Clients → `frontend` → **Client scopes / Mappers**
- Add protocol mapper:
  - Mapper type: **User Attribute**
  - User Attribute: `picture`
  - Token Claim Name: `picture`
  - Claim JSON Type: `String`
  - Add to userinfo: `ON`

Option 2: emit the user attribute into the token (so the frontend reads `tokenParsed.picture`).

- Keycloak → Clients → `frontend` → **Client scopes / Mappers**
- Add protocol mapper:
  - Mapper type: **User Attribute**
  - User Attribute: `picture`
  - Token Claim Name: `picture`
  - Claim JSON Type: `String`
  - Add to access token: `ON` (and/or ID token)
  - (Optional) Add to userinfo: `ON`

> Note: keeping tokens minimal is usually better; UserInfo is a clean place for “profile UI” data.

### Troubleshooting: “I don’t see the Google button on login”

- The Google button does **not** appear on the **Keycloak Admin Console** login (`/admin`). It appears on **realm** logins for applications.
  - Quick test URL: `http://localhost:8080/realms/quarkus-realm/account/`
- Ensure the provider is configured and visible:
  - Admin Console → Realm `quarkus-realm` → Identity providers → Google
  - `Enabled = ON`
  - `Hide on login page = OFF`
- If you are already logged in (SSO), you might not see the login screen at all.
  - Use **Logout**, an incognito window, or clear Keycloak cookies.
- This repository’s realm import does **not** include Google IdP by default (because it would require storing the Google client secret). You must configure it in the Admin Console.

### Troubleshooting: “I logged in with Google but I don’t see the avatar”

- First check what the frontend receives:
  - Click **Fetch UserInfo** and inspect the JSON. If there is no `picture`, Keycloak is not emitting it.
- Ensure Google provides it:
  - Identity providers → Google → Default scopes should include `profile` (this demo requests `openid profile email`).
- Ensure Keycloak stores it on the user:
  - Identity providers → Google → Mappers → **Attribute Importer**: claim `picture` → user attribute `picture`
  - Users → your user → Attributes: verify there is a `picture` attribute.
    - If the user existed before you added the mapper, delete the user (demo only) and login again to re-import.
- Ensure Keycloak exposes it to the `frontend` client:
  - Clients → `frontend` → add **User Attribute** protocol mapper for `picture` with **Add to userinfo = ON** (and/or add to tokens).

---

## Keycloak clustering & high availability (local)

This repo includes a **separate** Docker Compose file for a **2-node Keycloak cluster** behind a **load balancer**, backed by a shared **PostgreSQL** database.

Important:

- Your default setup in [infra/docker-compose.yml](infra/docker-compose.yml) uses `start-dev`, which **disables distributed caches** (`--cache=local`) and therefore is **not a real cluster**.
- The HA setup does **not** overwrite your current setup. It runs on a different port (`8180`) to avoid breaking anything.

### A) Start the HA stack

From the repo root:

```powershell
cd infra
docker compose -p keycloak-ha -f docker-compose.ha.yml up -d
```

Access Keycloak through the load balancer:

- `http://localhost:8180`

Test the demo against the HA Keycloak (without changing code):

- Frontend: add `keycloakUrl` in the URL, for example:
  - `...?keycloakUrl=http://localhost:8180&realm=quarkus-realm`
  - (Supported aliases: `keycloakUrl` or `kcUrl`)
- Quarkus services: set `KEYCLOAK_URL` to `http://localhost:8180` when starting the services.

### B) Verify the cluster formed

Keycloak/Infinispan logs show a cluster view when nodes join/leave. Look for log id `ISPN000094`.

```powershell
docker compose -p keycloak-ha -f docker-compose.ha.yml logs --since=5m keycloak-1 | Select-String -Pattern "ISPN000094" -CaseSensitive:$false
docker compose -p keycloak-ha -f docker-compose.ha.yml logs --since=5m keycloak-2 | Select-String -Pattern "ISPN000094" -CaseSensitive:$false
```

### C) Stop the HA stack

```powershell
cd infra
docker compose -p keycloak-ha -f docker-compose.ha.yml down
```

If you also want to remove the HA database volume (this resets the HA Keycloak data):

```powershell
docker compose -p keycloak-ha -f docker-compose.ha.yml down -v
```

---

## Components

### Frontend

- Folder: `frontend/`
- Tech: static HTML/CSS/JS + `keycloak-js@24.0.1`
- Auth:
  - OIDC Authorization Code + PKCE (`pkceMethod: "S256"`)
  - Silent SSO check via `silent-check-sso.html`

### order-service

- Folder: `order-service/`
- Port: `8081`
- Quarkus: `3.31.1` (Java `21`)
- Security:
  - OIDC resource server (`quarkus-oidc`)
  - Service-to-service token (`quarkus-oidc-client`)
  - RBAC with `@RolesAllowed("ORDER_CALL")`

Main protected endpoint:

- `GET http://localhost:8081/orders/pay`

### payment-service

- Folder: `payment-service/`
- Port: `8082`
- Quarkus: `3.31.1` (Java `21`)
- Security:
  - OIDC resource server (`quarkus-oidc`)
  - RBAC with `@RolesAllowed("PAYMENT_CALL")`

Main protected endpoint:

- `GET http://localhost:8082/pay`

### profile-service

- Folder: `profile-service/`
- Port: `8083`
- Quarkus: `3.31.1` (Java `21`)
- Purpose: user profile + rules used by other services

Main endpoints:

- `GET http://localhost:8083/profiles/me`
- `POST http://localhost:8083/profiles/events`

### Infra (Keycloak + LDAP lab)

- Folder: `infra/`
- Docker Compose: `infra/docker-compose.yml`

Services:

- Keycloak: `http://localhost:8080` (container `quay.io/keycloak/keycloak:24.0.1`)
- OpenLDAP: `ldap://localhost:1389` (container `osixia/openldap:1.5.0`)
- phpLDAPadmin: `https://localhost:8090` (container `osixia/phpldapadmin:0.9.0`)

> Note: phpLDAPadmin is exposed on **HTTPS** (`8090:443`). HTTP on port 80 returns 403 in this image.

---

## Prerequisites

- Java 21
- Docker Desktop
- (Optional) VS Code Live Server extension, or any static file server for the frontend

---

## Quickstart (recommended order)

### 1) Start Keycloak + LDAP (Docker)

From the repo root:

```powershell
cd infra
docker compose up -d
```

Keycloak Admin Console:

- URL: `http://localhost:8080/admin`
- Admin user: `admin`
- Password: `admin`

The realm is imported automatically on startup:

- Realm file: `infra/realm-export.json`
- Realm name: `quarkus-realm`

### 2) Run payment-service

```powershell
cd payment-service
.\mvnw.cmd quarkus:dev
```

Service URL:

- `http://localhost:8082`

### 3) Run order-service

```powershell
cd order-service
.\mvnw.cmd quarkus:dev
```

Service URL:

- `http://localhost:8081`

### 4) Run the frontend

### (Optional) Run profile-service

```powershell
cd profile-service
.\mvnw.cmd quarkus:dev
```

Serve the `frontend/` folder with a static server.

Examples:

- VS Code Live Server (common): open `frontend/index.html` → “Go Live” (often uses `http://localhost:5500`)
- Or Python:

```powershell
cd frontend
python -m http.server 5500
```

Open:

- `http://localhost:5500`

Click **Login**, then **Call Order Service**.

---

## Keycloak realm (what’s configured)

Realm: `quarkus-realm`

### Clients

Defined in `infra/realm-export.json`:

- `frontend` (public client)
  - Root URL: `http://localhost:5500`
  - Redirect URIs include `http://localhost:5500/*`, `http://127.0.0.1:5500/*`, and a few additional local ports
  - Adds audience mappers for `order-service` and `payment-service`

- `order-service` (confidential)
  - Secret: `ORDER_SECRET`
  - Service accounts enabled: `true`

- `payment-service` (confidential)
  - Secret: `PAYMENT_SECRET`
  - Service accounts enabled: `true`

### Realm roles

Configured roles:

- `ORDER_VIEW`, `ORDER_CALL`
- `PAYMENT_VIEW`, `PAYMENT_CALL`
- `SUPPORT`, `ADMIN`

### Pre-created users

All demo users use password: `demo` (see `infra/realm-export.json`).

Examples:

- `youssef.amine` → `ORDER_CALL`
- `karim.haddad` → `PAYMENT_CALL`
- `fatima.ziadi` → `ORDER_CALL` + `PAYMENT_CALL`
- `admin.mahdi` → `ADMIN` + `SUPPORT`

Service account:

- `service-account-order-service` has role `PAYMENT_CALL` so `order-service` can call `payment-service`.

---

## Service configuration details

### order-service OIDC

See `order-service/src/main/resources/application.properties`:

- Runs on `8081`
- Validates tokens using:
  - `quarkus.oidc.auth-server-url=http://localhost:8080/realms/quarkus-realm`
  - `quarkus.oidc.client-id=order-service`
  - `quarkus.oidc.credentials.secret=ORDER_SECRET`
- Role extraction:
  - `quarkus.oidc.roles.role-claim-path=realm_access/roles`
- Service-to-service token:
  - `quarkus.oidc-client.grant.type=client`
  - `quarkus.oidc-client.client-id=order-service`
- Calls payment-service at:
  - `quarkus.rest-client.payment.url=http://localhost:8082`

### payment-service OIDC

See `payment-service/src/main/resources/application.properties`:

- Runs on `8082`
- Validates tokens using:
  - `quarkus.oidc.auth-server-url=http://localhost:8080/realms/quarkus-realm`
  - `quarkus.oidc.client-id=payment-service`
  - `quarkus.oidc.credentials.secret=PAYMENT_SECRET`
- Role extraction:
  - `quarkus.oidc.roles.role-claim-path=realm_access/roles`

---

## API endpoints and required roles

- `order-service`
  - `GET /orders/pay` → requires `ORDER_CALL`

- `payment-service`
  - `GET /pay` → requires `PAYMENT_CALL`

---

## LDAP lab (OpenLDAP + federation)

### LDAP tree

Base DN:

- `dc=demo,dc=local`

Users OU:

- `ou=people,dc=demo,dc=local`

Seed data file:

- `infra/ldap/custom/01-bootstrap.ldif`
  - users: `alice`, `bob`
  - password: `demo`

### phpLDAPadmin

- URL: `https://localhost:8090`
- Host configured to talk to container `openldap`

### Import the LDIF (if you need to re-seed)

OpenLDAP data is stored in Docker named volumes, so it persists across restarts.

If you want to start from scratch:

```powershell
cd infra
docker compose down -v
docker compose up -d
```

Then import the LDIF manually from this repo into the running container:

```powershell
cd infra
# Copy the LDIF into the container
$openldapContainerId = docker compose ps -q openldap
docker cp .\ldap\custom\01-bootstrap.ldif "${openldapContainerId}:/tmp/01-bootstrap.ldif"

# Import it
docker compose exec openldap ldapadd -x -D "cn=admin,dc=demo,dc=local" -w admin -f /tmp/01-bootstrap.ldif
```

Verify:

```powershell
docker compose exec openldap ldapsearch -x -D "cn=admin,dc=demo,dc=local" -w admin -b "ou=people,dc=demo,dc=local" "(uid=alice)" dn
```

### Keycloak: User Federation (LDAP)

In Keycloak Admin Console:

- Realm: `quarkus-realm`
- Menu: **User federation** → **Add provider** → **ldap**

Recommended settings for this lab (OpenLDAP):

- Connection URL: `ldap://openldap:389`
- Bind DN: `cn=admin,dc=demo,dc=local`
- Bind Credential: `admin`
- Users DN: `ou=people,dc=demo,dc=local`
- Username LDAP attribute: `uid`
- RDN LDAP attribute: `uid`
- UUID LDAP attribute: `entryUUID`
- User Object Classes: `inetOrgPerson`
- Search Scope: `One Level`
- StartTLS: `Off`
- Use Truststore SPI: `Never`

Then:

- **Test connection**
- **Test authentication**
- **Synchronize all users** (optional)

Important UI detail:

- On the **Users** page, the list can look empty. Search for `*` or a specific user like `alice`.

---

## Troubleshooting

### Frontend can’t login

- Ensure Keycloak is up: `http://localhost:8080`
- Ensure you serve frontend on a URL that’s in Keycloak client `frontend` redirect URIs (commonly `http://localhost:5500/*`).

### 401/403 when calling `order-service`

- Confirm you are logged in and the request includes `Authorization: Bearer <token>`
- Use a user with role `ORDER_CALL` (e.g. `youssef.amine` / password `demo`)

### `order-service` can’t call `payment-service`

- Confirm `payment-service` is running on `8082`
- Confirm `service-account-order-service` has role `PAYMENT_CALL` in the realm

### phpLDAPadmin returns 403

- Use **HTTPS**: `https://localhost:8090/`

### LDAP federation shows no users

- Search for `*` on the Keycloak **Users** page
- Verify `Users DN` is `ou=people,dc=demo,dc=local`

---

## Useful URLs

- Keycloak: `http://localhost:8080`
- Keycloak Admin: `http://localhost:8080/admin`
- order-service: `http://localhost:8081/orders/pay`
- payment-service: `http://localhost:8082/pay`
- phpLDAPadmin: `https://localhost:8090`

---

## Notes

- This project intentionally uses localhost URLs for clarity.
- Client secrets are demo-only and stored in the realm import for convenience.
