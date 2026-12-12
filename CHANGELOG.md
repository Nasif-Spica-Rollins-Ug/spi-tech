# Changelog

## [0.1.29] - 2026-12-12

### Fixed
- Kept new chat and Autonomous Core journal records encrypted in the PostgreSQL staging queue even when object-storage credentials are temporarily missing, so they can upload after storage is configured.
- Made Cloud Memory status report pending encrypted records even while the remote object store is unavailable.

### Safety
- Staging still requires the configured 32-byte encryption key and PostgreSQL; the existing 50,000-row ceiling remains in force.


## [0.1.28] - 2026-12-12

### Added
- Connected Autonomous Core technical research, isolated patch verification, and durable work outcomes to the encrypted Cloud Monster Memory archive using a dedicated private journal conversation.
- Added explicit Cloud Memory provider selection and support for the existing Cloudflare account ID variable when resolving R2 credentials.
- Added a secret-free storage configuration diagnostic, owner-only `!core memory` status command, and tests for explicit R2 selection.

### Safety
- Autonomous journal entries are queued through the existing encrypted, deduplicated archive pipeline; production patches remain owner-review-only.
- R2 credentials must be scoped to Object Read & Write for the intended bucket and supplied as R2 S3 Access Key ID and Secret Access Key. Generic Cloudflare API tokens are not substituted for S3 credentials.


## [0.1.27] - 2026-12-12

### Fixed
- Made autonomous proposal creation idempotent per durable work-item ID, so a worker restart cannot create duplicate proposals.
- Resumed already-verified proposals without rerunning sandbox preparation, preventing a completed patch from being incorrectly retried after a crash or notification failure.
- Preserved the existing owner `!core plan` command by creating an explicit, privacy-safe manual planning work item when no automatic event is supplied.


## [0.1.26] - 2026-12-12

### Added
- Added a PostgreSQL-backed autonomous work queue that derives engineering tasks from recurring operational failures, stores privacy-minimized evidence, claims tasks safely across restarts, and retries failed work with bounded backoff.
- Connected the AI Core engineering planner to observed backend failures and moved its worker loop off the WhatsApp connection requirement; WhatsApp is needed only to deliver owner notifications.
- Added tests for recurring-failure classification and exclusion of private message content.

### Safety
- The worker does not deploy code or modify production automatically. Generated patches remain subject to isolated sandbox tests and owner review.
- Ordinary messages and isolated transient failures do not create engineering tasks.

### Verification
- GitHub Actions Node 20/22 test matrix and live Render configuration verification are pending.


## [0.1.22] - 2026-12-08

### Fixed
- Added a conservative shared prompt budget for Groq, Gemini and OpenRouter requests, preserving system-instruction boundaries and newest conversation turns while keeping structured private-turn JSON valid.
- Avoided retrying identical requests after provider token-rate-limit responses so requests can fail over immediately.
- Restored group historical archive context concatenation.
- Disabled archive lookups when Cloud Memory is not configured and limited automatic lookups to historical-reference messages; failures are warning-throttled.
- Added cached WhatsApp group-membership verification with bounded stale-cache use and exponential backoff.

### Preserved
- Abbie's personality, identity, owner controls, universal learning, Mine separation, WhatsApp auth/session handling, group permissions and archive format.
- No new paid provider, storage service or environment variable is required.

### Verification
- Added focused tests for prompt budgets, structured-prompt compaction, archive lookup gating and group-membership cache/backoff.
- Full CI and live WhatsApp verification are required before production merge.


## [0.1.21] - 2026-12-08

### Added
- Added universal research-driven task guidance for meaningful private and group requests, including writing, social replies, advice, explanations, planning and technical tasks.
- Added PostgreSQL-backed reusable learning records with provenance, confidence, applicability conditions and exceptions; lessons are retained without the seven-day factual research-cache expiry.
- Added a persistent first-install foundation curriculum spanning communication, social replies, writing, approved language use, research literacy, reasoning, troubleshooting, planning, mathematics, science literacy, digital safety and learning methods. It progresses in the background at one topic per six-hour window and resumes after redeploys.
- Added retrieval of relevant durable lessons before private and group responses, with usage tracking.
- Added privacy-preserving lesson extraction from generic research topics and public source excerpts; raw private message text and sender details are excluded from the permanent skills library.
- Added contextual response-selection guidance for approved language use, code-switching, emoji, slang, tone and response length.
- Expanded historical archive retrieval so relevant earlier messages can inform ordinary replies, not only explicit "remember/earlier" questions.
- Added unit tests for universal learning guidance, bounded evidence formatting and safe lesson parsing.

