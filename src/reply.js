import { createVoiceNote } from './voice.js';

/** Send exactly one reply format, matching the incoming message modality. */
async function sendVoiceReply(sock, remoteJid, text) {
  const audio = await createVoiceNote(text);
  await sock.sendMessage(remoteJid, {
    audio,
    mimetype: 'audio/ogg; codecs=opus',
    ptt: true
  });
}

export async function sendReplyByMode(sock, remoteJid, text, mode = 'text', { voiceSender = sendVoiceReply, logger = console } = {}) {
  const answer = String(text || '').trim();
  if (!answer) return false;
  if (mode !== 'voice') {
    await sock.sendMessage(remoteJid, { text: answer });
    return true;
  }
  try {
    await voiceSender(sock, remoteJid, answer);
    return true;
  } catch (error) {
    // Do not change modality by sending text after a voice-note request.
    logger.error('Spi_tech voice reply failed:', error.message);
    return false;
  }
}

/**
 * Adapt existing owner-command handlers so every text response they send is
 * converted to one voice note when the initiating private message was audio.
 */
export function withReplyMode(sock, remoteJid, mode = 'text', { voiceSender = sendVoiceReply, logger = console } = {}) {
  if (mode !== 'voice') return sock;
  return new Proxy(sock, {
    get(target, property) {
      if (property === 'sendMessage') {
        return async (jid, content, ...args) => {
          if (jid === remoteJid && typeof content?.text === 'string' && !content.audio) {
            return sendReplyByMode(target, jid, content.text, 'voice', { voiceSender, logger });
          }
          return target.sendMessage.call(target, jid, content, ...args);
        };
      }
      const value = Reflect.get(target, property, target);
      return typeof value === 'function' ? value.bind(target) : value;
    }
  });
}
