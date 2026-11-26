const DEFAULT_TTL_MS = 24 * 60 * 60 * 1000;
const DEFAULT_MAX_ENTRIES = 1000;

/**
 * Small in-memory retry store for messages sent by this Spi_tech process.
 * Baileys calls getMessage when a recipient requests a resend after a
 * decryption/delivery problem. Keep only the message proto, with a strict TTL
 * and size cap; nothing is written to persistent storage.
 */
export function createOutgoingMessageCache({
  ttlMs = DEFAULT_TTL_MS,
  maxEntries = DEFAULT_MAX_ENTRIES,
  now = () => Date.now()
} = {}) {
  if (!Number.isFinite(ttlMs) || ttlMs <= 0) throw new RangeError('ttlMs must be positive.');
  if (!Number.isInteger(maxEntries) || maxEntries < 1) throw new RangeError('maxEntries must be a positive integer.');

  const messages = new Map();

  const prune = (timestamp = now()) => {
    for (const [id, entry] of messages) {
      if (entry.expiresAt <= timestamp) messages.delete(id);
    }
  };

  return {
    remember(wamessage) {
      const key = wamessage?.key;
      if (key?.fromMe !== true || typeof key.id !== 'string' || !key.id || !wamessage.message) return false;

      const timestamp = now();
      prune(timestamp);
      messages.delete(key.id);
      messages.set(key.id, {
        message: wamessage.message,
        expiresAt: timestamp + ttlMs
      });

      while (messages.size > maxEntries) {
        messages.delete(messages.keys().next().value);
      }
      return true;
    },

    get(key) {
      const id = key?.id;
      if (typeof id !== 'string' || !id) return undefined;
      const entry = messages.get(id);
      if (!entry) return undefined;
      if (entry.expiresAt <= now()) {
        messages.delete(id);
        return undefined;
      }

      // Refresh LRU order without extending the original expiry.
      messages.delete(id);
      messages.set(id, entry);
      return entry.message;
    },

    prune,
    get size() {
      return messages.size;
    }
  };
}