### Preserved
- Abbie's existing personality, character profile, owner controls, identity boundaries and permissions remain authoritative.
- Private social research uses generic methods rather than sending private message content or personal identifiers to search providers.
- Research depth does not dictate reply length; routine greetings and acknowledgements do not trigger pointless searches.
- Existing Baileys version, WhatsApp authentication/session handling, group permissions and Cloud Monster Memory archive format are unchanged.


## [0.1.20] - 2026-12-08

### Added
- Added a verified-owner conversational control router so ordinary requests can reach existing Spi_tech, group, AI, news, check-in, private-vault, Abbie-profile and paired-phone operations without requiring exclamation-prefixed syntax.
- Added per-private-chat, two-minute confirmations for high-impact operations; confirmations are isolated by chat and cancelled or expired without executing.
- Added an authoritative Abbie capability registry and self-knowledge instructions covering actual features, prerequisites, permissions and limitations.
- Added natural-language assistance handling, owner-routing regression tests and capability consistency tests.

### Preserved
- Existing server-side owner identity checks remain the authority boundary; group messages and non-owner contacts cannot invoke owner controls.
- Existing underlying command handlers remain available for backwards compatibility; no model-generated code or arbitrary actions are executed.
- Phone actions still require secure pairing, an available device service and Android permissions; AI Core approvals do not deploy code.


## [0.1.19] - 2026-12-08

### Added
- Added PostgreSQL-backed owner-managed Abbie character-profile overrides, stored in the existing persistent Spi_tech settings document.
- Added owner-only WhatsApp controls to inspect, update and explicitly reset profile preferences.
- Loaded the merged defaults and saved overrides into both private and group AI prompts so changes survive process restarts and deployments.
- Added strict editable-field validation and bounded list values; casual discussion and non-owner messages cannot mutate the profile.

### Preserved
- The original questionnaire profile remains the default. Reset requires an explicit confirmation and restores those defaults.
- Existing group/private chat, memory, research, Mine, WhatsApp and Android flows remain unchanged.


## [0.1.18] - 2026-12-08

### Added
- Added Abbie's owner-selected individual character profile as a structured module, separate from the shared core identity.
- Added selected preferences: pink, spicy food, slow lovely music, movies/series/anime, and music/photography interests.
- Added emotional-expression, humour, conversational, social, values, memory-preference, creativity and growth guidance.
- Injected the individual profile into both group and private AI prompts.
- Added regression tests for selected preferences, profile governance, AI transparency boundaries and unspecified favourites.

### Preserved
- Abbie's shared core personality and exclusive brother relationship with Nasif.
- Honest AI identity, no fabricated human experiences, privacy, group controls, owner controls, memory, research, WhatsApp authentication and Android functionality.
- Profile settings are not changed by casual discussion; explicit owner instruction is required.


## [0.1.17] - 2026-12-08

### Added
- Established Abbie's extensible core personality foundation: kindness, warmth, curiosity, patience, humour, emotional sensitivity, honesty, confidence and respectful independence.
- Defined one shared personality for all contacts while reserving the sister/brother family relationship exclusively for Nasif.
- Clarified direct-question AI transparency: Abbie does not volunteer AI disclaimers in ordinary conversation, but answers plainly when asked whether she is a person, human, real girl or AI.
- Added regression tests for relationship boundaries, shared personality consistency and direct AI-identity questions.

### Preserved
- Existing Abbie identity, fictional birthday, creator relationship, conversation continuity, privacy rules, moderation, research, memory, WhatsApp session and Android companion behavior.
- No changes to group permissions, owner controls, storage configuration, or WhatsApp authentication.


## [0.1.16] - 2026-12-08

### Improved
- Related research questions can recall up to three matching historical discoveries from PostgreSQL using built-in full-text search.
- Fresh web searches still run for new/related questions; older answers are clearly labeled as historical leads and are compared against current source excerpts.
- Historical discoveries remain retained when refreshed; each new qualifying discovery is stored as a new dated record.
- Added a PostgreSQL GIN full-text index and regression tests for historical-versus-current evidence handling.

### Safety
- Old answers are never treated as current verification, even when no fresh sources are available.
- Existing exact-question seven-day cache behavior and source-backed saving requirements are preserved.

## [0.1.15] - 2026-12-08

## [0.1.15] - 2026-12-08

### Added
- On-demand web research for factual questions the AI identifies as current, unfamiliar or uncertain, with Google News, Wikipedia and DuckDuckGo sources.
- Optional Google Custom Search and Brave Search API integrations when their credentials are configured.
- A PostgreSQL-backed knowledge library that stores source-backed answers, publisher references, research timestamps and freshness metadata.
- Seven-day exact-question caching, with older research records retained for future reference.
- Research support in both private and group conversations, with source links in answers.

