import { createHmac } from 'node:crypto';

export const GROUP_ACTIVITY_WINDOW_DAYS = 30;

export function normalizeActivityIdentity(value) {
  return String(value || '').trim().toLowerCase().replace(/:\d+(?=@)/, '');
}

export function hashActivityIdentity(identity, salt) {
  return createHmac('sha256', String(salt))
    .update(normalizeActivityIdentity(identity))
    .digest('hex');
}

export function isGroupActivityQuestion(text) {
  const value = String(text || '').replace(/\bspi_tech\b/ig, ' ').toLowerCase();
  const asksAboutMembers = /\b(members?|people|participants?|group size)\b/.test(value);
  const asksAboutParticipation = /\b(participat\w*|active|activity|engag\w*|contribut\w*|talk|messages?|chat|posts?)\b/.test(value);
  return (asksAboutMembers && asksAboutParticipation)
    || /\b(group activity|participation stats|how active is (the |this )?group)\b/.test(value);
}

export function summarizeGroupActivity(activity, participantAliases = [], now = new Date(), periodDays = GROUP_ACTIVITY_WINDOW_DAYS) {
  const safePeriodDays = Math.min(400, Math.max(1, Number(periodDays) || GROUP_ACTIVITY_WINDOW_DAYS));
  const today = new Date(Date.UTC(now.getUTCFullYear(), now.getUTCMonth(), now.getUTCDate()));
  const start = new Date(today);
  start.setUTCDate(start.getUTCDate() - (safePeriodDays - 1));
  const startKey = start.toISOString().slice(0, 10);
  const todayKey = today.toISOString().slice(0, 10);
  const counts = new Map();
  const trackedDays = Object.keys(activity?.days || {})
    .filter((day) => day >= startKey && day <= todayKey)
    .sort();

  for (const day of trackedDays) {
    const participants = activity.days[day]?.participants || {};
    for (const [hash, count] of Object.entries(participants)) {
      counts.set(hash, (counts.get(hash) || 0) + Math.max(0, Number(count) || 0));
    }
  }

  const activeHashes = new Set(counts.keys());
  const currentActiveHashes = new Set();
  let activeMembers = 0;

  for (const aliases of participantAliases) {
    const hashes = new Set((aliases || [])
      .filter(Boolean)
      .map((identity) => hashActivityIdentity(identity, activity?.salt || '')));
    const matched = [...hashes].filter((hash) => activeHashes.has(hash));
    if (matched.length) activeMembers += 1;
    for (const hash of matched) currentActiveHashes.add(hash);
  }

  const messages = [...currentActiveHashes]
    .reduce((total, hash) => total + (counts.get(hash) || 0), 0);

  return {
    totalMembers: participantAliases.length,
    activeMembers,
    messages,
    periodDays: safePeriodDays,
    trackedSince: trackedDays[0] || null,
    averageMessagesPerActiveMember: activeMembers
      ? Math.round((messages / activeMembers) * 10) / 10
      : 0
  };
}

export function formatGroupActivityAnswer(stats) {
  if (!stats.trackedSince) {
    return `This group has ${stats.totalMembers} members. I haven't collected participation data yet; tracking starts now.`;
  }

  const participation = stats.totalMembers
    ? Math.round((stats.activeMembers / stats.totalMembers) * 100)
    : 0;
  const average = stats.activeMembers
    ? ` That's about ${stats.averageMessagesPerActiveMember} messages per active member.`
    : '';

  return `This group has ${stats.totalMembers} members. Since tracking began on ${stats.trackedSince} (up to ${stats.periodDays} days), ${stats.activeMembers} current members sent ${stats.messages} messages (${participation}% of the group).${average}`;
}
