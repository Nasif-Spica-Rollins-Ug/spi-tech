// Learns aggregate communication patterns only from the configured Creator
// number. Message text is analysed in memory and is never persisted.
import { updatePersonalLearning } from './store.js';

const CREATOR_LEARNING_NUMBER = '256703294413';
const SHORTHAND = new Set([
  'u', 'ur', 'r', 'n', 'c', 'mi', 'jst', 'smtyms', 'dats', 'hw',
  'wan', 'tings', 'shud', 'mov', 'kip', 'pliz', 'becoz', '2morrow',
  '2de', '4ne', 'dia', 'bingi', 'leeka', 'nawe', 'abt', 'dat',
  'thnx', 'coz', 'btw', 'rn', 'fr', 'ngl', 'idk', 'tbh', 'lol',
  'lmao', 'bruh', 'wbu', 'wyd', 'wya'
]);

const CATEGORY_PATTERNS = {
  playful: /\b(?:(?:ha){2,}|(?:he){2,}|lol|lmao|lmfao|joke|teas(e|ing))\b|😂|🤣/i,
  affectionate: /\b(dia|dear|love|miss(ed)? you|babe|sweetheart|bingi)\b/i,
  supportive: /\b(don't give up|no need to give up|at your own pace|at ur own pace|don't force|take your time|you got this|i'm here)\b/i,
  direct: /\b(but i said|how do you|how do u|what do you mean|prove it|tell me|why|what)\b/i,
  celebratory: /\b(congz|congrat(s|ulations)?|you deserve it|well done)\b/i,
  calm: /\b(take care|move at your own pace|it's okay|its okay|no pressure)\b/i
};

export function normalizeLearningNumber(value) {
  let digits = String(value || '').replace(/:\d+(?=@)/, '').replace(/\D/g, '');
  if (digits.startsWith('2560')) digits = '256' + digits.slice(4);
  else if (digits.startsWith('0') && digits.length === 10) digits = '256' + digits.slice(1);
  return digits;
}

export function isPersonalLearningOwnerMessage(message, configuredNumber = process.env.OWNER_PHONE_NUMBER) {
  const expected = normalizeLearningNumber(configuredNumber);
  if (!expected) return false;
  const key = message?.key || {};
  const aliases = [
    key.participant, key.participantAlt, key.senderPn,
    key.remoteJid, key.remoteJidAlt
  ];
  return aliases.some((alias) => normalizeLearningNumber(alias) === expected);
}

export function extractPersonalStyleSignals(messageText) {
  const text = String(messageText || '').replace(/https?:\/\/\S+/gi, ' ').slice(0, 2000).trim();
  if (text.length < 2) return null;
  const words = text.match(/[\p{L}\p{N}']+/gu) || [];
  if (!words.length) return null;
  const lowerWords = words.map((word) => word.toLowerCase());
  const shorthand = {};
  for (const word of lowerWords) {
    if (SHORTHAND.has(word)) shorthand[word] = (shorthand[word] || 0) + 1;
  }
  const categories = {};
  for (const [category, pattern] of Object.entries(CATEGORY_PATTERNS)) {
    if (pattern.test(text)) categories[category] = 1;
  }
  return {
    wordCount: words.length,
    hasEmoji: /\p{Extended_Pictographic}/u.test(text),
    hasQuestion: /\?/.test(text),
    hasExclamation: /!/.test(text),
    categories,
    shorthand
  };
}

export function mergePersonalStyleSignals(current = {}, signals, learnedAt = new Date().toISOString()) {
  const previousCount = Math.max(0, Number(current.messageCount) || 0);
  const nextCount = previousCount + 1;
  const oldAverage = Math.max(0, Number(current.avgWords) || 0);
  const categoryCounts = { ...(current.categoryCounts || {}) };
  const shorthandCounts = { ...(current.shorthandCounts || {}) };
  for (const [key, count] of Object.entries(signals.categories || {})) {
    categoryCounts[key] = Math.min(10000, (categoryCounts[key] || 0) + count);
  }
  for (const [key, count] of Object.entries(signals.shorthand || {})) {
    shorthandCounts[key] = Math.min(10000, (shorthandCounts[key] || 0) + count);
  }
  return {
    version: 1,
    messageCount: nextCount,
    avgWords: Number((((oldAverage * previousCount) + signals.wordCount) / nextCount).toFixed(2)),
    emojiMessages: Math.min(100000, (current.emojiMessages || 0) + Number(Boolean(signals.hasEmoji))),
    questionMessages: Math.min(100000, (current.questionMessages || 0) + Number(Boolean(signals.hasQuestion))),
    exclamationMessages: Math.min(100000, (current.exclamationMessages || 0) + Number(Boolean(signals.hasExclamation))),
    categoryCounts,
    shorthandCounts,
    lastLearnedAt: learnedAt
  };
}

export function summarizePersonalLearning(profile = {}) {
  const count = Math.max(0, Number(profile.messageCount) || 0);
  if (!count) return '';
  const percentage = (value) => Math.round((Number(value || 0) / count) * 100);
  const categories = Object.entries(profile.categoryCounts || {})
    .filter(([, value]) => Number(value) > 0)
    .sort((a, b) => b[1] - a[1])
    .slice(0, 5)
    .map(([key, value]) => `${key} in about ${percentage(value)}% of observed messages`);
  const shorthand = Object.entries(profile.shorthandCounts || {})
    .sort((a, b) => b[1] - a[1])
    .slice(0, 10)
    .map(([word]) => word);
  return [
    `Observed ${count} messages from the verified Creator number; average length ${Number(profile.avgWords || 0).toFixed(1)} words.`,
    `Emoji used in ${percentage(profile.emojiMessages)}% of messages; questions in ${percentage(profile.questionMessages)}%; exclamations in ${percentage(profile.exclamationMessages)}%.`,
    categories.length ? `Observed behaviour signals: ${categories.join('; ')}.` : '',
    shorthand.length ? `Frequently observed shorthand from the Creator: ${shorthand.join(', ')}.` : '',
    'These are tendencies, not rules. Match the current situation and never force a learned expression.'
  ].filter(Boolean).join(' ');
}

export async function learnPersonalStyleFromMessage(messageText) {
  const signals = extractPersonalStyleSignals(messageText);
  if (!signals) return false;
  await updatePersonalLearning((current) => mergePersonalStyleSignals(current, signals));
  return true;
}
