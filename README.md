# Core Scheduler

Spring Boot 2.7 / Java 8 scheduler service backed by Quartz JDBC JobStore, with
a built-in Thymeleaf and vanilla-JavaScript administration UI. H2 is the default
for local development; PostgreSQL and SQL Server are supported as production
databases.

## Requirements

- JDK 8 or newer
- Maven 3.6+

Java 8 is supported by Spring Boot 2.7, but that Spring Boot line is no longer
actively maintained. For a production deployment, plan a Java/Spring Boot
upgrade when the Java 8 constraint is lifted.

## Run locally

```shell
mvn spring-boot:run
```

The default profile is `h2`, configured in `application-h2.yml`, and stores a
local H2 database under `./data/`. Open `http://localhost:8080/` to use the
dashboard. Flyway creates the Quartz and runtime-settings tables once and
records the migration; restarts do not drop scheduled jobs. Login is disabled
by default for local development. Do not expose the default profile to
untrusted networks.

Build and run the executable WAR with:

```shell
mvn clean package
cd target
java -jar core-scheduler-1.0.0-SNAPSHOT.war
```

The build places `application-h2.yml` beside the WAR. Spring Boot reads this
external profile file, so you can adjust the H2 URL or credentials without
rebuilding the WAR. The default H2 database and its parent directory are
created on first startup; Flyway automatically creates every Quartz and
application table and seeds runtime settings. No manual schema setup is
required. Keep the WAR and its external configuration together, and launch the
process from that directory so the sibling configuration is discovered.

Run the integration tests with:

```shell
mvn test
```

## Database profiles

Create the target database before starting the application, then provide
credentials through environment variables. Do not put database credentials
in the YAML files.

| Profile | Start command | Important settings |
| --- | --- | --- |
| H2 (default) | `mvn spring-boot:run` | File-backed H2; local/single instance |
| PostgreSQL | `mvn spring-boot:run -Dspring-boot.run.profiles=postgresql` | `SCHEDULER_DB_URL`, `SCHEDULER_DB_USERNAME`, `SCHEDULER_DB_PASSWORD`; optional `SCHEDULER_DB_SCHEMA` (defaults to `public`) |
| SQL Server | `mvn spring-boot:run -Dspring-boot.run.profiles=sqlserver` | Same connection variables; Quartz tables use `dbo`; optionally set `SCHEDULER_DB_TRUST_CERT=true` for a trusted local certificate |

Each database profile selects the matching Quartz JDBC delegate and Flyway
migration. The checked-in Quartz migrations are derived from Quartz 2.3.2's
vendor schema scripts with destructive drop/recreate statements removed and
the standard Quartz indexes applied as a separate versioned migration.
The Quartz scheduler name is intentionally fixed as `CoreScheduler` because
the initial JDBC lock rows are seeded for that scheduler identity.
Runtime settings seed Quartz clustering off for H2 and on for PostgreSQL and
SQL Server. Change clustering and the Quartz thread-pool/check-in/misfire
settings under dashboard **Settings**; restart the application for these
Quartz startup settings to take effect. Cluster members must share the same
database and Quartz table prefix; never run H2 as a production cluster.

The SQL Server JDBC URL uses encryption and certificate validation by default.
Use a properly trusted certificate in production.

The dashboard UI uses English throughout and supports a persistent light/dark
theme. Its scheduler state and currently executing job count refresh every five
seconds; job and trigger data refreshes every fifteen seconds.
The dashboard groups jobs by their group name and displays each job's persistent
triggers below it. Each trigger has its own schedule and can be edited, paused,
resumed, or deleted without affecting sibling triggers. Manual runs appear in
the active-executions panel and are not retained as persistent triggers.

## API documentation

OpenAPI, Swagger UI, and Scalar are enabled by default:

- OpenAPI JSON: `/v3/api-docs`
- Swagger UI: `/swagger-ui.html`
- Scalar API Reference: `/scalar`
- Overall application health: `/actuator/health`
- Kubernetes-style liveness/readiness: `/actuator/health/liveness` and `/actuator/health/readiness`
- Scheduler state and active job count: `/api/v1/status`

Set `springdoc.api-docs.enabled`, `springdoc.swagger-ui.enabled`, or
`core-scheduler.api-docs.scalar-enabled` to `false` in `application.yml` to
disable each endpoint independently. Swagger UI and Scalar both require the
OpenAPI endpoint to remain enabled. The Scalar browser bundle is packaged in
the WAR and does not require a CDN or Java version upgrade.

When runtime login is enabled, documentation pages and their OpenAPI/static
resources use the same session authentication as the scheduler UI.

## Dashboard login and runtime settings

Open **Settings** in the dashboard to configure `isLogin`, the LDAP login API
URL, application title, default time zone and misfire policy, and Quartz
thread-pool, clustering, check-in, and misfire-threshold settings. Quartz
startup settings take effect after an application restart. Login is disabled
until `isLogin` is turned on. Configure and save the API URL before enabling
login.

