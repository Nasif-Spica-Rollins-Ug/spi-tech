import { getBotSettings, updateBotSettings } from './store.js';

export const PRIVATE_INACTIVITY_MS = 3 * 24 * 60 * 60 * 1000;
export const GROUP_INACTIVITY_MS = 7 * 24 * 60 * 60 * 1000;
export const CHECKIN_COOLDOWN_MS = 7 * 24 * 60 * 60 * 1000;

export function normalizeCheckinJid(value) {
  const normalized = String(value || '').trim().toLowerCase().replace(/:\d+(?=@)/, '');
  if (/^\+?\d{7,15}$/.test(normalized)) return `${normalized.replace(/\D/g, '')}@s.whatsapp.net`;
  return normalized;
}

function cleanAliases(values = []) {
  return [...new Set(values.map(normalizeCheckinJid).filter(Boolean))];
}

function aliasesMatch(first = [], second = []) {
  const known = new Set(cleanAliases(first));
  return cleanAliases(second).some((value) => known.has(value));
}

function emptyCheckins() {
  return { users: {} };
}

let optedInIdentityCache = null;

async function getOptedInIdentityCache() {
  if (!optedInIdentityCache) {
    const settings = await getBotSettings();
    optedInIdentityCache = Object.entries(settings.proactiveCheckins?.users || {})
      .filter(([, user]) => user.enabled)
      .map(([key, user]) => ({ key, aliases: user.aliases || [] }));
  }
  return optedInIdentityCache;
}

async function updateCheckins(updater, invalidateCache = true) {
  const result = await updateBotSettings((settings) => {
    settings.proactiveCheckins ||= emptyCheckins();
    settings.proactiveCheckins.users ||= {};
    updater(settings.proactiveCheckins);
    return settings;
  });
  if (invalidateCache) optedInIdentityCache = null;
  return result;
}

function groupParticipantAliases(participant) {
  const values = typeof participant === 'string'
    ? [participant]
    : [participant?.id, participant?.jid, participant?.lid, participant?.phoneNumber];
  return cleanAliases(values);
}

export async function handleCheckinsCommand(sock, jid, aliases, commandText, prefix = '!') {
  const raw = String(commandText || '').trim();
  if (!raw.startsWith(prefix)) return false;
  const match = raw.slice(prefix.length).trim().match(/^checkins(?:\s+(on|off|status))?\s*$/i);
  if (!match) return false;

  const action = (match[1] || 'status').toLowerCase();
  const key = normalizeCheckinJid(jid);
  if (!key) return true;
  const identityAliases = cleanAliases([jid, ...aliases]);

  if (action === 'off') {
    await updateCheckins((data) => {
      const found = Object.entries(data.users).find(([userKey, user]) =>
        userKey === key || aliasesMatch(user.aliases, identityAliases)
      );
      if (found) found[1].enabled = false;
    });
    await sock.sendMessage(jid, { text: 'Check-ins are off. You can turn them on anytime with !checkins on.' });
    return true;
  }

  if (action === 'on') {
    const now = new Date().toISOString();
    let groups = {};
    try {
      if (typeof sock.groupFetchAllParticipating === 'function') {
        const joined = await sock.groupFetchAllParticipating();
        for (const [groupId, group] of Object.entries(joined || {})) {
          const member = (group.participants || []).some((participant) =>
            aliasesMatch(identityAliases, groupParticipantAliases(participant))
          );
          if (member) groups[groupId] = { lastActivityAt: now, lastSentAt: null };
        }
      }
    } catch (error) {
      console.warn('Spi_tech could not seed group check-in timers:', error.message);
    }

    await updateCheckins((data) => {
      const found = Object.entries(data.users).find(([userKey, user]) =>
        userKey === key || aliasesMatch(user.aliases, identityAliases)
      );
      const storageKey = found?.[0] || key;
      const previous = found?.[1] || {};
      data.users[storageKey] = {
        ...previous,
        jid,
        aliases: cleanAliases([...(previous.aliases || []), ...identityAliases]),
        enabled: true,
        optedInAt: previous.optedInAt || now,
        privateLastActivityAt: now,
        privateLastSentAt: null,
        lastCheckinAt: previous.lastCheckinAt || null,
        groups
      };
    });
    await sock.sendMessage(jid, { text: 'You’re in ❤️ I’ll check in privately if you go quiet. Send !checkins off anytime to stop.' });
    return true;
  }

  const settings = await getBotSettings();
  const user = settings.proactiveCheckins?.users?.[key]
    || Object.values(settings.proactiveCheckins?.users || {}).find((candidate) =>
      aliasesMatch(candidate.aliases, identityAliases)
    );
  await sock.sendMessage(jid, {
    text: user?.enabled
      ? 'Your private check-ins are ON.'
      : 'Your private check-ins are OFF. Send !checkins on to enable them.'
  });
  return true;
}

export async function recordPrivateCheckinActivity(jid, aliases = [], at = new Date()) {
  const key = normalizeCheckinJid(jid);
  const cachedUsers = await getOptedInIdentityCache();
  const hasMatch = cachedUsers.some((candidate) =>
    candidate.key === key || aliasesMatch(candidate.aliases, [jid, ...aliases])
  );
  if (!hasMatch) return;
  const timestamp = new Date(at).toISOString();
  await updateCheckins((data) => {
    const user = data.users[key] || Object.values(data.users).find((candidate) =>
      aliasesMatch(candidate.aliases, [jid, ...aliases])
    );
    if (user?.enabled) {
      user.privateLastActivityAt = timestamp;
      user.aliases = cleanAliases([...(user.aliases || []), jid, ...aliases]);
    }
  }, false);
}

