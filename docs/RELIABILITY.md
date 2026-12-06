# SPI-Tech reliability and uptime runbook

This runbook documents the existing Render + UptimeRobot arrangement. It is intentionally operational: it does not change the WhatsApp session, database schema, Android signing, or deployment plan.

## Existing health endpoints

- `GET /health` is the process/liveness endpoint. It returns HTTP 200 while the Express process is responding and includes WhatsApp connection state, startup state, uptime, and recent runtime-error metadata.
- `GET /ready` is the WhatsApp readiness endpoint. It returns HTTP 200 only when the WhatsApp socket is connected; otherwise it returns HTTP 503.
- The repository render.yaml blueprint defines `/health`. The connected production service is dashboard-managed and its current Render health-check path is unset; until the dashboard setting is synchronized, UptimeRobot should monitor `/health`. A temporary WhatsApp disconnect should not be interpreted as a dead HTTP process that needs a platform restart.

## UptimeRobot configuration

1. Keep the existing monitor and its current notification contacts.
2. Use an HTTP(s) monitor against the deployed service's `/health` URL. Do not replace it with `/ready` as the sole monitor.
3. Use the shortest polling interval available on the account without creating excessive requests. A five-minute interval is a reasonable starting point when available.
4. Treat an HTTP failure as a service/process incident. Treat a JSON response that reports WhatsApp as disconnected as a separate WhatsApp-session incident.
5. If desired, add a second monitor for `/ready` so WhatsApp disconnections are visible separately. Expect it to report a failure during reconnects; that is by design.
6. Do not add a secret or bearer token to the health URL. Both health endpoints are intentionally lightweight and public.

An external monitor can detect outages and may generate periodic traffic, but it cannot guarantee permanent uptime, prevent Render maintenance, override free-instance sleep policies, or recover a logged-out WhatsApp account by itself. Do not describe pinging as a 100% uptime guarantee.

## Render deployment safety

- Preserve the existing service, service name, region, environment variables, database connection, and health-check path.
- When the Render service settings are synchronized with render.yaml, set `/health` as the Render health check.
- Do not remove or regenerate WhatsApp authentication records as a routine troubleshooting step.
- Do not clear the `whatsapp_auth` table unless WhatsApp explicitly reports that the linked session is logged out and the owner has chosen to pair again.
- Keep the persistent store and WhatsApp authentication database available. The application uses PostgreSQL-backed state when `DATABASE_URL` is configured; verify that the existing Render environment still points to the intended database before any deploy.
- Never copy production secrets into GitHub, issue comments, logs, or chat.
- Avoid overlapping manual deployments. The PostgreSQL advisory lock is intended to prevent two Render processes from owning the WhatsApp socket at once.

## Incident checklist

### Render service is unreachable

1. Check Render service events and logs first.
2. Confirm the service is listening on the platform-provided `PORT`.
3. Check whether the database is reachable and whether startup is failing before Express starts.
4. Restart only after capturing the relevant error and confirming the existing environment variables and database are intact.

### HTTP service responds but WhatsApp is disconnected

1. Open `/health` and inspect `whatsapp`, `starting`, `lastConnectionUpdate`, and `runtimeErrorCount`.
2. Check Render logs for Baileys disconnect reason and reconnect attempts.
3. Allow the built-in capped exponential reconnect backoff to run.
4. Do not delete the WhatsApp auth session to force a reconnect. A logged-out session is different from a transient network disconnect.

### WhatsApp repeatedly reconnects

1. Check database connectivity and PostgreSQL pool errors.
2. Check whether another deployment or process is competing for the WhatsApp instance lock.
3. Check Render restarts and outbound network errors.
4. Preserve the current auth rows while diagnosing.

## Free-tier expectations

Free services and third-party free quotas can change, sleep, throttle, or become unavailable. UptimeRobot is monitoring, not a hosting redundancy layer. No configuration can honestly promise that a free Render service will stay online forever. This project should remain compatible with the current free setup and must not silently introduce paid services or usage-based infrastructure.

## Change-control rules