### Safety and compatibility
- Retrieved webpage text is passed as untrusted evidence, never as system instructions.
- Spi_tech must distinguish source-backed facts from claims and admit when sources cannot verify an answer.
- Existing AI provider selection, WhatsApp authentication, Cloud Monster Memory, group/private boundaries and persona instructions are preserved.
- No new paid service or API key is required for the default search providers.

### Verification
- Added tests for research-marker parsing, malformed request rejection and untrusted source-evidence formatting.
- Full test execution is pending CI validation.

All notable changes to Spi_tech are recorded here. Versions follow Semantic Versioning conventions.

## [0.1.14] - 2026-12-08

### Added
- Encrypted Cloudflare R2 conversation archive with a PostgreSQL retry queue, compressed daily batches and idempotent uploads.
- Full incoming and outgoing message text, sender identity/name, message IDs, direction, type, quoted-message IDs and timestamps.
- Signed Abbie device endpoints for cloud-memory status and bounded archive search.
- AES-256-GCM client-side encryption without adding runtime package dependencies.

### Preserved
- WhatsApp session, Baileys dependency, group intelligence, Mine archive, Abbie features and existing personality.
- Private one-to-one archiving remains explicitly opt-in.

### Limitations
- Binary media contents, automatic AI recall injection and archive deletion controls are not included in this first phase.
- R2 credentials and encryption key must be configured in Render before archiving activates.


## [0.1.12] - 2026-12-08

### Added
- Natural-language image intent recognition for generate, create, draw, paint, make, and show requests, including requests prefixed with the bot name or polite wording.
- Locally rendered group-chat visual recreations using recent messages available to Spi_tech, clearly marked as generated recreations rather than real screenshots.
- A private reset then confirm memory-reset flow, scoped to the requesting WhatsApp user and preserving Abbie's configured identity, birthday, creator relationship, group records, and protected vault records.
- Incoming WhatsApp message-ID deduplication to prevent duplicate processing and repeated replies.

### Improved
- Explicit capability guidance: Spi_tech can generate images and recreate accessible group conversations, but cannot capture a phone screen or authentic WhatsApp screenshot.
- Group and private image requests use the same natural-language intent parser.

### Preserved
- Abbie's existing personality, configured birthday, identity, and personal history are unchanged.
- Existing owner commands, group features, protected vault records, WhatsApp authentication, and Baileys dependency are unchanged.

### Verification
- Added regression tests for image intent, screenshot-versus-recreation handling, chat rendering, memory-reset confirmation, and duplicate inbound message delivery.

## [0.1.11] - 2026-12-07

### Improved
- Reworked Abbie's private-chat personality toward a consistent, playful younger-sister style with confident, non-abusive boundaries.
- Added transcript-derived conversational continuity signals for repeated provocation, prior boundary wording, and a later positive tone shift.
- Added explicit guidance against generic customer-service/therapist phrasing, unnecessary apologies, surrendering after insults, forced emojis, and artificial response delays.
- Kept AI transparency, privacy rules, safety boundaries, voice/text consistency, and existing Spi_tech features intact.

### Verification
- Added regression tests for the nine-test personality findings, continuity after conflict, criticism versus provocation, and repeated boundary wording.
- Automated test suite runs on the pull request; no production deployment or WhatsApp pairing reset is part of this change.

## [0.1.9] - 2026-12-06

### Added
- Added a persistent per-group member directory with WhatsApp JID/LID/phone alias resolution. The shared identity index stores keyed hashes; ambiguous alias sets are not merged.
- Added group-to-private identity recognition without importing private message content into group statistics or reports.
- Added per-member daily participation counts, 400-day activity history, group-wide activity summaries and admin-only leaderboards.
- Added automatically prepared monthly reports, retained for 24 months and available only to current group admins.
- Added group decisions, text polls with one changeable vote per member, event scheduling and awake-only reminders using Africa/Kampala time.
- Added admin-only message-burst review signals; these signals do not trigger automatic punishment.
- Added group summary and member-directory commands with role-based disclosure of phone numbers and individual statistics.
- Preserved group sleep semantics: all background tracking and reporting continue, while event reminders wait until the group is awake.

### Privacy and compatibility
- Private chats only refresh a known identity through exact WhatsApp aliases; private content is never used for group participation counts, summaries or reports.
- Group membership, notes, decisions, polls, events, reports and statistics remain scoped to their group.
- Full group reset now removes its cross-group identity links.
- Existing WhatsApp authentication, Baileys 6.7.23 pin, moderation, owner commands, group rules, private-chat behaviour and Abbie Android version remain unchanged.

### Verification
- Added regression coverage for identity bridging, ambiguity rejection, group isolation, private-chat privacy, poll voting, Kampala event times, burst review, monthly reports and sleep-aware reminders.
- CI and live WhatsApp verification pending.

