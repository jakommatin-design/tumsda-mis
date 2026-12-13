# TUMSDA MIS

TUMSDA MIS uses a Windows desktop client built with Electron + React + TypeScript and a Java 21 Spring Boot REST API. The older Swing preview remains as a separate legacy reference.

## Current status

- `desktop/` contains the Electron/React workspace, sign-in/first-admin setup, member profiles, contributions, a month-view events calendar, audit history, a richer local settings center, and workspaces for finance, expenses, attendance, assets, ministries/departments, reports, the structured CMS, and documents.
- `backend/` contains the Java 21 Spring Boot API, opt-in MySQL/Flyway setup, signed JWT access tokens with rotating refresh sessions, granular permission checks, church-scoped module APIs, and audit entries.
- Authentication uses signed HS256 JWT access tokens (30 minutes) with opaque, hashed, single-use rotating refresh tokens (30-day absolute expiry). The access JWT is also checked against its active database session so logout, refresh rotation, and administrator password/permission changes revoke access immediately. Five failed sign-ins for the same normalized username and source IP within 15 minutes trigger a 15-minute lockout; only a hash of that pair is stored.
- The signed-in overview uses permission-checked live people, giving, and upcoming-event data. Reports support date filters, CSV downloads that open in Excel, and print-to-PDF; these remain operational summaries, not audited statements or native XLSX exports.
- These are operational first-pass workflows, **not a production-ready MIS**. Giving receipts/reversals and paid expenses now create balanced, source-linked ledger entries after church staff configure explicit account mappings; expense posting is cash-basis at payment. CMS publication is local and is not synced to the separate public website. Reports are operational summaries, not audited statements. The migrations target a fresh disposable development database only; they are not an approved migration plan for an existing church database or the separate downloaded project.
- The legacy Swing preview can still be run separately with `mvn exec:java` from the project root.

## Run the modernization shell on Windows

Start the Java API in one PowerShell window:

```powershell
cd 'C:\Users\arnol\Desktop\TUMSDA-MIS\backend'
mvn spring-boot:run
```

In a second PowerShell window, install the desktop dependencies once and launch Electron:

```powershell
cd 'C:\Users\arnol\Desktop\TUMSDA-MIS\desktop'
npm install --package-lock=false
npm run dev
```

The current `desktop/package-lock.json` is inconsistent after interrupted installs, so use `--package-lock=false` for now; a clean, pinned lockfile remains a follow-up. If npm 11 blocks install scripts, first review them with `npm install-scripts ls`, then approve only the required packages (`electron`, `electron-winstaller`, `esbuild`) if you accept their setup/download behavior.

The API health endpoint is `http://127.0.0.1:8080/api/v1/health`. It binds to loopback by default; set `TUMSDA_API_ADDRESS` only when intentionally exposing it on another interface. To build the renderer, run `npm run build` from `desktop`; to create a Windows NSIS installer, run `npm run dist` after installing the dependencies. Without an organization-owned code-signing certificate, this installer is unsigned and will show Windows trust warnings; the build does not publish or auto-update the application.

## Local database and account setup

This procedure is for a **disposable, empty local MySQL 8.0.17+ database**, not a production or previously initialized database. Flyway migrations `V1`–`V10` apply identity/member, giving, events, operations, finance posting, profile/baptism fields, ministry hierarchy, owner-linked documents, structured CMS fields, and non-destructive document archival. Do not point them at the downloaded candidate database or any database containing existing church records. Existing-data migration requires a separately reviewed backup, schema comparison, and migration plan.

An authorized MySQL administrator/DBA should first create the database and two least-privilege accounts. Change the example passwords and host to match your local security policy; do not grant broad privileges such as `DROP` to either application account.

```sql
CREATE DATABASE tumsda_mis CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE USER 'tumsda_app'@'127.0.0.1' IDENTIFIED BY 'REPLACE_WITH_A_LONG_UNIQUE_PASSWORD';
CREATE USER 'tumsda_migrator'@'127.0.0.1' IDENTIFIED BY 'REPLACE_WITH_ANOTHER_LONG_UNIQUE_PASSWORD';
GRANT SELECT, INSERT, UPDATE ON tumsda_mis.* TO 'tumsda_app'@'127.0.0.1';
GRANT SELECT, INSERT, UPDATE, CREATE, ALTER, INDEX, REFERENCES ON tumsda_mis.* TO 'tumsda_migrator'@'127.0.0.1';
```

In the PowerShell window that will run the backend, set connection values for that window only. Replace both password placeholders with the values used when creating the MySQL accounts.