- Make reliability changes on a feature branch and run the repository test suite.
- Keep existing commands, data formats, environment-variable names, and Android application signing compatible.
- Prefer additive changes and migration-safe defaults.
- Do not merge or deploy a change that resets WhatsApp auth, deletes persistent data, changes the Render health-check contract, or changes Android signing identity without explicit verification.

## WhatsApp logged-out recovery and connection diagnostics

- A Baileys `loggedOut` (401) disconnect is recorded with a sanitized status/reason detail. By default the service preserves all `public.whatsapp_auth` rows and stops automatic pairing attempts; this avoids silently deleting session evidence or looping through repeated pair requests.
- For an owner-approved fresh pairing only, set `WHATSAPP_CLEAR_AUTH_ON_LOGGED_OUT=true` temporarily and restart the service once. On the next explicit logged-out event, the service serializes the auth-table reset behind pending credential writes and requests a fresh pairing. After successful pairing, immediately remove the variable or set it to `false`. Do not leave it enabled.
- Keep `WHATSAPP_PAIRING_CODE_LOGGING=false` except for a short, owner-controlled pairing window. Pairing codes are credentials; never share screenshots or logs containing them.
- A 401 should be investigated before opting into reset. Check the exact disconnect status, the installed Baileys version, negotiated WhatsApp Web version, whether another client/deployment owns the account, and the phone's Linked Devices list. Do not assume a 408/503/network error requires credential deletion.
- Monitoring event details are allowlisted operational strings only. Do not add message content, phone numbers, JIDs, pairing codes, tokens, or exception text to the monitoring event schema. The Android event stream displays these safe details.
- Monitoring schema version 2 adds an optional `detail` field; startup performs an additive `ALTER TABLE ... ADD COLUMN IF NOT EXISTS` migration and does not delete existing monitoring records.

## Persistent database state

- The shared public.spi_tech_store JSONB record is updated inside a PostgreSQL transaction protected by a transaction-scoped advisory lock. This serializes read-modify-write operations across overlapping application instances and prevents one instance from silently overwriting another's newer state. Preserve this transaction boundary and lock when changing the store.
- The Android device gateway stores consumed request nonces in public.spi_tech_device_nonces. This table is part of replay protection across process restarts; do not drop or truncate it during routine maintenance. Old nonce records are cleaned up after they can no longer be accepted.
- Keep WhatsApp authentication records separate from application state. Do not truncate or recreate whatsapp_auth to resolve an ordinary disconnect.

## Existing Render service configuration

The connected production service was inspected on 2026-11-30. Its dashboard settings use the build command `yarn install` and start command `yarn start`, but its Render health-check path is unset. The first post-merge deployment selected Node 26.13.1 because the package engine range was unbounded. This follow-up pins the repository root `.node-version` to 22.23.5 and bounds the supported engine range to `>=20.9.0 <23.0.0`. The service is dashboard-managed, so render.yaml changes do not automatically rewrite its build/start/health settings. The committed yarn.lock makes its existing `yarn install` reproducible. Until the live Render health-check setting is synchronized, keep UptimeRobot monitoring `/health` and do not assume Render itself is checking that endpoint.


## WhatsApp Web protocol version negotiation (405 recovery)

- Baileys 6.7.23's `fetchLatestBaileysVersion()` reads the library's bundled protocol version and attempts to refresh it from an upstream JSON path that may no longer exist. It can silently return the bundled version with `isLatest: false`.
- Spi_tech must use Baileys' `fetchLatestWaWebVersion()` to resolve the live WhatsApp Web client revision. Startup validates `isLatest` and the expected three-part version shape before creating a socket. A failed lookup is treated as a startup error and retried with the existing capped exponential backoff; the stale bundled fallback is never sent to WhatsApp.
- A WebSocket HTTP 405 is logged as a version-rejection diagnostic. The next socket attempt performs a new live lookup. Authentication rows are preserved.
- If live version lookup fails repeatedly, inspect outbound HTTPS access from Render to `web.whatsapp.com`, DNS/TLS errors, and the Baileys package compatibility before changing dependencies. Do not switch to a major Baileys release or reset authentication as a first response.
- After deploying a fix, verify `/health`, `/ready`, the negotiated protocol version log, and a real inbound/outbound test message. A successful Render deployment alone does not prove WhatsApp is connected.
