# Accommodation Finder: completion and release evidence

Reviewed 21 November 2026. Release target: a working local portfolio demo first,
followed by a separately verified public website. Public launch is not approved by
passing local tests. No hosting account, public domain, SMTP provider, traffic target,
or legal operator details have been supplied.

## What complete means

The three main tasks are (1) a student finds and requests a room, (2) a landlord
publishes a listing and decides a request, and (3) both communicate about the listing.
Visitors can browse; verified signed-in users can book and chat; verified landlords
can publish; admins moderate. Existing React/Spring Boot/JPA/MySQL architecture is retained.

P0 blocks the demo; P1 blocks public use; P2 is a future improvement. The main journeys
must survive refresh and reject unauthorized requests. An empty result is distinct
from a failed request. Recoverable errors must preserve typed input.

| ID | User task | Who can do it | Expected result | Failure or edge case | Acceptance test | Priority |
|---|---|---|---|---|---|---|
| R01 | Find and request a room | Visitor browses; verified user requests | Enter filters, dates, guest count and optional message; save one pending booking with server price snapshot; show it in My bookings | Invalid/past dates, own listing, hidden/taken listing, overlapping dates; duplicate request returns 409 without extra row | CoreJourneysIT, BookingServiceTest, BookingConcurrencyTests, browser journey | P0 |
| R02 | Publish and manage a listing | Verified landlord/admin; edits require owner/admin | Enter title, city, rent, type and optional details/photos; save listing and show public detail after refresh; accept/decline pending requests | Other owner denied; failed dashboard load offers retry; completion before check-out denied | CoreJourneysIT, BookingDecisionTest, browser journey | P0 |
| R03 | Message the counterpart | Verified signed-in user | Enter text; save message and show conversation after refresh; notify recipient | Empty/oversize text rejected; strangers cannot retrieve another pair's conversation; failures retain draft | CoreJourneysIT; browser journey; transport retry limitations below | P0 |
| R04 | Retry booking decisions/cancellation | Authorized landlord or tenant/admin respectively | Return existing state for repeated successful action; one alert per change | Reject completed/rejected/cancelled state rewrites; concurrent repeated decisions serialized | BookingDecisionTest, BookingConcurrencyTests, MySqlMigrationIT | P0 |
| R05 | Add public listing photos | Verified landlord/admin | Select JPEG/PNG up to 5 MB; validate decoded format and <=16M pixels; resize longest edge <=1600; re-encode JPEG without original metadata; store generated name and listing link | Empty, disguised executable, SVG, oversize, missing file and invalid filename rejected; partial uploads do not clear typed fields | ImageUploadIT; browser journey | P0 |
| R06 | Review an actual stay | Tenant with COMPLETED booking | Save one rating/comment per room/author; show rating | Pending/confirmed stay rejected; duplicate review 409 | CoreJourneysIT; DB unique constraint | P0 |
| R07 | Sign in and recover account | Registered user | BCrypt password verification; Bearer token; verify/reset token flows; reset revokes prior tokens | Bad/expired/revoked token, duplicate email, missing consent, guessing rate limits | Existing auth, JWT, email, rate-limit and security suites; failed-login browser test | P0 demo / P1 real email |
| R08 | Protect personal records | Record participant/owner/admin | Private booking, message and export access; anonymisation and retention | Other accounts denied; public summaries must not expose password/email | SecurityHardeningTests, GdprTests, CoreJourneysIT; public identity/retention review pending | P0 / P1 |
| R09 | Store durable data and recover | Operator | Flyway schema matches entities; bookings survive MySQL writes; restore database and photo backup together | Failed transaction sends no live event; restore refuses non-empty target | MySqlMigrationIT, RealtimeTransactionTest, isolated SQL backup drill passed; staging photo recovery pending | P1 |
| R10 | Use accessible supported screens | Tenant/landlord/admin | Desktop and mobile Chromium core journeys; labels, keyboard submit and understandable failures | Screen reader, contrast, full keyboard and other browsers still require checks | Browser tests cover a subset, not a WCAG conformance assessment | P0 subset / P1 full review |
| R11 | Operate public service | Operator | Production profile, HTTPS, real SMTP, least-privilege DB, persistent image disk, alerts and scheduled tested backups | Public URL/provider unavailable; disk loss, mail outage, bad deploy | Staging smoke and real mail checks pending | P1 |
| R12 | Build and regress safely | Developer | Build, lint, business tests, API tests, browser tests and dependency check in CI | Clean install, dependency change, migration drift | Commands and evidence below | P0 |

