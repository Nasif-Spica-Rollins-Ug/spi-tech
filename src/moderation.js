import {
  addWarning, getWarnings, addBan, getModerationState, recordModerationNotice, recordInsultOccurrence,
  startTemporarySuspension, getDueTemporarySuspensions,
  recordSuspensionAttempt, completeTemporarySuspension, cancelTemporarySuspension
} from './store.js';

const linkPattern = /(?:https?:\/\/|www\.|chat\.whatsapp\.com\/|t\.me\/|bit\.ly\/)/i;
export function containsLink(text) { return linkPattern.test(text || ''); }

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
  return repeated.length >= 8 && new Set(repeated).size <= 2;
}

// Conservative English and common WhatsApp insult detection. Only enabled
// when this particular group's approved rules prohibit insults or abuse.
export function detectInsult(text) {
  const value = String(text || '').toLowerCase().replace(/[’']/g, '');
  return [
    // Generic profanity is not automatically a personal insult. Require a
    // directed phrase for common expletives to avoid flagging frustration
    // about a situation (for example, "fuck this weather").
    /\b(?:fuck you|fuk you|fuck off|fuk off|motherfucker|bitch|asshole|bastard)\b/i,
    /\b(?:you(?: are|re)?|youre|ur|u are)\s+(?:(?:a|an)\s+)?(?:liar|loser|fool|idiot|stupid|useless|moron|dumb|imbecile|retard)\b/i,
    /\b(?:you|ur|u are|youre)\s+(?:a\s+)?furkin\b/i,
    /\blying\s+(?:ai|bot|person)\b/i,
    /\b(?:shut up|go to hell|get lost)\b/i
  ].some((pattern) => pattern.test(value));
}

function ensureParticipantActionSucceeded(result, action) {
  const statuses = Array.isArray(result) ? result.map((entry) => String(entry.status)) : [];
  if (statuses.some((status) => status !== '200')) throw new Error('WhatsApp ' + action + ' returned status ' + statuses.join(','));
  return result;
}

async function sendNotice(sock, groupId, userId, text) {
  await sock.sendMessage(groupId, { text, mentions: [userId] });
}
async function removeViolationMessage(sock, groupId, messageKey) {
  if (!messageKey) return;
  try { await sock.sendMessage(groupId, { delete: messageKey }); }
  catch (error) { console.error('Spi_tech could not delete a violating message:', error.message); }
}

export async function enforceRuleViolation(sock, groupId, userId, {
  ruleLabel, reason, messageKey = null, violationType = 'general', suspensionMs = 24 * 60 * 60 * 1000
} = {}) {
  const state = await getModerationState(groupId, userId);
  const activeUntil = state.suspension?.until ? new Date(state.suspension.until).getTime() : 0;
  if (activeUntil > Date.now()) return { action: 'already-suspended', warningCount: state.warningCount };

  const mention = '@' + userId.split('@')[0];
  const rule = ruleLabel || 'the group rules';
  const detail = reason || 'Please follow the group rules.';

  // Insults get two identification-only occurrences; the third is warning 1/3.
  if (violationType === 'insult' && state.insultCount < 2) {
    await sendNotice(sock, groupId, userId, '⚠️ ' + mention + ' — please follow **' + rule + '**. ' + detail + '. This is a reminder, not a formal warning.');
    await recordInsultOccurrence(groupId, userId);
    return { action: 'notice', warningCount: state.warningCount, insultCount: state.insultCount + 1 };
  }
  if (violationType === 'insult') await recordInsultOccurrence(groupId, userId);

  // First occurrence is a formal identification, not one of the three warnings.
  if (state.warningCount === 0 && state.noticeCount === 0 && !(violationType === 'insult' && state.insultCount >= 2)) {
    await sendNotice(sock, groupId, userId, '⚠️ ' + mention + ' — you have broken **' + rule + '**. ' + detail + '. Please stop.');
    await recordModerationNotice(groupId, userId);
    return { action: 'notice', warningCount: 0 };
  }

  // Before the first suspension, three recorded warnings are followed by a
  // 24-hour removal on the next violation.
  if (state.suspensionCount === 0 && state.warningCount >= 3) {
    const suspension = await startTemporarySuspension(groupId, userId, detail, suspensionMs);
    await removeViolationMessage(sock, groupId, messageKey);
    let result;
    try {
      result = ensureParticipantActionSucceeded(await sock.groupParticipantsUpdate(groupId, [userId], 'remove'), 'remove');
    } catch (error) {
      await cancelTemporarySuspension(groupId, userId);
      console.error('Spi_tech could not apply the 24-hour suspension:', error.message);
      await sendNotice(sock, groupId, userId, '⚠️ ' + mention + ' reached the removal stage, but WhatsApp did not confirm removal. Check my admin permissions. No 24-hour suspension was applied.');
      return { action: 'suspension-removal-failed' };
    }
    await sendNotice(sock, groupId, userId, '⏳ ' + mention + ' has been removed for 24 hours after repeated breaches of ' + rule + '.');
    return { action: 'suspended', until: suspension.until, result };
  }

  const count = await addWarning(groupId, userId, detail);
  await removeViolationMessage(sock, groupId, messageKey);
  await sendNotice(sock, groupId, userId, '⚠️ ' + mention + ' — warning ' + count + '/3 for breaking **' + rule + '**. ' + detail + '. Stop now.');

  // On a repeat cycle after a completed suspension, warning three is final.
  if (state.suspensionCount > 0 && count >= 3) {
    await addBan(groupId, userId, 'Permanent ban after repeat violations of ' + rule + ': ' + detail);
    try {
      ensureParticipantActionSucceeded(await sock.groupParticipantsUpdate(groupId, [userId], 'remove'), 'remove');
      await sendNotice(sock, groupId, userId, '⛔ ' + mention + ' has been permanently banned after returning from a 24-hour suspension and receiving three further warnings.');
      return { action: 'permanent-ban', warningCount: count };
    } catch (error) {
      console.error('Spi_tech could not remove a permanently banned member:', error.message);
      await sendNotice(sock, groupId, userId, '⛔ The permanent ban is saved for ' + mention + ', but removal failed. Check my admin permissions.');
      return { action: 'permanent-ban-removal-failed', warningCount: count };
    }
  }
  return { action: 'warning', warningCount: count };
}

// Manual admin warnings do not trigger the automatic violation ladder.
export async function warnMember(sock, groupId, userId, reason, { messageKey = null } = {}) {
  const count = await addWarning(groupId, userId, reason);
  await sock.sendMessage(groupId, {
    text: '⚠️ @' + userId.split('@')[0] + ' — admin warning ' + count + '. ' + reason + '. Please follow the group rules.',
    mentions: [userId]
  });
  await removeViolationMessage(sock, groupId, messageKey);
  return count;
}

export async function processDueSuspensions(sock) {
  const due = await getDueTemporarySuspensions();
  let processed = 0;
  for (const item of due) {
    const groupId = item.groupId;
    const userId = item.userId;
    try {
      const result = ensureParticipantActionSucceeded(await sock.groupParticipantsUpdate(groupId, [userId], 'add'), 'add');
      await completeTemporarySuspension(groupId, userId);
      await sock.sendMessage(groupId, {
        text: '↩️ @' + userId.split('@')[0] + ' has completed the 24-hour suspension and was added back. Please follow the group rules.',
        mentions: [userId]
      });
    } catch (error) {
      console.error('Spi_tech could not automatically return a suspended member:', error.message);
      await recordSuspensionAttempt(groupId, userId);
      await sock.sendMessage(groupId, {
        text: '⚠️ I could not automatically add @' + userId.split('@')[0] + ' back after the 24-hour suspension. WhatsApp may require an invite or admin approval. I will retry a few times; if WhatsApp requires an invite, an admin may need to add them manually. Warning history resets when they return.',
        mentions: [userId]
      });
    }
    processed += 1;
  }
  return processed;
}

export async function removeMember(sock, groupId, userId) {
  return sock.groupParticipantsUpdate(groupId, [userId], 'remove');
}
export async function getWarningCount(groupId, userId) {
  return getWarnings(groupId, userId);
}