```powershell
$env:TUMSDA_DATABASE_ENABLED = 'true'
$env:TUMSDA_DB_URL = 'jdbc:mysql://127.0.0.1:3306/tumsda_mis?serverTimezone=UTC&sslMode=DISABLED'
$env:TUMSDA_DB_USERNAME = 'tumsda_app'
$env:TUMSDA_DB_PASSWORD = 'REPLACE_WITH_THE_APP_PASSWORD'
$env:TUMSDA_MIGRATION_DB_URL = $env:TUMSDA_DB_URL
$env:TUMSDA_MIGRATION_DB_USERNAME = 'tumsda_migrator'
$env:TUMSDA_MIGRATION_DB_PASSWORD = 'REPLACE_WITH_THE_MIGRATOR_PASSWORD'

$tokenBytes = New-Object byte[] 32
$rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
$rng.GetBytes($tokenBytes)
$setupToken = [Convert]::ToBase64String($tokenBytes)
$env:TUMSDA_SETUP_TOKEN = $setupToken
Set-Clipboard -Value $setupToken
$rng.Dispose()

$jwtBytes = New-Object byte[] 48
$jwtRng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
$jwtRng.GetBytes($jwtBytes)
$env:TUMSDA_AUTH_JWT_SECRET = [Convert]::ToBase64String($jwtBytes)
$jwtRng.Dispose()

# Optional: authenticated Cloudinary storage for member profile photos.
# Set these privately in the backend process; never expose them to the desktop renderer.
$env:CLOUDINARY_CLOUD_NAME = 'REPLACE_WITH_CLOUD_NAME'
$env:CLOUDINARY_API_KEY = 'REPLACE_WITH_API_KEY'
$env:CLOUDINARY_API_SECRET = 'REPLACE_WITH_API_SECRET'

cd 'C:\Users\arnol\Desktop\TUMSDA-MIS\backend'
mvn spring-boot:run
```

Keep `TUMSDA_AUTH_JWT_SECRET` private and stable across backend restarts; store it in an approved secrets manager for deployment. If it is unset, the API generates an in-memory key and logs a warning; access tokens then become invalid after an API restart. Rotating the key also signs out all users. On the first run, start the desktop in another PowerShell window with `npm run dev`, paste the clipboard token into the setup screen, and create the first administrator. Then stop the backend with `Ctrl+C`, clear the one-time token from the backend PowerShell session (`Remove-Item Env:TUMSDA_SETUP_TOKEN`, `Remove-Variable setupToken,tokenBytes,rng`, and `Set-Clipboard -Value ''`), and restart `mvn spring-boot:run` from the same window so the signing key remains available. The administrator can then sign in and use **Administration → Users and permissions** to create accounts and grant access.

### Module permissions

Grant only the keys a person needs; the API checks each permission on every protected endpoint, and records are restricted to the signed-in user's church.

- **General ledger:** `finance.read` lists accounts, journals, source mappings, and ledger activity; `finance.write` creates accounts/journal drafts and configures mappings; `finance.post` posts balanced manual drafts. A user who creates journals also needs `finance.read` to select accounts and review entries. Journal entries specify an ISO currency code and must balance before posting.
- **Giving-to-ledger setup:** Before a receipt can be recorded, configure a `PAYMENT_METHOD_ASSET` mapping for each used payment method (`CASH`, `BANK_TRANSFER`, `MOBILE_MONEY`, `CHEQUE`, `OTHER`) to an active `ASSET` account, and a `FUND_CREDIT` mapping for each fund label staff use to the church-approved `INCOME`, `LIABILITY`, or `EQUITY` account. Use the same fund/category labels used in records (MySQL compares them case-insensitively). Configure mappings under **General ledger → Source mappings**; this requires both `finance.read` and `finance.write`. Missing or inactive mappings make the receipt fail atomically without saving it. Reversals copy the original posted journal lines in reverse, rather than recalculating from current mappings.
- **Expenses:** `expenses.read` views claims; `expenses.write` submits them; `expenses.approve` approves/rejects pending claims; `expenses.pay` records an approved claim's payment date and method. Before paying, map each expense category (`EXPENSE_CATEGORY_DEBIT`) to an active `EXPENSE` account and the payment method to an `ASSET` account. A successful payment and its balanced cash-basis journal are committed together; if mapping or posting fails, the expense remains approved and unpaid.
- **Attendance:** `attendance.read` views registers and active directory names; `attendance.write` creates sessions and records/upserts marks. A recorder needs both to use the register interface.
- **Assets:** `assets.read` views the register; `assets.write` registers assets and updates condition/location or retires them.
- **Ministries:** `ministries.read` views ministries, departments, leaders, rosters, and active directory names; `ministries.write` creates, edits, archives, and assigns people. Departments may be nested one level under ministries; group documents additionally require the relevant `documents.read`/`documents.write` permission.
- **Reports:** `reports.read` views church-scoped counts, giving/expense totals grouped by currency, attendance counts, and posted-ledger totals. These are summary reports, not audited accounts.
- **CMS:** `cms.read` views structured page drafts and status; `cms.write` creates/edits drafts and archives pages; `cms.publish` marks a page published in this MIS only. The editor supports page types, navigation labels, hero layouts/palettes, reusable text/highlight/image/quote/action sections, preview, and search metadata. It does not update the separate public website.
- **Documents:** `documents.read` lists/downloads files; `documents.write` uploads them. Supported types are PDF, JPEG, PNG, TXT, CSV, DOCX, and XLSX, up to 10 MB per file. Configure and back up the API's `TUMSDA_DOCUMENTS_DIRECTORY` alongside MySQL.

