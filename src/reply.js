import { createVoiceNote } from './voice.js';

/** Send exactly one reply format, matching the incoming message modality. */
export async function sendReplyByMode(sock, remoteJid, text, mode = 'text') {
  const answer = String(text || '').trim();
  if (!answer) return false;
  if (mode !== 'voice') {
    await sock.sendMessage(remoteJid, { text: answer });
    return true;
  }
  try {
    const audio = await createVoiceNote(answer);
    await sock.sendMessage(remoteJid, {
      audio,
      mimetype: 'audio/ogg; codecs=opus',
      ptt: true
    });
    return true;
  } catch (error) {
    // Do not change modality by sending text after a voice-note request.
    console.error('Spi_tech voice reply failed:', error.message);
    return false;
  }
}

/**
 * Adapt existing owner-command handlers so every text response they send is
 * converted to one voice note when the initiating private message was audio.
 */
export function withReplyMode(sock, remoteJid, mode = 'text') {
  if (mode !== 'voice') return sock;
  return new Proxy(sock, {
    get(target, property) {
      if (property === 'sendMessage') {
        return async (jid, content, ...args) => {
          if (jid === remoteJid && typeof content?.text === 'string' && !content.audio) {
            return sendReplyByMode(target, jid, content.text, 'voice');
          }
          return target.sendMessage.call(target, jid, content, ...args);
        };
      }
      const value = Reflect.get(target, property, target);
      return typeof value === 'function' ? value.bind(target) : value;
    }
  });
}
