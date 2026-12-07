import { createHmac, randomBytes, randomUUID } from 'node:crypto';
import { getGroup, updateGroup, updateStoreData, listGroupIds, isGroupEnabled } from './store.js';
import { withGroupConversationSilence } from './group-conversation-policy.js';

const KAMPALA_OFFSET_MS = 3 * 60 * 60 * 1000;
const HISTORY_DAYS = 400;
const clean = (value, max = 300) => String(value || '').replace(/\s+/g, ' ').trim().slice(0, max);
const validGroup = (id) => typeof id === 'string' && id.endsWith('@g.us');

export function normalizeGroupIdentity(value) {
  if (typeof value !== 'string') return null;
  const normalized = value.trim().toLowerCase().replace(/:\d+(?=@)/, '');
  if (!normalized || normalized.includes(' ') || normalized.endsWith('@g.us')) return null;
  return normalized;
}
function normalizePhone(value) {
  const digits = String(value || '').replace(/\D/g, '');
  const normalized = digits.startsWith('2560') ? '256' + digits.slice(4) : digits;
  return normalized.length >= 7 && normalized.length <= 15 ? normalized : null;
}
function identityHash(identity, salt) {
  return createHmac('sha256', salt).update(identity).digest('hex');
}
function dayKey(value = new Date()) {
  return new Date(new Date(value).getTime() + KAMPALA_OFFSET_MS).toISOString().slice(0, 10);
}
function monthKey(value = new Date()) { return dayKey(value).slice(0, 7); }
function registryFor(db) {
  db.groupIdentityRegistry ||= { salt: null, aliasToMember: {}, members: {} };
  const registry = db.groupIdentityRegistry;
  if (!registry.salt) registry.salt = randomBytes(32).toString('hex');
  registry.aliasToMember ||= {};
  registry.members ||= {};
  return registry;
}

function upsertMemberInDb(db, groupId, options = {}) {
  const registry = registryFor(db);
  const identities = [...new Set((options.identities || []).map(normalizeGroupIdentity).filter(Boolean))];
  const hashes = identities.map((identity) => identityHash(identity, registry.salt));
  const matchedIds = [...new Set(hashes.map((hash) => registry.aliasToMember[hash]).filter((id) => registry.members[id]))];
  // Ambiguous aliases are never merged. Wait for a single WhatsApp identity bridge.
  if (matchedIds.length > 1) return { conflict: true, memberId: null };
  const now = new Date(options.at || Date.now()).toISOString();
  const memberId = matchedIds[0] || randomUUID();
  const globalMember = registry.members[memberId] ||= {
    id: memberId, identityHashes: [], displayName: '', createdAt: now, lastSeenAt: now, groupIds: []
  };
  for (const hash of hashes) {
    if (!globalMember.identityHashes.includes(hash)) globalMember.identityHashes.push(hash);
    registry.aliasToMember[hash] = memberId;
  }
  const name = clean(options.name, 80);
  if (name && !/^\+?[\d\s()-]{7,}$/.test(name)) globalMember.displayName = name;
  globalMember.lastSeenAt = now;
  if (!globalMember.groupIds.includes(groupId)) globalMember.groupIds.push(groupId);
  db.groups ||= {};
  const group = db.groups[groupId] ||= {};
  group.members ||= {};
  const existingMember = group.members[memberId];
  const member = existingMember || (group.members[memberId] = {
    memberId, displayName: globalMember.displayName || name || 'Unknown member',
    identityHashes: [], phoneNumber: null, role: 'member', active: true,
    joinedAt: options.joinedAt || now, lastSeenAt: now, leftAt: null,
    totalMessages: 0, dailyMessages: {}, recentMessageTimes: [], lastBurstSignalAt: null
  });
  const rejoined = Boolean(member.leftAt);
  if (!existingMember || rejoined) {
    group.membershipEvents ||= [];
    group.membershipEvents.push({ type: 'join', memberId, at: now });
    group.membershipEvents = group.membershipEvents.slice(-5000);
  }
  for (const hash of hashes) if (!member.identityHashes.includes(hash)) member.identityHashes.push(hash);
  if (name && !/^\+?[\d\s()-]{7,}$/.test(name)) member.displayName = name;
  const phoneIdentity = identities.find((identity) => identity.endsWith('@s.whatsapp.net'));
  const phone = normalizePhone(options.phoneNumber || phoneIdentity?.split('@')[0]);
  if (phone) member.phoneNumber = '+' + '•'.repeat(Math.max(3, phone.length - 4)) + phone.slice(-4);
  if (options.role === 'admin' || options.role === 'superadmin') member.role = options.role;
  else if (options.role === 'member') member.role = 'member';
  if (member.leftAt) member.rejoinedAt = now;
  member.active = options.active !== false;
  member.leftAt = member.active ? null : (member.leftAt || now);
  member.lastSeenAt = now;
  return { conflict: false, memberId, member, globalMember };
}

