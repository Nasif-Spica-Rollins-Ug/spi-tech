
import { addWarning, getWarnings } from './store.js';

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

export async function warnMember(sock, groupId, userId, reason) {
  const count = await addWarning(groupId, userId, reason);
  const limit = Math.max(
    1,
    Number(process.env.WARNINGS_BEFORE_REMOVAL || 3)
  );

  await sock.sendMessage(groupId, {
    text: `⚠️ @${userId.split('@')[0]} has received a warning (${count}/${limit}). Reason: ${reason}`,
    mentions: [userId]
  });

  if (
    count >= limit &&
    process.env.AUTO_REMOVE_REPEAT_OFFENDERS === 'true'
  ) {
    try {
      await removeMember(sock, groupId, userId);
    } catch (error) {
      // A warning must still succeed when the bot lacks removal permissions.
      console.error('Spi_tech could not remove a repeat offender:', error.message);
      await sock.sendMessage(groupId, {
        text: 'I reached the warning limit, but I could not remove the member. Please check my group admin permissions.'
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
