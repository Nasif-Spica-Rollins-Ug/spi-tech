import { createCipheriv, createDecipheriv, createHash, createHmac, randomBytes } from 'node:crypto';
import { gzipSync, gunzipSync } from 'node:zlib';
import { Pool } from 'pg';

const MAX_PENDING_ROWS = 50000;
const MAX_SEARCH_OBJECTS = 100;
const DAY_MS = 86400000;
let pool = null;
let ready = null;
let lastWarningAt = 0;
const hash = (value) => createHash('sha256').update(value).digest('hex');
const mac = (key, value, encoding) => createHmac('sha256', key).update(value).digest(encoding);

export function parseCloudMemoryKey(value = process.env.CLOUD_MEMORY_ENCRYPTION_KEY) {
  const raw = String(value || '').trim();
  if (!raw) return null;
  const key = /^[a-f0-9]{64}$/i.test(raw) ? Buffer.from(raw, 'hex') : Buffer.from(raw, 'base64');
  return key.length === 32 ? key : null;
}
export function encryptCloudMemoryBytes(value, key = parseCloudMemoryKey()) {
  if (!key || key.length !== 32) throw new Error('A 32-byte cloud memory encryption key is required.');
  return encrypt(value, key);
}
export function decryptCloudMemoryBytes(value, key = parseCloudMemoryKey()) {
  const input = Buffer.from(value);
  if (!key || key.length !== 32 || input.length < 32 || input.subarray(0, 4).toString() !== 'STM1') throw new Error('Invalid cloud memory archive or encryption key.');
  const iv = input.subarray(4, 16);
  const tag = input.subarray(16, 32);
  const decipher = createDecipheriv('aes-256-gcm', key, iv);
  decipher.setAuthTag(tag);
  return Buffer.concat([decipher.update(input.subarray(32)), decipher.final()]);
}
function encrypt(value, key) {
  const iv = randomBytes(12);
  const cipher = createCipheriv('aes-256-gcm', key, iv);
  const ciphertext = Buffer.concat([cipher.update(Buffer.from(value)), cipher.final()]);
  return Buffer.concat([Buffer.from('STM1'), iv, cipher.getAuthTag(), ciphertext]);
}
export function extractCloudMemoryText(content = {}) {
  return String(content.conversation || content.extendedTextMessage?.text || content.imageMessage?.caption
    || content.videoMessage?.caption || content.documentMessage?.caption
    || content.buttonsResponseMessage?.selectedDisplayText || content.listResponseMessage?.title
    || content.templateButtonReplyMessage?.selectedDisplayText || '').trim().slice(0, 20000);
}
function unwrap(message) {
  let content = message?.message || {};
  for (let i = 0; i < 6; i += 1) {
    const wrapped = content.ephemeralMessage?.message || content.viewOnceMessage?.message
      || content.viewOnceMessageV2?.message || content.viewOnceMessageV2Extension?.message
      || content.documentWithCaptionMessage?.message || content.deviceSentMessage?.message
      || content.editedMessage?.message;
    if (!wrapped) break;
    content = wrapped;
  }
  return content;
}
function timestamp(value) {
  const seconds = value && typeof value.toNumber === 'function' ? value.toNumber() : Number(value);
  return Number.isFinite(seconds) && seconds > 0 ? new Date(seconds * 1000).toISOString() : new Date().toISOString();
}
export function createIncomingMessageArchiveRecord(message = {}) {
  const remote = String(message.key?.remoteJid || '');
  if (!remote || remote.endsWith('@broadcast')) return null;
  const content = unwrap(message);
  const context = content.extendedTextMessage?.contextInfo || content.imageMessage?.contextInfo || content.videoMessage?.contextInfo || {};
  return {
    direction: 'incoming', scope: remote.endsWith('@g.us') ? 'group' : 'private',
    conversationId: remote,
    senderId: String(message.key?.participant || message.key?.participantPn || remote),
    senderName: String(message.pushName || message.verifiedBizName || '').slice(0, 120),
    messageId: String(message.key?.id || ''), timestamp: timestamp(message.messageTimestamp),
    text: extractCloudMemoryText(content),
    messageType: Object.keys(content).find((key) => key.endsWith('Message')) || 'message',
    quotedMessageId: String(context.stanzaId || ''),
    media: {
      mimeType: String(content.imageMessage?.mimetype || content.videoMessage?.mimetype || content.audioMessage?.mimetype || content.documentMessage?.mimetype || ''),
      fileName: String(content.documentMessage?.fileName || ''),
      fileLength: Number(content.documentMessage?.fileLength || content.videoMessage?.fileLength || content.audioMessage?.fileLength || 0) || 0
    }
  };
}
export function createOutgoingMessageArchiveRecord({ recipient, payload = {}, sent = {}, ownJid = '' } = {}) {
  if (typeof recipient !== 'string' || !recipient || recipient.endsWith('@broadcast')) return null;
  const mediaType = ['image', 'video', 'audio', 'document', 'sticker'].find((key) => payload[key] !== undefined);
  return {
    direction: 'outgoing', scope: recipient.endsWith('@g.us') ? 'group' : 'private',
    conversationId: recipient, senderId: String(ownJid), senderName: 'Spi_tech',
    messageId: String(sent.key?.id || ''), timestamp: new Date().toISOString(),
    text: String(payload.text || payload.caption || '').trim().slice(0, 20000),
    messageType: mediaType || 'text', quotedMessageId: String(payload.contextInfo?.stanzaId || ''),
    media: { mimeType: String(payload.mimetype || ''), fileName: String(payload.fileName || ''), fileLength: Number(payload[mediaType]?.fileLength || 0) || 0 }
  };
}
function config() {
  const account = String(process.env.CLOUDFLARE_R2_ACCOUNT_ID || '').trim();
  const access = String(process.env.CLOUDFLARE_R2_ACCESS_KEY_ID || '').trim();
  const secret = String(process.env.CLOUDFLARE_R2_SECRET_ACCESS_KEY || '').trim();
  const bucket = String(process.env.CLOUDFLARE_R2_BUCKET || '').trim();
  const key = parseCloudMemoryKey();
  if (!/^[a-f0-9]{32}$/i.test(account) || !access || !secret || !/^[a-z0-9][a-z0-9._-]{1,62}$/i.test(bucket) || !key) return null;
  return { account, access, secret, bucket, key, prefix: String(process.env.CLOUD_MEMORY_PREFIX || 'spi-tech-memory').replace(/^\/+|\/+$/g, '') };
}
export function isCloudMemoryConfigured() { return Boolean(config() && process.env.DATABASE_URL); }
function db() {
  if (!process.env.DATABASE_URL) throw new Error('Cloud memory requires DATABASE_URL.');
  if (!pool) pool = new Pool({ connectionString: process.env.DATABASE_URL, max: 2, idleTimeoutMillis: 30000, connectionTimeoutMillis: 10000, ssl: process.env.DATABASE_SSL === 'false' ? false : { rejectUnauthorized: false } });
  return pool;
}
async function ensure() {
  if (!ready) ready = (async () => {
    const p = db();
    await p.query("CREATE TABLE IF NOT EXISTS public.spi_tech_cloud_memory_pending (id text PRIMARY KEY, scope text NOT NULL CHECK (scope IN ('group','private')), conversation_hash text NOT NULL, message_at timestamptz NOT NULL, ciphertext bytea NOT NULL, size_bytes bigint NOT NULL DEFAULT 0, status text NOT NULL DEFAULT 'pending' CHECK (status IN ('pending','claimed')), claimed_at timestamptz, created_at timestamptz NOT NULL DEFAULT now())");
    await p.query('CREATE INDEX IF NOT EXISTS spi_tech_cloud_memory_pending_order_idx ON public.spi_tech_cloud_memory_pending (status, created_at)');
    await p.query('CREATE TABLE IF NOT EXISTS public.spi_tech_cloud_memory_objects (object_key text PRIMARY KEY, scope text NOT NULL, conversation_hash text NOT NULL, day_key date NOT NULL, message_count integer NOT NULL, min_message_at timestamptz NOT NULL, max_message_at timestamptz NOT NULL, compressed_bytes bigint NOT NULL, created_at timestamptz NOT NULL DEFAULT now())');
    await p.query('CREATE INDEX IF NOT EXISTS spi_tech_cloud_memory_objects_lookup_idx ON public.spi_tech_cloud_memory_objects (conversation_hash, day_key DESC)');
  })().catch((error) => { ready = null; throw error; });
  await ready;
  return db();
}
function awsEncode(value) { return encodeURIComponent(value).replace(/[!'()*]/g, (c) => '%' + c.charCodeAt(0).toString(16).toUpperCase()); }
async function r2(method, key, body = null) {
  const c = config();
  if (!c) throw new Error('Cloud memory R2 credentials and encryption key are not configured.');
  const host = c.account + '.r2.cloudflarestorage.com';
  const uri = '/' + awsEncode(c.bucket) + '/' + key.split('/').map(awsEncode).join('/');
  const payload = body ? Buffer.from(body) : Buffer.alloc(0);
  const payloadHash = hash(payload);
  const date = new Date().toISOString().replace(/[:-]|\.\d{3}/g, '');
  const day = date.slice(0, 8);
  const signed = 'host;x-amz-content-sha256;x-amz-date';
  const canonicalHeaders = 'host:' + host + '\nx-amz-content-sha256:' + payloadHash + '\nx-amz-date:' + date + '\n';
  const canonical = method + '\n' + uri + '\n\n' + canonicalHeaders + '\n' + signed + '\n' + payloadHash;
  const scope = day + '/auto/s3/aws4_request';
  const toSign = 'AWS4-HMAC-SHA256\n' + date + '\n' + scope + '\n' + hash(canonical);
  const kDate = mac(Buffer.from('AWS4' + c.secret), day);
  const kRegion = mac(kDate, 'auto');
  const kService = mac(kRegion, 's3');
  const kSigning = mac(kService, 'aws4_request');
  const signature = mac(kSigning, toSign, 'hex');
  const authorization = 'AWS4-HMAC-SHA256 Credential=' + c.access + '/' + scope + ', SignedHeaders=' + signed + ', Signature=' + signature;
  const response = await fetch('https://' + host + uri, {
    method, headers: { 'x-amz-date': date, 'x-amz-content-sha256': payloadHash, authorization, ...(method === 'PUT' ? { 'content-type': 'application/octet-stream' } : {}) },
    body: method === 'PUT' ? payload : undefined, signal: AbortSignal.timeout(30000)
  });
  if (!response.ok) throw new Error('R2 ' + method + ' failed (HTTP ' + response.status + '): ' + (await response.text().catch(() => '')).slice(0, 180));
  return method === 'GET' ? Buffer.from(await response.arrayBuffer()) : true;
}
export async function queueCloudMemoryMessage(record) {
  if (!record || !['group', 'private'].includes(record.scope) || !record.conversationId || !config()) return false;
  if (record.scope === 'private' && process.env.CLOUD_MEMORY_ARCHIVE_PRIVATE === 'false') return false;
  const p = await ensure();
  const conversationHash = hash(String(record.conversationId).toLowerCase());
  const identity = record.messageId || [record.timestamp, record.senderId, record.text].join('|');
  const id = hash([record.scope, conversationHash, identity, record.direction].join('\n'));
  const count = await p.query('SELECT COUNT(*)::int AS count FROM public.spi_tech_cloud_memory_pending');
  if (Number(count.rows[0]?.count || 0) >= MAX_PENDING_ROWS) {
    if (Date.now() - lastWarningAt > 60000) {
      lastWarningAt = Date.now();
      console.error('Cloud memory pending queue reached its safety ceiling; inspect R2 connectivity and pending records.');
    }
    return false;
  }
  const payload = encrypt(JSON.stringify({ ...record, archiveId: id }), config().key);
  await p.query('INSERT INTO public.spi_tech_cloud_memory_pending (id,scope,conversation_hash,message_at,ciphertext,size_bytes) VALUES ($1,$2,$3,$4,$5,$6) ON CONFLICT (id) DO NOTHING', [id, record.scope, conversationHash, record.timestamp, payload, payload.length]);
  return true;
}
const dayKey = (value) => new Date(value).toISOString().slice(0, 10);
async function uploadBatch(rows, c) {
  const records = rows.map((row) => JSON.parse(decryptCloudMemoryBytes(row.ciphertext, c.key).toString('utf8')));
  const compressed = gzipSync(Buffer.from(records.map((item) => JSON.stringify(item)).join('\n') + '\n'));
  const encrypted = encrypt(compressed, c.key);
  const batchId = hash(rows.map((row) => row.id).sort().join('\n')).slice(0, 32);
  const first = rows[0];
  const maxArchiveBytes = Math.max(1024 * 1024, Number(process.env.CLOUD_MEMORY_MAX_ARCHIVE_BYTES) || 8500000000);
  const stored = await db().query('SELECT COALESCE(SUM(compressed_bytes),0)::bigint AS bytes FROM public.spi_tech_cloud_memory_objects');
  if (Number(stored.rows[0]?.bytes || 0) + encrypted.length > maxArchiveBytes) {
    throw new Error('Configured cloud archive safety cap reached; uploads are paused to protect the free storage allowance.');
  }
  const objectKey = c.prefix + '/v1/' + first.scope + '/' + first.conversation_hash + '/' + dayKey(first.message_at) + '/' + batchId + '.jsonl.gz.enc';
  await r2('PUT', objectKey, encrypted);
  const min = rows.reduce((v, row) => new Date(row.message_at) < v ? new Date(row.message_at) : v, new Date(first.message_at));
  const max = rows.reduce((v, row) => new Date(row.message_at) > v ? new Date(row.message_at) : v, new Date(first.message_at));
  const p = db();
  await p.query('INSERT INTO public.spi_tech_cloud_memory_objects (object_key,scope,conversation_hash,day_key,message_count,min_message_at,max_message_at,compressed_bytes) VALUES ($1,$2,$3,$4,$5,$6,$7,$8) ON CONFLICT (object_key) DO UPDATE SET message_count=EXCLUDED.message_count,min_message_at=EXCLUDED.min_message_at,max_message_at=EXCLUDED.max_message_at,compressed_bytes=EXCLUDED.compressed_bytes', [objectKey, first.scope, first.conversation_hash, dayKey(first.message_at), rows.length, min.toISOString(), max.toISOString(), compressed.length]);
  await p.query('DELETE FROM public.spi_tech_cloud_memory_pending WHERE id = ANY($1::text[])', [rows.map((row) => row.id)]);
}
export async function flushCloudMemoryArchive({ limit = 200 } = {}) {
  const c = config();
  if (!c || !process.env.DATABASE_URL) return 0;
  const p = await ensure();
  const claim = await p.query("WITH selected AS (SELECT id FROM public.spi_tech_cloud_memory_pending WHERE status='pending' OR (status='claimed' AND claimed_at < now() - interval '10 minutes') ORDER BY created_at LIMIT $1 FOR UPDATE SKIP LOCKED) UPDATE public.spi_tech_cloud_memory_pending q SET status='claimed',claimed_at=now() FROM selected WHERE q.id=selected.id RETURNING q.id,q.scope,q.conversation_hash,q.message_at,q.ciphertext", [Math.max(1, Math.min(1000, Number(limit) || 200))]);
  const groups = new Map();
  for (const row of claim.rows) {
    const k = row.scope + '|' + row.conversation_hash + '|' + dayKey(row.message_at);
    if (!groups.has(k)) groups.set(k, []);
    groups.get(k).push(row);
  }
  let uploaded = 0;
  for (const rows of groups.values()) {
    try { await uploadBatch(rows, c); uploaded += rows.length; }
    catch (error) {
      await p.query("UPDATE public.spi_tech_cloud_memory_pending SET status='pending',claimed_at=NULL WHERE id=ANY($1::text[])", [rows.map((row) => row.id)]).catch(() => {});
      console.warn('Cloud memory upload failed; encrypted records remain queued:', error.message);
    }
  }
  return uploaded;
}
export async function getCloudMemoryStatus() {
  if (!isCloudMemoryConfigured()) return { configured: false, enabled: false, pendingMessages: 0, archivedMessages: 0, archivedBytes: 0, archivePrivateChats: process.env.CLOUD_MEMORY_ARCHIVE_PRIVATE !== 'false' };
  const p = await ensure();
  const result = await p.query('SELECT (SELECT COUNT(*)::int FROM public.spi_tech_cloud_memory_pending) AS pending,(SELECT COALESCE(SUM(message_count),0)::bigint FROM public.spi_tech_cloud_memory_objects) AS messages,(SELECT COALESCE(SUM(compressed_bytes),0)::bigint FROM public.spi_tech_cloud_memory_objects) AS bytes,(SELECT COUNT(*)::int FROM public.spi_tech_cloud_memory_objects) AS objects');
  const row = result.rows[0] || {};
  return { configured: true, enabled: true, pendingMessages: Number(row.pending || 0), archivedMessages: Number(row.messages || 0), archivedBytes: Number(row.bytes || 0), archiveObjects: Number(row.objects || 0), archivePrivateChats: process.env.CLOUD_MEMORY_ARCHIVE_PRIVATE !== 'false' };
}
export async function searchCloudMemoryMessages({ conversationId, query = '', from = null, to = null, limit = 20 } = {}) {
  const c = config();
  if (!c) throw new Error('Cloud memory is not configured.');
  if (typeof conversationId !== 'string' || !conversationId.trim() || conversationId.length > 180) throw new Error('A valid conversation ID is required.');
  const p = await ensure();
  const conversationHash = hash(conversationId.toLowerCase());
  const start = from ? new Date(from) : new Date(Date.now() - 365 * DAY_MS);
  const end = to ? new Date(to) : new Date(Date.now() + DAY_MS);
  if (Number.isNaN(start.getTime()) || Number.isNaN(end.getTime()) || end <= start) throw new Error('Invalid archive date range.');
  const objects = await p.query('SELECT object_key FROM public.spi_tech_cloud_memory_objects WHERE conversation_hash=$1 AND max_message_at >= $2 AND min_message_at < $3 ORDER BY day_key DESC LIMIT $4', [conversationHash, start.toISOString(), end.toISOString(), MAX_SEARCH_OBJECTS]);
  const stopwords = new Set(['what','when','where','who','why','how','did','does','do','is','are','was','were','the','a','an','and','or','to','of','in','on','at','for','with','that','this','we','you','i','they','he','she','it','about','tell','me','please','can','could','would']);
  const terms = String(query || '').toLowerCase().split(/\s+/).map((word) => word.replace(/[^\p{L}\p{N}]/gu, '')).filter((word) => word.length > 1 && !stopwords.has(word)).slice(0, 12);
  const matches = [];
  for (const item of objects.rows) {
    const compressed = decryptCloudMemoryBytes(await r2('GET', item.object_key), c.key);
    for (const line of gunzipSync(compressed).toString('utf8').split('\n')) {
      if (!line) continue;
      const record = JSON.parse(line);
      const searchable = [record.text, record.senderName, record.senderId, record.messageType].join(' ').toLowerCase();
      const score = terms.filter((term) => searchable.includes(term)).length;
      if (terms.length && score === 0) continue;
      const at = new Date(record.timestamp).getTime();
      if (at >= start.getTime() && at < end.getTime()) matches.push({ record, score });
    }
  }
  matches.sort((a, b) => b.score - a.score || new Date(b.record.timestamp) - new Date(a.record.timestamp));
  return matches.slice(0, Math.max(1, Math.min(100, Number(limit) || 20))).map((item) => item.record).reverse();
}
export async function closeCloudMemoryPool() {
  if (!pool) return;
  const active = pool;
  pool = null;
  ready = null;
  await active.end();
}
