const SLEEP_PATTERNS = [
  /\bgo\s+to\s+sleep\b/i,
  /\bgo\s+sleep\b/i,
  /\b(?:you|spi[_ ]?tech)\s+(?:can|should|need to)\s+sleep\b/i,
  /\bsleep\s+(?:now|for now)\b/i,
  /\b(?:be quiet|stay quiet|stop talking)\b/i,
  /^sleep[.! ]*$/i,
  /^goodnight[.! ]*$/i,
  /^!sleep(?:\s|$)/i
];

const WAKE_PATTERNS = [
  /\bwake\s+(?:up|up now)\b/i,
  /\bcome\s+back\b/i,
  /\bstart\s+talking\b/i,
  /\btalk\s+to\s+(?:us|the group|everyone)\b/i,
  /\bjoin\s+(?:us|the conversation|the chat)\b/i,
  /\bwe\s+(?:want|need)\s+you\s+to\s+talk\b/i,
  /\byou\s+can\s+(?:talk|speak)\s+now\b/i,
  /^wake(?:\s+up)?[.! ]*$/i,
  /^!wake(?:\s|$)/i
];

export function classifyGroupConversationControl(text) {
  const value = String(text || '').trim();
  if (!value) return null;
  if (SLEEP_PATTERNS.some((pattern) => pattern.test(value))) return 'sleep';
  if (WAKE_PATTERNS.some((pattern) => pattern.test(value))) return 'wake';
  return null;
}

/**
 * The sleep privilege belongs to the highest-ranked active non-admin.
 * Admins (including the group owner/superadmin) are skipped deliberately;
 * wake remains unrestricted and is handled separately.
 */
export function selectGroupSleepController(ranking = [], at = Date.now()) {
  if (!Array.isArray(ranking)) return null;
  const eligible = ranking.filter((member) =>
    member?.active !== false &&
    !['admin', 'superadmin'].includes(String(member?.role || 'member').toLowerCase())
  );
  if (!eligible.length) return null;
  if (eligible.length === 1) return eligible[0];

  // Rotate deterministically at each UTC hour boundary. This needs no timer,
  // survives restarts, and always advances when another eligible member exists.
  const timestamp = at instanceof Date ? at.getTime() : Number(at);
  const hourSlot = Math.floor((Number.isFinite(timestamp) ? timestamp : Date.now()) / 3600000);
  return eligible[((hourSlot % eligible.length) + eligible.length) % eligible.length];
}


// A sleeping group still runs its management and learning pipeline, but every
// outgoing group message from that pipeline is suppressed. The participant
// welcome queue uses the real socket separately and remains an intentional
// background-management exception.
export function withGroupConversationSilence(sock, groupId, sleeping) {
  if (!sleeping || !sock || typeof sock.sendMessage !== 'function') return sock;
  return new Proxy(sock, {
    get(target, property) {
      if (property === 'sendMessage') {
        return async (recipient, content, ...args) => {
          let groupIsSleeping = sleeping;
          if (typeof sleeping === 'function') {
            try { groupIsSleeping = await sleeping(); }
            catch { groupIsSleeping = true; }
          }
          if (recipient === groupId && groupIsSleeping) {
            return {
              key: { remoteJid: recipient, fromMe: true, id: 'sleep-suppressed' },
              message: content
            };
          }
          return target.sendMessage(recipient, content, ...args);
        };
      }
      const value = Reflect.get(target, property, target);
      return typeof value === 'function' ? value.bind(target) : value;
    }
  });
}


function normalizeOwnerDigits(value) {
  let digits = String(value || '').replace(/:\\d+(?=@)/, '').replace(/\\D/g, '');
  if (digits.startsWith('2560')) digits = '256' + digits.slice(4);
  else if (digits.startsWith('0') && digits.length === 10) digits = '256' + digits.slice(1);
  return digits;
}

/** Verify owner identity across PN/LID aliases without relying on group role. */
export function isConfiguredGroupOwner(aliases = [], configuredNumber = '') {
  const expected = normalizeOwnerDigits(configuredNumber);
  return Boolean(expected && aliases.some((alias) => normalizeOwnerDigits(alias) === expected));
}
