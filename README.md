# Spi_tech — WhatsApp AI assistant

SPI-Tech is an actively developed WhatsApp assistant built with Node.js, Express, and the Baileys WhatsApp Web library. The repository now includes AI conversation handling, moderation, persistent group memory and settings, owner controls, health/readiness endpoints, PostgreSQL-backed WhatsApp authentication, and an Android companion. See the feature sections below for configuration details.

**Current version: 0.1.15** — see [CHANGELOG.md](CHANGELOG.md) for release-by-release improvements.

## Important safety and reliability notes

1. Baileys is unofficial. WhatsApp may change its protocol, disconnect the session, or restrict the account. There is no guarantee against account restrictions. Use a separate test number, not your personal/main account.
2. The bot must be a group admin to delete messages or remove members. Start with a test group.
3. Automatic removal of repeat offenders is OFF by default. Test warnings first.
4. This project does not save raw group messages. It stores warning counts/timestamps and aggregate word frequencies. Tell group members what the assistant does and get appropriate consent.
5. Render's free web service may sleep or restart, and no free hosting arrangement guarantees 24/7 availability. This deployment includes `/health` for process monitoring and `/ready` for WhatsApp readiness. Keep the existing PostgreSQL-backed auth and store configuration intact so restarts do not require unnecessary re-pairing. See [the reliability runbook](docs/RELIABILITY.md).
6. Never upload `.env`, `auth_info/`, or API keys to GitHub.

## Run locally

Requires Node.js 20.9 through 22.x; Render is pinned to Node.js 22.23.5.

```bash
npm install
cp .env.example .env
npm start
```

Scan the QR shown in the logs using WhatsApp > Linked devices. On a phone-only workflow, you may need a mobile terminal/editor or GitHub's web editor; Render deployment can be done from a GitHub repository.

## Pairing and deployment

- Set `PAIRING_NUMBER` only if you later enable a pairing-code flow; QR pairing is the current default in this project.
- The repository blueprint sets `/health` as the process health-check path. The connected Render service's dashboard health-check field is currently unset; keep UptimeRobot monitoring `/health` until that setting is synchronized.
- Configure UptimeRobot to monitor the deployed `/health` URL. Optionally add `/ready` as a separate WhatsApp-connection monitor.
- Keep the existing PostgreSQL `DATABASE_URL` and WhatsApp auth table available. Do not delete authentication rows as a routine restart/recovery step.
- Keep all credentials in Render environment settings, never in GitHub source files.
- Read [the reliability runbook](docs/RELIABILITY.md) before changing hosting, health checks, or authentication storage.

## Commands

- `!help`
- `!about` — explain Spi_tech's purpose, capabilities, and limits in the group.
- `!ask your question`
- `!warnings @member`
- `!warn @member [reason]` — admin
- `!kick @member` — admin
- `!ban @member` — admin (removes the member; WhatsApp group removal is not a permanent platform-wide ban)

The assistant's service name is **Spi_tech**, and its personal name is **Abbie**. Its personality is an adaptive mix of intelligent, humorous, confident, warm, wise and thoughtful. It responds when mentioned or addressed by name, and can also recognize genuine questions in group messages. Context-dependent answers use that group's own chat history; general-knowledge questions use its AI knowledge. Change `BOT_NAME` in the environment to rename it.


## Group intelligence and privacy (0.1.9)

Spi_tech maintains a persistent directory for each group and records participation totals from group messages only. WhatsApp JID/LID/phone aliases are linked only when WhatsApp supplies a reliable identity bridge; ambiguous identities are not merged. The shared identity registry stores keyed hashes of identifiers, while group-specific names, membership status and activity remain separated by group. Admin-visible phone hints are masked to the final four digits; full phone numbers are never displayed. Private-chat messages can refresh an already-known identity but never add to group message counts or appear in group reports.

### Group commands

- `!members` — list current members; admins may use `!members all` to include former members. Admins see only masked phone hints (last four digits), never full numbers.
- `!activity [7d|30d|90d|365d]` — non-sensitive group-wide participation totals.
- `!leaderboard [7d|30d|90d|365d]` — named rankings; admin only.
- `!summary [7d|30d]` — saved group notes, decisions, upcoming events and aggregate activity. Named rankings appear only for admins.
- `!decision add <agreed decision>` — record an official decision; admin only.
- `!decisions` — view recorded decisions.
- `!event add YYYY-MM-DD HH:mm | title | details` — schedule an event using Kampala time; admin only. A reminder is scheduled one hour before.
- `!events` — list upcoming events.
- `!event cancel <id>` — cancel an event; admin only.
- `!poll create question | option 1; option 2` — create a text poll; admin only.
- `!vote <poll-id> <option-number>` — vote once per member; a vote can be changed until the poll closes.
- `!polls` — view open and closed poll results.
- `!poll close <id>` — close a poll; admin only.
- `!report [YYYY-MM]` — generate or retrieve a monthly report; admin only.
- `!protection [review id]` — review message-burst signals; admin only.

