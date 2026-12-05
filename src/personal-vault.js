import {
  createCipheriv, createDecipheriv, createHmac, hkdfSync,
  randomBytes, scrypt as scryptCallback, timingSafeEqual
} from 'node:crypto';
import { promisify } from 'node:util';
import { Pool } from 'pg';
import { notifyOwnerOfPersonalQuestion } from './owner-inbox.js';

const scrypt = promisify(scryptCallback);
const VAULT_NAMES = Object.freeze(['nursery', 'secondary', 'primary']);
const VAULT_ENV = Object.freeze({
  nursery: 'PERSONAL_VAULT_NURSERY_KEY',
  secondary: 'PERSONAL_VAULT_SECONDARY_KEY',
  primary: 'PERSONAL_VAULT_PRIMARY_KEY'
});
const KEY_PREFIX = 'sv_';
const PENDING_TTL_MS = 5 * 60 * 1000;
const MAX_KEY_ATTEMPTS = 5;
const LOCKOUT_MS = 15 * 60 * 1000;
const pendingQuestions = new Map();
const failedAttempts = new Map();
let pool;
let schemaReady;

const normalizeJid = (value) => String(value || '').trim().toLowerCase().replace(/:\d+(?=@)/, '');
const normalizeText = (value) => String(value || '').normalize('NFKC').toLocaleLowerCase().replace(/[^\p{L}\p{N}]+/gu, ' ').trim().replace(/\s+/g, ' ');
const uuid = () => randomBytes(16).toString('hex');

function getVaultKeys(vault) {
  const envName = VAULT_ENV[vault];
  if (!envName) throw new Error('Unknown vault.');
  const raw = process.env[envName];
  if (!raw) throw new Error('This vault is not configured.');
  const master = Buffer.from(raw, 'base64');
  if (master.length !== 32) throw new Error(envName + ' must be a base64-encoded 32-byte random key.');
  const derived = Buffer.from(hkdfSync('sha256', master, Buffer.from('spi-tech-personal-vault-v1'), Buffer.from(vault), 64));
  return { encryption: derived.subarray(0, 32), identity: derived.subarray(32, 64) };
}

function getPool() {
  if (!process.env.DATABASE_URL) throw new Error('The persistent database is unavailable.');
  if (!pool) pool = new Pool({
    connectionString: process.env.DATABASE_URL,
    max: 2,
    idleTimeoutMillis: 30000,
    connectionTimeoutMillis: 10000,
    ssl: process.env.DATABASE_SSL === 'false' ? false : { rejectUnauthorized: false }
  });
  return pool;
}

async function ensureSchema() {
  if (!schemaReady) {
    schemaReady = (async () => {
      const db = getPool();
      await db.query("CREATE TABLE IF NOT EXISTS public.spi_tech_private_vault_records (id text PRIMARY KEY, vault text NOT NULL CHECK (vault IN ('nursery','secondary','primary')), ciphertext bytea NOT NULL, nonce bytea NOT NULL, auth_tag bytea NOT NULL, created_at timestamptz NOT NULL DEFAULT now())");
      await db.query("CREATE TABLE IF NOT EXISTS public.spi_tech_private_vault_keys (id text PRIMARY KEY, vault text NOT NULL CHECK (vault IN ('nursery','secondary','primary')), contact_hash text NOT NULL, salt bytea NOT NULL, key_hash bytea NOT NULL, revoked_at timestamptz, created_at timestamptz NOT NULL DEFAULT now(), UNIQUE (vault, contact_hash))");
      await db.query("CREATE TABLE IF NOT EXISTS public.spi_tech_private_vault_audit (id text PRIMARY KEY, vault text NOT NULL CHECK (vault IN ('nursery','secondary','primary')), actor_hash text NOT NULL, record_hash text NOT NULL, outcome text NOT NULL CHECK (outcome IN ('key_created','key_revoked','record_added','record_removed','access_granted','access_denied')), created_at timestamptz NOT NULL DEFAULT now())");
      await db.query('CREATE INDEX IF NOT EXISTS spi_tech_private_vault_records_vault_idx ON public.spi_tech_private_vault_records (vault)');
      await db.query('CREATE INDEX IF NOT EXISTS spi_tech_private_vault_keys_contact_idx ON public.spi_tech_private_vault_keys (contact_hash, vault)');
      await db.query('CREATE INDEX IF NOT EXISTS spi_tech_private_vault_audit_time_idx ON public.spi_tech_private_vault_audit (created_at DESC)');
    })().catch((error) => {
      schemaReady = null;
      throw error;
    });
  }
  await schemaReady;
}

