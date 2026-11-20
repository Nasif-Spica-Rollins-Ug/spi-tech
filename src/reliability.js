export function reconnectDelay(attempt, {
  baseMs = 5000,
  maxMs = 5 * 60 * 1000,
  jitterRatio = 0.2,
  random = Math.random
} = {}) {
  const safeAttempt = Math.max(0, Math.floor(Number(attempt) || 0));
  const base = Math.max(1, Number(baseMs) || 5000);
  const maximum = Math.max(base, Number(maxMs) || base);
  const jitter = Math.min(0.9, Math.max(0, Number(jitterRatio) || 0));
  const exponential = Math.min(maximum, base * (2 ** Math.min(safeAttempt, 20)));
  const offset = exponential * jitter * ((Math.min(1, Math.max(0, Number(random()) || 0)) * 2) - 1);
  return Math.max(1, Math.min(maximum, Math.round(exponential + offset)));
}