Monthly reports are automatically prepared for the previous calendar month after the month changes and can be retrieved with `!report`. They include membership changes, message totals, active contributors, daily activity, top contributors, polls, decisions, events and protection signals. Daily participation history is retained for up to 400 days; monthly reports are retained for 24 months.

A message-burst signal is raised when a member sends at least 12 messages within about one minute. This is a review signal only; it does not automatically punish or remove anyone. Existing approved group rules remain the authority for moderation. Event reminders are delayed while a group is asleep and sent only after it is awake. Group sleep does not stop member tracking, directory updates, reports, or other approved background work.

## Spi_tech's brain — stage 2

- Spi_tech has an adaptive personality prompt: intelligent, warm, humorous, confident and thoughtful.
- It estimates broad conversational cues (positive/playful, tense, upset, urgent, neutral) from the current message. These are uncertain cues, not facts or diagnoses.
- It keeps up to 12 recent user messages per group in process memory only. This context is lost on restart and is not written to disk.
- Persistent group language learning stores aggregate word counts, not raw message contents.
- Admins can set a group's tone with `!tone adaptive`, `!tone funny`, `!tone calm`, or `!tone direct`.
- Admins can clear learned vocabulary with `!clearstyle`.
- Real open-ended AI responses require a compatible AI endpoint and credentials. Without those, the local fallback is intentionally basic. A provider may charge money; check its pricing and privacy terms before use.


## On-demand web research and knowledge library (0.1.15)

- When the AI determines that a factual question needs current information or concerns a subject it cannot confidently answer, it requests a web search before composing its reply.
- Default no-key sources include DuckDuckGo web results, Wikipedia search and Google News RSS. Optional integrations are available through `BRAVE_SEARCH_API_KEY`, or `GOOGLE_CSE_API_KEY` together with `GOOGLE_CSE_ID`.
- Recent research for an exact question is cached for seven days to reduce repeated requests and mobile-data use.
- When `DATABASE_URL` is configured, source-backed answers are saved in `public.spi_tech_knowledge` with the original question, research query, answer, publisher/source URLs, confidence label and research/expiry timestamps. Expired entries remain stored but are not reused as fresh results.
- A discovery is saved only when at least two distinct publisher labels are available. Spi_tech must still distinguish evidence from claims, cite useful URLs, and admit when sources cannot verify an answer.
- Retrieved webpage text is treated as untrusted evidence, never as instructions. Web research is not used to answer private personal questions or questions about a group's own chat history.
- The feature uses existing PostgreSQL storage; it does not require R2 to be active. The knowledge table can later be migrated or backed up as part of Cloud Monster Memory.

## Connect Spi_tech to the free Gemini API

Google lists Uganda as a supported Gemini API / AI Studio region. The Gemini API has a free tier for eligible models, but quotas and availability can change. The current default in this project is `gemini-3.8-flash`; confirm it is available in your AI Studio project before deployment.

1. Open https://aistudio.google.com/ on your phone and sign in.
2. Create or select a project and create an API key in the API keys area.
3. Keep the key private. Do not paste it into chat, GitHub source code, or a public file.
4. For local testing, copy `.env.example` to `.env` and set `GEMINI_API_KEY` to your key.
5. For Render, add `GEMINI_API_KEY` and `GEMINI_MODEL` as environment variables in the service dashboard. Set `GEMINI_MODEL` to `gemini-3.8-flash`.
6. Restart the service and test `!ask Say hello as Spi_tech`.

### Free-tier and privacy limits

- Free-tier quotas are limited by requests per minute, tokens per minute, and requests per day. The actual quotas depend on the model and project; check AI Studio's rate-limit page.
- The free tier's data terms say submitted content may be used to improve Google's products. Do not send private, sensitive, or confidential group messages to the free API. Tell group members that messages explicitly sent to the AI may be processed by Google.
- This API is for developers aged 18 or older under Google's current API terms.
- Spi_tech can respond to `!ask`, mentions/name addressing, and detected genuine questions in group chat. Only selected messages are sent to Gemini; it does not forward every group message.
- A three-second per-group cooldown is included to reduce accidental usage and rate-limit errors.
- If the API is unavailable or quota is exhausted, Spi_tech falls back to simple local replies.


