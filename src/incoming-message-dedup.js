const DEFAULT_TTL_MS = 5 * 60 * 1000;
const DEFAULT_MAX_ENTRIES = 10000;

export function createIncomingMessageDeduplicator({ ttlMs = DEFAULT_TTL_MS, maxEntries = DEFAULT_MAX_ENTRIES, now = () => Date.now() } = {}) {
  if (!Number.isFinite(ttlMs) || ttlMs <= 0) throw new RangeError('ttlMs must be positive.');
  if (!Number.isInteger(maxEntries) || maxEntries < 1) throw new RangeError('maxEntries must be a positive integer.');
  const seen = new Map();

  function prune(timestamp = now()) {
    for (const [key, expiresAt] of seen) {
      if (expiresAt <= timestamp) seen.delete(key);
    }
  }

  return {
    isDuplicate(message) {
      const key = message?.key;
      if (key?.fromMe || typeof key?.id !== 'string' || !key.id || typeof key?.remoteJid !== 'string' || !key.remoteJid) return false;
      const timestamp = now();
      prune(timestamp);
      const identity = key.remoteJid + ':' + key.id;
      if (seen.has(identity)) return true;
      seen.set(identity, timestamp + ttlMs);
      while (seen.size > maxEntries) seen.delete(seen.keys().next().value);
      return false;
    },
    prune,
    get size() { return seen.size; }
  };
}

export const incomingMessageDeduplicator = createIncomingMessageDeduplicator();
