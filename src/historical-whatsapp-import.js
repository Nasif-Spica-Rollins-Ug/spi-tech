import { createHash } from 'node:crypto';
import { queueCloudMemoryMessage } from './cloud-memory.js';

const MAX_EXPORT_BYTES = 10 * 1024 * 1024;
const MAX_MESSAGES = 25000;
const MAX_MESSAGE_LENGTH = 20000;

function zonedLocalToUtc(year, month, day, hour, minute, second, timeZone) {
  const guess = Date.UTC(year, month - 1, day, hour, minute, second);
  const parts = new Intl.DateTimeFormat('en-CA', {
    timeZone, year: 'numeric', month: '2-digit', day: '2-digit',
    hour: '2-digit', minute: '2-digit', second: '2-digit', hourCycle: 'h23'
  }).formatToParts(new Date(guess));
  const values = Object.fromEntries(parts.map((part) => [part.type, part.value]));
  const represented = Date.UTC(Number(values.year), Number(values.month) - 1,
    Number(values.day), Number(values.hour), Number(values.minute), Number(values.second));
  return new Date(guess - (represented - guess)).toISOString();
}

function parseDateTime(dateText, timeText, timeZone, dateOrder) {
  let year, month, day;
  const iso = dateText.match(/^(\d{4})[-/.](\d{1,2})[-/.](\d{1,2})$/);
  if (iso) {
    [, year, month, day] = iso.map(Number);
  } else {
    const parts = dateText.match(/^(\d{1,2})[-/.](\d{1,2})[-/.](\d{2,4})$/);
    if (!parts) return null;
    const first = Number(parts[1]), second = Number(parts[2]);
    const yr = Number(parts[3]);
    year = yr < 100 ? (yr >= 70 ? 1900 + yr : 2000 + yr) : yr;
    if (first > 12) { day = first; month = second; }
    else if (second > 12) { month = first; day = second; }
    else if (dateOrder === 'MDY') { month = first; day = second; }
    else { day = first; month = second; }
  }
  let time = String(timeText || '00:00').trim();
  const parsedTime = time.match(/^(\d{1,2}):(\d{2})(?::(\d{2}))?\s*(AM|PM)?$/i);
  if (!parsedTime) return null;
  let hour = Number(parsedTime[1]);
  const minute = Number(parsedTime[2]);
  const second = Number(parsedTime[3] || 0);
  const meridiem = (parsedTime[4] || '').toUpperCase();
  if (meridiem) {
    if (hour < 1 || hour > 12) return null;
    hour = (hour % 12) + (meridiem === 'PM' ? 12 : 0);
  }
  if (month < 1 || month > 12 || day < 1 || day > 31 || hour > 23 || minute > 59 || second > 59) return null;
  const check = new Date(Date.UTC(year, month - 1, day));
  if (check.getUTCFullYear() !== year || check.getUTCMonth() !== month - 1 || check.getUTCDate() !== day) return null;
  try { return zonedLocalToUtc(year, month, day, hour, minute, second, timeZone); }
  catch { return null; }
}

function parseHeader(line, options) {
  const value = line.startsWith('[') ? line.replace(/^\[([^\]]+)\]\s*/, '$1 - ') : line;
  const match = value.match(/^(\d{1,4}[-/.]\d{1,2}[-/.]\d{1,4}),?\s+(\d{1,2}:\d{2}(?::\d{2})?\s*(?:AM|PM)?)\s+-\s+(.*)$/i);
  if (!match) return null;
  const timestamp = parseDateTime(match[1], match[2], options.timeZone, options.dateOrder);
  if (!timestamp) return null;
  const body = match[3];
  const separator = body.indexOf(': ');
  if (separator < 0) return { timestamp, sender: 'System', text: body };
  return { timestamp, sender: body.slice(0, separator).trim() || 'Unknown', text: body.slice(separator + 2) };
}

export function parseWhatsAppTextExport(input, {
  timeZone = 'Africa/Kampala',
  dateOrder = 'DMY',
  maxMessages = MAX_MESSAGES
} = {}) {
  if (typeof input !== 'string') throw new TypeError('WhatsApp export must be UTF-8 text.');
  if (Buffer.byteLength(input, 'utf8') > MAX_EXPORT_BYTES) throw new Error('WhatsApp text export exceeds the 10 MB safety limit.');
  if (!['DMY', 'MDY'].includes(dateOrder)) throw new Error('dateOrder must be DMY or MDY.');
  const lines = input.replace(/^\uFEFF/, '').replace(/\r\n?/g, '\n').split('\n');
  const messages = [];
  let current = null;
  const flush = () => {
    if (!current) return;
    current.text = current.text.slice(0, MAX_MESSAGE_LENGTH);
    messages.push(current);
    current = null;
    if (messages.length > maxMessages) throw new Error('WhatsApp export exceeds the message-count safety limit.');
  };
  for (const line of lines) {
    const parsed = parseHeader(line, { timeZone, dateOrder });
    if (parsed) {
      flush();
      current = parsed;
    } else if (current && line) {
      current.text += '\n' + line;
    }
  }
  flush();
  return messages;
}

export async function importWhatsAppTextExport(input, {
  conversationId,
  ownSenderName = '',
  sourceChatName = 'Imported WhatsApp chat',
  timeZone = 'Africa/Kampala',
  dateOrder = 'DMY',
  maxMessages = MAX_MESSAGES,
  queue = queueCloudMemoryMessage
} = {}) {
  if (typeof conversationId !== 'string' || !conversationId.trim() || conversationId.length > 180) {
    throw new Error('An explicit target conversation ID is required; imports are never assigned to a guessed chat.');
  }
  const parsed = parseWhatsAppTextExport(input, { timeZone, dateOrder, maxMessages });
  if (!parsed.length) throw new Error('No dated WhatsApp messages were recognized in this export.');
  const own = String(ownSenderName || '').trim().toLocaleLowerCase();
  let staged = 0;
  for (const message of parsed) {
    const direction = own && message.sender.toLocaleLowerCase() === own ? 'outgoing' : 'incoming';
    const identity = createHash('sha256').update([
      conversationId.toLowerCase(), message.timestamp, message.sender, message.text
    ].join('\n')).digest('hex');
    const accepted = await queue({
      direction,
      scope: conversationId.endsWith('@g.us') ? 'group' : 'private',
      conversationId,
      senderId: 'historical-export:' + createHash('sha256').update(message.sender).digest('hex').slice(0, 24),
      senderName: (String(sourceChatName || 'Imported WhatsApp chat').slice(0, 80) + ' — ' + message.sender).slice(0, 120),
      messageId: 'historical:' + identity,
      timestamp: message.timestamp,
      text: message.text,
      messageType: 'historical_text_export',
      archiveCategory: 'historical_import',
      media: { mimeType: '', fileName: '', fileLength: 0 }
    });
    if (!accepted) throw new Error('Import paused because the encrypted archive queue rejected a record. Already staged records are safe to retry.');
    staged += 1;
  }
  return { parsedMessages: parsed.length, stagedMessages: staged, conversationId, sourceChatName: String(sourceChatName || 'Imported WhatsApp chat').slice(0, 120), dateOrder, timeZone };
}