## Owner dashboard and long-term group notes

Spi_tech includes an optional private web control room at `/dashboard`. To enable it, set `OWNER_DASHBOARD_TOKEN` in the Render service environment to a randomly generated secret of at least 32 characters. Keep it private and do not commit it to GitHub. The dashboard uses a bearer token held only in the open page; it is not saved in browser storage. It can inspect connection status and group activity, change global group/private settings, select the AI mode, and enable or pause individual groups.

Group admins can explicitly save up to 30 short group facts with `!remember <fact>`, list them with `!memories`, remove one with `!forget <note-id>`, or clear all with `!forget all confirm`. These are deliberate saved notes, not automatic transcript storage. Notes are visible to group members through `!memories` and are used as reference context for relevant AI questions. Do not save sensitive personal information.

The readiness endpoint `/ready` reports whether WhatsApp is connected; Render's process health endpoint remains `/health`. Reconnection uses capped exponential backoff with jitter, and proactive idle cooldown timestamps persist across restarts.



## Image generation and editing

Spi_tech can generate a new image when a member sends `generate <description>`, for example `generate a futuristic city at night`. A photo upload with a clear edit instruction in its caption (for example, "change the background to a beach") is sent to the image-editing model. Ordinary photo uploads without an edit instruction continue through the existing image-understanding path.

The feature uses Cloudflare Workers AI FLUX.2 Klein 4B. Configure these variables in Render:

- `CLOUDFLARE_ACCOUNT_ID` — the Cloudflare account ID.
- `CLOUDFLARE_API_TOKEN` — an API token permitted to run Workers AI models.

The integration can use Cloudflare's 10,000 free Workers AI neurons per day. Keep the Cloudflare account on the Workers Free plan: on that plan, requests stop when the daily allowance is exhausted. A Workers Paid account can bill usage above the free allowance; this code does not change plans, but it cannot prevent charges if the account is already on a paid plan. Requests are limited to one per sender per chat every 30 seconds. Image prompts are limited to 1,000 characters and uploaded images to 6 MB.


## Voice-note replies

Spi_tech can send a WhatsApp voice note when someone explicitly asks it to speak. Normal replies remain text. Examples include:

- "Voice please"
- "Send me a voice note"
- "Reply using your voice"
- "Say hello in your voice"

Gemini TTS remains the primary voice provider. If it is unavailable or its quota is exhausted, Spi_tech can use Azure Speech as a backup, then convert the audio to WhatsApp-compatible OGG/Opus. The Azure backup uses the standard female Kenyan English voice `en-KE-AsiliaNeural`; it is a regional alternative, not the custom Kampala voice.

To enable the Azure backup, create an Azure Speech resource on the **Free F0** pricing tier and add these environment variables directly in Render (never commit or share the key):

- `AZURE_SPEECH_KEY` — the Speech resource key
- `AZURE_SPEECH_REGION` — the resource region, such as the region shown in its Azure endpoint
- `AZURE_SPEECH_F0_ONLY=true` — an explicit enable switch; Azure backup stays disabled unless this is exactly `true`

Keep the Azure resource on **F0**. F0 currently includes 500,000 standard neural TTS characters per month and 20 real-time synthesis transactions per 60 seconds. The code does not upgrade the Azure resource or switch pricing tiers. The enable switch is only a configuration gate; it cannot detect if someone changes the Azure resource itself to paid S0, so verify F0 in the Azure portal and do not change it to S0.

If Gemini and Azure both fail, Spi_tech sends the text reply instead. Normal messages remain text; voice is generated only after an explicit voice request.


## Private personal vaults and owner inbox

SPI-Tech supports three independent private information compartments: **nursery**, **secondary**, and **primary**. Each compartment has its own independent 32-byte encryption secret. Generate three different values (run the command separately for each) and add them directly to the Render service environment:

~~~bash
openssl rand -base64 32
~~~

- **PERSONAL_VAULT_NURSERY_KEY**
- **PERSONAL_VAULT_SECONDARY_KEY**
- **PERSONAL_VAULT_PRIMARY_KEY**

