# PayLedger Multi-Realm Keycloak Authentication Setup

PayLedger is a **Spring Boot modular monolith** (`com.bridgelabz.payledger`) integrating two isolated Keycloak realms in a single application without splitting into microservices or exposing Keycloak administrative credentials to the React SPA.

---

## 1. Identity Responsibility Split

| Keycloak Owns | PayLedger Owns |
| --- | --- |
| User authentication & SSO sessions | Customer registration workflow |
| Password storage & management (no plaintext passwords in PostgreSQL) | OTP generation & verification (Redis, **5-minute** expiry) |
| Realm roles (`CUSTOMER`, `MERCHANT`, staff roles) | Failed OTP lockout (**3** max attempts, **30-minute** lock) |
| Access/ID token issuance (OIDC + PKCE `S256`) | Customer profile, KYC, merchant onboarding, maker-checker & business authorization |

---

## 2. Realms & Clients Configured

Realm import files live in `docker/keycloak/`:

- `docker/keycloak/payledger-customer-realm.json` (`payledger-customer`)
  - Roles: `CUSTOMER`, `MERCHANT`
  - Public SPA client: `payledger-customer-web` (OIDC Standard Flow, PKCE `S256`, Direct Access Grants disabled, Implicit disabled, redirect `http://localhost:5173/*`, web origin `http://localhost:5173`)
  - Access token audience mapper: `payledger-api` (`access.token.claim=true`, `id.token.claim=false`)
  - Backend-only confidential service client: `payledger-backend-admin` (`client_credentials`, `realm-management` user roles)
  - Dev users: `customer_test` (`Customer@123`, `CUSTOMER`), `merchant_test` (`Merchant@123`, `MERCHANT`)

- `docker/keycloak/payledger-staff-realm.json` (`payledger-staff`)
  - Roles: `PLATFORM_ADMIN`, `OPERATIONS_MAKER`, `OPERATIONS_CHECKER`, `COMPLIANCE_OFFICER`, `FINANCE_OFFICER`, `AUDITOR`
  - Public SPA client: `payledger-staff-web` (OIDC Standard Flow, PKCE `S256`, Direct Access Grants disabled, Implicit disabled)
  - Access token audience mapper: `payledger-api`
  - Dev users:
    - `admin_test` (`Admin@123`, `PLATFORM_ADMIN`)
    - `maker_test` (`Maker@123`, `OPERATIONS_MAKER`)
    - `checker_test` (`Checker@123`, `OPERATIONS_CHECKER`)
    - `compliance_test` (`Compliance@123`, `COMPLIANCE_OFFICER`)
    - `finance_test` (`Finance@123`, `FINANCE_OFFICER`)
    - `auditor_test` (`Auditor@123`, `AUDITOR`)

---

## 3. Spring Boot Dependencies & Configuration Explained

- **`spring-boot-starter-oauth2-resource-server`** (added to `pom.xml`, version managed by `spring-boot-starter-parent:4.2.0`): Provides stateless JWT validation (`JwtIssuerAuthenticationManagerResolver`, `NimbusJwtDecoder`, `OAuth2TokenValidator`). No deprecated Keycloak adapters and no `oauth2-client` (React handles OIDC login).
- **Existing `spring-boot-starter-security` & `spring-boot-starter-validation`**: Enforces stateless `SecurityFilterChain`, `@EnableMethodSecurity` (`@PreAuthorize`), CORS, and validated `@ConfigurationProperties`.
- **`src/main/resources/application.yml`**:
  - `server.port=${SERVER_PORT:8080}`
  - `app.security.keycloak.customer-issuer=${KEYCLOAK_CUSTOMER_ISSUER:http://localhost:8180/realms/payledger-customer}`
  - `app.security.keycloak.staff-issuer=${KEYCLOAK_STAFF_ISSUER:http://localhost:8180/realms/payledger-staff}`
  - `app.security.keycloak.audience=${KEYCLOAK_API_AUDIENCE:payledger-api}`
  - `app.security.keycloak.admin.*` (server-side service client credentials via env vars; never exposed to React)
  - `app.cors.allowed-origin=${CORS_ALLOWED_ORIGIN:http://localhost:5173}`

---

## 4. Docker Compose Commands & Troubleshooting