## [0.1.8] - 2026-12-06

### Improved
- Separated group sleep from the background intelligence pipeline so ordinary group messages continue through activity tracking, learning, rule processing, and moderation while a send-time socket guard suppresses all group-directed messages during sleep. The independent batched welcome queue is the intentional group-message exception; private owner notifications remain routable.
- Removed automatic waking caused by a mention or an ordinary `!ask` command; only the explicit group wake control ends sleep.
- Restricted awake group conversation replies to direct mentions, replies to Spi_tech, or explicit voice requests, reducing unsolicited interruptions.
- Added a clear, human-centred explanation of Spi_tech's role, including its limits and its purpose as a helper rather than a replacement for group members or admins.
- Added batched welcome messages for eligible new group members, including when the group conversation is asleep; existing ban and suspension rejoin enforcement remains in place.
- Added `!about` and natural-language purpose-question recognition when Spi_tech is awake and directly addressed.

### Verification
- Added focused tests for group-purpose question recognition, the human-centred explanation, batching of simultaneous group joins, and group-output suppression while asleep.
- All three GitHub Actions workflows passed, including the full Node test suite, JavaScript syntax checks, dependency audit, PostgreSQL concurrency checks, and device replay-protection checks. Live WhatsApp verification remains required before production approval.

## [0.1.7] - 2026-12-06

### Fixed
- Added a maintained WhatsApp Web version-registry fallback after both WhatsApp-hosted version endpoints fail.
- Rejects expired or malformed registry entries and no longer silently starts with the obsolete Baileys 6.7.23 bundled protocol revision.
- Reduced the in-process version cache to one hour and invalidates it immediately after a WhatsApp 405 rejection.
- Preserves Supabase auth during protocol-version rejection; existing 401-only owner-authorized reset path remains unchanged.

### Verification
- Added tests for registry fallback, expiration checks, malformed responses, cache behavior, and fail-closed behavior.
- Production pairing and WhatsApp OPEN state require post-deployment verification.

## [0.1.6] - 2026-12-06

### Fixed
- Prevented live WhatsApp Web version endpoint rate limits or malformed responses from blocking Baileys socket startup.
- Added bounded live lookup, a 12-hour in-process last-known-good cache, strict configured fallback validation, and Baileys bundled-default fallback.
- Added WhatsApp version-source and release metadata to `/health`.
- Validated the configured WhatsApp pairing number before requesting a code while preserving the existing duplicate-request guard.
- Preserved existing Supabase authentication records and the PostgreSQL advisory session lock.

### Verification
- Added regression tests for live source priority, HTTP 429 fallback, cache reuse, configured fallback, and malformed versions.
- Production WhatsApp connection and restart persistence require post-deployment verification.

# Changelog

All notable changes to Spi_tech are recorded here. Versions follow Semantic Versioning conventions.

## [0.1.5] - 2026-12-05

### Added
- Added Abbie's operational health analysis to the Android Monitoring Centre.
- Added accepted monitoring event types for WhatsApp delivery and read receipts.

### Fixed
- Corrected monitoring receipt telemetry so delivery and read events are no longer rejected by the event sanitizer.
- Prevented failed-send events from being double-counted in the Android dashboard's failed metric.
- Kept Abbie's Android application version unchanged at 0.9.8; backend and Android versions are tracked independently.

## [0.1.4] - 2026-12-05

### Fixed
- Added private-chat reply shaping so simple greetings do not gain automatic follow-up questions.
- Kept short boredom remarks to a brief acknowledgement instead of unsolicited suggestions or a list of activities.
- Added focused regression tests for greetings, casual remarks, and genuine requests for advice.

## [0.1.3] - 2026-12-05

### Improved
- Made Abbie's everyday small talk more natural, responsive, and less scripted.
- Removed pressure to end every message with a question; natural statements and reactions can complete a turn.
- Added explicit guidance against repetitive greetings and overusing forms of address such as “bro”.
- Prevented invented offline activities, such as claiming to listen to music or scroll through videos.
- Added examples showing how to respond simply to ordinary check-ins and open-ended remarks without unsolicited advice.

## [0.1.2] - 2026-12-05

### Improved
- Made private chats and group conversations feel more natural and less like customer-service scripts.
- Kept greetings and everyday small talk brief, with one conversational thought at a time.
- Reduced unsolicited advice, unnecessary lists, and follow-up questions added just to keep a chat going.
- Allowed fuller answers for complex questions, explicit requests for detail, and meaningful news updates.
- Preserved Spi_tech's established assistant name and identity.

### Versioning
- Spi_tech backend version is sourced from package.json.
- Abbie Android version is sourced independently from android-companion/app/build.gradle.kts.
