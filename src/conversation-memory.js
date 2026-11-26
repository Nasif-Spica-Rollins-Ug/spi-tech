import { getGroup, updateGroup } from './store.js';

const MAX_PENDING_MESSAGES = 80;
const MIN_BATCH_MESSAGES = 5;
const MAX_SUMMARY_CHARS = 6000;
const MAX_ITEMS = 16;
const MAX_ITEM_CHARS = 320;
const pendingByGroup = new Map();
const processingGroups = new Set();

function cleanText(value, limit = MAX_ITEM_CHARS) {
  return String(value || '').replace(/\s+/g, ' ').trim().slice(0, limit);
}

function cleanItems(value) {
  if (!Array.isArray(value)) return [];
  const seen = new Set();
  const items = [];
  for (const raw of value) {
    if (typeof raw !== 'string') continue;
    const item = cleanText(raw);
    const key = item.toLowerCase();
    if (item.length < 8 || seen.has(key)) continue;
    seen.add(key);
    items.push(item);
    if (items.length >= MAX_ITEMS) break;
  }
  return items;
}

export function normalizeConversationMemory(value = {}) {
  if (!value || typeof value !== 'object' || Array.isArray(value)) value = {};
  return {
    version: 1,
    summary: cleanText(value.summary, MAX_SUMMARY_CHARS),
    topics: cleanItems(value.topics),
    decisions: cleanItems(value.decisions),
    openQuestions: cleanItems(value.openQuestions),
    updatedAt: value.updatedAt || null,
    summarizedMessages: Math.max(0, Number(value.summarizedMessages) || 0)
  };
}

export function parseConversationMemory(raw) {
  const text = String(raw || '').trim().replace(/^\`\`\`(?:json)?\s*/i, '').replace(/\s*\`\`\`$/, '');
  const start = text.indexOf('{');
  const end = text.lastIndexOf('}');
  if (start < 0 || end <= start) return null;
  try {
    const parsed = JSON.parse(text.slice(start, end + 1));
    if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) return null;
    const memory = normalizeConversationMemory(parsed);
    if (!memory.summary && !memory.topics.length && !memory.decisions.length && !memory.openQuestions.length) return null;
    return memory;
  } catch {
    return null;
  }
}

export function queueEvictedConversationMessages(groupId, messages) {
  if (!groupId || !Array.isArray(messages) || !messages.length) return 0;
  const current = pendingByGroup.get(groupId) || [];
  const next = [...current, ...messages.map((message) => ({
    role: message.role === 'model' ? 'Spi_tech' : 'member',
    text: cleanText(message.parts?.map((part) => part.text || '').join(' '), 1000)
  })).filter((message) => message.text)];
  pendingByGroup.set(groupId, next.slice(-MAX_PENDING_MESSAGES));
  return Math.min(next.length, MAX_PENDING_MESSAGES);
}

export function getPendingConversationMessageCount(groupId) {
  return pendingByGroup.get(groupId)?.length || 0;
}

export async function updateConversationMemory(groupId, summarize) {
  if (!groupId || typeof summarize !== 'function' || processingGroups.has(groupId)) return false;
  const pending = pendingByGroup.get(groupId) || [];
  if (pending.length < MIN_BATCH_MESSAGES) return false;

  processingGroups.add(groupId);
  const batch = pending.slice(0, MAX_PENDING_MESSAGES);
  pendingByGroup.set(groupId, pending.slice(batch.length));
  try {
    let updated = false;
    const group = await getGroup(groupId);
    const previous = normalizeConversationMemory(group.conversationMemory);
    const result = await summarize(previous, batch);
    const parsed = parseConversationMemory(result);
    if (!parsed) throw new Error('Conversation summary response was not valid structured memory.');

    await updateGroup(groupId, (current) => {
      const latest = normalizeConversationMemory(current.conversationMemory);
      current.conversationMemory = {
        ...parsed,
        updatedAt: new Date().toISOString(),
        summarizedMessages: latest.summarizedMessages + batch.length
      };
      updated = true;
      return current;
    });
    return updated;
  } catch (error) {
    const remaining = pendingByGroup.get(groupId) || [];
    pendingByGroup.set(groupId, [...batch, ...remaining].slice(-MAX_PENDING_MESSAGES));
    console.warn('Spi_tech conversation memory update skipped:', error.message);
    return false;
  } finally {
    processingGroups.delete(groupId);
  }
}

const STOP_WORDS = new Set(['the','and','for','you','are','was','were','with','that','this','from','have','has','had','what','when','where','who','why','how','about','into','their','them','they','then','there','here','our','your','its','but','not','just','like','does','did']);

export function getRelevantConversationMemory(memoryValue, query, limit = 8) {
  const memory = normalizeConversationMemory(memoryValue);
  const terms = String(query || '').toLowerCase().match(/[a-z0-9']{3,}/g) || [];
  const candidates = [
    ...memory.topics.map((text) => ({ kind: 'topic', text })),
    ...memory.decisions.map((text) => ({ kind: 'decision', text })),
    ...memory.openQuestions.map((text) => ({ kind: 'open question', text }))
  ];
  const scored = candidates.map((item) => {
    const words = item.text.toLowerCase().match(/[a-z0-9']{3,}/g) || [];
    const overlap = new Set(words.filter((word) => !STOP_WORDS.has(word) && terms.includes(word))).size;
    return { ...item, score: overlap };
  }).filter((item) => item.score > 0).sort((a, b) => b.score - a.score).slice(0, limit);
  return {
    summary: memory.summary,
    items: scored.map(({ kind, text }) => ({ kind, text }))
  };
}

export function formatConversationMemoryForPrompt(memoryValue, query) {
  const relevant = getRelevantConversationMemory(memoryValue, query);
  if (!relevant.summary && !relevant.items.length) return '';
  return [
    relevant.summary ? 'Conversation summary: ' + relevant.summary : '',
    ...relevant.items.map((item) => '- [' + item.kind + '] ' + item.text)
  ].filter(Boolean).join('\n').slice(0, 3600);
}