The login screen sends exactly `{"username":"...","password":"..."}` to the
Java backend. The backend forwards those credentials to the configured HTTPS
LDAP API; it accepts a bearer token in `access_token`, `accessToken`, `token`,
`Token`, or `data.token` form. The token stays in the server-side HTTP session
and is never returned to the browser or written to logs. Session cookies are
HTTP-only, SameSite=Lax, and marked Secure for SQL Server and PostgreSQL
profiles. State-changing browser requests are CSRF-protected.

When enabled, unauthenticated dashboard requests redirect to `/login` and API
requests receive HTTP 401. Schedule/configuration changes require a valid
session. Protect the service with HTTPS; when login is disabled, management
endpoints are intentionally open and should be restricted to a trusted
development network. In that open mode, CSRF is skipped for `/api/v1/**` so
trusted machine clients and HTTP jobs can call the API without a browser session.
When login is enabled, API mutations remain CSRF-protected.

Only runtime application settings belong in the settings table. Credentials
and the URL for the database that stores those settings remain in
environment variables/secret storage because the application needs them
before it can connect to that database. Database profile, HTTP port, Quartz
schema/delegate selection, and table prefix are startup infrastructure and
remain in profile-specific YAML and environment variables. Quartz tuning
values are stored in the runtime-settings table but require an application
restart to apply.

## Jobs and triggers API

The canonical job and trigger API is under `/api/v1/jobs`. A job describes the
handler and its parameters; a job can exist without triggers and can have many
persistent triggers. Each trigger stores its own type, expression, time zone,
repeat settings, misfire policy, and business calendar.
Job responses keep job metadata separate from each nested trigger's schedule
settings.

- `POST /api/v1/jobs` — create a job (no trigger is created implicitly)
- `GET /api/v1/jobs` and `GET /api/v1/jobs/{id}` — inspect jobs and their triggers
- `PUT /api/v1/jobs/{id}` — update job identity and handler parameters
- `DELETE /api/v1/jobs/{id}` — delete the job and all its triggers
- `POST /api/v1/jobs/{id}/triggers` — add an independent trigger
- `PUT /api/v1/jobs/{id}/triggers/{triggerId}` — change that trigger's schedule
- `POST /api/v1/jobs/{id}/triggers/{triggerId}/pause` or `/resume`
- `DELETE /api/v1/jobs/{id}/triggers/{triggerId}` — remove only that trigger
- `POST /api/v1/jobs/{id}/run-now` — request a temporary immediate fire

The previous `/api/v1/schedules` API remains available for compatibility. Its
create/update payload still combines a job and its first trigger; new clients
should use `/api/v1/jobs` and the nested trigger endpoints.

Example job:

```json
{
  "name": "DB_Backup",
  "groupName": "Maintenance",
  "jobType": "log",
  "parameters": {
    "message": "database backup started"
  }
}
```

Example trigger:

```json
{
  "name": "weekday-morning",
  "type": "CRON",
  "cronExpression": "0 0 8 * * ?",
  "timeZoneId": "Asia/Jakarta",
  "misfirePolicy": "DO_NOTHING",
  "excludeWeekends": true,
  "excludedDates": ["2026-12-25"]
}
```

Supported trigger types are `CRON`, `SIMPLE`, and `ONCE`. `SIMPLE` requires
`intervalMillis` and accepts a finite `repeatCount` or `"repeatForever": true`;
`repeatCount` counts repeats after the initial firing. `ONCE` requires a future
ISO-8601 `startAt`. Misfire policies are `FIRE_NOW`, `DO_NOTHING`, and `IGNORE`.
Cron expressions use Quartz syntax. Times are interpreted in `timeZoneId`
(UTC by default). Invalid schedules return a client error instead of being
silently ignored.

Each successful Run now request is accepted as a separate fire. Quartz runs
these as transient one-shot triggers; they are excluded from the persistent
trigger list and removed after execution. Quartz can execute different jobs and
overlapping runs of the same job in parallel up to the configured worker-thread
count. The dashboard's live panel shows only executions that have started and
are currently running. Choose handler behavior and downstream idempotency
accordingly. The dashboard records execution history and shows the latest job
execution time, status, and duration.

## Job handlers: HTTP, JDBC, and process

The dashboard and job API support four registered handlers: `log`, `http`,
`jdbc`, and `process`. Configure operator allowlists before creating
integration jobs:

| Environment variable | Purpose |
| --- | --- |
| `SCHEDULER_EXECUTOR_LOGIN_REQUIRED` | Defaults to `true`; HTTP, JDBC, and process schedules are rejected until Runtime Settings requires login. |
| `SCHEDULER_HTTP_ALLOWED_HOSTS` | Comma-separated exact hostnames allowed for HTTP jobs; wildcards and redirects are not accepted. |
| `SCHEDULER_JDBC_ALLOWED_URL_PREFIXES` | Comma-separated JDBC URL prefixes allowed for database jobs. Prefer prefixes that include the specific host and port. |
| `SCHEDULER_PROCESS_ALLOWED_ROOTS` | Allowed filesystem roots for executables, scripts, and working directories. Separate roots using the host OS path-list separator. |
| `SCHEDULER_CREDENTIALS_ENCRYPTION_KEY` | Base64-encoded random 256-bit key for per-job HTTP/JDBC credentials. Keep it outside the database and YAML files; every cluster node must use the same key. |