export async function upsertGroupMember(groupId, options = {}) {
  if (!validGroup(groupId)) return { conflict: false, memberId: null };
  let result;
  await updateStoreData((db) => { result = upsertMemberInDb(db, groupId, options); return result; });
  return result;
}

export async function syncGroupRoster(groupId, participants = [], at = new Date()) {
  if (!validGroup(groupId) || !Array.isArray(participants)) return { synced: 0, conflicts: 0 };
  let synced = 0, conflicts = 0;
  await updateStoreData((db) => {
    const seen = new Set();
    for (const participant of participants) {
      const phone = participant && typeof participant === 'object' ? participant.phoneNumber : null;
      const normalizedPhone = phone ? normalizePhone(phone) : null;
      const phoneJid = normalizedPhone ? normalizedPhone + '@s.whatsapp.net' : null;
      const identities = typeof participant === 'string'
        ? [participant]
        : [participant?.id, participant?.jid, participant?.lid, phoneJid];
      const result = upsertMemberInDb(db, groupId, {
        identities, name: participant?.notify || participant?.name || participant?.verifiedName || '',
        phoneNumber: phone, role: participant?.admin || 'member', active: true, at
      });
      if (result.conflict) conflicts += 1;
      else if (result.memberId) { seen.add(result.memberId); synced += 1; }
    }
    const group = db.groups[groupId] ||= {};
    group.members ||= {};
    // If WhatsApp returns ambiguous aliases, the roster is incomplete for
    // identity purposes. Do not mark unresolved existing members as departed.
    if (conflicts === 0) {
      for (const [id, member] of Object.entries(group.members)) {
        if (!seen.has(id) && member.active !== false) {
          member.active = false;
          member.leftAt = new Date(at).toISOString();
          group.membershipEvents ||= [];
          group.membershipEvents.push({ type: 'leave', memberId: id, at: member.leftAt });
          group.membershipEvents = group.membershipEvents.slice(-5000);
        }
      }
    }
    group.rosterSyncedAt = new Date(at).toISOString();
  });
  return { synced, conflicts };
}

export async function syncGroupRosterIfStale(groupId, participants = [], at = new Date()) {
  const group = await getGroup(groupId);
  if (Date.now() - new Date(group.rosterSyncedAt || 0).getTime() < 6 * 60 * 60 * 1000) return { synced: 0, skipped: true };
  return syncGroupRoster(groupId, participants, at);
}

export async function recordGroupMemberMessage(groupId, options = {}) {
  if (!validGroup(groupId)) return { memberId: null, conflict: false, burst: false };
  let result = { memberId: null, conflict: false, burst: false };
  await updateStoreData((db) => {
    const resolved = upsertMemberInDb(db, groupId, { ...options, active: true });
    if (resolved.conflict || !resolved.memberId) {
      result = { memberId: null, conflict: true, burst: false };
      return result;
    }
    const member = resolved.member;
    const now = new Date(options.at || Date.now());
    const today = dayKey(now);
    member.totalMessages = (Number(member.totalMessages) || 0) + 1;
    member.dailyMessages ||= {};
    member.dailyMessages[today] = (Number(member.dailyMessages[today]) || 0) + 1;
    const cutoff = dayKey(new Date(now.getTime() - HISTORY_DAYS * 86400000));
    for (const day of Object.keys(member.dailyMessages)) if (day < cutoff || day > today) delete member.dailyMessages[day];

    const timestamp = now.getTime();
    member.recentMessageTimes = (Array.isArray(member.recentMessageTimes) ? member.recentMessageTimes : [])
      .filter((value) => timestamp - Number(value) < 60000);
    member.recentMessageTimes.push(timestamp);
    const burst = member.recentMessageTimes.length >= 12 &&
      (!member.lastBurstSignalAt || timestamp - new Date(member.lastBurstSignalAt).getTime() > 300000);
    if (burst) {
      member.lastBurstSignalAt = now.toISOString();
      const group = db.groups[groupId];
      group.securitySignals ||= [];
      group.securitySignals.push({
        id: randomUUID().slice(0, 8), type: 'message_burst', memberId: member.memberId,
        count: member.recentMessageTimes.length, at: now.toISOString(), reviewed: false
      });
      group.securitySignals = group.securitySignals.slice(-100);
    }
    result = { memberId: resolved.memberId, conflict: false, burst };
  });
  return result;
}

export async function touchKnownMemberFromPrivateChat(identities = [], at = new Date()) {
  const normalized = [...new Set(identities.map(normalizeGroupIdentity).filter(Boolean))];
  if (!normalized.length) return null;
  let result = null;
  await updateStoreData((db) => {
    const registry = registryFor(db);
    const ids = [...new Set(normalized.map((value) => registry.aliasToMember[identityHash(value, registry.salt)]).filter((id) => registry.members[id]))];
    if (ids.length !== 1) return null;
    const member = registry.members[ids[0]];
    member.lastSeenAt = new Date(at).toISOString();
    result = { id: member.id, displayName: member.displayName || null, groupCount: member.groupIds?.length || 0 };
    return result;
  });
  return result;
}

