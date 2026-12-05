const CONTACT_REQUEST_PATTERNS = [
  /\b(?:can|could|may|might|need|want|wanna|trying|hope|please)\b.{0,70}\b(?:talk|speak|contact|reach|call|message|meet|find)\b.{0,45}\b(?:spica|the owner|your creator|him)\b/i,
  /\b(?:tell|ask|inform|let)\b.{0,35}\b(?:spica|the owner|your creator|him)\b.{0,55}\b(?:call|message|contact|reach|talk|speak)\b/i,
  /\b(?:spica|the owner|your creator)\b.{0,45}\b(?:available|there|around|free|online|busy)\b/i,
  /\b(?:i need|i want|i have)\b.{0,45}\b(?:speak|talk|word)\b.{0,30}\b(?:spica|him|the owner)\b/i
];

const preview = (value) => String(value || '').replace(/\s+/g, ' ').trim().slice(0, 700);
const jidKind = (value) => String(value || '').endsWith('@g.us') ? 'group' : 'private';
const phoneDigits = (value) => {
  let digits = String(value || '').split('@')[0].replace(/\\D/g, '');
  if (digits.startsWith('2560')) digits = '256' + digits.slice(4);
  if (digits.startsWith('0') && digits.length === 10) digits = '256' + digits.slice(1);
  return digits;
};
const isOwnerSender = (message) => {
  const expected = phoneDigits(process.env.OWNER_PHONE_NUMBER);
  if (!expected) return false;
  const key = message?.key || {};
  return [key.participant, key.participantAlt, key.senderPn, key.remoteJidAlt, key.remoteJid]
    .some((value) => phoneDigits(value) === expected);
};

export function isOwnerContactRequest(text) {
  const value = String(text || '').trim();
  return Boolean(value && CONTACT_REQUEST_PATTERNS.some((pattern) => pattern.test(value)));
}

export async function notifyOwnerOfContactRequest(sock, message, { text = '', chatType = null } = {}) {
  const ownerJid = sock?.spiTechOwnerChatJid;
  if (!ownerJid || isOwnerSender(message) || !isOwnerContactRequest(text)) return false;
  const source = message?.key?.remoteJid;
  if (!source || source === ownerJid) return false;
  const sender = preview(message?.pushName) || 'Unknown contact';
  const senderJid = message?.key?.participant || source;
  const kind = chatType || jidKind(source);
  const messageText = preview(text) || '[No text preview]';
  const sourceLabel = kind === 'group' ? 'Group chat (' + source + ')' : 'Private chat';
  const notice = 'Someone wants to reach you\n\nFrom: ' + sender + '\nContact: ' + senderJid + '\nWhere: ' + sourceLabel + '\nMessage: ' + messageText + '\n\nYou can reply to them directly or handle it here.';
  try {
    await sock.sendMessage(ownerJid, { text: notice });
    return true;
  } catch (error) {
    console.warn('Owner contact notification could not be delivered:', error?.message || 'send failed');
    return false;
  }
}

export async function notifyOwnerOfPersonalQuestion(sock, message, { text = '', chatType = null, reason = 'No approved vault answer exists' } = {}) {
  const ownerJid = sock?.spiTechOwnerChatJid;
  if (!ownerJid || isOwnerSender(message)) return false;
  const source = message?.key?.remoteJid;
  if (!source || source === ownerJid) return false;
  const sender = preview(message?.pushName) || 'Unknown contact';
  const senderJid = message?.key?.participant || source;
  const kind = chatType || jidKind(source);
  const sourceLabel = kind === 'group' ? 'Group chat (' + source + ')' : 'Private chat';
  const notice = 'Personal question needs your attention\n\nFrom: ' + sender + '\nContact: ' + senderJid + '\nWhere: ' + sourceLabel + '\nQuestion: ' + preview(text) + '\nReason: ' + reason;
  try {
    await sock.sendMessage(ownerJid, { text: notice });
    return true;
  } catch (error) {
    console.warn('Owner personal-question notification could not be delivered:', error?.message || 'send failed');
    return false;
  }
}
