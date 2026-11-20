import { getBotSettings, updateBotSettings } from './store.js';

export const PRIVATE_INACTIVITY_MS = 3 * 24 * 60 * 60 * 1000;
export const GROUP_INACTIVITY_MS = 7 * 24 * 60 * 60 * 1000;
export const CHECKIN_COOLDOWN_MS = 7 * 24 * 60 * 60 * 1000;

export function normalizeCheckinJid(value) {
  return String(value || '').trim().toLowerCase().replace(/:\\d+(?=@)/, '');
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

async function updateCheckins(updater) {
  return updateBotSettings((settings) => {
    settings.proactiveCheckins ||= emptyCheckins();
    settings.proactiveCheckins.users ||= {};
    updater(settings.proactiveCheckins);
    return settings;
  });
}

function groupParticipantAliases(participant) {
  const values = typeof participant === 'string'
    ? [participant]
    : [participant?.id, participant?.jid, participant?.lid, participant?.phoneNumber];
  return cleanAliases(values);
}

export async function handleCheckinsCommand(sock, jid, aliases, commandText, prefix = '!') {
  const match = String(commandText || '').trim().match(new RegExp('^' + prefix.replace(/[.*+?^${}()|[\\]\\\\]/g, '\\\\$&') + 'checkins(?:\\s+(on|off|status))?\\s*$', 'i'));
  if (!match) return false;

  const action = (match[1] || 'status').toLowerCase();
  const key = normalizeCheckinJid(jid);
  if (!key) return true;
  const identityAliases = cleanAliases([jid, ...aliases]);

  if (action === 'off') {
    await updateCheckins((data) => {
      const user = data.users[key];
      if (user) user.enabled = false;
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
      const previous = data.users[key] || {};
      data.users[key] = {
        ...previous,
        jid,
        aliases: cleanAliases([...(previous.aliases || []), ...identityAliases]),
        enabled: true,
        optedInAt: previous.optedInAt || now,
        privateLastActivityAt: now,
        privateLastSentAt: null,
        lastCheckinAt: previous.lastCheckinAt || null,
        groups: { ...(previous.groups || {}), ...groups }
      };
    });
    await sock.sendMessage(jid, { text: 'You’re in ❤️ I’ll check in privately if you go quiet. Send !checkins off anytime to stop.' });
    return true;
  }

  const settings = await getBotSettings();
  const user = settings.proactiveCheckins?.users?.[key];
  await sock.sendMessage(jid, {
    text: user?.enabled
      ? 'Your private check-ins are ON.'
      : 'Your private check-ins are OFF. Send !checkins on to enable them.'
  });
  return true;
}

export async function recordPrivateCheckinActivity(jid, aliases = [], at = new Date()) {
  const key = normalizeCheckinJid(jid);
  const timestamp = new Date(at).toISOString();
  await updateCheckins((data) => {
    const user = data.users[key] || Object.values(data.users).find((candidate) =>
      aliasesMatch(candidate.aliases, [jid, ...aliases])
    );
    if (user?.enabled) {
      user.privateLastActivityAt = timestamp;
      user.aliases = cleanAliases([...(user.aliases || []), jid, ...aliases]);
    }
  });
}

export async function recordGroupCheckinActivity(groupId, aliases = [], at = new Date()) {
  if (!groupId || !aliases.length) return;
  const timestamp = new Date(at).toISOString();
  await updateCheckins((data) => {
    for (const user of Object.values(data.users)) {
      if (!user.enabled || !aliasesMatch(user.aliases, aliases)) continue;
      user.groups ||= {};
      const previous = user.groups[groupId] || {};
      user.groups[groupId] = { ...previous, lastActivityAt: timestamp };
    }
  });
}

export async function getDueCheckins(now = new Date()) {
  const settings = await getBotSettings();
  const users = settings.proactiveCheckins?.users || {};
  const timestamp = new Date(now).getTime();
  const due = [];

  for (const [key, user] of Object.entries(users)) {
    if (!user.enabled || !user.jid) continue;
    const lastCheckin = user.lastCheckinAt ? new Date(user.lastCheckinAt).getTime() : 0;
    if (timestamp - lastCheckin < CHECKIN_COOLDOWN_MS) continue;

    const privateActivity = user.privateLastActivityAt ? new Date(user.privateLastActivityAt).getTime() : 0;
    const privateSent = user.privateLastSentAt ? new Date(user.privateLastSentAt).getTime() : 0;
    if (privateActivity && timestamp - privateActivity >= PRIVATE_INACTIVITY_MS && privateSent < privateActivity) {
      due.push({ key, jid: user.jid, type: 'private' });
      continue;
    }

    for (const [groupId, activity] of Object.entries(user.groups || {})) {
      const lastActivity = activity.lastActivityAt ? new Date(activity.lastActivityAt).getTime() : 0;
      const lastSent = activity.lastSentAt ? new Date(activity.lastSentAt).getTime() : 0;
      if (lastActivity && timestamp - lastActivity >= GROUP_INACTIVITY_MS && lastSent < lastActivity) {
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
  });
}

export async function processProactiveCheckins(sock, now = new Date()) {
  const due = await getDueCheckins(now);
  let sent = 0;

  for (const candidate of due.slice(0, 10)) {
    if (candidate.type === 'group') {
      let metadata;
      try {
        metadata = await sock.groupMetadata(candidate.groupId);
      } catch (error) {
        console.warn('Spi_tech skipped a group check-in because group membership could not be verified:', error.message);
        continue;
      }
      const settings = await getBotSettings();
      const user = settings.proactiveCheckins?.users?.[candidate.key];
      const stillMember = (metadata.participants || []).some((participant) =>
        aliasesMatch(user?.aliases, groupParticipantAliases(participant))
      );
      if (!stillMember) continue;
    }

    const message = candidate.type === 'private'
      ? 'Heyy! Just checking in 😊 How have you been?'
      : 'Heyy! Haven’t seen you around the group lately 😊 Hope everything’s good with you.';
    try {
      await sock.sendMessage(candidate.jid, { text: message });
      await markCheckinSent(candidate, now);
      sent += 1;
    } catch (error) {
      console.error('Spi_tech proactive check-in failed:', error.message);
    }
  }
  return sent;
}