### Start Infrastructure (PostgreSQL, Kafka, Redis, Mailpit, Keycloak)
```powershell
cd d:\Project\payledger\payledger
copy .env.example .env
docker compose up -d
```

### Start Only Keycloak & Mailpit
```powershell
docker compose up -d mailpit keycloak
```

### Inspect & Troubleshoot Keycloak
```powershell
# Check container status & healthcheck
docker compose ps

# Follow Keycloak startup and realm import logs
docker compose logs -f keycloak

# Verify OIDC discovery documents are reachable
curl http://localhost:8180/realms/payledger-customer/.well-known/openid-configuration
curl http://localhost:8180/realms/payledger-staff/.well-known/openid-configuration
```

### Stop & Reset Keycloak Storage
Because `kcdata` persists Keycloak's H2 database across restarts, `--import-realm` only imports realms that do not already exist in `kcdata`. If you modify `docker/keycloak/*.json` and want a clean re-import in development:
```powershell
docker compose stop keycloak
docker compose rm -f keycloak
docker volume rm payledger_kcdata
docker compose up -d keycloak
```

Stop all infrastructure:
```powershell
docker compose down
```

---

## 5. Running the Spring Boot Application Locally

Ensure JDK 25 is selected (the repo targets `<java.version>25</java.version>`):
```powershell
cd d:\Project\payledger\payledger
$env:JAVA_HOME = "C:\Users\Indhu\.jdks\openjdk-25.0.2"
.\mvnw.cmd test
.\mvnw.cmd spring-boot:run
```

Verify public endpoint:
```powershell
curl http://localhost:8080/api/v1/public/health
```

---

## 6. Production Keycloak Hardening (Do NOT Use `start-dev`)

In production, replace `start-dev` with an optimized, TLS-secured, PostgreSQL-backed Keycloak deployment:

```yaml
command: ["start", "--optimized"]
environment:
  KC_DB: postgres
  KC_DB_URL: jdbc:postgresql://<prod-db-host>:5432/keycloak
  KC_DB_USERNAME: <kc_db_user>
  KC_DB_PASSWORD: <kc_db_secret>
  KC_HOSTNAME: https://auth.payledger.example.com
  KC_PROXY_HEADERS: xforwarded
  KC_HTTP_ENABLED: "false"
  KC_HTTPS_CERTIFICATE_FILE: /etc/x509/https/tls.crt
  KC_HTTPS_CERTIFICATE_KEY_FILE: /etc/x509/https/tls.key
  KC_BOOTSTRAP_ADMIN_USERNAME: <rotatable-admin-user>
  KC_BOOTSTRAP_ADMIN_PASSWORD: <strong-secret-from-vault>
```

- Disable `--import-realm` with static dev passwords in production.
- Configure HTTPS everywhere (`sslRequired: "all"`), rotate client secrets via a secret manager, and restrict Keycloak Admin API network access strictly to the PayLedger backend.

---

## 7. React OIDC Integration Reference (PKCE `S256`)

For the React frontend (`http://localhost:5173`), use `oidc-client-ts` with `response_type: 'code'` (PKCE `S256` enabled automatically) and **never** include Keycloak admin credentials or `client_secret`:

```ts
// oidcConfig.ts
import { UserManager, WebStorageStateStore } from 'oidc-client-ts';

export const customerUserManager = new UserManager({
  authority: 'http://localhost:8180/realms/payledger-customer',
  client_id: 'payledger-customer-web',
  redirect_uri: 'http://localhost:5173/callback',
  post_logout_redirect_uri: 'http://localhost:5173/',
  response_type: 'code',
  scope: 'openid profile email',
  userStore: new WebStorageStateStore({ store: window.sessionStorage }),
});

export const staffUserManager = new UserManager({
  authority: 'http://localhost:8180/realms/payledger-staff',
  client_id: 'payledger-staff-web',
  redirect_uri: 'http://localhost:5173/callback',
  post_logout_redirect_uri: 'http://localhost:5173/',
  response_type: 'code',
  scope: 'openid profile email',
  userStore: new WebStorageStateStore({ store: window.sessionStorage }),
});
```

Always send `user.access_token` (never `user.id_token`) in `Authorization: Bearer <access_token>` calls to `http://localhost:8080/api/v1/...`, and guard routes in `ProtectedRoute` by both active realm (`customer` vs `staff`) and `realm_access.roles`.