Future scope (P2): French translation, saved-search alerts, availability calendar UI,
two-sided reviews, map-area search, roommate matching and multi-instance message broker.
Payments, escrow, identity-document uploads, AI, and offline operation are not provided.
Existing newcomer checklists, guides, estimates, moderation and analytics are implemented
but have not all received browser acceptance coverage in this pass.

## What changed and why

- Booking decisions now permit PENDING -> CONFIRMED/REJECTED and CONFIRMED -> COMPLETED.
  Completion is on/after check-out, using the backend's calendar date. Terminal states
  cannot reopen. The decision endpoint never performs tenant cancellation.
- Cancellation permits PENDING/CONFIRMED -> CANCELLED. Repeating cancellation or the
  same valid decision returns the saved result without another notification or response edit.
  Permissions are checked before acknowledging retries. Booking-row locks serialize changes;
  room-row locks protect overlap checks. Existing version columns remain a second defence.
- Confirmation takes a listing off the market. Cancellation/completion deliberately do not
  reopen it automatically; the landlord uses Mark available. This preserves existing policy.
- Only completed stays qualify for reviews. Backend and frontend wording agree.
- Live broadcasts wait until commit, so rolled-back writes do not appear in another browser.
  This is not a guaranteed-delivery queue; a crash after commit can still lose a live event.
  Refresh and persistent notifications recover stored state.
- The landlord dashboard offers a useful error and retry instead of showing a failed request
  as an empty account. Confirmation also updates its local listing availability.
- Hidden listings return 404 to visitors/non-owners on detail and cannot be booked;
  owner/admin can still inspect them. Search sort fields are explicitly allowlisted.
- Public photo upload is implemented using a configured directory, generated filenames,
  decoder validation and a Docker volume. Public photos are not suitable for identity papers.
- Frontend advisories were addressed through dependency updates, including Vite 8 and
  React Router 7. Node 22.12+ is required; CI uses Node 22. Browser regression is required
  because both updates cross major versions.

## API and storage contract

| Operation | Input | Permission | Output / errors |
|---|---|---|---|
| GET /api/rooms | Optional filters and pageable sort | Public | 200 PageResponse; unsupported sort 400; size capped at 100 |
| POST /api/rooms | RoomRequest; title/city/positive rent/type required | Verified LANDLORD/ADMIN | 201 RoomResponse; 400 validation, 401/403 identity/role |
| PUT/PATCH listing | RoomRequest or availability Boolean | Owner/admin | 200 updated listing; 403 other owner; 404 missing |
| POST /api/bookings | roomId, checkIn, checkOut, guests, optional message | Verified user, not own room | 201 BookingResponse with PENDING and server-computed total; 400 validation; 409 unavailable/clash |
| PATCH /api/bookings/{id}/decision | status CONFIRMED/REJECTED/COMPLETED, optional response <=2000 chars | Owning landlord/admin | 200 saved response; 400 unsupported status; 403 owner; 404 missing; 409 transition/time/lock conflict |
| PATCH /api/bookings/{id}/cancel | No body | Booking tenant/admin | 200 CANCELLED; repeated 200; 403 ownership; 409 terminal state |
| POST /api/messages | recipientId, roomId, nonblank content <=2000 chars | Verified signed-in user | 201 saved message; 400 validation/self-message; 404 references; 429 rate limit |
| POST /api/images | Multipart field file (JPEG/PNG) | Verified LANDLORD/ADMIN | 201 {url}; 400 invalid file; 413 servlet upload limit; 429 upload limit |
| GET /api/images/{generated-name}.jpg | Generated UUID filename | Public | 200 image/jpeg; 404 invalid/missing; no supplied filesystem path accepted |
| POST /api/reviews/room/{id} | Rating 1..5 and comment | Tenant with completed stay | 201 saved review; 400 ineligible; 409 duplicate |

Errors use ApiError with status, error, message, path, timestamp and optional fieldErrors.
Server-side owner/identity/role/total price remain authoritative.

Schema: users own rooms; bookings reference a room and tenant; messages reference sender,
recipient and listing; reviews reference room/author; image links are ordered room_images
rows. Users.email, review(author,room), favourite(user,room), checklist(user,item), and token
hash uniqueness are defined in V1. Booking/room version fields protect stale writes.
This change adds no table or column, so no new migration is necessary. The new repository
lock is SELECT FOR UPDATE. Photo bytes live outside SQL: back up the configured directory
alongside the database. Uploaded-but-unused files currently need operator cleanup, and
account deletion does not erase unreferenced public image files automatically: resolve
ownership/retention tracking before public use.

