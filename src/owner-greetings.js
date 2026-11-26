import { getBotSettings, updateBotSettings } from './store.js';

export const OWNER_GREETING_INTERVAL_MS = 24 * 60 * 60 * 1000;
export const OWNER_GREETING_HOUR_KAMPALA = 9;

const GREETINGS = [
  'Good morning 😊 Just checking on you. How are you doing today?',
  'Morning! Hope you woke up feeling good. What’s on your mind today?',
  'Heyy, good morning ❤️ How’s life treating you today?',
  'Morning boss 😄 Just dropping by to see how you’re doing. All good?',
  'Good morning! Remember to take it easy and look after yourself today.',
  'Hey you 😊 How are things going? Anything exciting happening today?',
  'Morning! Sending a little positive energy your way. How are you feeling?',
  'Good morning ❤️ Hope today brings you something worth smiling about.'
];

export function isOwnerGreetingDue({
  lastActivityAt = null,
  lastSentAt = null,
  now = new Date()
} = {}) {
  const current = new Date(now).getTime();
  if (!Number.isFinite(current)) return false;

  const localParts = new Intl.DateTimeFormat('en-GB', {
    timeZone: 'Africa/Kampala',
    hour: '2-digit',
    hourCycle: 'h23'
  }).formatToParts(new Date(current));
  const localHour = Number(localParts.find((part) => part.type === 'hour')?.value);
  if (!Number.isFinite(localHour) || localHour < OWNER_GREETING_HOUR_KAMPALA) return false;

  const activity = lastActivityAt ? new Date(lastActivityAt).getTime() : 0;
  const sent = lastSentAt ? new Date(lastSentAt).getTime() : 0;
  if (lastActivityAt && (!Number.isFinite(activity) || current - activity < OWNER_GREETING_INTERVAL_MS)) return false;
  if (lastSentAt && (!Number.isFinite(sent) || current - sent < OWNER_GREETING_INTERVAL_MS)) return false;
  return true;
}

export function createOwnerGreeting(previousGreeting = null, random = Math.random) {
  const choices = GREETINGS.filter((greeting) => greeting !== previousGreeting);
  const index = Math.min(choices.length - 1, Math.max(0, Math.floor(random() * choices.length)));
  return choices[index] || GREETINGS[0];
}

export function findOwnerPrivateChatJid(message, ownerNumber) {
  const expected = String(ownerNumber || '').replace(/\D/g, '');
  if (expected.length < 7 || expected.length > 15) return null;
  const key = message?.key || {};
  const remoteJid = key.remoteJid;
  if (typeof remoteJid !== 'string' || (!remoteJid.endsWith('@s.whatsapp.net') && !remoteJid.endsWith('@lid'))) return null;
  const candidates = [remoteJid, key.remoteJidAlt];
  for (const candidate of candidates) {
    if (typeof candidate !== 'string') continue;
    if (!candidate.endsWith('@s.whatsapp.net') && !candidate.endsWith('@lid')) continue;
    const digits = candidate.split('@')[0].replace(/\D/g, '');
    if (digits && digits === expected) return key.remoteJid?.endsWith('@lid') ? key.remoteJid : candidate;
  }
  return null;
}

export async function recordOwnerActivity(at = new Date()) {
  const timestamp = new Date(at).toISOString();
  await updateBotSettings((settings) => ({
    ...settings,
    ownerGreeting: {
      ...(settings.ownerGreeting || {}),
      lastActivityAt: timestamp
    }
  }));
}

export async function processOwnerGreeting(sock, ownerJid, now = new Date()) {
  if (!sock || typeof sock.sendMessage !== 'function' || !ownerJid) return false;
  const settings = await getBotSettings();
  const greetingSettings = settings.ownerGreeting || {};
  // On the first deployment there is no historical owner activity to inspect.
  // Start the quiet-period clock now rather than greeting immediately.
  if (!greetingSettings.lastActivityAt && !greetingSettings.lastSentAt) {
    await recordOwnerActivity(now);
    return false;
  }
  if (!isOwnerGreetingDue({
    lastActivityAt: greetingSettings.lastActivityAt,
    lastSentAt: greetingSettings.lastSentAt,
    now
  })) return false;

  const message = createOwnerGreeting(greetingSettings.lastGreeting);
  await sock.sendMessage(ownerJid, { text: message });
  await updateBotSettings((current) => ({
    ...current,
    ownerGreeting: {
      ...(current.ownerGreeting || {}),
      lastSentAt: new Date(now).toISOString(),
      lastGreeting: message
    }
  }));
  return true;
}
