import { createVoiceNote } from './voice.js';

async function sendVoiceReply(sock, remoteJid, text) {
  try {
    const audio = await createVoiceNote(text);
    await sock.sendMessage(remoteJid, {
      audio,
      mimetype: 'audio/ogg; codecs=opus',
      ptt: true
    });
    return true;
  } catch (error) {
    // The written answer has already been delivered. Do not send a duplicate
    // text message if speech generation is temporarily unavailable.
    console.error('Spi_tech voice reply failed:', error.message);
    return false;
  }
}

/**
 * Deliver a reply in both modalities. Text is sent first so a speech-provider
 * outage never prevents the recipient from getting the written answer.
 */
export async function sendTextAndVoiceReply(sock, remoteJid, text, {
  voiceSender = sendVoiceReply
} = {}) {
  const answer = String(text || '').trim();
  if (!answer) return false;
  await sock.sendMessage(remoteJid, { text: answer });
  try {
    await voiceSender(sock, remoteJid, answer);
  } catch (error) {
    console.error('Spi_tech voice reply failed:', error.message);
  }
  return true;
}
