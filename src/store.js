
import fs from 'node:fs/promises';
import path from 'node:path';
import { Pool } from 'pg';
import { performance } from 'node:perf_hooks';
import { randomBytes, createCipheriv, createDecipheriv } from 'node:crypto';
import { AsyncLocalStorage } from 'node:async_hooks';
import { hashActivityIdentity, summarizeGroupActivity } from './group-activity.js';

const DATA_DIR = './data';
const STORE_FILE = path.join(DATA_DIR, 'group-memory.json');

const emptyStore = () => ({
  groups: {},
  users: {},
  groupIdentityRegistry: { salt: null, aliasToMember: {}, members: {} },
  wordCounts: {},
  bans: {},
  personalLearning: { messageCount: 0, avgWords: 0, emojiMessages: 0, questionMessages: 0, exclamationMessages: 0, categoryCounts: {}, shorthandCounts: {}, lastLearnedAt: null },
  mineAppreciation: { history: [] },
  mineMonitoring: { totals: {}, events: [] },
  botSettings: {
    groupsEnabled: true,
    privateEnabled: false,
    groupOverrides: {},
    aiMode: 'auto',
    worldNews: { enabled: true, lastBriefingDate: null }
  }
});

let writeQueue = Promise.resolve();
let storePool = null;
let storeTableReady = null;
const storeTransaction = new AsyncLocalStorage();
const STORE_LOCK_NAMESPACE = 741852;
const STORE_LOCK_ID = 1;

function queryStore(pool, sql, parameters = []) {
  const transaction = storeTransaction.getStore();
  const executor = transaction?.pool === pool ? transaction.client : pool;
  return executor.query(sql, parameters);
}

async function getPersistentStore() {
  if (!process.env.DATABASE_URL) return null;
  if (!storePool) storePool = new Pool({ connectionString: process.env.DATABASE_URL, max: 3, idleTimeoutMillis: 30000, connectionTimeoutMillis: 10000, ssl: process.env.DATABASE_SSL === 'false' ? false : { rejectUnauthorized: false } });
  if (!storeTableReady) {
    storeTableReady = (async () => {
      await storePool.query('CREATE TABLE IF NOT EXISTS public.spi_tech_store (id text PRIMARY KEY, value jsonb NOT NULL, updated_at timestamptz NOT NULL DEFAULT now())');
      await storePool.query(`CREATE TABLE IF NOT EXISTS public.spi_tech_mine_archive (
        id text PRIMARY KEY,
        conversation_id text NOT NULL,
        persona text NOT NULL CHECK (persona IN ('girlfriend', 'test')),
        direction text NOT NULL CHECK (direction IN ('incoming', 'outgoing')),
        message_id text NOT NULL,
        message_at timestamptz NOT NULL,
        ciphertext bytea NOT NULL,
        nonce bytea NOT NULL,
        auth_tag bytea NOT NULL,
        size_bytes bigint NOT NULL DEFAULT 0,
        media_mime text,
        media_name text,
        created_at timestamptz NOT NULL DEFAULT now(),
        UNIQUE (conversation_id, message_id, direction)
      )`);
      await storePool.query('CREATE INDEX IF NOT EXISTS spi_tech_mine_archive_conversation_time_idx ON public.spi_tech_mine_archive (conversation_id, message_at DESC)');
      await storePool.query('CREATE INDEX IF NOT EXISTS spi_tech_mine_archive_persona_time_idx ON public.spi_tech_mine_archive (persona, message_at DESC)');
    })().catch((error) => {
        // Do not permanently cache a rejected initialization promise. A later
        // request may succeed after a transient database/network interruption.
        storeTableReady = null;
        throw error;
      });
  }
  const readyStarted = performance.now();
  await storeTableReady;
  const readyMs = performance.now() - readyStarted;
  if (readyMs > 250) console.warn(`Spi_tech timing: database initialization wait took ${readyMs.toFixed(0)}ms.`);
  return storePool;
}