function encryptRecord(vault, record) {
  const { encryption } = getVaultKeys(vault);
  const nonce = randomBytes(12);
  const cipher = createCipheriv('aes-256-gcm', encryption, nonce);
  const ciphertext = Buffer.concat([cipher.update(JSON.stringify(record), 'utf8'), cipher.final()]);
  return { ciphertext, nonce, authTag: cipher.getAuthTag() };
}

function decryptRecord(vault, row) {
  const { encryption } = getVaultKeys(vault);
  const decipher = createDecipheriv('aes-256-gcm', encryption, row.nonce);
  decipher.setAuthTag(row.auth_tag);
  const plaintext = Buffer.concat([decipher.update(row.ciphertext), decipher.final()]).toString('utf8');
  return JSON.parse(plaintext);
}

function contactHashes(vault, aliases = []) {
  const { identity } = getVaultKeys(vault);
  return [...new Set(aliases.map(normalizeJid).filter(Boolean))]
    .map((jid) => createHmac('sha256', identity).update(jid).digest('hex'));
}

function pendingKey(aliases = []) {
  return aliases.map(normalizeJid).filter(Boolean).sort()[0] || null;
}

async function audit(vault, aliases, recordId, outcome) {
  const { identity } = getVaultKeys(vault);
  const actorHash = createHmac('sha256', identity).update([...aliases].map(normalizeJid).sort().join('|')).digest('hex');
  const recordHash = createHmac('sha256', identity).update(String(recordId || 'none')).digest('hex');
  await getPool().query(
    'INSERT INTO public.spi_tech_private_vault_audit (id, vault, actor_hash, record_hash, outcome) VALUES ($1,$2,$3,$4,$5)',
    [uuid(), vault, actorHash, recordHash, outcome]
  );
}

export function isVaultName(value) {
  return VAULT_NAMES.includes(String(value || '').toLowerCase());
}

export function isVaultKeyMessage(value) {
  return /^sv_[A-Za-z0-9_-]{32}$/.test(String(value || '').trim());
}

export async function addVaultRecord(vault, label, aliases, value, ownerAliases = []) {
  vault = String(vault || '').toLowerCase();
  if (!isVaultName(vault)) throw new Error('Choose nursery, secondary, or primary.');
  const cleanLabel = String(label || '').trim().slice(0, 100);
  const cleanAliases = [...new Set((Array.isArray(aliases) ? aliases : []).map(normalizeText).filter(Boolean))].slice(0, 20);
  const cleanValue = String(value || '').trim();
  if (!cleanLabel || !cleanAliases.length || !cleanValue) throw new Error('A label, at least one matching phrase, and a value are required.');
  if (cleanValue.length > 12000) throw new Error('Vault entries are limited to 12,000 characters.');
  const encrypted = encryptRecord(vault, { label: cleanLabel, aliases: cleanAliases, value: cleanValue });
  const id = uuid();
  await ensureSchema();
  await getPool().query(
    'INSERT INTO public.spi_tech_private_vault_records (id, vault, ciphertext, nonce, auth_tag) VALUES ($1,$2,$3,$4,$5)',
    [id, vault, encrypted.ciphertext, encrypted.nonce, encrypted.authTag]
  );
  await audit(vault, ownerAliases, id, 'record_added');
  return { id, label: cleanLabel };
}

export async function listVaultRecords(vault) {
  vault = String(vault || '').toLowerCase();
  if (!isVaultName(vault)) throw new Error('Choose nursery, secondary, or primary.');
  await ensureSchema();
  const result = await getPool().query(
    'SELECT id, ciphertext, nonce, auth_tag FROM public.spi_tech_private_vault_records WHERE vault = $1 ORDER BY created_at DESC',
    [vault]
  );
  return result.rows.map((row) => ({ id: row.id, label: decryptRecord(vault, row).label }));
}