export async function getGroupMemberDirectory(groupId, { includePrivate = false, includeInactive = false } = {}) {
  const group = await getGroup(groupId);
  return Object.values(group.members || {})
    .filter((member) => includeInactive || member.active !== false)
    .sort((a, b) => String(a.displayName).localeCompare(String(b.displayName)))
    .slice(0, 5000)
    .map((member) => ({
      memberId: member.memberId, displayName: member.displayName || 'Unknown member',
      role: member.role || 'member', active: member.active !== false,
      joinedAt: member.joinedAt || null, leftAt: member.leftAt || null,
      totalMessages: Number(member.totalMessages) || 0,
      ...(includePrivate ? { phoneNumber: member.phoneNumber || null } : {})
    }));
}

export async function getGroupLeaderboard(groupId, periodDays = 30, limit = 10) {
  const group = await getGroup(groupId);
  const members = Object.values(group.members || {});
  const today = dayKey(new Date());
  const end = new Date(today + 'T00:00:00.000Z');
  const start = new Date(end);
  start.setUTCDate(start.getUTCDate() - Math.min(400, Math.max(1, Number(periodDays) || 30)) + 1);
  const startKey = start.toISOString().slice(0, 10);
  return members.map((member) => ({
    memberId: member.memberId, displayName: member.displayName || 'Unknown member',
    role: member.role || 'member',
    messages: Object.entries(member.dailyMessages || {})
      .filter(([day]) => day >= startKey && day <= today)
      .reduce((sum, [, count]) => sum + (Number(count) || 0), 0),
    active: member.active !== false
  })).filter((member) => member.messages > 0)
    .sort((a, b) => b.messages - a.messages || a.displayName.localeCompare(b.displayName))
    .slice(0, Math.min(5000, Math.max(1, Number(limit) || 10)));
}

export async function getGroupActivityOverview(groupId, periodDays = 30) {
  const members = await getGroupMemberDirectory(groupId, { includeInactive: true });
  const leaderboard = await getGroupLeaderboard(groupId, periodDays, 50);
  return {
    totalMembers: members.filter((member) => member.active).length,
    activeMembers: leaderboard.filter((member) => member.active).length,
    messages: leaderboard.reduce((sum, member) => sum + member.messages, 0),
    periodDays: Math.min(400, Math.max(1, Number(periodDays) || 30))
  };
}

export async function markGroupMemberLeft(groupId, identities = [], at = new Date()) {
  const normalized = [...new Set(identities.map(normalizeGroupIdentity).filter(Boolean))];
  if (!validGroup(groupId) || !normalized.length) return false;
  let changed = false;
  await updateStoreData((db) => {
    const registry = registryFor(db);
    const ids = [...new Set(normalized.map((value) => registry.aliasToMember[identityHash(value, registry.salt)]).filter(Boolean))];
    const group = db.groups[groupId];
    if (!group?.members) return false;
    for (const id of ids) {
      const member = group.members[id];
      if (member && member.active !== false) {
        member.active = false;
        member.leftAt = new Date(at).toISOString();
        group.membershipEvents ||= [];
        group.membershipEvents.push({ type: 'leave', memberId: id, at: member.leftAt });
        group.membershipEvents = group.membershipEvents.slice(-5000);
        changed = true;
      }
    }
    return changed;
  });
  return changed;
}

export function parseKampalaDateTime(value) {
  const match = String(value || '').trim().match(/^(\d{4})-(\d{2})-(\d{2})[ T](\d{2}):(\d{2})$/);
  if (!match) throw new Error('Use YYYY-MM-DD HH:mm in Kampala time.');
  const [, y, mo, d, h, mi] = match;
  const [year, month, day, hour, minute] = [y, mo, d, h, mi].map(Number);
  if (month < 1 || month > 12 || day < 1 || day > 31 || hour > 23 || minute > 59) throw new Error('That date or time is invalid.');
  const local = new Date(Date.UTC(year, month - 1, day, hour, minute));
  if (local.getUTCFullYear() !== year || local.getUTCMonth() !== month - 1 || local.getUTCDate() !== day) throw new Error('That calendar date does not exist.');
  return new Date(local.getTime() - KAMPALA_OFFSET_MS).toISOString();
}
export function formatKampalaDate(value) {
  return new Intl.DateTimeFormat('en-UG', { timeZone: 'Africa/Kampala', dateStyle: 'medium', timeStyle: 'short' }).format(new Date(value));
}

