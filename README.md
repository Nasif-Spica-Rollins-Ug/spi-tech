# Spi_tech — WhatsApp Group AI starter v0.1

This is a **starter project**, not a finished or guaranteed 24/7 service. It connects to WhatsApp using the unofficial Baileys WhatsApp Web library.

## Included in this first coding step

- Group-only message handling
- Link and simple spam detection
- Warnings and warning counts
- Admin-only `!warn`, `!kick`, and `!ban` commands
- Optional automatic removal after a configurable warning threshold (OFF by default)
- Spi_tech's adaptive personality and `!ask` command
- Short-lived conversation context in RAM (not persisted to disk)
- Basic emotional-cue detection to guide tone (not diagnosis or certainty)
- Admin controls for group tone (`!tone`) and clearing learned vocabulary (`!clearstyle`)
- Aggregate group-language learning (word counts only; raw message text is not stored)
- Optional AI-provider adapter, left unconfigured until you choose a provider
- HTTP health endpoint for hosting

Not included yet: polls/quizzes, translation, scam-classification model, scheduled summaries, richer long-term memory, admin dashboard, appeals, and per-group settings UI. These should be added in later stages.

## Important safety and reliability notes

1. Baileys is unofficial. WhatsApp may change its protocol, disconnect the session, or restrict the account. There is no guarantee against account restrictions. Use a separate test number, not your personal/main account.
2. The bot must be a group admin to delete messages or remove members. Start with a test group.
3. Automatic removal of repeat offenders is OFF by default. Test warnings first.
4. This starter does not save raw group messages. It stores warning counts/timestamps and aggregate word frequencies. Tell group members what the assistant does and get appropriate consent.
5. Render's free web service may sleep and its filesystem may be temporary. If `auth_info/` is lost, you may need to pair again. This is not a dependable always-on production setup.
6. Never upload `.env`, `auth_info/`, or API keys to GitHub.

## Run locally

Requires Node.js 20+.

```bash
npm install
cp .env.example .env
npm start
```

Scan the QR shown in the logs using WhatsApp > Linked devices. On a phone-only workflow, you may need a mobile terminal/editor or GitHub's web editor; Render deployment can be done from a GitHub repository.

## Pairing and deployment

- Set `PAIRING_NUMBER` only if you later enable a pairing-code flow; QR pairing is the current default in this starter.
- Push the project to a **private** GitHub repository.
- Create a Render Web Service from that repository.
- Set the environment variables from `.env.example` in Render.
- Do not expect the free service to preserve the WhatsApp session across restarts without persistent storage.

## Commands

- `!help`
- `!ask your question`
- `!warnings @member`
- `!warn @member [reason]` — admin
- `!kick @member` — admin
- `!ban @member` — admin (removes the member; WhatsApp group removal is not a permanent platform-wide ban)

The assistant's default identity is **Spi_tech**: an adaptive mix of intelligent, humorous, confident, warm, wise and thoughtful. The bot only responds conversationally when mentioned or when a message starts with its configured name. Change `BOT_NAME` in the environment to rename it.


## Spi_tech's brain — stage 2

- Spi_tech has an adaptive personality prompt: intelligent, warm, humorous, confident and thoughtful.
- It estimates broad conversational cues (positive/playful, tense, upset, urgent, neutral) from the current message. These are uncertain cues, not facts or diagnoses.
- It keeps up to 12 recent user messages per group in process memory only. This context is lost on restart and is not written to disk.
- Persistent group language learning stores aggregate word counts, not raw message contents.
- Admins can set a group's tone with `!tone adaptive`, `!tone funny`, `!tone calm`, or `!tone direct`.
- Admins can clear learned vocabulary with `!clearstyle`.
- Real open-ended AI responses require a compatible AI endpoint and credentials. Without those, the local fallback is intentionally basic. A provider may charge money; check its pricing and privacy terms before use.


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
- Spi_tech only sends messages when a user addresses it with `!ask` or mentions it / starts a message with its name. It does not send every group message to Gemini.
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

## Group automation and sticker safety

- `IGNORED_BOT_NUMBERS` is an optional comma-separated list of international phone numbers (digits only) for automation accounts that Spi_tech must ignore. The competitor account visible in the reported test chat is excluded by default; set this variable to override or extend that list.
- Sticker moderation requires `GEMINI_API_KEY`. Stickers are checked for clearly explicit sexual content; only high-confidence detections trigger automatic action. Automatic deletion and warnings require Spi_tech to have group-admin permissions. Ambiguous classifications are not automatically punished.
- WhatsApp outgoing-message delivery acknowledgements are logged to help diagnose linked-device synchronization issues. These logs do not reveal message contents.

For a linked-device message that displays WhatsApp's “Waiting for this message” placeholder, verify that the same message remains readable after the phone reconnects. Do not delete or regenerate the WhatsApp auth session as a troubleshooting shortcut; preserve the existing session while collecting connection and delivery diagnostics.