The remaining permission keys are `members.read`, `members.write`, `users.manage`, `audit.read`, `giving.read`, `giving.write`, `giving.reverse`, `events.read`, and `events.write`. Member photo management requires `members.write`; the baptism certificate attachment also needs `documents.write`, and viewing/downloading attached files needs `documents.read`. Profile photos are limited to JPEG/PNG, 5 MB, and 4096×4096 pixels; the API uploads them using Cloudinary authenticated assets and keeps the API secret server-side. If Cloudinary variables are absent, regular member data still saves, but photo upload reports that the media service is not configured. Treat credentials previously pasted into chat as compromised and rotate them before configuring any service. Contribution readers need `giving.read`; entry clerks need `giving.write` and additionally `giving.read` for history/totals. Reserve `giving.reverse`, `finance.post`, `expenses.approve`, `expenses.pay`, `cms.publish`, and `users.manage` for trusted roles. Keep at least one active administrator.

- **Members:** `members.read` lists church-scoped profiles; `members.write` creates, edits, archives, and manages profile photos. Baptism status/date is stored on the profile; certificates are linked through Documents.
- **Events:** `events.read` views the month calendar and activities; `events.write` creates/edits events and cancels future or scheduled events without deleting history.
- **Settings:** each user can change local theme and information density, test API connectivity, and review their assigned permissions. Settings never display secrets.

### Permissions you need to provide

- **Editing/running this project:** no Windows administrator rights are needed. Allow the IDE/PowerShell to read and write `C:\Users\arnol\Desktop\TUMSDA-MIS`; if Windows blocks it, use a folder owned by your Windows account rather than elevating the app.
- **Starting a database:** a MySQL administrator must create the local database and the two accounts/grants above. The app account needs only `SELECT`, `INSERT`, and `UPDATE`; Flyway uses the separate migrator account for `CREATE`, `ALTER`, `INDEX`, and `REFERENCES` as well. Never send database passwords or the setup token in chat or commit them to the repository.
- **Downloading/building the desktop:** allow outbound HTTPS to the npm registry for dependency downloads and to Electron’s GitHub release host for its runtime download; Maven also needs access to Maven Central when dependencies are uncached. To review npm’s script gate, run `npm install-scripts ls` from `desktop`; if you decide to approve them, run `npm install-scripts approve electron`, `npm install-scripts approve electron-winstaller`, and `npm install-scripts approve esbuild`. npm may approve by package name rather than a pinned lock URL while the lockfile is invalid, so review that scope carefully. No extra project-file permission is needed for either build.
- **Using records:** the first administrator created with the current version receives the supported permissions. Existing accounts are not automatically granted new module permissions; use Administration to assign them to accounts, creating a second administrator if the original account must keep its own permissions unchanged. The API independently enforces permissions and scopes each module query to the signed-in user's church. Contribution receipts are append-only and corrected with reversal entries; event times use the desktop's local timezone. Source-posting logic has unit/authorization coverage but has not been integration-tested against MySQL in this environment.
- **Camera capture:** on Windows, enable **Settings → Privacy & security → Camera → Camera access** and **Let desktop apps access your camera**. Electron requests video-only access from the trusted MIS window; choosing an existing photo file remains available if there is no camera or access is denied.
- **Cloudinary photos:** provide a rotated cloud name, API key, and API secret only to the backend process/deployment secret store as `CLOUDINARY_CLOUD_NAME`, `CLOUDINARY_API_KEY`, and `CLOUDINARY_API_SECRET`. Never put the secret in the desktop app, `VITE_*` variables, screenshots, or chat. The previously pasted Cloudinary credentials must be revoked before use.

The desktop defaults to `http://127.0.0.1:8080`. You can change the API address from the sign-in screen or Settings; it is saved on that device only. Remote API addresses must use HTTPS, and the server must configure `TUMSDA_CORS_ALLOWED_ORIGINS` for the desktop origin. Changing the server address signs out the current session. Do not expose the API publicly until TLS, deployment secrets, operational monitoring, backup/restore, and a production security review are complete.

## Legacy Swing preview

Requirements: Java 21 and Maven 3.9+.

```powershell
mvn clean compile
mvn exec:java
```

The Swing screens and their preview content are illustrative only and do not connect to church records.