async function readStore() {
  const pool = await getPersistentStore();
  if (pool) {
    const queryStarted = performance.now();
    const result = await queryStore(pool, 'SELECT value FROM public.spi_tech_store WHERE id = $1', ['main']);
    const queryMs = performance.now() - queryStarted;
    if (queryMs > 250) console.warn(`Spi_tech timing: database store read took ${queryMs.toFixed(0)}ms.`);
    const parsed = result.rows[0]?.value;
    if (!parsed) return emptyStore();
    return { ...emptyStore(), ...parsed, groups: parsed.groups || {}, users: parsed.users || {}, groupIdentityRegistry: parsed.groupIdentityRegistry || { salt: null, aliasToMember: {}, members: {} }, wordCounts: parsed.wordCounts || {}, bans: parsed.bans || {}, personalLearning: parsed.personalLearning || emptyStore().personalLearning, mineAppreciation: { history: Array.isArray(parsed.mineAppreciation?.history) ? parsed.mineAppreciation.history : [] }, mineMonitoring: { totals: parsed.mineMonitoring?.totals || {}, events: Array.isArray(parsed.mineMonitoring?.events) ? parsed.mineMonitoring.events : [] }, botSettings: { ...emptyStore().botSettings, ...(parsed.botSettings || {}), groupOverrides: parsed.botSettings?.groupOverrides || {}, aiMode: ['auto', 'groq', 'gemini'].includes(parsed.botSettings?.aiMode) ? parsed.botSettings.aiMode : 'auto', worldNews: { ...emptyStore().botSettings.worldNews, ...(parsed.botSettings?.worldNews || {}) } } };
  }
  await fs.mkdir(DATA_DIR, { recursive: true });

  try {
    const parsed = JSON.parse(await fs.readFile(STORE_FILE, 'utf8'));
    return {
      ...emptyStore(),
      ...parsed,
      groups: parsed.groups || {},
      users: parsed.users || {},
      groupIdentityRegistry: parsed.groupIdentityRegistry || { salt: null, aliasToMember: {}, members: {} },
      wordCounts: parsed.wordCounts || {},
      bans: parsed.bans || {},
      personalLearning: parsed.personalLearning || emptyStore().personalLearning,
      mineAppreciation: { history: Array.isArray(parsed.mineAppreciation?.history) ? parsed.mineAppreciation.history : [] },
      mineMonitoring: { totals: parsed.mineMonitoring?.totals || {}, events: Array.isArray(parsed.mineMonitoring?.events) ? parsed.mineMonitoring.events : [] },
      botSettings: {
        ...emptyStore().botSettings,
        ...(parsed.botSettings || {}),
        groupOverrides: parsed.botSettings?.groupOverrides || {},
      aiMode: ['auto', 'groq', 'gemini'].includes(parsed.botSettings?.aiMode) ? parsed.botSettings.aiMode : 'auto',
      worldNews: { ...emptyStore().botSettings.worldNews, ...(parsed.botSettings?.worldNews || {}) }
      }
    };
  } catch (error) {
    if (error.code === 'ENOENT') return emptyStore();
    throw error;
  }
}

async function writeStore(data) {
  const pool = await getPersistentStore();
  if (pool) {
    const queryStarted = performance.now();
    await queryStore(pool, 'INSERT INTO public.spi_tech_store (id, value, updated_at) VALUES ($1, $2::jsonb, now()) ON CONFLICT (id) DO UPDATE SET value = EXCLUDED.value, updated_at = now()', ['main', JSON.stringify(data)]);
    const queryMs = performance.now() - queryStarted;
    if (queryMs > 250) console.warn(`Spi_tech timing: database store write took ${queryMs.toFixed(0)}ms.`);
    return;
  }
  await fs.mkdir(DATA_DIR, { recursive: true });

  const temporaryFile = `${STORE_FILE}.tmp`;
  await fs.writeFile(temporaryFile, JSON.stringify(data, null, 2));
  await fs.rename(temporaryFile, STORE_FILE);
}

function serialize(operation) {
  // Nested store mutations share the caller's transaction and advisory lock.
  if (storeTransaction.getStore()) return operation();

  const result = writeQueue.then(async () => {
    const pool = await getPersistentStore();
    if (!pool) return operation();

    const client = await pool.connect();
    try {
      await client.query('BEGIN');
      // The JSONB document is read, modified and replaced as one logical unit.
      // This transaction-scoped lock serializes writers across overlapping
      // Render instances as well as within this process.
      await client.query('SELECT pg_advisory_xact_lock($1, $2)', [
        STORE_LOCK_NAMESPACE,
        STORE_LOCK_ID
      ]);
      const value = await storeTransaction.run({ pool, client }, operation);
      await client.query('COMMIT');
      return value;
    } catch (error) {
      await client.query('ROLLBACK').catch(() => {});
      throw error;
    } finally {
      client.release();
    }
  });

  writeQueue = result.catch(() => {});
  return result;
}

