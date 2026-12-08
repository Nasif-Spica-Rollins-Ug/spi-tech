const MAX_MESSAGES_PER_GROUP = 30;
const MAX_GROUPS = 500;
const MESSAGE_TTL_MS = 24 * 60 * 60 * 1000;
const recentByGroup = new Map();

function clean(value, limit = 1000) {
  return String(value || '').replace(/[\u0000-\u0008\u000b\u000c\u000e-\u001f\u007f]/g, ' ').replace(/\s+/g, ' ').trim().slice(0, limit);
}

function timestampMs(value) {
  const numeric = Number(value);
  if (Number.isFinite(numeric) && numeric > 0) return numeric < 1e12 ? numeric * 1000 : numeric;
  return Date.now();
}

export function recordGroupChatMessage(groupId, { speaker = 'Group member', text, timestamp = Date.now(), role = 'member' } = {}) {
  if (typeof groupId !== 'string' || !groupId.endsWith('@g.us')) return false;
  const content = clean(text, 1000);
  if (!content) return false;
  const now = Date.now();
  const entries = (recentByGroup.get(groupId) || []).filter((entry) => now - entry.timestamp < MESSAGE_TTL_MS);
  entries.push({
    speaker: clean(speaker, 80) || 'Group member',
    text: content,
    timestamp: timestampMs(timestamp),
    role: role === 'bot' ? 'bot' : 'member'
  });
  recentByGroup.delete(groupId);
  recentByGroup.set(groupId, entries.slice(-MAX_MESSAGES_PER_GROUP));
  while (recentByGroup.size > MAX_GROUPS) recentByGroup.delete(recentByGroup.keys().next().value);
  return true;
}

export function getRecentGroupChatMessages(groupId, limit = 12, now = Date.now()) {
  if (typeof groupId !== 'string' || !groupId.endsWith('@g.us')) return [];
  const entries = (recentByGroup.get(groupId) || []).filter((entry) => now - entry.timestamp < MESSAGE_TTL_MS);
  const count = Math.min(MAX_MESSAGES_PER_GROUP, Math.max(1, Number(limit) || 12));
  return entries.slice(-count).map((entry) => ({ ...entry }));
}

export function clearGroupChatContext(groupId) {
  return recentByGroup.delete(groupId);
}
