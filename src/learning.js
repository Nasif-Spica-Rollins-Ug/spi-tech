import { getGroup, updateGroup } from './store.js';

const MAX_ITEMS = 80;
const MAX_TEXT = 320;
const STOP_WORDS = new Set(['this','that','with','from','what','when','where','does','have','your','about','they','them','then','there','here','will','would','could','should','into','onto','just','like','some','much','many','very','been','being','were','was','are','the','and','for','you','our','their','group']);

function clean(value) {
  return String(value || '').replace(/\s+/g, ' ').trim().slice(0, MAX_TEXT);
}

// Only explicit explanations, corrections, and remember-this statements are
// promoted to durable memory. Ordinary chat is never copied into this store.
export function extractLearning(text) {
  const value = clean(text);
  if (!value || value.length < 12) return [];

  const patterns = [
    { kind: 'fact', re: /^(?:remember(?: that)?|note(?: that)?|for this group[, :]*)\s+(.{12,})$/i },
    { kind: 'correction', re: /^(?:correction|actually|that's not right|that is not right)[: ,]+(.{12,})$/i },
    { kind: 'expression', re: /^(?:in this group[, :]*|we call it|our slang for)\s+(.{8,})$/i },
    { kind: 'definition', re: /^(.{2,50}?)\s+(?:means|is called|refers to)\s+(.{3,220})$/i },
  ];

  for (const item of patterns) {
    const match = value.match(item.re);
    if (!match) continue;
    const content = item.kind === 'definition'
      ? `${match[1].trim()} means ${match[2].trim()}`
      : match[1].trim();
    if (content.length < 12) continue;
    return [{ kind: item.kind, content: clean(content) }];
  }
  return [];
}

export async function learnFromGroupMessage(groupId, text) {
  const candidates = extractLearning(text);
  if (!groupId || !candidates.length) return 0;

  await updateGroup(groupId, (group) => {
    group.knowledge ||= [];
    for (const candidate of candidates) {
      const normalized = candidate.content.toLowerCase();
      const existing = group.knowledge.find((item) =>
        String(item.content || '').toLowerCase() === normalized
      );
      if (existing) {
        existing.seen = Math.min(20, (existing.seen || 1) + 1);
        existing.updatedAt = new Date().toISOString();
        if (candidate.kind === 'correction') existing.kind = 'correction';
        continue;
      }
      group.knowledge.push({
        ...candidate,
        seen: 1,
        createdAt: new Date().toISOString(),
        updatedAt: new Date().toISOString()
      });
    }
    group.knowledge = group.knowledge.slice(-MAX_ITEMS);
    return group;
  });
  return candidates.length;
}

export async function getRelevantLearning(groupId, query, limit = 6) {
  const group = await getGroup(groupId);
  const entries = Array.isArray(group.knowledge) ? group.knowledge : [];
  const terms = String(query || '').toLowerCase().match(/[a-z0-9']{3,}/g) || [];
  const scores = entries.map((item) => {
    const content = String(item.content || '').toLowerCase();
    const words = content.match(/[a-z0-9']{3,}/g) || [];
    const overlap = new Set(words.filter((word) => !STOP_WORDS.has(word) && terms.includes(word))).size;
    const reinforcement = Math.min(3, Math.max(0, Number(item.seen || 1) - 1));
    return { item, score: overlap * 2 + reinforcement };
  });
  return scores
    .filter(({ score }) => score > 0)
    .sort((a, b) => b.score - a.score)
    .slice(0, limit)
    .map(({ item }) => ({ kind: item.kind, content: item.content }));
}

export async function clearGroupLearning(groupId) {
  return updateGroup(groupId, (group) => {
    group.knowledge = [];
    return group;
  });
}

const QUESTION_WORDS = /(?:\\?|\\b(?:what|who|when|where|why|how|which|whose|meaning|means)\\b)/i;

// Deterministic retrieval lets stored group knowledge remain usable when every
// online model is unavailable or has exhausted its free quota.
export function findOfflineLearning(entries, query) {
  const question = String(query || '');
  if (!QUESTION_WORDS.test(question)) return null;
  const terms = question.toLowerCase().match(/[a-z0-9']{3,}/g) || [];
  const queryTerms = new Set(terms.filter((word) => !STOP_WORDS.has(word)));
  if (queryTerms.size < 2) return null;

  const ranked = (Array.isArray(entries) ? entries : []).map((item) => {
    const words = String(item.content || '').toLowerCase().match(/[a-z0-9']{3,}/g) || [];
    const overlap = new Set(words.filter((word) => queryTerms.has(word))).size;
    const correctionBoost = item.kind === 'correction' ? 0.25 : 0;
    return { item, score: overlap + correctionBoost, overlap };
  }).sort((a, b) => b.score - a.score);

  const best = ranked[0];
  if (!best || best.overlap < 2) return null;
  return String(best.item.content || '').trim() || null;
}