function defaultGroup() {
  return {
    warnings: {},
    insultCounts: {},
    temporarySuspensions: {},
    suspensionCounts: {},
    recentHashes: [],
    messageCount: 0,
    learnedWords: {},
    profile: { tone: 'adaptive', notes: [] },
    memoryFacts: [],
    conversationMemory: { version: 1, summary: '', topics: [], decisions: [], openQuestions: [], updatedAt: null, summarizedMessages: 0 },
    rules: [],
    pendingRuleSuggestions: [],
    settings: { linksAllowed: false },
    conversationSleeping: true
  };
}

export async function getGroup(groupId) {
  const db = await readStore();
  return db.groups[groupId] || defaultGroup();
}

// Load all data needed for one group AI turn from a single persistent-store read.
export async function getGroupRuntimeContext(groupId) {
  const started = performance.now();
  const db = await readStore();
  const elapsed = performance.now() - started;
  if (elapsed > 250) console.warn(`Spi_tech timing: group runtime context load took ${elapsed.toFixed(0)}ms.`);
  return {
    group: { ...defaultGroup(), ...(db.groups[groupId] || {}), memoryFacts: Array.isArray(db.groups[groupId]?.memoryFacts) ? db.groups[groupId].memoryFacts : [] },
    botSettings: db.botSettings || emptyStore().botSettings,
    personalLearning: db.personalLearning || emptyStore().personalLearning
  };
}

export async function updateGroup(groupId, updater) {
  return serialize(async () => {
    const db = await readStore();
    const current = db.groups[groupId] || defaultGroup();
    db.groups[groupId] = updater(current);
    await writeStore(db);
    return db.groups[groupId];
  });
}

/** Atomically mutate the existing persistent store document. */
export async function updateStoreData(updater) {
  return serialize(async () => {
    const db = await readStore();
    const result = updater(db);
    await writeStore(db);
    return result;
  });
}

export async function listGroupIds() {
  const db = await readStore();
  return Object.keys(db.groups || {}).filter((id) => id.endsWith('@g.us'));
}


// Activity analytics store pseudonymous participant hashes only; message text
// and raw WhatsApp identities are never written to this activity record.
export async function recordGroupActivity(groupId, senderId, at = new Date()) {
  if (!groupId || !senderId) return;
  const timestamp = at instanceof Date ? at : new Date(at);
  if (Number.isNaN(timestamp.getTime())) return;
  const day = timestamp.toISOString().slice(0, 10);

  return updateGroup(groupId, (group) => {
    group.activity ||= { salt: randomBytes(32).toString('hex'), days: {} };
    if (!group.activity.salt) group.activity.salt = randomBytes(32).toString('hex');
    group.activity.days ||= {};

    const participantHash = hashActivityIdentity(senderId, group.activity.salt);
    const bucket = group.activity.days[day] ||= { participants: {} };
    bucket.participants ||= {};
    bucket.participants[participantHash] = (bucket.participants[participantHash] || 0) + 1;

    const cutoff = new Date(Date.UTC(timestamp.getUTCFullYear(), timestamp.getUTCMonth(), timestamp.getUTCDate()));
    cutoff.setUTCDate(cutoff.getUTCDate() - 399);
    const cutoffKey = cutoff.toISOString().slice(0, 10);
    for (const storedDay of Object.keys(group.activity.days)) {
      if (storedDay < cutoffKey || storedDay > day) delete group.activity.days[storedDay];
    }
    return group;
  });
}

export async function getGroupActivityStats(groupId, participantAliases, now = new Date()) {
  const group = await getGroup(groupId);
  return summarizeGroupActivity(group.activity, participantAliases, now);
}


// Personal style learning is a separate, aggregate-only memory. Raw messages
// are never written here; the learner stores counts and communication signals.
export async function getPersonalLearning() {
  const db = await readStore();
  return db.personalLearning || emptyStore().personalLearning;
}

export async function updatePersonalLearning(updater) {
  return serialize(async () => {
    const db = await readStore();
    const current = db.personalLearning || emptyStore().personalLearning;
    db.personalLearning = updater(current) || current;
    await writeStore(db);
    return db.personalLearning;
  });
}

