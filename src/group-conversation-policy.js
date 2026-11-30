const SLEEP_PATTERNS = [
  /\\bgo\\s+to\\s+sleep\\b/i,
  /\\bgo\\s+sleep\\b/i,
  /\\b(?:you|spi[_ ]?tech)\\s+(?:can|should|need to)\\s+sleep\\b/i,
  /\\bsleep\\s+(?:now|for now)\\b/i,
  /\\b(?:be quiet|stay quiet|stop talking)\\b/i
];

const WAKE_PATTERNS = [
  /\\bwake\\s+(?:up|up now)\\b/i,
  /\\bcome\\s+back\\b/i,
  /\\bstart\\s+talking\\b/i,
  /\\btalk\\s+to\\s+(?:us|the group|everyone)\\b/i,
  /\\bjoin\\s+(?:us|the conversation|the chat)\\b/i,
  /\\bwe\\s+(?:want|need)\\s+you\\s+to\\s+talk\\b/i,
  /\\byou\\s+can\\s+(?:talk|speak)\\s+now\\b/i
];

export function classifyGroupConversationControl(text) {
  const value = String(text || '').trim();
  if (!value) return null;
  if (/^!(?:sleep|goodnight)(?:\\s|$)/i.test(value) || SLEEP_PATTERNS.some((pattern) => pattern.test(value))) {
    return 'sleep';
  }
  if (/^!wake(?:\\s|$)/i.test(value) || WAKE_PATTERNS.some((pattern) => pattern.test(value))) {
    return 'wake';
  }
  return null;
}
