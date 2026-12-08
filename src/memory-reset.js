const DEFAULT_TTL_MS = 2 * 60 * 1000;

function normalize(value) {
  return String(value || '').trim().toLowerCase().replace(/:\d+(?=@)/, '');
}

export function createMemoryResetConfirmations({ ttlMs = DEFAULT_TTL_MS, now = () => Date.now() } = {}) {
  if (!Number.isFinite(ttlMs) || ttlMs <= 0) throw new RangeError('ttlMs must be positive.');
  const pending = new Map();
  const keyFor = (chatId, sender) => normalize(chatId) + '|' + normalize(sender);

  function prune(timestamp = now()) {
    for (const [key, entry] of pending) {
      if (entry.expiresAt <= timestamp) pending.delete(key);
    }
  }

  return {
    request(chatId, sender) {
      if (!chatId || !sender) return false;
      const timestamp = now();
      prune(timestamp);
      pending.set(keyFor(chatId, sender), { expiresAt: timestamp + ttlMs });
      return true;
    },
    hasPending(chatId, sender) {
      const key = keyFor(chatId, sender);
      const entry = pending.get(key);
      if (!entry) return false;
      if (entry.expiresAt <= now()) {
        pending.delete(key);
        return false;
      }
      return true;
    },
    confirm(chatId, sender) {
      const key = keyFor(chatId, sender);
      const entry = pending.get(key);
      if (!entry || entry.expiresAt <= now()) {
        pending.delete(key);
        return false;
      }
      pending.delete(key);
      return true;
    },
    cancel(chatId, sender) {
      return pending.delete(keyFor(chatId, sender));
    },
    prune
  };
}

export const memoryResetConfirmations = createMemoryResetConfirmations();