export async function addWarning(groupId, userId, reason) {
  let count = 0;

  await updateGroup(groupId, (group) => {
    group.warnings ||= {};
    group.warnings[userId] ||= [];
    group.warnings[userId].push({
      reason,
      at: new Date().toISOString()
    });
    count = group.warnings[userId].length;
    return group;
  });

  return count;
}

export async function getWarnings(groupId, userId) {
  const group = await getGroup(groupId);
  return group.warnings?.[userId]?.length || 0;
}



export async function getModerationState(groupId, userId) {
  const group = await getGroup(groupId);
  return { warningCount: group.warnings?.[userId]?.length || 0, noticeCount: group.moderationNotices?.[userId] || 0, insultCount: group.insultCounts?.[userId] || 0, suspensionCount: group.suspensionCounts?.[userId] || 0, suspension: group.temporarySuspensions?.[userId] || null };
}
export async function recordInsultOccurrence(groupId, userId) {
  return updateGroup(groupId, (group) => {
    group.insultCounts ||= {};
    group.insultCounts[userId] = (group.insultCounts[userId] || 0) + 1;
    return group;
  });
}

export async function recordModerationNotice(groupId, userId) {
  return updateGroup(groupId, (group) => {
    group.moderationNotices ||= {};
    group.moderationNotices[userId] = (group.moderationNotices[userId] || 0) + 1;
    return group;
  });
}

export async function startTemporarySuspension(groupId, userId, reason, durationMs) {
  let suspension;
  await updateGroup(groupId, (group) => {
    group.temporarySuspensions ||= {}; group.suspensionCounts ||= {};
    suspension = { reason, startedAt: new Date().toISOString(), until: new Date(Date.now() + durationMs).toISOString(), attempts: 0, nextAttemptAt: new Date(Date.now() + durationMs).toISOString(), needsAdmin: false };
    group.temporarySuspensions[userId] = suspension;
    group.suspensionCounts[userId] = (group.suspensionCounts[userId] || 0) + 1;
    return group;
  });
  return suspension;
}

export async function cancelTemporarySuspension(groupId, userId) {
  let cancelled = false;
  await updateGroup(groupId, (group) => {
    group.temporarySuspensions ||= {};
    if (group.temporarySuspensions[userId]) {
      delete group.temporarySuspensions[userId];
      group.suspensionCounts ||= {};
      group.suspensionCounts[userId] = Math.max(0, (group.suspensionCounts[userId] || 1) - 1);
      cancelled = true;
    }
    return group;
  });
  return cancelled;
}

export async function getTemporarySuspension(groupId, userId) {
  const group = await getGroup(groupId);
  return group.temporarySuspensions?.[userId] || null;
}
export async function getDueTemporarySuspensions(now = Date.now()) {
  const db = await readStore(); const due = [];
  for (const [groupId, group] of Object.entries(db.groups || {})) {
    for (const [userId, suspension] of Object.entries(group.temporarySuspensions || {})) {
      if (!suspension.needsAdmin && new Date(suspension.until).getTime() <= now && (!suspension.nextAttemptAt || new Date(suspension.nextAttemptAt).getTime() <= now)) due.push({ groupId, userId, suspension });
    }
  }
  return due;
}
export async function recordSuspensionAttempt(groupId, userId, { needsAdmin = false, retryAfterMs = 15 * 60 * 1000 } = {}) {
  return updateGroup(groupId, (group) => {
    const suspension = group.temporarySuspensions?.[userId]; if (!suspension) return group;
    suspension.attempts = (suspension.attempts || 0) + 1;
    suspension.needsAdmin = needsAdmin || suspension.attempts >= 3;
    suspension.nextAttemptAt = new Date(Date.now() + retryAfterMs).toISOString(); return group;
  });
}
export async function completeTemporarySuspension(groupId, userId) {
  let existed = false;
  await updateGroup(groupId, (group) => {
    group.temporarySuspensions ||= {}; existed = Boolean(group.temporarySuspensions[userId]);
    delete group.temporarySuspensions[userId]; group.warnings ||= {}; group.warnings[userId] = []; group.moderationNotices ||= {}; group.moderationNotices[userId] = 0; group.insultCounts ||= {}; group.insultCounts[userId] = 0; return group;
  });
  return existed;
}