export async function addGroupEvent(groupId, { title, details = '', startsAt, reminderMinutes = 60, createdBy = null }) {
  const name = clean(title, 120);
  if (!validGroup(groupId) || name.length < 3) throw new Error('Give the event a title of at least 3 characters.');
  const start = new Date(startsAt);
  if (Number.isNaN(start.getTime()) || start.getTime() <= Date.now()) throw new Error('The event must be scheduled in the future.');
  const minutes = Math.min(10080, Math.max(0, Number(reminderMinutes) || 0));
  const event = {
    id: randomUUID().slice(0, 8), title: name, details: clean(details, 300),
    startsAt: start.toISOString(), reminderAt: new Date(start.getTime() - minutes * 60000).toISOString(),
    reminderMinutes: minutes, reminderSentAt: null, createdAt: new Date().toISOString(),
    createdBy, cancelledAt: null
  };
  await updateGroup(groupId, (group) => {
    group.events ||= [];
    if (group.events.length >= 100) throw new Error('This group has 100 saved events. Remove an old event first.');
    group.events.push(event);
    return group;
  });
  return event;
}
export async function listGroupEvents(groupId, { includePast = false } = {}) {
  const group = await getGroup(groupId);
  return (group.events || []).filter((event) => !event.cancelledAt && (includePast || new Date(event.startsAt).getTime() >= Date.now()))
    .sort((a, b) => a.startsAt.localeCompare(b.startsAt)).slice(0, 30);
}
export async function cancelGroupEvent(groupId, eventId) {
  let cancelled = false;
  await updateGroup(groupId, (group) => {
    const event = (group.events || []).find((item) => item.id === String(eventId));
    if (event && !event.cancelledAt) { event.cancelledAt = new Date().toISOString(); cancelled = true; }
    return group;
  });
  return cancelled;
}

export async function createGroupPoll(groupId, { question, options, createdBy = null }) {
  const prompt = clean(question, 180);
  const choices = [...new Set((options || []).map((item) => clean(item, 60)).filter(Boolean))];
  if (!validGroup(groupId) || prompt.length < 4 || choices.length < 2 || choices.length > 8) throw new Error('A poll needs a question and 2–8 different options.');
  const poll = { id: randomUUID().slice(0, 8), question: prompt, options: choices, votes: {}, createdAt: new Date().toISOString(), createdBy, closedAt: null };
  await updateGroup(groupId, (group) => {
    group.polls ||= [];
    if (group.polls.filter((item) => !item.closedAt).length >= 10) throw new Error('This group already has 10 open polls.');
    group.polls.push(poll);
    group.polls = group.polls.slice(-100);
    return group;
  });
  return poll;
}
export async function castGroupPollVote(groupId, pollId, memberId, optionIndex) {
  let result = { ok: false, reason: 'not_found' };
  await updateGroup(groupId, (group) => {
    const poll = (group.polls || []).find((item) => item.id === String(pollId));
    if (!poll) return group;
    if (poll.closedAt) { result = { ok: false, reason: 'closed' }; return group; }
    const index = Number(optionIndex) - 1;
    if (!memberId || !Number.isInteger(index) || index < 0 || index >= poll.options.length) { result = { ok: false, reason: 'invalid_option' }; return group; }
    poll.votes ||= {};
    const previous = poll.votes[memberId];
    poll.votes[memberId] = index;
    result = { ok: true, changed: previous !== index, previous };
    return group;
  });
  return result;
}
export async function closeGroupPoll(groupId, pollId) {
  let closed = false;
  await updateGroup(groupId, (group) => {
    const poll = (group.polls || []).find((item) => item.id === String(pollId));
    if (poll && !poll.closedAt) { poll.closedAt = new Date().toISOString(); closed = true; }
    return group;
  });
  return closed;
}
export async function listGroupPolls(groupId, { includeClosed = false } = {}) {
  const group = await getGroup(groupId);
  return (group.polls || []).filter((poll) => includeClosed || !poll.closedAt).slice(-20).reverse().map((poll) => {
    const counts = poll.options.map((option, index) => Object.values(poll.votes || {}).filter((vote) => vote === index).length);
    return { id: poll.id, question: poll.question, options: poll.options, counts, totalVotes: counts.reduce((sum, count) => sum + count, 0), closedAt: poll.closedAt };
  });
}

