export function isIdleConversationEligible({
  lastActivityAt,
  lastProactiveAt = 0,
  now = Date.now(),
  idleMs = 5 * 60 * 1000,
  cooldownMs = 60 * 60 * 1000
}) {
  const activity = Number(lastActivityAt);
  const proactive = Number(lastProactiveAt) || 0;
  const current = Number(now);
  if (!Number.isFinite(activity) || !Number.isFinite(current)) return false;
  const idleLongEnough = current - activity >= Math.max(0, Number(idleMs) || 0);
  const cooldownPassed = !proactive || current - proactive >= Math.max(0, Number(cooldownMs) || 0);
  return idleLongEnough && cooldownPassed;
}