export async function learnWords(groupId, text) {
  const words = String(text || '').toLowerCase()
    .match(/[a-z]{4,}/g) || [];

  const ignored = new Set([
    'that', 'this', 'with', 'have', 'your', 'from',
    'what', 'when', 'where', 'will', 'just', 'they',
    'them', 'then', 'there', 'here', 'about',
    'would', 'could', 'should'
  ]);

  await updateGroup(groupId, (group) => {
    group.learnedWords ||= {};

    for (const word of words) {
      if (ignored.has(word)) continue;
      group.learnedWords[word] = Math.min(
        100,
        (group.learnedWords[word] || 0) + 1
      );
    }

    return group;
  });
}

export async function getGroupStyle(groupId) {
  const group = await getGroup(groupId);

  return Object.entries(group.learnedWords || {})
    .sort((a, b) => b[1] - a[1])
    .slice(0, 12)
    .map(([word]) => word);
}

export async function getGroupMemoryFacts(groupId) {
  const group = await getGroup(groupId);
  return Array.isArray(group.memoryFacts) ? group.memoryFacts : [];
}

export async function addGroupMemoryFact(groupId, text) {
  const content = String(text || '').replace(/\s+/g, ' ').trim().slice(0, 300);
  if (!groupId || !content) return null;
  const fact = { id: randomBytes(3).toString('hex'), text: content, createdAt: new Date().toISOString() };
  await updateGroup(groupId, (group) => {
    group.memoryFacts = Array.isArray(group.memoryFacts) ? group.memoryFacts : [];
    if (group.memoryFacts.length >= 30) throw new Error('Group memory is full. Remove an old note first.');
    group.memoryFacts.push(fact);
    return group;
  });
  return fact;
}

export async function removeGroupMemoryFact(groupId, factId) {
  let removed = false;
  await updateGroup(groupId, (group) => {
    const facts = Array.isArray(group.memoryFacts) ? group.memoryFacts : [];
    group.memoryFacts = facts.filter((fact) => fact.id !== String(factId || ''));
    removed = group.memoryFacts.length !== facts.length;
    return group;
  });
  return removed;
}

export async function clearGroupMemoryFacts(groupId) {
  await updateGroup(groupId, (group) => { group.memoryFacts = []; return group; });
  return true;
}

export async function getGroupProfile(groupId) {
  const group = await getGroup(groupId);
  return group.profile || { tone: 'adaptive', notes: [] };
}

export async function setGroupTone(groupId, tone) {
  return updateGroup(groupId, (group) => {
    group.profile ||= { tone: 'adaptive', notes: [] };
    group.profile.tone = tone;
    return group;
  });
}

export async function clearLearnedStyle(groupId) {
  return updateGroup(groupId, (group) => {
    group.learnedWords = {};
    return group;
  });
}

// Persistent bot-managed bans, separate from one-time kicks.
export async function addBan(groupId, userId, reason = 'Group ban') {
  return serialize(async () => {
    const db = await readStore();
    db.bans[groupId] ||= {};

    db.bans[groupId][userId] = {
      reason,
      at: new Date().toISOString()
    };

    await writeStore(db);
    return db.bans[groupId][userId];
  });
}

export async function removeBan(groupId, userId) {
  return serialize(async () => {
    const db = await readStore();
    db.bans[groupId] ||= {};

    const existed = Boolean(db.bans[groupId][userId]);
    delete db.bans[groupId][userId];

    await writeStore(db);
    return existed;
  });
}

export async function isBanned(groupId, userId) {
  const db = await readStore();
  return Boolean(db.bans[groupId]?.[userId]);
}

export async function getBans(groupId) {
  const db = await readStore();
  return db.bans[groupId] || {};
}


// Owner-controlled operating modes. These settings share the existing JSON store.
// Keep every claimed appreciation message so the no-repeat guarantee survives restarts.
const MINE_MONITORING_EVENT_TYPES = new Set([
  'test_mode_enabled', 'test_mode_disabled', 'test_message_received',
  'test_reply_sent', 'test_reply_failed', 'girlfriend_message_received',
  'girlfriend_reply_sent', 'girlfriend_reply_failed', 'checkin_sent',
  'appreciation_claimed', 'appreciation_delivered', 'appreciation_delivery_uncertain',
  'archive_message_saved', 'archive_media_saved', 'archive_failed', 'archive_message_deleted'
]);

