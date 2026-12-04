import { normalizeCheckinJid } from './checkins.js';

export const MINE_CHECKIN_INACTIVITY_MS = 3 * 24 * 60 * 60 * 1000;
export const MINE_CHECKIN_COOLDOWN_MS = 7 * 24 * 60 * 60 * 1000;

export function normalizeMinePhone(value) {
  const raw = String(value || '').trim();
  if (!raw) return '';
  let digits = raw.split('@')[0].replace(/:\d+$/, '').replace(/\D/g, '');
  if (digits.startsWith('2560')) digits = '256' + digits.slice(4);
  return digits.length >= 7 && digits.length <= 15 ? digits : '';
}

export function isMineFeatureConfigured({ enabled, phoneNumber } = {}) {
  return enabled === true && Boolean(normalizeMinePhone(phoneNumber));
}

export function isMineContact({ configuredNumber, remoteJid, aliases = [] } = {}) {
  const expected = normalizeMinePhone(configuredNumber);
  if (!expected) return false;
  return [remoteJid, ...aliases]
    .map(normalizeMinePhone)
    .some((candidate) => candidate && candidate === expected);
}

export function activateMineOnInbound(previous = {}, { jid, aliases = [], now = new Date() } = {}) {
  if (previous.optedOut === true || !jid) return { ...previous, activated: false };
  const timestamp = new Date(now).toISOString();
  const knownAliases = new Set([
    ...(Array.isArray(previous.aliases) ? previous.aliases : []),
    jid,
    ...aliases
  ].map(normalizeCheckinJid).filter(Boolean));
  return {
    ...previous,
    enabled: true,
    optedOut: false,
    jid,
    aliases: [...knownAliases],
    activatedAt: previous.activatedAt || timestamp,
    lastActivityAt: timestamp,
    activated: !previous.activatedAt
  };
}

export function optOutMine(previous = {}, now = new Date()) {
  return {
    ...previous,
    enabled: false,
    optedOut: true,
    optedOutAt: new Date(now).toISOString()
  };
}

export function optInMine(previous = {}, now = new Date()) {
  const timestamp = new Date(now).toISOString();
  return {
    ...previous,
    enabled: true,
    optedOut: false,
    optedInAt: timestamp,
    activatedAt: previous.activatedAt || timestamp,
    lastActivityAt: timestamp
  };
}

export function isMineCheckinDue({ lastActivityAt, lastCheckinAt, now = new Date() } = {}) {
  if (!lastActivityAt) return false;
  const current = new Date(now).getTime();
  const activity = new Date(lastActivityAt).getTime();
  const sent = lastCheckinAt ? new Date(lastCheckinAt).getTime() : 0;
  return Number.isFinite(activity)
    && current - activity >= MINE_CHECKIN_INACTIVITY_MS
    && current - sent >= MINE_CHECKIN_COOLDOWN_MS;
}

export const MINE_TEST_MODE_TTL_MS = 60 * 60 * 1000;

export function enableMineTestMode(previous = {}, now = new Date()) {
  const startedAt = new Date(now);
  return {
    enabled: true,
    startedAt: startedAt.toISOString(),
    expiresAt: new Date(startedAt.getTime() + MINE_TEST_MODE_TTL_MS).toISOString()
  };
}

export function disableMineTestMode() {
  return { enabled: false, startedAt: null, expiresAt: null };
}

export function isMineTestModeActive(state = {}, now = new Date()) {
  if (state.enabled !== true || !state.expiresAt) return false;
  const expiresAt = new Date(state.expiresAt).getTime();
  return Number.isFinite(expiresAt) && new Date(now).getTime() < expiresAt;
}
