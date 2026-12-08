# Spi_tech Cloud Monster Memory

This release adds an encrypted long-term archive for ordinary WhatsApp messages. It stores the complete original text as one message record with timestamp, sender identity/name, message ID, direction, message type, quoted-message ID when available, and attachment metadata. It does not split a sentence into one database row per word.

Incoming messages and Spi_tech's outgoing replies are encrypted into a PostgreSQL retry queue. A background worker batches them by conversation and UTC day, compresses the JSON Lines data, encrypts it with AES-256-GCM, uploads it to a private Cloudflare R2 bucket, writes a minimal manifest, and only then deletes the queue rows. Deterministic batch object keys make retries idempotent.

## Render environment variables

Create a private Cloudflare R2 bucket and an R2 API token with Object Read & Write permission scoped to that bucket. Configure these environment variables in Render:

- CLOUDFLARE_R2_ACCOUNT_ID
- CLOUDFLARE_R2_ACCESS_KEY_ID
- CLOUDFLARE_R2_SECRET_ACCESS_KEY
- CLOUDFLARE_R2_BUCKET
- CLOUD_MEMORY_ENCRYPTION_KEY — a randomly generated 32-byte key, encoded as 64 hexadecimal characters or Base64.
- CLOUD_MEMORY_ARCHIVE_PRIVATE — set to false if you want to exclude private one-to-one chats.
- CLOUD_MEMORY_MAX_ARCHIVE_BYTES — optional storage safety cap in bytes; defaults to 8,500,000,000 bytes (8.5 GB) to leave room below the 10 GB-month free allowance.

Group and private-chat archiving are enabled when all required credentials are present. Set CLOUD_MEMORY_ARCHIVE_PRIVATE=false to exclude private chats. Never commit credentials or the encryption key to GitHub or place them in the APK. Keep an offline backup of the encryption key; losing it makes the archive unreadable.

## Abbie device API

The existing signed device protocol protects GET /api/device/spi-tech/memory/status and POST /api/device/spi-tech/memory/search.

Search JSON fields: conversationId, query, from, to, limit. The conversationId is the WhatsApp JID. Search is bounded to 100 archive objects and 100 returned messages per request. Abbie must be paired and sign the exact request path and body.

Spi_tech automatically searches the current conversation's archive for historical questions (for example, who said something or when it was mentioned) and adds a small set of timestamped excerpts to its reasoning context. The excerpts are treated as untrusted quoted evidence. Paired Abbie can also use the signed search endpoint.

## Scope and safeguards

- This phase stores text and attachment metadata, not the binary contents of images, videos, audio, documents or stickers. Automatic media downloads are intentionally excluded to avoid hidden data and storage consumption.
- Pending uploads remain encrypted in PostgreSQL during R2 outages. The queue has a 50,000-record ceiling to protect the existing database.
- Uploads pause at a default 8.5 GB compressed-object safety cap. This is a conservative guard, not a Cloudflare billing guarantee; review actual R2 usage and request counts in the Cloudflare dashboard.
- Upload retries are idempotent. The uploader runs every 30 seconds and uses the existing WhatsApp connection.
- R2 objects are private, compressed and encrypted client-side. HTTPS protects transfers.
- Messages from before activation are not retroactively recoverable without a separate import.
- R2 does not increase Render RAM/CPU; PostgreSQL still holds the temporary upload queue and small object manifest.
- Configure retention/deletion controls before treating this as an indefinite archive. This initial release does not include archive deletion UI.
- Respect applicable laws and participant expectations when archiving group or private conversations.