export async function recordMineMonitoringEvent(type, details = {}, now = new Date()) {
  if (!MINE_MONITORING_EVENT_TYPES.has(type)) return false;
  return serialize(async () => {
    const db = await readStore();
    db.mineMonitoring ||= { totals: {}, events: [] };
    db.mineMonitoring.totals ||= {};
    db.mineMonitoring.events = Array.isArray(db.mineMonitoring.events) ? db.mineMonitoring.events : [];
    db.mineMonitoring.totals[type] = (db.mineMonitoring.totals[type] || 0) + 1;
    const event = { type, at: new Date(now).toISOString(), outcome: String(details.outcome || 'ok').slice(0, 24), channel: String(details.channel || 'whatsapp').slice(0, 24) };
    db.mineMonitoring.events.push(event);
    db.mineMonitoring.events = db.mineMonitoring.events.slice(-200);
    await writeStore(db);
    return event;
  });
}

export async function getMineMonitoringSummary() {
  const db = await readStore();
  const monitoring = db.mineMonitoring || {};
  const events = Array.isArray(monitoring.events) ? monitoring.events : [];
  return { totals: monitoring.totals || {}, recentEvents: events.slice(-20).reverse(), lastEvent: events.at(-1) || null };
}
export async function getMineAppreciationHistory() {
  const db = await readStore();
  return Array.isArray(db.mineAppreciation?.history) ? db.mineAppreciation.history : [];
}

export async function claimMineAppreciation(text, now = new Date()) {
  const content = String(text || '').trim();
  if (!content) return { claimed: false, reason: 'empty' };
  return serialize(async () => {
    const db = await readStore();
    db.mineAppreciation ||= { history: [] };
    db.mineAppreciation.history = Array.isArray(db.mineAppreciation.history) ? db.mineAppreciation.history : [];
    const normalized = content.normalize('NFKC').toLocaleLowerCase('en')
      .replace(/[\p{Extended_Pictographic}\uFE0F]/gu, ' ')
      .replace(/[^\p{L}\p{N}]+/gu, ' ').trim().replace(/\s+/g, ' ');
    const candidateWords = new Set(normalized.split(' ').filter((word) => word.length > 1));
    const duplicate = db.mineAppreciation.history.some((entry) => {
      const previous = entry.normalized || '';
      if (previous === normalized) return true;
      const previousWords = new Set(previous.split(' ').filter((word) => word.length > 1));
      if (!candidateWords.size || !previousWords.size) return false;
      let overlap = 0;
      for (const word of candidateWords) if (previousWords.has(word)) overlap += 1;
      return overlap / (candidateWords.size + previousWords.size - overlap) >= 0.72;
    });
    if (duplicate) return { claimed: false, reason: 'duplicate_or_similar' };
    const entry = { id: randomBytes(16).toString('hex'), text: content, normalized, status: 'claimed', claimedAt: new Date(now).toISOString(), deliveredAt: null };
    db.mineAppreciation.history.push(entry);
    await writeStore(db);
    return { claimed: true, entry };
  });
}

export async function markMineAppreciationDelivered(id, now = new Date()) {
  return serialize(async () => {
    const db = await readStore();
    const entry = (db.mineAppreciation?.history || []).find((item) => item.id === id);
    if (!entry || entry.status !== 'claimed') return false;
    entry.status = 'delivered';
    entry.deliveredAt = new Date(now).toISOString();
    await writeStore(db);
    return true;
  });
}

function getMineArchiveEncryptionKey() {
  const configured = String(process.env.MINE_ARCHIVE_ENCRYPTION_KEY || '').trim();
  if (/^[a-f0-9]{64}$/i.test(configured)) return Buffer.from(configured, 'hex');
  const decoded = Buffer.from(configured, 'base64');
  if (decoded.length === 32) return decoded;
  throw new Error('Mine archive encryption is not configured. Set MINE_ARCHIVE_ENCRYPTION_KEY to a private 32-byte key.');
}

function encryptMineArchivePayload(payload) {
  const key = getMineArchiveEncryptionKey();
  const nonce = randomBytes(12);
  const cipher = createCipheriv('aes-256-gcm', key, nonce);
  const ciphertext = Buffer.concat([cipher.update(JSON.stringify(payload), 'utf8'), cipher.final()]);
  return { ciphertext, nonce, authTag: cipher.getAuthTag() };
}