export async function addGroupDecision(groupId, text, createdBy = null) {
  const content = clean(text, 500);
  if (!validGroup(groupId) || content.length < 8) throw new Error('A decision must contain at least 8 characters.');
  const decision = { id: randomUUID().slice(0, 8), text: content, createdAt: new Date().toISOString(), createdBy };
  await updateGroup(groupId, (group) => {
    group.decisions ||= [];
    group.decisions.push(decision);
    group.decisions = group.decisions.slice(-200);
    return group;
  });
  return decision;
}
export async function listGroupDecisions(groupId, limit = 20) {
  const group = await getGroup(groupId);
  return (group.decisions || []).slice(-Math.min(100, Math.max(1, Number(limit) || 20))).reverse();
}
export async function getGroupProtectionSignals(groupId, limit = 10) {
  const group = await getGroup(groupId);
  return (group.securitySignals || []).slice(-Math.min(50, Math.max(1, Number(limit) || 10))).reverse();
}
export async function reviewGroupProtectionSignal(groupId, signalId) {
  let reviewed = false;
  await updateGroup(groupId, (group) => {
    const signal = (group.securitySignals || []).find((item) => item.id === String(signalId));
    if (signal && !signal.reviewed) { signal.reviewed = true; signal.reviewedAt = new Date().toISOString(); reviewed = true; }
    return group;
  });
  return reviewed;
}

export async function getGroupSummary(groupId, periodDays = 7, { includeLeaderboard = false } = {}) {
  const [group, activity, events, decisions] = await Promise.all([
    getGroup(groupId), getGroupActivityOverview(groupId, periodDays),
    listGroupEvents(groupId), listGroupDecisions(groupId, 5)
  ]);
  const leaderboard = includeLeaderboard ? await getGroupLeaderboard(groupId, periodDays, 5) : [];
  const lines = [
    'Group summary — last ' + activity.periodDays + ' days',
    'Members: ' + activity.totalMembers + ' active in the group',
    'Participation: ' + activity.activeMembers + ' active contributors, ' + activity.messages + ' messages'
  ];
  if (leaderboard.length) lines.push('', 'Top contributors:', ...leaderboard.map((member, index) => (index + 1) + '. ' + member.displayName + ' — ' + member.messages + ' messages'));
  if (group.memoryFacts?.length) lines.push('', 'Admin-approved group notes:', ...group.memoryFacts.slice(-5).map((fact) => '• ' + fact.text));
  if (decisions.length) lines.push('', 'Recent recorded decisions:', ...decisions.slice(0, 5).map((item) => '• ' + item.text));
  if (events.length) lines.push('', 'Upcoming events:', ...events.slice(0, 5).map((event) => '• ' + event.title + ' — ' + formatKampalaDate(event.startsAt)));
  lines.push('', 'This summary uses saved group information and aggregate participation, not private-chat content or a stored transcript.');
  return lines.join('\n');
}

export async function createMonthlyGroupReport(groupId, month) {
  if (!/^\d{4}-(0[1-9]|1[0-2])$/.test(String(month))) throw new Error('Use report month YYYY-MM.');
  const group = await getGroup(groupId);
  const members = Object.values(group.members || {});
  const totals = members.map((member) => {
    const daily = Object.entries(member.dailyMessages || {}).filter(([day]) => day.startsWith(month + '-'));
    return {
      memberId: member.memberId, name: member.displayName || 'Unknown member',
      messages: daily.reduce((sum, [, count]) => sum + (Number(count) || 0), 0),
      activeDays: daily.filter(([, count]) => Number(count) > 0).length,
      joinedAt: member.joinedAt || null, leftAt: member.leftAt || null
    };
  });
  const top = totals.filter((item) => item.messages > 0).sort((a, b) => b.messages - a.messages).slice(0, 10);
  const dailyTotals = {};
  for (const member of members) for (const [day, count] of Object.entries(member.dailyMessages || {})) {
    if (day.startsWith(month + '-')) dailyTotals[day] = (dailyTotals[day] || 0) + (Number(count) || 0);
  }
  const report = {
    month, generatedAt: new Date().toISOString(),
    currentMembers: members.filter((member) => member.active !== false).length,
    joins: (group.membershipEvents || []).filter((event) => event.type === 'join' && monthKey(event.at) === month).length
      || totals.filter((member) => member.joinedAt && monthKey(member.joinedAt) === month).length,
    leaves: (group.membershipEvents || []).filter((event) => event.type === 'leave' && monthKey(event.at) === month).length,
    messages: totals.reduce((sum, item) => sum + item.messages, 0),
    activeMembers: totals.filter((item) => item.messages > 0).length,
    topContributors: top, dailyTotals,
    pollCount: (group.polls || []).filter((item) => item.createdAt && monthKey(item.createdAt) === month).length,
    decisions: (group.decisions || []).filter((item) => item.createdAt && monthKey(item.createdAt) === month).length,
    events: (group.events || []).filter((item) => item.startsAt && monthKey(item.startsAt) === month && !item.cancelledAt).length,
    protectionSignals: (group.securitySignals || []).filter((item) => item.at && monthKey(item.at) === month).length
  };
  await updateGroup(groupId, (current) => {
    current.monthlyReports ||= {};
    current.monthlyReports[month] = report;
    const months = Object.keys(current.monthlyReports).sort();
    for (const old of months.slice(0, -24)) delete current.monthlyReports[old];
    return current;
  });
  return report;
}
export async function getMonthlyGroupReport(groupId, month) {
  const group = await getGroup(groupId);
  return group.monthlyReports?.[month] || null;
}
export function getCompletedWeeklyReportWindow(now = new Date()) {
  const currentDay = dayKey(now);
  const localParts = new Intl.DateTimeFormat('en-GB', {
    timeZone: 'Africa/Kampala', weekday: 'short', hour: '2-digit', hourCycle: 'h23'
  }).formatToParts(new Date(now));
  const parts = Object.fromEntries(localParts.map((part) => [part.type, part.value]));
  const weekday = parts.weekday;
  const localHour = Number(parts.hour);
  const isSundayAfterReportTime = weekday === 'Sun' && localHour >= 20;
  const date = new Date(currentDay + 'T00:00:00.000Z');
  const day = date.getUTCDay();
  date.setUTCDate(date.getUTCDate() - ((day + 6) % 7));
  if (!isSundayAfterReportTime) date.setUTCDate(date.getUTCDate() - 7);
  const weekStart = date.toISOString().slice(0, 10);
  date.setUTCDate(date.getUTCDate() + 6);
  return { weekStart, weekEnd: date.toISOString().slice(0, 10), key: weekStart };
}

