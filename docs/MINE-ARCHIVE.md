# Mine full-chat archive

Mine's private archive is stored in the dedicated PostgreSQL table
`public.spi_tech_mine_archive`, separate from Abbie's conversation state and
from Mine's monitoring counters. Message content and media bytes are encrypted
with AES-256-GCM before they are written to PostgreSQL.

## Required Render environment

Set these variables on the Spi_tech service before enabling the archive:

- `DATABASE_URL`: PostgreSQL connection string. The archive deliberately does
  not fall back to the local JSON store.
- `MINE_ARCHIVE_ENCRYPTION_KEY`: a private 32-byte key encoded as 64 hex
  characters. Generate one locally with `openssl rand -hex 32`.
- `MINE_ENABLED=true` and `MINE_WHATSAPP_NUMBER`: the existing Mine feature
  settings for the allowlisted girlfriend chat.
- `OWNER_DASHBOARD_TOKEN`: the existing dashboard token (at least 32 chars).

Never commit the encryption key or send it in chat. Keep a secure offline
backup. If the key is lost, archived messages and media cannot be decrypted.
Do not rotate the key without first decrypting and re-encrypting the archive.

## What is archived

- Incoming messages routed through Mine, including text and supported WhatsApp
  media (images, video, audio, documents and stickers).
- Outgoing messages sent to the configured Mine contact, including supported
  binary media payloads.
- Owner `!SG mode` test messages in a separate test conversation namespace.
- Message direction, WhatsApp message ID, and message timestamp.

Media downloads are bounded to 64 MiB per attachment by default. Configure
`MINE_ARCHIVE_MAX_MEDIA_BYTES` to a value up to 128 MiB if the service has
sufficient memory and database capacity. An attachment over the configured
limit or a failed WhatsApp media download is recorded as an archive failure.
The message record and original WhatsApp payload are still saved when possible,
and the dashboard shows that its media bytes were not archived.

## Monitoring and selective deletion

The owner dashboard's **Mine full-chat archive** panel shows message counts,
stored bytes and per-conversation totals. It lists recent messages and
attachments, lets the owner download archived media, and supports deleting
selected messages. Deletion is permanent. No automatic retention or automatic
deletion is performed when storage grows.

The archive API is protected by `OWNER_DASHBOARD_TOKEN`. Message content is
decrypted only for an authenticated dashboard request. The database stores
ciphertext, nonce and authentication tag; message content and media are not
written into Mine monitoring events.

## Operational notes

- Configure the database and encryption key before relying on full archiving.
  If either is unavailable, the bot continues responding but records an
  `archive_failed` monitoring event; check the dashboard before treating the
  archive as complete.
- PostgreSQL storage usage shown by the dashboard is the sum of encrypted
  archive payload bytes, not the entire database's disk usage or provider
  billing metric.
- WhatsApp's linked-device integration is provided by Baileys and is subject
  to WhatsApp protocol and media-download limitations.