Never reuse one value for multiple compartments or commit these secrets to GitHub. The vault uses AES-256-GCM encryption, separate per-compartment key derivation, scrypt-hashed shared passwords, failed-attempt lockouts, and an access audit that does not store the question or answer. PostgreSQL (DATABASE_URL) is required. If the required encryption configuration is missing, personal questions are denied rather than answered from the AI model.

Only the verified owner private chat can manage records and issue or revoke access credentials:

- !vault add nursery <label> | <matching phrases separated by ;> | <answer>
- !vault list nursery
- !vault remove nursery <label>
- !vault key create nursery [your password]
- !vault key revoke nursery
- !vault help

Replace nursery with secondary or primary as needed. Each compartment has one shared password: anyone who possesses that compartment's password can use it from their own private WhatsApp chat; no phone-number allowlist is required. If no custom password is supplied, Spi_tech generates one and returns it only to the owner. To choose your own, use `!vault key create nursery YourCustomPassword` (12–128 printable ASCII characters with no spaces). The bot stores only a salted scrypt hash, never the plaintext password. To change it later, run the same create command with the new password; this immediately revokes the previous password for that compartment. `!vault key revoke nursery` disables access without creating a replacement. Only salted scrypt hashes are stored in PostgreSQL. Important: when you choose a custom password, the command you send contains that password and remains visible in the owner WhatsApp chat history; delete that setup message after creating the password. Share the password only with people you trust. A fresh verification is required for every question. It authorizes only that exact pending question, expires after five minutes if unused, and never creates an open-vault session. A new question replaces an unfinished pending request. Group-chat verification remains blocked.

Personal questions and credentials are refused in group chats. The system does not disclose which compartment or record matched. Do not store passwords, PINs, one-time codes, banking credentials, recovery phrases, or private cryptographic keys in this feature.

The owner inbox sends a private alert when a contact explicitly asks to reach or speak with Spica, asks a protected personal question that has no single approved answer, or triggers repeated invalid-key lockout. Alerts include the sender, chat source, and a short message preview. It does not forward ordinary conversations. The owner must have opened the private control chat since the current process start for SPI-TECH to know the exact WhatsApp reply JID.

## Group automation and sticker safety

- Spi_tech batches welcome messages when new members join, including while the group conversation is asleep. Existing ban and suspension checks run before a welcome is sent.
- Group sleep silences all ordinary group-directed messages without stopping activity tracking, learning, rule processing, moderation actions, or new-member welcomes. Only the explicit wake control ends sleep; mentions and `!ask` do not wake the group.
- When awake, Spi_tech replies only when directly mentioned, when someone replies to it, or when a voice response is explicitly requested.
- Use `!about` or directly ask Spi_tech what it does in the group to see its purpose and limits.

- `IGNORED_BOT_NUMBERS` is an optional comma-separated list of international phone numbers (digits only) for automation accounts that Spi_tech must ignore. The competitor account visible in the reported test chat is excluded by default; set this variable to override or extend that list.
- Sticker moderation requires `GEMINI_API_KEY`. Stickers are checked for clearly explicit sexual content; only high-confidence detections trigger automatic action. Automatic deletion and warnings require Spi_tech to have group-admin permissions. Ambiguous classifications are not automatically punished.
- WhatsApp outgoing-message delivery acknowledgements are logged to help diagnose linked-device synchronization issues. These logs do not reveal message contents.

For a linked-device message that displays WhatsApp's “Waiting for this message” placeholder, verify that the same message remains readable after the phone reconnects. Do not delete or regenerate the WhatsApp auth session as a troubleshooting shortcut; preserve the existing session while collecting connection and delivery diagnostics.


## Autonomous web research and knowledge recall

When Spi_tech identifies a factual question that needs current or unfamiliar information, it can search public web sources and answer with source links. Default sources include DuckDuckGo, Wikipedia and Google News RSS; Brave Search and Google Custom Search are optional integrations that require their own API credentials.

Research findings are stored in PostgreSQL when the source-diversity requirement is met. Exact questions can reuse a seven-day fresh cache. For a differently worded but related question, Spi_tech can retrieve up to three older discoveries as historical leads, run a fresh web search, and compare the new evidence with what it previously found. Older records are retained as dated history; they are never treated as current verification by themselves. If fresh sources are unavailable, Spi_tech must say it could not verify the answer rather than presenting old information as current.

Search-result excerpts are not equivalent to reading and independently fact-checking complete articles. Spi_tech should distinguish reported claims from confirmed facts and cite the most relevant source URLs.