export async function createWeeklyGroupReport(groupId, weekStart) {
  if (!/^\d{4}-\d{2}-\d{2}$/.test(String(weekStart))) throw new Error('Use a Monday date YYYY-MM-DD.');
  const start = new Date(weekStart + 'T00:00:00.000Z');
  if (Number.isNaN(start.getTime()) || start.toISOString().slice(0, 10) !== weekStart || start.getUTCDay() !== 1) {
    throw new Error('The weekly report period must start on a valid Monday.');
  }
  const end = new Date(start);
  end.setUTCDate(end.getUTCDate() + 6);
  const weekEnd = end.toISOString().slice(0, 10);
  const group = await getGroup(groupId);
  const members = Object.values(group.members || {});
  const totals = members.map((member) => {
    const daily = Object.entries(member.dailyMessages || {}).filter(([day]) => day >= weekStart && day <= weekEnd);
    return {
      memberId: member.memberId, name: member.displayName || 'Unknown member',
      messages: daily.reduce((sum, [, count]) => sum + (Number(count) || 0), 0),
      activeDays: daily.filter(([, count]) => Number(count) > 0).length
    };
  });
  const topContributors = totals.filter((item) => item.messages > 0)
    .sort((a, b) => b.messages - a.messages || a.name.localeCompare(b.name)).slice(0, 10);
  const dailyTotals = {};
  for (const member of members) for (const [day, count] of Object.entries(member.dailyMessages || {})) {
    if (day >= weekStart && day <= weekEnd) dailyTotals[day] = (dailyTotals[day] || 0) + (Number(count) || 0);
  }
  const report = {
    weekStart, weekEnd, generatedAt: new Date().toISOString(),
    currentMembers: members.filter((member) => member.active !== false).length,
    joins: (group.membershipEvents || []).filter((event) => event.type === 'join' && dayKey(event.at) >= weekStart && dayKey(event.at) <= weekEnd).length,
    leaves: (group.membershipEvents || []).filter((event) => event.type === 'leave' && dayKey(event.at) >= weekStart && dayKey(event.at) <= weekEnd).length,
    messages: totals.reduce((sum, item) => sum + item.messages, 0),
    activeMembers: totals.filter((item) => item.messages > 0).length,
    topContributors, dailyTotals,
    pollCount: (group.polls || []).filter((item) => item.createdAt && dayKey(item.createdAt) >= weekStart && dayKey(item.createdAt) <= weekEnd).length,
    decisions: (group.decisions || []).filter((item) => item.createdAt && dayKey(item.createdAt) >= weekStart && dayKey(item.createdAt) <= weekEnd).length,
    events: (group.events || []).filter((item) => item.startsAt && dayKey(item.startsAt) >= weekStart && dayKey(item.startsAt) <= weekEnd && !item.cancelledAt).length,
    protectionSignals: (group.securitySignals || []).filter((item) => item.at && dayKey(item.at) >= weekStart && dayKey(item.at) <= weekEnd).length
  };
  await updateGroup(groupId, (current) => {
    current.weeklyReports ||= {};
    current.weeklyReports[weekStart] = report;
    const weeks = Object.keys(current.weeklyReports).sort();
    for (const old of weeks.slice(0, -52)) delete current.weeklyReports[old];
    return current;
  });
  return report;
}

export async function getWeeklyGroupReport(groupId, weekStart) {
  const group = await getGroup(groupId);
  return group.weeklyReports?.[weekStart] || null;
}

