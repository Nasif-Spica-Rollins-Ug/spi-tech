
import { addWarning, getWarnings, addBan } from './store.js';

const linkPattern =
  /(?:https?:\/\/|www\.|chat\.whatsapp\.com\/|t\.me\/|bit\.ly\/)/i;

export function containsLink(text) {
  return linkPattern.test(text || '');
}

export function isLikelySpam(text) {
  const value = (text || '').trim();
  if (!value) return false;

  if (/(.)\1{9,}/u.test(value)) return true;

  const letters = value.replace(/[^A-Za-z]/g, '');

  if (letters.length > 18) {
    const upper = (letters.match(/[A-Z]/g) || []).length;
    if (upper / letters.length > 0.82) return true;
  }

  const repeated = value.toLowerCase().split(/\s+/).filter(Boolean);

  return repeated.length >= 8 &&
    new Set(repeated).size <= 2;
}

export async function warnMember(sock, groupId, userId, reason, { messageKey = null } = {}) {
  const count = await addWarning(groupId, userId, reason);
  const configuredLimit = Number(process.env.WARNINGS_BEFORE_REMOVAL || 3);
  const limit = Number.isFinite(configuredLimit)
    ? Math.max(2, Math.floor(configuredLimit))
    : 3;

  // A warning is always the first response, including to explicit sexual
  // media. The offending message is then removed when WhatsApp permits it.
  await sock.sendMessage(groupId, {
    text: `⚠️ @${userId.split('@')[0]} — warning ${count}/${limit}. ${reason}. Please follow the group rules.`,
    mentions: [userId]
  });

  if (messageKey) {
    try {
      await sock.sendMessage(groupId, { delete: messageKey });
    } catch (error) {
      console.error('Spi_tech could not delete a violating message:', error.message);
    }
  }

  // Repeated violations trigger a persistent bot-managed ban and removal.
  // Only an explicit false environment setting disables automatic escalation.
  if (count >= limit && process.env.AUTO_REMOVE_REPEAT_OFFENDERS !== 'false') {
    await addBan(groupId, userId, `Automatic ban after ${count} warnings: ${reason}`);
    try {
      await removeMember(sock, groupId, userId);
      await sock.sendMessage(groupId, {
        text: `⛔ @${userId.split('@')[0]} has reached the warning limit and was removed. The bot-managed ban will prevent rejoining.`,
        mentions: [userId]
      });
    } catch (error) {
      // Keep the ban saved; the participant-update handler retries removal
      // if this member rejoins while Spi_tech has admin permissions.
      console.error('Spi_tech could not remove a repeat offender:', error.message);
      await sock.sendMessage(groupId, {
        text: 'The warning limit was reached and the ban was saved, but removal failed. Please check my group admin permissions.'
      });
    }
  }

  return count;
}

export async function removeMember(sock, groupId, userId) {
  return sock.groupParticipantsUpdate(
    groupId,
    [userId],
    'remove'
  );
}

export async function getWarningCount(groupId, userId) {
  return getWarnings(groupId, userId);
}