The application ships H2, PostgreSQL, and SQL Server JDBC drivers. Other JDBC
drivers can be used when added to the deployment and their URL prefix is
explicitly configured. Credentials are stored as AES-GCM ciphertext in the
application database, separate from Quartz JobDataMap. The edit API never
returns credentials; omitting or leaving the credential fields empty preserves
the saved values. Losing or rotating the encryption key makes existing job
credentials unreadable.

HTTP jobs accept `url`, `method` (`GET`, `POST`, `PUT`, `PATCH`, `DELETE`,
`HEAD`, or `OPTIONS`), optional string `body`, optional string-valued
`headers`, and optional structured `queryParams`. `GET`, `HEAD`, and `OPTIONS`
must not include a body. Query parameter values may be strings, numbers,
booleans, or arrays of those values; they are URL-encoded and appended to any
query already in `url`. Sensitive query keys such as token, password, secret,
and API-key names are rejected.

Credentials are optional: omit `credentials` for an endpoint that does not
require authentication. Supported credential forms are `credentials.token`
(Bearer), `credentials.username` plus `credentials.password` (Basic), and
`credentials.apiKey` with an optional `apiKeyHeader` (defaults to
`X-API-Key`). Only one authentication form may be used per job. Secret values
are encrypted at rest and omitted from API responses; do not put them in URLs
or custom headers. HTTP jobs reject non-2xx responses, disallow redirects, and
use configured connection/read timeouts.

The string body and custom `Content-Type` header can be used for JSON, XML, and
other HTTP payloads. GraphQL over HTTP is configured as a normal POST with a
JSON body; XML APIs can send an XML string body with `Content-Type:
application/xml`. gRPC is a separate protocol and is **not supported** by the
current HTTP handler. The current HTTP handler is limited to HTTP/HTTPS. gRPC is a separate protocol
and requires a dedicated handler with explicit service/method and protobuf
configuration; it is not supported by this generic HTTP handler.

Example GraphQL request:

```json
{
  "jobType": "http",
  "parameters": {
    "url": "https://api.example.com/graphql",
    "method": "POST",
    "headers": {"Content-Type": "application/json"},
    "body": "{\"query\":\"query { status }\",\"variables\":{}}"
  }
}
```

Example XML request:

```json
{
  "jobType": "http",
  "parameters": {
    "url": "https://api.example.com/import",
    "method": "POST",
    "headers": {
      "Content-Type": "application/xml",
      "Accept": "application/xml"
    },
    "body": "<request><mode>validate</mode></request>"
  }
}
```

JDBC jobs accept `jdbcUrl`, `mode` (`query`, `update`, or `procedure`), `sql`,
and optional positional `sqlParameters`. Use `?` placeholders; parameters are
bound through JDBC. Add `credentials.username` and `credentials.password` when
the database requires authentication. Configure the JDBC driver and URL prefix
on the server; do not put credentials in the JDBC URL.

Process jobs accept `executable`, optional `scriptPath`, `prefixArguments`,
`arguments`, `workingDirectory`, and `timeoutSeconds`. Paths must resolve under
`SCHEDULER_PROCESS_ALLOWED_ROOTS`; arguments are passed directly without
starting a shell. The process runs as the operating-system account running the
scheduler, so that account must have the needed local, share, or NAS access.
Provide the interpreter as `executable` for scripts (for example Python or
PowerShell) and the script file as `scriptPath`. Runtime availability and path
syntax are host-specific.

Process jobs do not currently accept per-job NAS username/password credentials.
For a protected SMB/NAS share, provision access for the operating-system
identity running the scheduler (for example, a dedicated Windows service
account or an operator-managed Linux mount). Then use the mounted/UNC path in
the job and include its directory in the operator allowlist. Do not put NAS
passwords in process arguments, script contents, or working-directory values.

Example HTTP job configuration:

```json
{
  "jobType": "http",
  "parameters": {
    "url": "https://api.example.com/jobs/run",
    "method": "POST",
    "body": "{\"run\":true}",
    "credentials": {"token": "supply-a-real-token-here"}
  }
}
```

Example process job configuration:

```json
{
  "jobType": "process",
  "parameters": {
    "executable": "/opt/scheduler/runtimes/python",
    "scriptPath": "/opt/scheduler/scripts/daily_report.py",
    "arguments": ["--date", "2026-12-06"],
    "workingDirectory": "/opt/scheduler/scripts",
    "timeoutSeconds": 300
  }
}
```

Do not use secrets in URLs, SQL text, arguments, or custom HTTP headers. Use
the encrypted `credentials` object. Process stdout/stderr are drained through
bounded buffers to avoid blocking; their content is not persisted. Execution
history records the outcome and duration. Handlers should be idempotent because
persistent schedulers provide recovery/at-least-once execution behavior, not a
general exactly-once guarantee.

Quartz jobs use stable IDs and persistent JobDataMap values. Scheduler state is
the source of truth, so the API and execution service operate on the same
Quartz database rather than maintaining a second, unsynchronized schedule
registry.