export function formatWeeklyGroupReport(report) {
  if (!report) return 'No weekly group report is available.';
  const top = report.topContributors?.length
    ? report.topContributors.map((item, index) => (index + 1) + '. ' + item.name + ' — ' + item.messages + ' messages (' + item.activeDays + ' active days)').join('\n')
    : 'No participation was recorded.';
  const busiest = Object.entries(report.dailyTotals || {}).sort((a, b) => b[1] - a[1]).slice(0, 3);
  return [
    '📊 WEEKLY GROUP REPORT',
    'Period: ' + report.weekStart + ' to ' + report.weekEnd + ' (Kampala time)',
    'Members: ' + report.currentMembers + ' currently; ' + report.joins + ' joined; ' + report.leaves + ' left',
    'Activity: ' + report.messages + ' messages from ' + report.activeMembers + ' active contributors',
    '', '🏆 Top contributors:', top,
    busiest.length ? '' : null,
    busiest.length ? 'Busiest days: ' + busiest.map(([day, count]) => day + ' (' + count + ')').join(', ') : null,
    '',
    'Polls: ' + report.pollCount + ' | Decisions: ' + report.decisions + ' | Events: ' + report.events,
    'Protection signals for admin review: ' + report.protectionSignals,
    '',
    'Based on recorded group activity. No private-chat content is included.'
  ].filter((line) => line !== null).join('\n');
}

export async function ensurePreviousMonthReports(now = new Date()) {
  const current = monthKey(now);
  const [year, month] = current.split('-').map(Number);
  const previous = new Date(Date.UTC(year, month - 2, 1));
  const previousMonth = previous.getUTCFullYear() + '-' + String(previous.getUTCMonth() + 1).padStart(2, '0');
  let generated = 0;
  for (const groupId of await listGroupIds()) {
    if (!(await getMonthlyGroupReport(groupId, previousMonth))) {
      await createMonthlyGroupReport(groupId, previousMonth);
      generated += 1;
    }
  }
  return generated;
}
const acceptedWeeklyReportKeys = new Set();