export async function removeVaultRecord(vault, label, ownerAliases = []) {
  vault = String(vault || '').toLowerCase();
  if (!isVaultName(vault)) throw new Error('Choose nursery, secondary, or primary.');
  await ensureSchema();
  const result = await getPool().query(
    'SELECT id, ciphertext, nonce, auth_tag FROM public.spi_tech_private_vault_records WHERE vault = $1',
    [vault]
  );
  const target = result.rows.find((row) => normalizeText(decryptRecord(vault, row).label) === normalizeText(label));
  if (!target) return false;
  await getPool().query('DELETE FROM public.spi_tech_private_vault_records WHERE id = $1', [target.id]);
  for (const [key, pending] of pendingQuestions) if (pending.recordId === target.id) pendingQuestions.delete(key);
  await audit(vault, ownerAliases, target.id, 'record_removed');
  return true;
}

export async function createVaultAccessKey(vault, contactJid, ownerAliases = []) {
  vault = String(vault || '').toLowerCase();
  if (!isVaultName(vault)) throw new Error('Choose nursery, secondary, or primary.');
  const contact = normalizeJid(contactJid);
  if (!contact || (!contact.endsWith('@s.whatsapp.net') && !contact.endsWith('@lid'))) throw new Error('A valid private WhatsApp contact is required.');
  const hashes = contactHashes(vault, [contact]);
  const salt = randomBytes(16);
  const key = KEY_PREFIX + randomBytes(24).toString('base64url');
  const keyHash = await scrypt(key, salt, 64, { N: 16384, r: 8, p: 1, maxmem: 64 * 1024 * 1024 });
  await ensureSchema();
  await getPool().query(
    'INSERT INTO public.spi_tech_private_vault_keys (id, vault, contact_hash, salt, key_hash, revoked_at) VALUES ($1,$2,$3,$4,$5,NULL) ON CONFLICT (vault, contact_hash) DO UPDATE SET id=EXCLUDED.id, salt=EXCLUDED.salt, key_hash=EXCLUDED.key_hash, revoked_at=NULL, created_at=now()',
    [uuid(), vault, hashes[0], salt, keyHash]
  );
  await audit(vault, ownerAliases.length ? ownerAliases : [contact], 'key', 'key_created');
  return key;
}

export async function revokeVaultAccessKey(vault, contactJid, ownerAliases = []) {
  vault = String(vault || '').toLowerCase();
  if (!isVaultName(vault)) throw new Error('Choose nursery, secondary, or primary.');
  const hashes = contactHashes(vault, [contactJid]);
  await ensureSchema();
  const result = await getPool().query(
    'UPDATE public.spi_tech_private_vault_keys SET revoked_at = now() WHERE vault = $1 AND contact_hash = ANY($2::text[]) AND revoked_at IS NULL',
    [vault, hashes]
  );
  await audit(vault, ownerAliases.length ? ownerAliases : [contactJid], 'key', 'key_revoked');
  return result.rowCount > 0;
}

async function findQuestionRecord(question) {
  const normalized = normalizeText(question);
  if (!normalized) return null;
  await ensureSchema();
  const matches = [];
  for (const vault of VAULT_NAMES) {
    const result = await getPool().query(
      'SELECT id, ciphertext, nonce, auth_tag FROM public.spi_tech_private_vault_records WHERE vault = $1',
      [vault]
    );
    for (const row of result.rows) {
      const record = decryptRecord(vault, row);
      const paddedQuestion = ' ' + normalized + ' ';
      if (record.aliases.some((alias) => paddedQuestion.includes(' ' + alias + ' '))) matches.push({ vault, id: row.id, record });
    }
  }
  if (matches.length > 1) return { ambiguous: true };
  return matches[0] || null;
}

