const ACTIONS = new Set(['warn', 'warnings', 'kick', 'ban', 'unban']);
const DIGITS = new Map([
  ['zero', '0'], ['oh', '0'], ['o', '0'], ['one', '1'], ['two', '2'],
  ['three', '3'], ['four', '4'], ['five', '5'], ['six', '6'],
  ['seven', '7'], ['eight', '8'], ['nine', '9']
]);

function readPhoneAndReason(value) {
  const tokens = String(value || '').trim().split(/\s+/).filter(Boolean);
  let index = 0;
  let number = '';
  if (/^(plus|\+)$/i.test(tokens[index] || '')) index += 1;

  while (index < tokens.length) {
    const token = tokens[index].replace(/^[,;]+|[,;]+$/g, '');
    if (/^\+?\d[\d().-]*$/.test(token)) {
      number += token.replace(/\D/g, '');
      index += 1;
      continue;
    }
    const spoken = DIGITS.get(token.toLowerCase());
    if (spoken !== undefined) {
      number += spoken;
      index += 1;
      continue;
    }
    break;
  }

  if (number.startsWith('2560')) number = '256' + number.slice(4);
  if (number.length < 7 || number.length > 15) {
    return { number: null, reason: '' };
  }

  const remainder = tokens.slice(index).join(' ').trim();
  if (remainder && !/^(?:for|because|reason)\\b/i.test(remainder)) {
    return { number: null, reason: '' };
  }
  const reason = remainder.replace(/^(?:for|because|reason)\\s+/i, '');
  return { number, reason };
}

/** Parse only an explicit owner moderation instruction ending in "in voice". */
export function parseVoiceModerationCommand(transcript) {
  const value = String(transcript || '').trim();
  if (!/\bin voice[.!?]*$/i.test(value)) return null;

  const core = value.replace(/\s+in voice[.!?]*$/i, '').trim()
    .replace(/^[,;]+|[,;]+$/g, '');

  let match = core.match(/^(?:please\s+)?group\s+(.+?)\s+(warn|warnings|kick|ban|unban)\s+(.+)$/i);
  let groupName;
  let action;
  let phoneAndReason;

  if (match) {
    groupName = match[1].replace(/[,;:]+$/g, '').trim();
    action = match[2].toLowerCase();
    phoneAndReason = readPhoneAndReason(match[3]);
  } else {
    match = core.match(/^(warn|warnings|kick|ban|unban)\s+(.+?)\s+in\s+(?:the\s+)?group\s+(.+?)(?:\s+(?:for|because|reason)\s+(.+))?$/i);
    if (!match) return null;
    action = match[1].toLowerCase();
    const parsed = readPhoneAndReason(match[2]);
    groupName = match[3].trim();
    phoneAndReason = {
      number: parsed.number,
      reason: [parsed.reason, match[4] || ''].filter(Boolean).join(' ').trim()
    };
  }

  if (!ACTIONS.has(action) || !groupName) {
    return { matched: true, error: 'I could not identify the group or moderation action. Please repeat the command with the exact group name.' };
  }
  if (!phoneAndReason.number) {
    return { matched: true, error: 'I could not safely hear the full phone number. Please repeat the number digit by digit.' };
  }

  return {
    matched: true,
    groupName,
    action,
    number: phoneAndReason.number,
    reason: phoneAndReason.reason
  };
}