export async function processGroupIntelligenceSchedules(sock, now = new Date()) {
  const reports = await ensurePreviousMonthReports(now);
  const weeklyWindow = getCompletedWeeklyReportWindow(now);
  let weeklyReports = 0;
  let reminders = 0;

  // The JSON store can retain groups after the bot has left them. Never send
  // scheduled messages to every historical group ID: verify live membership
  // once per scheduler pass and fail closed if WhatsApp cannot provide it.
  let participatingGroupIds;
  try {
    if (typeof sock.groupFetchAllParticipating !== 'function') {
      throw new Error('Baileys groupFetchAllParticipating is unavailable');
    }
    const participating = await sock.groupFetchAllParticipating();
    participatingGroupIds = new Set(
      Array.isArray(participating) ? participating.map((group) => group.id).filter(Boolean) : Object.keys(participating || {})
    );
  } catch (error) {
    console.warn('Spi_tech group scheduler skipped: could not verify current WhatsApp group membership:', error.message);
    return { reports, weeklyReports, reminders, membershipVerified: false };
  }

  for (const groupId of await listGroupIds()) {
    if (!(await isGroupEnabled(groupId))) continue;
    if (!participatingGroupIds.has(groupId)) {
      console.info('Spi_tech scheduled group message skipped: bot is no longer a participant in ' + groupId + '.');
      continue;
    }

    let group = await getGroup(groupId);
    let weeklyReport = group.weeklyReports?.[weeklyWindow.key] || null;
    if (!weeklyReport) weeklyReport = await createWeeklyGroupReport(groupId, weeklyWindow.weekStart);
    const deliveryKey = groupId + ':' + weeklyWindow.key;

    if (!weeklyReport.sentAt && !acceptedWeeklyReportKeys.has(deliveryKey) &&
        !(weeklyReport.retryAfter && new Date(weeklyReport.retryAfter).getTime() > now.getTime())) {
      let claimed = false;
      await updateGroup(groupId, (current) => {
        current.weeklyReports ||= {};
        const target = current.weeklyReports[weeklyWindow.key];
        if (!target || target.sentAt || (target.claimedAt && now.getTime() - new Date(target.claimedAt).getTime() < 5 * 60 * 1000) ||
            (target.retryAfter && new Date(target.retryAfter).getTime() > now.getTime())) return current;
        target.claimedAt = now.toISOString();
        claimed = true;
        return current;
      });

      if (claimed) {
        let accepted = false;
        try {
          await sock.sendMessage(groupId, { text: formatWeeklyGroupReport(weeklyReport) });
          accepted = true;
          acceptedWeeklyReportKeys.add(deliveryKey);
          weeklyReports += 1;
        } catch (error) {
          const failureCount = Math.min(10, (Number(weeklyReport.failureCount) || 0) + 1);
          const retryDelayMs = Math.min(24 * 60 * 60 * 1000, 5 * 60 * 1000 * (2 ** (failureCount - 1)));
          try {
            await updateGroup(groupId, (current) => {
              const target = current.weeklyReports?.[weeklyWindow.key];
              if (target) {
                target.failureCount = failureCount;
                target.lastError = String(error?.message || error).slice(0, 300);
                target.retryAfter = new Date(now.getTime() + retryDelayMs).toISOString();
                delete target.claimedAt;
              }
              return current;
            });
          } catch (storeError) {
            console.error('Spi_tech weekly report failure state could not be saved for ' + groupId + ':', storeError.message);
          }
          console.warn('Spi_tech weekly group report send rejected for ' + groupId + ' (attempt ' + failureCount + ', retry after ' + new Date(now.getTime() + retryDelayMs).toISOString() + '):', error.message);
        }

        if (accepted) {
          // Sending and recording are deliberately separate. A database
          // failure after WhatsApp accepted the message must never be reported
          // as a WhatsApp send failure or immediately trigger another send.
          try {
            await updateGroup(groupId, (current) => {
              const target = current.weeklyReports?.[weeklyWindow.key];
              if (target) {
                target.sentAt = now.toISOString();
                target.deliveryStatus = 'accepted_by_whatsapp';
                delete target.claimedAt;
                delete target.retryAfter;
                delete target.lastError;
                target.failureCount = 0;
              }
              return current;
            });
          } catch (error) {
            console.error('Spi_tech weekly report was accepted by WhatsApp for ' + groupId + ' but delivery status could not be saved:', error.message);
          }
        }
      }
    }

    group = await getGroup(groupId);
    if (group.conversationSleeping !== false) continue;
    const due = (group.events || []).filter((event) =>
      !event.cancelledAt && !event.reminderSentAt && event.reminderAt &&
      new Date(event.reminderAt).getTime() <= now.getTime() &&
      new Date(event.startsAt).getTime() > now.getTime()
    );
    for (const event of due) {
      let claimed = false;
      await updateGroup(groupId, (current) => {
        const target = (current.events || []).find((item) => item.id === event.id);
        if (!target || target.reminderSentAt || (target.reminderClaimedAt && now.getTime() - new Date(target.reminderClaimedAt).getTime() < 300000)) return current;
        target.reminderClaimedAt = now.toISOString();
        claimed = true;
        return current;
      });
      if (!claimed) continue;
      try {
        const guardedSock = withGroupConversationSilence(sock, groupId, async () =>
          (await getGroup(groupId)).conversationSleeping !== false
        );
        const sent = await guardedSock.sendMessage(groupId, {
          text: ('Group event reminder: ' + event.title + '\nWhen: ' + formatKampalaDate(event.startsAt) + '\n' + (event.details || '')).trim()
        });
        if (sent?.key?.id === 'sleep-suppressed') {
          await updateGroup(groupId, (current) => {
            const target = (current.events || []).find((item) => item.id === event.id);
            if (target) delete target.reminderClaimedAt;
            return current;
          });
          continue;
        }
        await updateGroup(groupId, (current) => {
          const target = (current.events || []).find((item) => item.id === event.id);
          if (target) { target.reminderSentAt = now.toISOString(); delete target.reminderClaimedAt; }
          return current;
        });
        reminders += 1;
      } catch (error) {
        await updateGroup(groupId, (current) => {
          const target = (current.events || []).find((item) => item.id === event.id);
          if (target) delete target.reminderClaimedAt;
          return current;
        });
        console.warn('Spi_tech group event reminder failed:', error.message);
      }
    }
  }
  return { reports, weeklyReports, reminders, membershipVerified: true };
}

export function formatMonthlyGroupReport(report) {
  if (!report) return 'No monthly report is available for that month yet.';
  const top = report.topContributors.length
    ? report.topContributors.map((item, index) => (index + 1) + '. ' + item.name + ' — ' + item.messages + ' messages (' + item.activeDays + ' active days)').join('\n')
    : 'No participation was recorded.';
  const busiest = Object.entries(report.dailyTotals || {}).sort((a, b) => b[1] - a[1]).slice(0, 3);
  return [
    'Monthly group report — ' + report.month,
    'Current members: ' + report.currentMembers + '; joined: ' + report.joins + '; left: ' + report.leaves,
    'Messages: ' + report.messages + '; active contributors: ' + report.activeMembers,
    'Polls created: ' + report.pollCount + '; decisions recorded: ' + report.decisions + '; events held: ' + report.events,
    'Protection signals for admin review: ' + report.protectionSignals,
    '', 'Top contributors:', top, '',
    busiest.length ? 'Busiest days: ' + busiest.map(([day, count]) => day + ' (' + count + ')').join(', ') : 'No daily totals available.',
    '', 'Participation counts messages only. Private-chat content is never included.'
  ].join('\n');
}
