export const DEFAULT_IDLE_CONVERSATION_MS = 2 * 60 * 1000;
export const DEFAULT_IDLE_COOLDOWN_MS = 60 * 60 * 1000;

export function isIdleConversationEligible({
  lastActivityAt,
  lastProactiveAt = 0,
  now = Date.now(),
  idleMs = DEFAULT_IDLE_CONVERSATION_MS,
  cooldownMs = DEFAULT_IDLE_COOLDOWN_MS
}) {
  const activity = Number(lastActivityAt);
  const proactive = Number(lastProactiveAt) || 0;
  const current = Number(now);
  if (!Number.isFinite(activity) || !Number.isFinite(current)) return false;
  const idleLongEnough = current - activity >= Math.max(0, Number(idleMs) || 0);
  const cooldownPassed = !proactive || current - proactive >= Math.max(0, Number(cooldownMs) || 0);
  return idleLongEnough && cooldownPassed;
}

/**
 * Decide whether a group message needs conversational processing.
 * Ordinary statements remain context-only unless they belong to an active
 * one-to-one thread; questions are eligible even without a bot mention.
 */
export function shouldProcessGroupMessage({
  explicitlyAddressed = false,
  isCommand = false,
  isReplyToBot = false,
  inDirectConversation = false,
  questionDetected = false,
  voiceRequested = false
} = {}) {
  return Boolean(
    explicitlyAddressed ||
    isCommand ||
    isReplyToBot ||
    inDirectConversation ||
    questionDetected ||
    voiceRequested
  );
}
