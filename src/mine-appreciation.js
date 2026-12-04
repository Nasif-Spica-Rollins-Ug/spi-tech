import { getMineAppreciationHistory, claimMineAppreciation, markMineAppreciationDelivered, recordMineMonitoringEvent } from './store.js';

import { createHash, randomInt } from 'node:crypto';

const OPENINGS = Object.freeze([
  'I wanted to pause for a moment and appreciate you.',
  'Here is a little reminder that you matter.',
  'I hope you take a moment to see how valued you are.',
  'A small note of appreciation is coming your way.'
]);

const APPRECIATION = Object.freeze([
  'Your presence can bring warmth to an ordinary day.',
  'The care you show deserves to be noticed and appreciated.',
  'You deserve kindness, patience, and respect—not only on special days.',
  'There is value in the person you are, beyond what you do for anyone.',
  'Your thoughts, hopes, and feelings deserve to be heard.',
  'You deserve to feel seen without having to ask for it.',
  'The little things that make you who you are are worth celebrating.',
  'You are worthy of genuine appreciation just as you are.'
]);

const CLOSINGS = Object.freeze([
  'I hope today gives some of that goodness back to you.',
  'Please remember to be as kind to yourself as you are to others.',
  'May something lovely find its way into your day.',
  'You do not have to earn the right to be appreciated.'
]);

export function normalizeAppreciationMessage(value) {
  return String(value || '')
    .normalize('NFKC')
    .toLocaleLowerCase('en')
    .replace(/[\p{Extended_Pictographic}\uFE0F]/gu, ' ')
    .replace(/[^\p{L}\p{N}]+/gu, ' ')
    .trim()
    .replace(/\s+/g, ' ');
}

export function appreciationFingerprint(value) {
  const normalized = normalizeAppreciationMessage(value);
  return normalized ? createHash('sha256').update(normalized).digest('hex') : '';
}

function tokens(value) {
  return new Set(normalizeAppreciationMessage(value).split(' ').filter((word) => word.length > 1));
}

function similarity(first, second) {
  const a = tokens(first);
  const b = tokens(second);
  if (!a.size || !b.size) return 0;
  let overlap = 0;
  for (const word of a) if (b.has(word)) overlap += 1;
  return overlap / (a.size + b.size - overlap);
}

export function isAppreciationTooSimilar(candidate, history = [], threshold = 0.72) {
  const normalized = normalizeAppreciationMessage(candidate);
  if (!normalized) return true;
  const fingerprint = appreciationFingerprint(candidate);
  return history.some((entry) => {
    const previous = typeof entry === 'string' ? entry : entry?.text;
    if (!previous) return false;
    return appreciationFingerprint(previous) === fingerprint
      || similarity(candidate, previous) >= threshold;
  });
}

/**
 * Build a complete appreciation message from authored content blocks.
 * This is ordinary application code, not an LLM prompt. The caller must
 * persist/claim the candidate before delivery and must never retry an
 * uncertain WhatsApp send with the same candidate.
 */
export function createAppreciationCandidate(history = [], { maxAttempts = 128, random = randomInt } = {}) {
  for (let attempt = 0; attempt < maxAttempts; attempt += 1) {
    const opening = OPENINGS[random(OPENINGS.length)];
    const appreciation = APPRECIATION[random(APPRECIATION.length)];
    const closing = CLOSINGS[random(CLOSINGS.length)];
    const text = `${opening} ${appreciation} ${closing}`;
    if (!isAppreciationTooSimilar(text, history)) return text;
  }
  return null;
}

/**
 * Claim a unique message durably before attempting WhatsApp delivery.
 * A claimed message is never retried: if the connection fails after WhatsApp
 * may have accepted it, skipping is safer than accidentally sending it twice.
 */
export async function sendMineAppreciationOnce(sock, jid, {
  getHistory = getMineAppreciationHistory,
  claim = claimMineAppreciation,
  markDelivered = markMineAppreciationDelivered,
  recordEvent = recordMineMonitoringEvent,
  now = new Date()
} = {}) {
  if (!sock || typeof sock.sendMessage !== 'function' || !jid) {
    return { sent: false, reason: 'invalid_destination' };
  }
  const history = await getHistory();
  const candidate = createAppreciationCandidate(history);
  if (!candidate) return { sent: false, reason: 'candidate_space_exhausted' };

  const reservation = await claim(candidate, now);
  if (!reservation?.claimed) return { sent: false, reason: reservation?.reason || 'not_claimed' };
  await recordEvent('appreciation_claimed');

  try {
    await sock.sendMessage(jid, { text: candidate });
  } catch (error) {
    // Keep the durable claim. Do not retry an outcome that may be ambiguous.
    await recordEvent('appreciation_delivery_uncertain', { outcome: 'uncertain' });
    return { sent: false, reason: 'delivery_uncertain', error };
  }

  await markDelivered(reservation.entry.id, now);
  await recordEvent('appreciation_delivered');
  return { sent: true, messageId: reservation.entry.id };
}
