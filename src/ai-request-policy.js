const RETRYABLE_PROVIDER_STATUSES = new Set([408, 409, 425, 429, 500, 502, 503, 504]);

export function isRetryableProviderStatus(status) {
  return RETRYABLE_PROVIDER_STATUSES.has(Number(status));
}

function parseDuration(value) {
  const match = String(value || '').trim().match(/^(\d+(?:\.\d+)?)\s*(ms|s|sec|secs|second|seconds)?$/i);
  if (!match) return null;
  const amount = Number(match[1]);
  return (match[2] || 's').toLowerCase() === 'ms' ? amount : amount * 1000;
}

export function getRetryAfterMs(headers, body = '') {
  const retryAfter = headers?.get?.('retry-after');
  if (retryAfter) {
    const duration = parseDuration(retryAfter);
    if (duration !== null) return Math.min(60000, Math.max(0, duration));
    const date = Date.parse(retryAfter);
    if (Number.isFinite(date)) return Math.min(60000, Math.max(0, date - Date.now()));
  }

  const tokenReset = headers?.get?.('x-ratelimit-reset-tokens')
    || headers?.get?.('x-ratelimit-reset');
  const resetDuration = parseDuration(tokenReset);
  if (resetDuration !== null) return Math.min(60000, Math.max(0, resetDuration));

  const message = String(body || '');
  const retryMatch = message.match(/(?:try again|retry)\s+(?:in|after)\s+(\d+(?:\.\d+)?)\s*(ms|s|sec|seconds?)\b/i);
  if (retryMatch) {
    const duration = parseDuration(`${retryMatch[1]} ${retryMatch[2]}`);
    if (duration !== null) return Math.min(60000, Math.max(0, duration));
  }
  return null;
}

export function getRetryDelayMs(attempt, { retryAfterMs = null, baseDelayMs = 1000, maxDelayMs = 15000 } = {}) {
  const safeAttempt = Math.max(1, Math.floor(Number(attempt) || 1));
  const exponential = Math.min(maxDelayMs, baseDelayMs * (2 ** (safeAttempt - 1)));
  if (!Number.isFinite(retryAfterMs)) return exponential;
  return Math.min(60000, Math.max(exponential, Math.max(0, retryAfterMs)));
}

// Rate-limit responses should hand off to another provider immediately; retrying
// the identical request only consumes more of the same exhausted token budget.
export function shouldRetrySameProvider(status) {
  return isRetryableProviderStatus(status) && Number(status) !== 429;
}