function decryptMineArchivePayload(row) {
  const key = getMineArchiveEncryptionKey();
  const decipher = createDecipheriv('aes-256-gcm', key, Buffer.from(row.nonce));
  decipher.setAuthTag(Buffer.from(row.auth_tag));
  const plaintext = Buffer.concat([decipher.update(Buffer.from(row.ciphertext)), decipher.final()]).toString('utf8');
  return JSON.parse(plaintext);
}

export async function archiveMineMessage({
  conversationId, persona, direction, messageId, timestamp = new Date(),
  content = '', media = null, messageType = 'text', rawMessage = null, archiveWarning = null
} = {}) {
  if (!conversationId || !['girlfriend', 'test'].includes(persona)
      || !['incoming', 'outgoing'].includes(direction)) {
    throw new Error('Invalid Mine archive message metadata.');
  }
  const pool = await getPersistentStore();
  if (!pool) throw new Error('Mine full-chat archive requires DATABASE_URL with PostgreSQL enabled.');
  const payload = {
    content: String(content || ''),
    messageType: String(messageType || 'text').slice(0, 40),
    rawMessage: rawMessage ? JSON.parse(JSON.stringify(rawMessage)) : null,
    archiveWarning: archiveWarning ? String(archiveWarning).slice(0, 300) : null,
    media: media ? {
      mimeType: String(media.mimeType || 'application/octet-stream').slice(0, 120),
      fileName: String(media.fileName || '').slice(0, 180),
      bytesBase64: Buffer.from(media.bytes || []).toString('base64')
    } : null
  };
  const encrypted = encryptMineArchivePayload(payload);
  const id = randomBytes(16).toString('hex');
  const at = new Date(timestamp);
  const mediaBytes = media?.bytes ? Buffer.byteLength(media.bytes) : 0;
  const sizeBytes = encrypted.ciphertext.length + encrypted.nonce.length + encrypted.authTag.length;
  const result = await pool.query(
    `INSERT INTO public.spi_tech_mine_archive
      (id, conversation_id, persona, direction, message_id, message_at, ciphertext, nonce, auth_tag, size_bytes, media_mime, media_name)
     VALUES ($1,$2,$3,$4,$5,$6,$7,$8,$9,$10,$11,$12)
     ON CONFLICT (conversation_id, message_id, direction) DO NOTHING
     RETURNING id`,
    [id, String(conversationId), persona, direction, String(messageId || id), Number.isNaN(at.getTime()) ? new Date() : at,
      encrypted.ciphertext, encrypted.nonce, encrypted.authTag, sizeBytes, media?.mimeType || null, media?.fileName || null]
  );
  return { saved: result.rowCount > 0, id: result.rows[0]?.id || null, sizeBytes, mediaBytes };
}

export async function getMineArchiveSummary() {
  const pool = await getPersistentStore();
  let encryptionConfigured = false;
  try { getMineArchiveEncryptionKey(); encryptionConfigured = true; } catch {}
  if (!pool) return { configured: false, databaseConfigured: false, encryptionConfigured, totalMessages: 0, totalBytes: 0, conversations: [] };
  const result = await pool.query(`
    SELECT persona, COUNT(*)::bigint AS messages, COALESCE(SUM(size_bytes),0)::bigint AS bytes,
      MIN(message_at) AS oldest_at, MAX(message_at) AS newest_at
    FROM public.spi_tech_mine_archive GROUP BY persona ORDER BY persona
  `);
  const conversations = result.rows.map((row) => ({
    persona: row.persona, messages: Number(row.messages), bytes: Number(row.bytes),
    oldestAt: row.oldest_at, newestAt: row.newest_at
  }));
  return {
    configured: encryptionConfigured,
    databaseConfigured: true,
    encryptionConfigured,
    totalMessages: conversations.reduce((sum, item) => sum + item.messages, 0),
    totalBytes: conversations.reduce((sum, item) => sum + item.bytes, 0),
    conversations
  };
}

