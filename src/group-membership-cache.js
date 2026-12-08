export function createGroupMembershipCache({
  ttlMs = 10 * 60 * 1000,
  staleMs = 30 * 60 * 1000,
  baseBackoffMs = 60 * 1000,
  maxBackoffMs = 30 * 60 * 1000,
  warn = (...args) => console.warn(...args)
} = {}) {
  let cachedIds = null;
  let fetchedAt = 0;
  let retryAt = 0;
  let failures = 0;
  let lastWarningAt = 0;

  return {
    async get(sock, now = Date.now()) {
      if (cachedIds && now - fetchedAt < ttlMs) return new Set(cachedIds);
      if (now < retryAt) return cachedIds && now - fetchedAt < staleMs ? new Set(cachedIds) : null;
      try {
        if (typeof sock?.groupFetchAllParticipating !== 'function') throw new Error('Baileys groupFetchAllParticipating is unavailable');
        const participating = await sock.groupFetchAllParticipating();
        const ids = Array.isArray(participating) ? participating.map((group) => group?.id).filter(Boolean) : Object.keys(participating || {});
        cachedIds = new Set(ids);
        fetchedAt = now;
        retryAt = 0;
        failures = 0;
        return new Set(cachedIds);
      } catch (error) {
        failures += 1;
        retryAt = now + Math.min(maxBackoffMs, baseBackoffMs * (2 ** Math.min(12, failures - 1)));
        if (now - lastWarningAt >= 5 * 60 * 1000) {
          lastWarningAt = now;
          warn('Spi_tech group scheduler membership lookup failed; retry backoff is active:', error.message);
        }
        return cachedIds && now - fetchedAt < staleMs ? new Set(cachedIds) : null;
      }
    },
    reset() {
      cachedIds = null;
      fetchedAt = 0;
      retryAt = 0;
      failures = 0;
      lastWarningAt = 0;
    }
  };
}
