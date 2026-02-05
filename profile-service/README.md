# profile-service

Simple profile service for the Keycloak + Quarkus demo.

- Port: `8083`
- Endpoints:
  - `GET /profiles/me` (requires user token)
  - `POST /profiles/events` (requires realm role `PROFILE_WRITE`, payload includes `userId`)

Run:

```powershell
cd profile-service
.\mvnw.cmd quarkus:dev
```