export async function listMineArchiveMessages({ persona = 'girlfriend', limit = 100, beforeAt = null, beforeId = null } = {}) {
  if (!['girlfriend', 'test'].includes(persona)) throw new Error('Invalid Mine archive persona.');
  const pool = await getPersistentStore();
  if (!pool) return [];
  const boundedLimit = Math.max(1, Math.min(200, Number(limit) || 100));
  const result = await pool.query(
    `SELECT id, persona, direction, message_at, ciphertext, nonce, auth_tag, size_bytes, media_mime, media_name
     FROM public.spi_tech_mine_archive
     WHERE persona = $1 AND ($3::timestamptz IS NULL OR (message_at, id) < ($3::timestamptz, $4::text))
     ORDER BY message_at DESC, id DESC LIMIT $2`,
    [persona, boundedLimit, beforeAt, beforeId]
  );
  return result.rows.map((row) => {
    const payload = decryptMineArchivePayload(row);
    return {
      id: row.id, persona: row.persona, direction: row.direction,
      at: row.message_at, content: payload.content || (payload.rawMessage ? JSON.stringify(payload.rawMessage).slice(0, 5000) : ''),
      messageType: payload.messageType,
      rawMessage: payload.rawMessage,
      archiveWarning: payload.archiveWarning,
      media: payload.media ? {
        mimeType: payload.media.mimeType, fileName: payload.media.fileName,
        bytes: Buffer.from(payload.media.bytesBase64, 'base64').length
      } : null,
      sizeBytes: Number(row.size_bytes)
    };
  });
}

export async function deleteMineArchiveMessages(ids = []) {
  const validIds = [...new Set(ids.map((id) => String(id)))].filter((id) => /^[a-f0-9]{32}$/i.test(id)).slice(0, 100);
  if (!validIds.length) return 0;
  const pool = await getPersistentStore();
  if (!pool) throw new Error('Mine archive database is unavailable.');
  const result = await pool.query('DELETE FROM public.spi_tech_mine_archive WHERE id = ANY($1::text[])', [validIds]);
  if (result.rowCount) await recordMineMonitoringEvent('archive_message_deleted', { outcome: 'deleted' });
  return result.rowCount || 0;
}

export async function getMineArchiveMedia(id) {
  if (!/^[a-f0-9]{32}$/i.test(String(id || ''))) return null;
  const pool = await getPersistentStore();
  if (!pool) return null;
  const result = await pool.query(
    'SELECT ciphertext, nonce, auth_tag FROM public.spi_tech_mine_archive WHERE id = $1',
    [String(id)]
  );
  if (!result.rows[0]) return null;
  const payload = decryptMineArchivePayload(result.rows[0]);
  if (!payload.media?.bytesBase64) return null;
  return {
    bytes: Buffer.from(payload.media.bytesBase64, 'base64'),
    mimeType: payload.media.mimeType || 'application/octet-stream',
    fileName: payload.media.fileName || 'mine-attachment'
  };
}

export async function getBotSettings() {
  const db = await readStore();
  return db.botSettings || emptyStore().botSettings;
}

export async function updateBotSettings(updater) {
  return serialize(async () => {
    const db = await readStore();
    const current = {
      ...emptyStore().botSettings,
      ...(db.botSettings || {}),
      groupOverrides: db.botSettings?.groupOverrides || {}
    };
    db.botSettings = updater(current);
    await writeStore(db);
    return db.botSettings;
  });
}

export async function isGroupEnabled(groupId) {
  const settings = await getBotSettings();
  if (Object.hasOwn(settings.groupOverrides || {}, groupId)) {
    return settings.groupOverrides[groupId] === true;
  }
  return settings.groupsEnabled !== false;
}

export async function resetGroupData(groupId) {
  return serialize(async () => {
    const db = await readStore();
    delete db.groups[groupId];
    delete db.bans[groupId];
    delete db.wordCounts[groupId];
    // A full group reset must also remove its cross-group identity links so
    // deleted group membership cannot remain discoverable through the registry.
    const registry = db.groupIdentityRegistry;
    if (registry?.members && registry?.aliasToMember) {
      for (const [memberId, member] of Object.entries(registry.members)) {
        member.groupIds = (member.groupIds || []).filter((id) => id !== groupId);
        if (!member.groupIds.length) {
          for (const hash of member.identityHashes || []) {
            if (registry.aliasToMember[hash] === memberId) delete registry.aliasToMember[hash];
          }
          delete registry.members[memberId];
        }
      }
    }
    if (db.botSettings?.groupOverrides) delete db.botSettings.groupOverrides[groupId];
    await writeStore(db);
    return true;
  });
}


export async function closeStore() {
  if (!storePool) return;
  const pool = storePool;
  storePool = null;
  storeTableReady = null;
  await pool.end();
}
