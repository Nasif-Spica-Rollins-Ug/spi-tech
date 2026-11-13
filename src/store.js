import fs from 'node:fs/promises';
import path from 'node:path';

const DATA_DIR = './data';
const STORE_FILE = path.join(DATA_DIR, 'group-memory.json');

async function readStore() {
  await fs.mkdir(DATA_DIR, { recursive: true });
  try {
    return JSON.parse(await fs.readFile(STORE_FILE, 'utf8'));
  } catch {
    return { groups: {}, users: {}, wordCounts: {} };
  }
}

async function writeStore(data) {
  await fs.mkdir(DATA_DIR, { recursive: true });
  await fs.writeFile(STORE_FILE, JSON.stringify(data, null, 2));
}

export async function getGroup(groupId) {
  const db = await readStore();
  return db.groups[groupId] || {
    warnings: {},
    recentHashes: [],
    messageCount: 0,
    learnedWords: {},
    profile: { tone: "adaptive", notes: [] },
    settings: { linksAllowed: false }
  };
}

export async function updateGroup(groupId, updater) {
  const db = await readStore();
  const current = db.groups[groupId] || {
    warnings: {},
    recentHashes: [],
    messageCount: 0,
    learnedWords: {},
    profile: { tone: "adaptive", notes: [] },
    settings: { linksAllowed: false }
  };
  db.groups[groupId] = updater(current);
  await writeStore(db);
  return db.groups[groupId];
}

export async function addWarning(groupId, userId, reason) {
  let count = 0;
  await updateGroup(groupId, (group) => {
    group.warnings ||= {};
    group.warnings[userId] ||= [];
    group.warnings[userId].push({ reason, at: new Date().toISOString() });
    count = group.warnings[userId].length;
    return group;
  });
  return count;
}

export async function getWarnings(groupId, userId) {
  const group = await getGroup(groupId);
  return group.warnings?.[userId]?.length || 0;
}

// Learns only aggregate word frequencies. It does not save raw message text.
export async function learnWords(groupId, text) {
  const words = String(text || '').toLowerCase().match(/[a-z]{4,}/g) || [];
  const ignored = new Set(['that','this','with','have','your','from','what','when','where','will','just','they','them','then','there','here','about','would','could','should']);
  await updateGroup(groupId, (group) => {
    group.learnedWords ||= {};
    for (const word of words) {
      if (ignored.has(word)) continue;
      group.learnedWords[word] = Math.min(100, (group.learnedWords[word] || 0) + 1);
    }
    return group;
  });
}

export async function getGroupStyle(groupId) {
  const group = await getGroup(groupId);
  return Object.entries(group.learnedWords || {})
    .sort((a, b) => b[1] - a[1])
    .slice(0, 12)
    .map(([word]) => word);
}


export async function getGroupProfile(groupId) {
  const group = await getGroup(groupId);
  return group.profile || { tone: 'adaptive', notes: [] };
}

export async function setGroupTone(groupId, tone) {
  return updateGroup(groupId, (group) => {
    group.profile ||= { tone: 'adaptive', notes: [] };
    group.profile.tone = tone;
    return group;
  });
}

export async function clearLearnedStyle(groupId) {
  return updateGroup(groupId, (group) => {
    group.learnedWords = {};
    return group;
  });
}