async function verifyKey(vault, aliases, submittedKey) {
  const hashes = contactHashes(vault, aliases);
  if (!hashes.length) return false;
  const result = await getPool().query(
    'SELECT salt, key_hash FROM public.spi_tech_private_vault_keys WHERE vault = $1 AND contact_hash = ANY($2::text[]) AND revoked_at IS NULL LIMIT 1',
    [vault, hashes]
  );
  const row = result.rows[0];
  if (!row) return false;
  const candidate = await scrypt(submittedKey, row.salt, row.key_hash.length, { N: 16384, r: 8, p: 1, maxmem: 64 * 1024 * 1024 });
  return candidate.length === row.key_hash.length && timingSafeEqual(candidate, row.key_hash);
}

function clearPending(pending) {
  for (const alias of pending.aliases) pendingQuestions.delete(normalizeJid(alias));
}

export async function handleVaultIncomingMessage(sock, message, { replyJid, aliases = [], text: suppliedText = null } = {}) {
  const chat = message?.key?.remoteJid;
  if (!chat) return false;
  const text = String(suppliedText ?? message?.message?.conversation ?? message?.message?.extendedTextMessage?.text ?? '').trim();
  if (!text || !replyJid) return false;
  if (chat.endsWith('@g.us')) {
    if (isVaultKeyMessage(text) || isOwnerPersonalQuestion(text)) {
      if (isOwnerPersonalQuestion(text)) await notifyOwnerOfPersonalQuestion(sock, message, { text, chatType: 'group', reason: 'The question was asked in a group and was not answered there.' });
      await sock.sendMessage(replyJid, { text: 'I cannot handle personal information or sensitive verification in a group chat. Please continue privately.' });
      return true;
    }
    return false;
  }
  const keys = aliases.map(normalizeJid).filter(Boolean);
  const primary = pendingKey(keys);
  const lock = primary ? failedAttempts.get(primary) : null;
  if (lock && lock.until > Date.now()) {
    await sock.sendMessage(replyJid, { text: 'I cannot verify another request from this chat yet. Please try again later.' });
    return true;
  }

  if (isVaultKeyMessage(text)) {
    const pending = keys.map((alias) => pendingQuestions.get(alias)).find(Boolean);
    if (!pending || pending.expiresAt <= Date.now()) {
      if (pending) clearPending(pending);
      await sock.sendMessage(replyJid, { text: 'There is no active question waiting for verification. Please ask your question again.' });
      return true;
    }
    clearPending(pending);
    const valid = await verifyKey(pending.vault, keys, text).catch(() => false);
    if (!valid) {
      const attempts = (failedAttempts.get(primary)?.count || 0) + 1;
      failedAttempts.set(primary, { count: attempts, until: attempts >= MAX_KEY_ATTEMPTS ? Date.now() + LOCKOUT_MS : 0 });
      await audit(pending.vault, keys, pending.recordId, 'access_denied').catch(() => {});
      if (attempts >= MAX_KEY_ATTEMPTS) await notifyOwnerOfPersonalQuestion(sock, message, { text: pending.question, chatType: 'private', reason: 'Repeated invalid key attempts triggered a temporary lockout.' });
      await sock.sendMessage(replyJid, { text: attempts >= MAX_KEY_ATTEMPTS ? 'Verification is temporarily locked for this chat. Please contact the owner.' : 'That key could not verify this request. The question remains protected.' });
      return true;
    }
    failedAttempts.delete(primary);
    const result = await getPool().query(
      'SELECT id, ciphertext, nonce, auth_tag FROM public.spi_tech_private_vault_records WHERE id = $1 AND vault = $2',
      [pending.recordId, pending.vault]
    );
    if (!result.rows[0]) {
      await sock.sendMessage(replyJid, { text: 'That information is no longer available.' });
      return true;
    }
    const record = decryptRecord(pending.vault, result.rows[0]);
    await audit(pending.vault, keys, pending.recordId, 'access_granted');
    await sock.sendMessage(replyJid, { text: record.value });
    return true;
  }

  const previous = keys.map((alias) => pendingQuestions.get(alias)).find(Boolean);
  if (previous) clearPending(previous);
  const allVaultsReady = VAULT_NAMES.every((vault) => {
    try { getVaultKeys(vault); return true; } catch { return false; }
  });
  if (!allVaultsReady && isOwnerPersonalQuestion(text)) {
    await notifyOwnerOfPersonalQuestion(sock, message, { text, chatType: 'private', reason: 'The independent vault encryption keys are not all configured.' });
    await sock.sendMessage(replyJid, { text: 'I do not have an approved answer to that personal question. Please ask Spica directly.' });
    return true;
  }
  const match = await findQuestionRecord(text).catch(() => null);
  if (!match && isOwnerPersonalQuestion(text)) {
    await notifyOwnerOfPersonalQuestion(sock, message, { text, chatType: 'private', reason: 'No matching approved vault record was found.' });
    await sock.sendMessage(replyJid, { text: 'I do not have an approved answer to that personal question. Please ask Spica directly.' });
    return true;
  }
  if (!match) return false;
  if (match.ambiguous) {
    await notifyOwnerOfPersonalQuestion(sock, message, { text, chatType: 'private', reason: 'More than one protected record matched; no answer was released.' });
    await sock.sendMessage(replyJid, { text: 'I cannot safely identify one approved answer to that question. Please ask Spica directly.' });
    return true;
  }
  const pending = { vault: match.vault, recordId: match.id, aliases: keys, question: text, expiresAt: Date.now() + PENDING_TTL_MS };
  for (const alias of keys) pendingQuestions.set(alias, pending);
  await sock.sendMessage(replyJid, {
    text: 'I need a private access key before I can answer that question. Send the key in this chat within 5 minutes. This verification applies only to the question you just asked.'
  });
  return true;
}