Repeat semantics: overlapping booking creation returns 409, not a second booking. Decision
and cancellation retries are idempotent for state and alerts. Listing creation and chat
creation do not have request idempotency keys: a client retry after an ambiguous timeout
can create a duplicate. Do not promise exactly-once chat; add a unique client request ID
and corresponding migration before enabling automatic chat retries in a public release.

## Security review

Reference: [OWASP ASVS 5.0.0](https://asvs.owasp.org/), used as a scoped checklist.
This is not a complete ASVS certification or an external penetration test.

| Applicable control area | Implementation / check | Remaining verification |
|---|---|---|
| Authentication, password storage and recovery | Spring Security, BCrypt, JWT expiry/version revocation; existing unit/API tests | Real SMTP delivery and abuse monitoring |
| Record authorization | Booking owner/participant checks and private conversation filtering; cross-user API tests | Broader admin/newcomer/download endpoint coverage |
| Injection and output encoding | JPA bound predicates, allowlisted public room sorts, React text rendering; SQL-like query and script-text tests | Comprehensive fuzzing and every sortable endpoint |
| Validation and business logic | DTO limits; status matrix; overlap locks; image decoder/type/size/pixel checks | Remaining business policies such as minimum stay vs booking length |
| Browser/API security | Bearer headers, stateless auth, CORS allowlist, rate limits, framework headers | HTTPS/HSTS/CSP at public proxy; JSON body limits beyond multipart |
| Session/token handling | No automatic cookie authentication; CSRF disabled for header Bearer API | localStorage token remains readable by XSS; assess httpOnly cookie + CSRF migration |
| Data protection and retention | Public DTOs, export/erasure/retention tests, prod mail body logging disabled | Identify legal operator; review retention, image ownership/deletion and third-party image links |
| Files | Public raster-only uploads, generated names, re-encoding, configured external storage; upload API tests | Persistent volume backup; disk quota/unused-file cleanup; production proxy 413 handling |
| Transport/configuration | Production guards reject demo/leaked secrets; H2 console disabled in prod | Public proxy trust boundary, least-privilege MySQL credentials, TLS verification |
| Logging and dependency management | Generic unexpected errors; npm audit; CI | Full history secret scan, backend dependency advisory scan, request IDs and log redaction review |

Do not copy demo credentials into production. No secrets need to be printed in review logs.
Sensitive fields include email/phone, hashed passwords/reset tokens, private conversations,
booking details and newcomer birth date/nationality/income. Public listing photos and
addresses are intentionally public; only upload content you intend to publish.

## Test matrix

| Category | Actual feature/risk and measurable pass condition | Coverage / status |
|---|---|---|
| Unit | All 25 booking state pairs checked; cancellation and retry side effects; boundary dates | BookingDecisionTest (34 cases), existing service tests, frontend date tests |
| Component/UI | Failed login preserves input; failed dashboard has retry, not false empty state; upload errors retain title | Playwright UI checks; isolated React component tests not added |
| Integration | Real MySQL Flyway/validation and booking -> confirm twice -> cancel twice persists one notification per action | MySqlMigrationIT; H2 integration tests are additional, not substitutes |
| API/contract | Status codes, response fields, bad fields, cross-user records, hidden listing, invalid sort | CoreJourneysIT, ImageUploadIT, AuthControllerIT |
| End-to-end | Publish with photo, refresh, search, request, landlord accepts, tenant sees live change, chat and refresh, cancel | Desktop/mobile Chromium Playwright; see final evidence |
| Negative/boundary | Missing fields, invalid enum/status, overlap, dates, empty/invalid/oversized files, Unicode | Service/API/browser subsets; exhaustive combinations not claimed |
| Security/privacy | Other-user access fails; script chat remains text; reset revocation, export/erasure; dependency audit | Existing security suites plus new API/browser cases; backend advisory scan pending |
| Concurrency/retry | Eight competing booking requests yield one booking; four simultaneous confirmations yield one alert; stale save fails | BookingConcurrencyTests (H2); sequential retry persistence also tested on MySQL |
| Accessibility | Labelled fields, keyboard Enter login, recoverable errors | Partial only; WCAG 2.2 AA contrast/full keyboard/screen-reader audit pending |
| Compatibility | Main journeys at desktop Chrome and Pixel 7 emulation | Chromium only; actual Android/iOS, Firefox and Safari pending; no offline promise |
| Performance | Proposed public baseline: 20 users, 1,000 rooms, p95 read <500 ms, booking <1 s, <1% errors | Assumptions only; load/stress/soak not run; agree targets before public release |
| Reliability/recovery | Simulated dashboard API 503 recovers; rollback emits no live event | Browser mocked failure and transaction callback test; actual SMTP/disk/broker outage pending |
| Migration/backup/restore | Fresh MySQL migration validates; separate restore retains records and refuses populated target | Fresh migration and 17-table SQL restore passed; no V2 change; full app/photo staging recovery pending |
| Build/deploy/smoke | Local build/lint/tests; staging actual prod configuration | Local automated checks executed; clean checkout, Docker image build and public staging not yet verified |
| Regression | Original and new tests run after fixes | Maven verify and frontend checks; see evidence |
| Exploratory/usability/UAT | Representative student completes search/book/chat and landlord accepts unaided | Human acceptance pending; automation is not a substitute |
| Payment / AI / offline | No corresponding features | Not applicable |

## Run and operate

Run commands from accommodation-finder unless a directory change is shown. Install
Java 25+, Maven 3.9+, Node 22.12+, and Docker Desktop for actual MySQL tests.

```bash
cd frontend
npm ci
cd ../backend
mvn -B -ntp verify
mvn spring-boot:run -Dspring-boot.run.profiles=demo
```

In a second terminal:

```bash
cd accommodation-finder/frontend
npm run dev
```

Open http://localhost:5173; API is :8080. Demo tenant akhil@epita.fr, landlord
jean@landlord.fr, admin admin@accomfinder.app all use password123. H2 resets on restart.
Uploaded files survive a demo restart on disk but H2 listing references do not.

For persistent development, copy backend/.env.example to backend/.env, replace
placeholders, create the MySQL database, then use:

```bash
docker compose up -d mysql adminer
cd backend
mvn spring-boot:run -Dspring-boot.run.profiles=dev
```

The app reads backend/.env when launched from backend. Do not commit it. The Compose
JWT_SECRET variable comes from a separate root .env or exported environment. Flyway runs
on application startup; do not manually apply V1 over an existing database. Future schema
changes get V2__description.sql, V3, etc.; never rewrite an applied migration.

For all automated local checks:

```bash
cd backend
mvn -B -ntp verify
cd ../frontend
npm ci
npm test
npm run lint
npm run build
npm audit --audit-level=high
npx playwright install chromium
npm run test:e2e
```

Browser tests start their own demo API on 18080 and a production build via Vite preview on 15173, refuse to reuse existing
servers, disable geocoding and rate limiting only in those isolated test servers, use
separate tenant/landlord browser contexts, and terminate the servers at completion.
They need backend/target/accommodation-finder.jar from Maven. Never aim these tests at
production. Reports are in frontend/playwright-report; traces in frontend/test-results.

Run an isolated SQL recovery drill with `bash scripts/test-backup-restore.sh` from the
project root (Docker and MySQL client tools required). It creates a disposable MySQL 8
container, applies V1, inserts a synthetic user, backs up/restores 17 tables, verifies the
user and refuses a second restore into the populated target. It then removes its own
container and temporary files. It never uses an existing database.

Production example values are in backend/.env.example. Supply prod profile, JDBC
DATABASE_URL, non-root DB_USER/DB_PASSWORD, fresh JWT_SECRET, FRONTEND_URL, CORS_ORIGINS,
SMTP host/port/user/password and MAIL_FROM. Bootstrap the first admin with ADMIN_EMAIL
and a fresh ADMIN_PASSWORD, then remove bootstrap credentials. Configure a persistent
app.images.directory; Compose has a listing-photos volume. Configure HTTPS at the host.

```bash
cd backend
SPRING_PROFILES_ACTIVE=prod java -jar target/accommodation-finder.jar
```

Detect failure by checking /actuator/health plus a synthetic non-destructive search/login
workflow. A healthy JVM alone does not prove booking or mail works. Look at application
logs, HTTP status/error shape, and CI reports. Avoid copying email bodies, reset links,
JWTs or personal conversations into support tickets; production disables mail body logs.
Use private restricted logs; request IDs and central error alerts remain launch tasks.

Backup commands require a securely configured environment (DB_HOST/PORT/USER/PASSWORD):

```bash
DB_NAME=accommodation_finder scripts/backup-db.sh /secure/backups
DB_NAME=restore_check scripts/restore-db.sh /secure/backups/CHOOSE_BACKUP.sql.gz
```

Schedule on the chosen host, keep a separate encrypted/offsite copy and back up photos.
Test against an empty scratch database, then start a staging API against it and verify
bookings/messages/photos. Never use FORCE=1 on a real database during a drill.
For a bad deployment, retain the previous image/JAR and config and roll back the binary
only if its schema remains compatible. For a destructive/incompatible migration, stop
writes, preserve current evidence, restore DB plus photos into a new environment and
verify it before switching traffic. Prefer forward corrective migrations; never edit
Flyway history to conceal a failure.

## Release verdict and evidence

Automated demo checks pass. Human acceptance is still pending. Public release remains
blocked by unverified real mail, public deployment, full application/photo recovery,
file retention and human acceptance. Complete these before inviting real users.

| Requirement ID | Test or manual check | Expected result | Actual result | Pass / Fail / Not run | Evidence |
|---|---|---|---|---|---|
| R01/R02/R04/R06/R07/R08/R09 | backend: mvn -B -ntp verify | No failures; real MySQL tests execute | 107 tests passed, none skipped | Pass | target/surefire-reports and target/failsafe-reports; /tmp/accommodation-completion-maven.log |
| R04/R12 | frontend: npm test | All date-rule cases pass | 4 passed | Pass | frontend/test/bookings.test.js; command output |
| R12 | frontend: npm run lint | Zero errors/warnings | Passed | Pass | ESLint command output |
| R12 | frontend: npm run build | Production bundle generated | Passed after Vite chunk config update | Pass | /tmp/accommodation-frontend-build.log |
| R12 | frontend: npm audit --json | No known dependency advisories | Zero at all severities | Pass | /tmp/accommodation-npm-audit-final.json; package-lock.json |
| R01/R02/R03/R05/R10 | frontend: npm run test:e2e | 6 desktop/mobile browser cases pass against compiled production bundle | 6 passed in 15.3 seconds | Pass | frontend/playwright-report/index.html; /tmp/accommodation-browser-tests.log |
| R07/R11 | Deliver real verification/reset/digest emails | Inbox receives links, links work once | No SMTP provider configured/verified | Not run | MailGateway fallback is logging, not delivery |
| R09 | bash scripts/test-backup-restore.sh | SQL tables/user restored; populated target refused | 17 tables and expected user restored; overwrite refused | Pass | /tmp/accommodation-restore-drill.log |
| R09/R11 | Restore DB and photo snapshot in staging | Old records and photos usable through app | Pending | Not run | SQL-only drill does not verify full app/photo recovery |
| R10 | Screen reader/contrast/real devices | WCAG criteria and supported devices pass | Pending | Not run | Test matrix above |
| R11 | Public prod deployment smoke | HTTPS, persistence, mail and critical journey work | No target configured | Not run | Demo-first user decision |
| R08/R12 | Current tracked files: private-key, AWS-key and GitHub-token patterns; git ls-files '*env*' | No matching secrets; only environment examples tracked | 0 matches; only backend/.env.example and frontend/.env.example tracked | Pass | Scoped read-only scan; not full history or all credential formats |
| R01/R02/R03 | Human acceptance | Student and landlord complete tasks unaided | Pending | Not run | Requires actual user observation |

Mocks: booking unit tests mock repositories/notification services; transaction event test
simulates Spring synchronization callbacks; browser recovery test stubs a 503. Core API
tests use real Spring Security/services/H2; MySqlMigrationIT uses actual MySQL 8 in Docker;
browser journeys use real HTTP and isolated H2 demo data. SMTP delivery is not proved by
any mock. Backend dependency advisory scanning and full-history secret scanning remain pending.

## Update of 23 December 2026

These replace the older statements above where the two differ.

| Was open | Now |
|---|---|
| Photo ownership and clean-up | Photos nobody links to are deleted within 8 days, also after an account is erased (ImageStorageServiceTest, GdprTests) |
| Backend advisory scan | 27 advisories found with OSV-Scanner. 22 fixed by newer Tomcat, Jackson, Log4j and Commons Lang; 5 set aside with reasons in `osv-scanner.toml`. Runs weekly in CI |
| Full-history secret scan | gitleaks: only a sample token in the documentation. Runs in CI |
| Restore of database and photos through the app | Done in containers: backup, destroy, restore, start, listing and photo visible again. CI repeats it |
| Bad deployment | Done in containers: a version that does not start is replaced by the previous one; manual rollback also works |
| Request ids, central error alerts | Done, see `docs/OPERATIONS.md` |
| Accessibility | axe finds no WCAG 2.1 A/AA errors on 19 pages. A test with a real screen reader is still open |
| Browsers and devices | Pages checked at phone, tablet and desktop size. Firefox and WebKit run in CI. Real devices are still open |

Still needed before inviting real users:

1. A server, a domain, an email provider with SPF, DKIM and DMARC, and spending limits
   (`docs/OPERATIONS.md`).
2. The launch steps 8 and "Test them" on staging, with real email and a real phone.
3. The legal operator's name and contact address in the privacy policy.
4. One student and one landlord who complete the main tasks without help.
5. The move to Spring Boot 4, because 3.5 no longer gets free security fixes.