export async function recordGroupCheckinActivity(groupId, aliases = [], at = new Date()) {
  if (!groupId || !aliases.length) return;
  const cachedUsers = await getOptedInIdentityCache();
  if (!cachedUsers.some((user) => aliasesMatch(user.aliases, aliases))) return;
  const timestamp = new Date(at).toISOString();
  await updateCheckins((data) => {
    for (const user of Object.values(data.users)) {
      if (!user.enabled || !aliasesMatch(user.aliases, aliases)) continue;
      user.groups ||= {};
      const previous = user.groups[groupId] || {};
      user.groups[groupId] = { ...previous, lastActivityAt: timestamp };
    }
  }, false);
}

export function isCheckinDue({ lastActivityAt, lastSentAt, lastCheckinAt, thresholdMs, now = new Date() }) {
  if (!lastActivityAt) return false;
  const current = new Date(now).getTime();
  const activity = new Date(lastActivityAt).getTime();
  const sent = lastSentAt ? new Date(lastSentAt).getTime() : 0;
  const lastAny = lastCheckinAt ? new Date(lastCheckinAt).getTime() : 0;
  return Number.isFinite(activity)
    && current - activity >= thresholdMs
    && sent < activity
    && current - lastAny >= CHECKIN_COOLDOWN_MS;
}

export async function getDueCheckins(now = new Date()) {
  const settings = await getBotSettings();
  const users = settings.proactiveCheckins?.users || {};
  const due = [];

  for (const [key, user] of Object.entries(users)) {
    if (!user.enabled || !user.jid) continue;
    if (isCheckinDue({
      lastActivityAt: user.privateLastActivityAt,
      lastSentAt: user.privateLastSentAt,
      lastCheckinAt: user.lastCheckinAt,
      thresholdMs: PRIVATE_INACTIVITY_MS,
      now
    })) {
      due.push({ key, jid: user.jid, type: 'private' });
      continue;
    }

    for (const [groupId, activity] of Object.entries(user.groups || {})) {
      if (isCheckinDue({
        lastActivityAt: activity.lastActivityAt,
        lastSentAt: activity.lastSentAt,
        lastCheckinAt: user.lastCheckinAt,
        thresholdMs: GROUP_INACTIVITY_MS,
        now
      })) {
        due.push({ key, jid: user.jid, type: 'group', groupId });
        break;
      }
    }
  }
  return due;
}

export async function markCheckinSent(candidate, at = new Date()) {
  const timestamp = new Date(at).toISOString();
  await updateCheckins((data) => {
    const user = data.users[candidate.key];
    if (!user?.enabled) return;
    user.lastCheckinAt = timestamp;
    if (candidate.type === 'private') {
      user.privateLastSentAt = timestamp;
    } else if (candidate.type === 'group' && user.groups?.[candidate.groupId]) {
      user.groups[candidate.groupId].lastSentAt = timestamp;
    }
  }, false);
}

export async function processProactiveCheckins(sock, now = new Date()) {
  const due = await getDueCheckins(now);
  let sent = 0;

  for (const candidate of due.slice(0, 10)) {
    // Re-check opt-in and latest activity immediately before sending so an
    // opt-out or a fresh message always wins over a queued check-in.
    const settings = await getBotSettings();
    const user = settings.proactiveCheckins?.users?.[candidate.key];
    if (!user?.enabled || !user.jid) continue;

    const activity = candidate.type === 'private'
      ? user.privateLastActivityAt
      : user.groups?.[candidate.groupId]?.lastActivityAt;
    const lastSent = candidate.type === 'private'
      ? user.privateLastSentAt
      : user.groups?.[candidate.groupId]?.lastSentAt;
    const thresholdMs = candidate.type === 'private'
      ? PRIVATE_INACTIVITY_MS
      : GROUP_INACTIVITY_MS;
    if (!isCheckinDue({
      lastActivityAt: activity,
      lastSentAt: lastSent,
      lastCheckinAt: user.lastCheckinAt,
      thresholdMs,
      now
    })) continue;

    if (candidate.type === 'group') {
      let metadata;
      try {
        metadata = await sock.groupMetadata(candidate.groupId);
      } catch (error) {
        console.warn('Spi_tech skipped a group check-in because group membership could not be verified:', error.message);
        continue;
      }
      const stillMember = (metadata.participants || []).some((participant) =>
        aliasesMatch(user.aliases, groupParticipantAliases(participant))
      );
      if (!stillMember) continue;
    }

    const message = candidate.type === 'private'
      ? 'Heyy! Just checking in 😊 How have you been?'
      : 'Heyy! Haven’t seen you around the group lately 😊 Hope everything’s good with you.';
    try {
      await sock.sendMessage(user.jid, { text: message });
      await markCheckinSent(candidate, now);
      sent += 1;
    } catch (error) {
      console.error('Spi_tech proactive check-in failed:', error.message);
    }
  }
  return sent;
}