export async function closePersonalVaultPool() {
  if (!pool) return;
  const current = pool;
  pool = null;
  schemaReady = null;
  await current.end();
}
).test(String(value || '').trim());
}

export function isOwnerPersonalQuestion(value) {
  const text = String(value || '');
  const personalTopic = /\b(?:name|age|family|hobby|hobbies|favourite|favorite|song|music|artist|movie|film|colour|color|food|interest|relationship|girlfriend|school|work|job|career|background|birthday|address|location|whereabouts|phone|plans|dream|goal|personality|friends|friend|live|lives|occupation|profession|vault|secret|private|personal|password|pin|credential|bank|finance|medical|health|identity)\b/i.test(text);
  const namesOwner = /\b(?:spica|the owner|your creator|my creator)\b/i.test(text);
  const usesOwnerPronoun = /\b(?:his|her|he|she)\b/i.test(text);
  const asksAboutOwner = /\b(?:tell me about|describe|who is|what is|what's|whats)\b/i.test(text);
  return (namesOwner && (personalTopic || asksAboutOwner)) || (usesOwnerPronoun && personalTopic);
}

export async function addVaultRecord(vault, label, aliases, value, ownerAliases = []) {
  vault = String(vault || '').toLowerCase();
  if (!isVaultName(vault)) throw new Error('Choose nursery, secondary, or primary.');
  const cleanLabel = String(label || '').trim().slice(0, 100);
  const cleanAliases = [...new Set((Array.isArray(aliases) ? aliases : []).map(normalizeText).filter(Boolean))].slice(0, 20);
  const cleanValue = String(value || '').trim();
  if (!cleanLabel || !cleanAliases.length || !cleanValue) throw new Error('A label, at least one matching phrase, and a value are required.');
  if (cleanValue.length > 12000) throw new Error('Vault entries are limited to 12,000 characters.');
  const encrypted = encryptRecord(vault, { label: cleanLabel, aliases: cleanAliases, value: cleanValue });
  const id = uuid();
  await ensureSchema();
  await getPool().query(
    'INSERT INTO public.spi_tech_private_vault_records (id, vault, ciphertext, nonce, auth_tag) VALUES ($1,$2,$3,$4,$5)',
    [id, vault, encrypted.ciphertext, encrypted.nonce, encrypted.authTag]
  );
  await audit(vault, ownerAliases, id, 'record_added');
  return { id, label: cleanLabel };
}

export async function listVaultRecords(vault) {
  vault = String(vault || '').toLowerCase();
  if (!isVaultName(vault)) throw new Error('Choose nursery, secondary, or primary.');
  await ensureSchema();
  const result = await getPool().query(
    'SELECT id, ciphertext, nonce, auth_tag FROM public.spi_tech_private_vault_records WHERE vault = $1 ORDER BY created_at DESC',
    [vault]
  );
  return result.rows.map((row) => ({ id: row.id, label: decryptRecord(vault, row).label }));
}

export async function removeVaultRecord(vault, label, ownerAliases = []) {
  vault = String(vault || '').toLowerCase();
  if (!isVaultName(vault)) throw new Error('Choose nursery, secondary, or primary.');
  await ensureSchema();
  const result = await getPool().query(
    'SELECT id, ciphertext, nonce, auth_tag FROM public.spi_tech_private_vault_records WHERE vault = $1',
    [vault]
  );
  const target = result.rows.find((row) => normalizeText(decryptRecord(vault, row).label) === normalizeText(label));
  if (!target) return false;
  await getPool().query('DELETE FROM public.spi_tech_private_vault_records WHERE id = $1', [target.id]);
  for (const [key, pending] of pendingQuestions) if (pending.recordId === target.id) pendingQuestions.delete(key);
  await audit(vault, ownerAliases, target.id, 'record_removed');
  return true;
}

export async function createVaultAccessKey(vault, contactJid, ownerAliases = []) {
  vault = String(vault || '').toLowerCase();
  if (!isVaultName(vault)) throw new Error('Choose nursery, secondary, or primary.');
  const contact = normalizeJid(contactJid);
  if (!contact || (!contact.endsWith('@s.whatsapp.net') && !contact.endsWith('@lid'))) throw new Error('A valid private WhatsApp contact is required.');
  const hashes = contactHashes(vault, [contact]);
  const salt = randomBytes(16);
  const key = KEY_PREFIX + randomBytes(24).toString('base64url');
  const keyHash = await scrypt(key, salt, 64, { N: 16384, r: 8, p: 1, maxmem: 64 * 1024 * 1024 });
  await ensureSchema();
  await getPool().query(
    'INSERT INTO public.spi_tech_private_vault_keys (id, vault, contact_hash, salt, key_hash, revoked_at) VALUES ($1,$2,$3,$4,$5,NULL) ON CONFLICT (vault, contact_hash) DO UPDATE SET id=EXCLUDED.id, salt=EXCLUDED.salt, key_hash=EXCLUDED.key_hash, revoked_at=NULL, created_at=now()',
    [uuid(), vault, hashes[0], salt, keyHash]
  );
  await audit(vault, ownerAliases.length ? ownerAliases : [contact], 'key', 'key_created');
  return key;
}

export async function revokeVaultAccessKey(vault, contactJid, ownerAliases = []) {
  vault = String(vault || '').toLowerCase();
  if (!isVaultName(vault)) throw new Error('Choose nursery, secondary, or primary.');
  const hashes = contactHashes(vault, [contactJid]);
  await ensureSchema();
  const result = await getPool().query(
    'UPDATE public.spi_tech_private_vault_keys SET revoked_at = now() WHERE vault = $1 AND contact_hash = ANY($2::text[]) AND revoked_at IS NULL',
    [vault, hashes]
  );
  await audit(vault, ownerAliases.length ? ownerAliases : [contactJid], 'key', 'key_revoked');
  return result.rowCount > 0;
}

async function findQuestionRecord(question) {
  const normalized = normalizeText(question);
  if (!normalized) return null;
  await ensureSchema();
  const matches = [];
  for (const vault of VAULT_NAMES) {
    const result = await getPool().query(
      'SELECT id, ciphertext, nonce, auth_tag FROM public.spi_tech_private_vault_records WHERE vault = $1',
      [vault]
    );
    for (const row of result.rows) {
      const record = decryptRecord(vault, row);
      if (record.aliases.some((alias) => normalized.includes(alias))) matches.push({ vault, id: row.id, record });
    }
  }
  return matches.length === 1 ? matches[0] : null;
}

async function verifyKey(vault, aliases, submittedKey) {
  const hashes = contactHashes(vault, aliases);
  if (!hashes.length) return false;
  const result = await getPool().query(
    'SELECT salt, key_hash FROM public.spi_tech_private_vault_keys WHERE vault = $1 AND contact_hash = ANY($2::text[]) AND revoked_at IS NULL LIMIT 1',
    [vault, hashes]
  );
  const row = result.rows[0];
  if (!row) return false;
  const candidate = await scrypt(submittedKey, row.salt, row.key_hash.length, { N: 16384, r: 8, p: 1, maxmem: 64 * 1024 * 1024 });
  return candidate.length === row.key_hash.length && timingSafeEqual(candidate, row.key_hash);
}

function clearPending(pending) {
  for (const alias of pending.aliases) pendingQuestions.delete(normalizeJid(alias));
}

export async function handleVaultIncomingMessage(sock, message, { replyJid, aliases = [] } = {}) {
  const chat = message?.key?.remoteJid;
  if (!chat || chat.endsWith('@g.us')) return false;
  const text = String(message?.message?.conversation || message?.message?.extendedTextMessage?.text || '').trim();
  if (!text || !replyJid) return false;
  const keys = aliases.map(normalizeJid).filter(Boolean);
  const primary = pendingKey(keys);
  const lock = primary ? failedAttempts.get(primary) : null;
  if (lock && lock.until > Date.now()) {
    await sock.sendMessage(replyJid, { text: 'I cannot verify another request from this chat yet. Please try again later.' });
    return true;
  }

  if (isVaultKeyMessage(text)) {
    const pending = keys.map((alias) => pendingQuestions.get(alias)).find(Boolean);
    if (!pending || pending.expiresAt <= Date.now()) {
      if (pending) clearPending(pending);
      await sock.sendMessage(replyJid, { text: 'There is no active question waiting for verification. Please ask your question again.' });
      return true;
    }
    clearPending(pending);
    const valid = await verifyKey(pending.vault, keys, text).catch(() => false);
    if (!valid) {
      const attempts = (failedAttempts.get(primary)?.count || 0) + 1;
      failedAttempts.set(primary, { count: attempts, until: attempts >= MAX_KEY_ATTEMPTS ? Date.now() + LOCKOUT_MS : 0 });
      await audit(pending.vault, keys, pending.recordId, 'access_denied').catch(() => {});
      await sock.sendMessage(replyJid, { text: attempts >= MAX_KEY_ATTEMPTS ? 'Verification is temporarily locked for this chat. Please contact the owner.' : 'That key could not verify this request. The question remains protected.' });
      return true;
    }
    failedAttempts.delete(primary);
    const result = await getPool().query(
      'SELECT id, ciphertext, nonce, auth_tag FROM public.spi_tech_private_vault_records WHERE id = $1 AND vault = $2',
      [pending.recordId, pending.vault]
    );
    if (!result.rows[0]) {
      await sock.sendMessage(replyJid, { text: 'That information is no longer available.' });
      return true;
    }
    const record = decryptRecord(pending.vault, result.rows[0]);
    await audit(pending.vault, keys, pending.recordId, 'access_granted');
    await sock.sendMessage(replyJid, { text: record.value });
    return true;
  }

  const previous = keys.map((alias) => pendingQuestions.get(alias)).find(Boolean);
  if (previous) clearPending(previous);
  const match = await findQuestionRecord(text).catch(() => null);
  if (!match) return false;
  const pending = { vault: match.vault, recordId: match.id, aliases: keys, expiresAt: Date.now() + PENDING_TTL_MS };
  for (const alias of keys) pendingQuestions.set(alias, pending);
  await audit(match.vault, keys, match.id, 'access_denied').catch(() => {});
  await sock.sendMessage(replyJid, {
    text: 'I need a private access key before I can answer that question. Send the key in this chat within 5 minutes. This verification applies only to the question you just asked.'
  });
  return true;
}

export async function closePersonalVaultPool() {
  if (!pool) return;
  const current = pool;
  pool = null;
  schemaReady = null;
  await current.end();
}
