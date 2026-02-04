# keycloak-quarkus-demo

End-to-end security practice project:

- Browser **Frontend** authenticates users with **Keycloak** (OIDC + PKCE)
- **order-service** (Quarkus) validates the user token and enforces RBAC
- **order-service** calls **payment-service** using a **client_credentials** token (service-to-service)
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
