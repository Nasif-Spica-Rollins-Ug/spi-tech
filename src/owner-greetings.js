import { getBotSettings, updateBotSettings } from './store.js';

export const OWNER_GREETING_MIN_INTERVAL_MS = 36 * 60 * 60 * 1000;
export const OWNER_GREETING_MAX_INTERVAL_MS = 5 * 24 * 60 * 60 * 1000;
export const OWNER_GREETING_QUIET_PERIOD_MS = 24 * 60 * 60 * 1000;

const GREETINGS = [
  'Hey 😊 Just checking on you. How are you doing?',
  'A little hello from me ❤️ How have things been?',
  'Hey boss 😄 What’s happening in your world today?',
  'Just passing by to see how you’re holding up. All good?',
  'Hope life’s being kind to you. How are you feeling?',
  'Hey you 😊 Anything interesting going on lately?',
  'Checking in, not disturbing 😌 How’s your day treating you?',
  'Just wanted to remind you to take care of yourself. How are you?'
];

export function getNextOwnerGreetingAt(from = new Date(), random = Math.random) {
  const base = new Date(from).getTime();
  if (!Number.isFinite(base)) throw new TypeError('A valid owner greeting reference time is required.');
  const sample = Number(random());
  const bounded = Number.isFinite(sample) ? Math.min(0.999999999, Math.max(0, sample)) : 0.5;
  const delay = OWNER_GREETING_MIN_INTERVAL_MS
    + Math.floor(bounded * (OWNER_GREETING_MAX_INTERVAL_MS - OWNER_GREETING_MIN_INTERVAL_MS + 1));
  return new Date(base + delay).toISOString();
}

export function isOwnerGreetingDue({
  lastActivityAt = null,
  lastSentAt = null,
  nextCheckInAt = null,
  now = new Date()
} = {}) {
  const current = new Date(now).getTime();
  if (!Number.isFinite(current) || !nextCheckInAt) return false;
  const next = new Date(nextCheckInAt).getTime();
  if (!Number.isFinite(next) || current < next) return false;

  const activity = lastActivityAt ? new Date(lastActivityAt).getTime() : 0;
  const sent = lastSentAt ? new Date(lastSentAt).getTime() : 0;
  if (!Number.isFinite(activity) || !lastActivityAt || current - activity < OWNER_GREETING_QUIET_PERIOD_MS) return false;
  if (lastSentAt && (!Number.isFinite(sent) || current - sent < OWNER_GREETING_QUIET_PERIOD_MS)) return false;
  return true;
}

export function createOwnerGreeting(previousGreeting = null, random = Math.random) {
  const choices = GREETINGS.filter((greeting) => greeting !== previousGreeting);
  const sample = Number(random());
  const bounded = Number.isFinite(sample) ? Math.min(0.999999999, Math.max(0, sample)) : 0;
  const index = Math.floor(bounded * choices.length);
  return choices[index] || GREETINGS[0];
}

export function findOwnerPrivateChatJid(message, ownerNumber) {
  const expected = String(ownerNumber || '').replace(/\\D/g, '');
  if (expected.length < 7 || expected.length > 15) return null;
  const key = message?.key || {};
  const remoteJid = key.remoteJid;
  if (typeof remoteJid !== 'string' || (!remoteJid.endsWith('@s.whatsapp.net') && !remoteJid.endsWith('@lid'))) return null;
  const candidates = [remoteJid, key.remoteJidAlt];
  for (const candidate of candidates) {
    if (typeof candidate !== 'string') continue;
    if (!candidate.endsWith('@s.whatsapp.net') && !candidate.endsWith('@lid')) continue;
    const digits = candidate.split('@')[0].replace(/\\D/g, '');
    if (digits && digits === expected) return key.remoteJid?.endsWith('@lid') ? key.remoteJid : candidate;
  }
  return null;
}

export async function recordOwnerActivity(at = new Date(), random = Math.random) {
  const timestamp = new Date(at).toISOString();
  await updateBotSettings((settings) => ({
    ...settings,
    ownerGreeting: {
      ...(settings.ownerGreeting || {}),
      lastActivityAt: timestamp,
      nextCheckInAt: getNextOwnerGreetingAt(timestamp, random)
    }
  }));
}

export async function processOwnerGreeting(sock, ownerJid, now = new Date(), random = Math.random) {
  if (!sock || typeof sock.sendMessage !== 'function' || !ownerJid) return false;
  const settings = await getBotSettings();
  const greetingSettings = settings.ownerGreeting || {};

  // Establish a randomized baseline on first deployment; never greet immediately.
  if (!greetingSettings.lastActivityAt && !greetingSettings.lastSentAt) {
    await recordOwnerActivity(now, random);
    return false;
  }

  // Migrate existing daily-schedule settings to a randomized interval without
  // sending a greeting during the migration check.
  if (!greetingSettings.nextCheckInAt) {
    const reference = greetingSettings.lastActivityAt || greetingSettings.lastSentAt || now;
    await updateBotSettings((current) => ({
      ...current,
      ownerGreeting: {
        ...(current.ownerGreeting || {}),
        nextCheckInAt: getNextOwnerGreetingAt(reference, random)
      }
    }));
    return false;
  }

  if (!isOwnerGreetingDue({
    lastActivityAt: greetingSettings.lastActivityAt,
    lastSentAt: greetingSettings.lastSentAt,
    nextCheckInAt: greetingSettings.nextCheckInAt,
    now
  })) return false;

  const message = createOwnerGreeting(greetingSettings.lastGreeting, random);
  await sock.sendMessage(ownerJid, { text: message });
  await updateBotSettings((current) => ({
    ...current,
    ownerGreeting: {
      ...(current.ownerGreeting || {}),
      lastSentAt: new Date(now).toISOString(),
      lastGreeting: message,
      nextCheckInAt: getNextOwnerGreetingAt(now, random)
    }
  }));
  return true;
}
