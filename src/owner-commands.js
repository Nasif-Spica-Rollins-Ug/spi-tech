import {
  getBotSettings, updateBotSettings, isGroupEnabled,
  getGroup, getGroupStyle, getGroupProfile,
  getBans, addBan, removeBan, resetGroupData, setGroupTone,
  clearLearnedStyle
} from './store.js';
import { warnMember, removeMember, getWarningCount } from './moderation.js';
import { getGroupRules, getPendingRuleSuggestions, addApprovedGroupRule, importGroupRulebook, approveRuleSuggestion, rejectRuleSuggestion, removeGroupRule } from './group-rules.js';
import { fetchTopUgandaNews, createUgandaNewsBriefing, formatUgandaNewsStatus } from './world-news.js';
import { getAICoreState, createAICoreProposal, clearAICoreProposals, decideAICoreProposal, formatAICoreStatus, formatAICoreProposalDiff, getAICoreProposal, isAICoreCodePreparationConfigured, queueAICoreProposalPreparation, restartAICorePlanning } from './ai-core.js';
import { addVaultRecord, listVaultRecords, removeVaultRecord, createVaultAccessKey, revokeVaultAccessKey } from './personal-vault.js';
import { getCloudMemoryConfigurationStatus, getCloudMemoryStatus, searchCloudMemoryMessages } from './cloud-memory.js';
import { getAbbieCharacterProfile, setAbbieCharacterProfileField, resetAbbieCharacterProfile, formatAbbieCharacterProfile } from './abbie-profile-store.js';


const digits = (value) => { let number = String(value || '').replace(/\D/g, ''); if (number.startsWith('2560')) number = '256' + number.slice(4); else if (number.startsWith('0') && number.length === 10) number = '256' + number.slice(1); return number; };
const phoneJid = (value) => {
  let number = digits(value);
  if (number.startsWith('2560')) number = '256' + number.slice(4);
  if (number.length < 7 || number.length > 15) return null;
  return number + '@s.whatsapp.net';
};

// Phone numbers may be entered as one token or split into international groups,
// e.g. "+256 749 341328". Consume only leading phone-shaped tokens so a
// warning reason remains intact.
export function parsePhoneAndReason(params = []) {
  let index = 0;
  const phoneParts = [];
  while (index < params.length && /^\+?[\d().-]+$/.test(String(params[index]))) {
    phoneParts.push(String(params[index]));
    index += 1;
  }
  const number = phoneParts.join('');
  return {
    number: phoneJid(number) ? number : null,
    reason: params.slice(index).join(' ').trim()
  };
}

const normalizeJid = (value) => String(value || '').toLowerCase().replace(/:\d+(?=@)/, '');
const sameIdentity = (participant, sock) => {
  const botIds = new Set([sock.user?.id, sock.user?.lid, phoneJid(sock.user?.phoneNumber)].filter(Boolean).map(normalizeJid));
  return [participant?.id, participant?.jid, participant?.lid, phoneJid(participant?.phoneNumber)]
    .filter(Boolean).some(value => botIds.has(normalizeJid(value)));
};
const sameNumber = (a, b) => {
  const left = digits(a);
  const right = digits(b);
  return Boolean(left && right && left === right);
};
const jidKind = (value) => {
  if (typeof value !== 'string') return 'absent';
  if (value.endsWith('@lid')) return 'lid';
  if (value.endsWith('@s.whatsapp.net')) return 'phone';
  if (value.endsWith('@g.us')) return 'group';
  return 'other';
};
const send = async (sock, chat, text) => {
  try {
    const result = await sock.sendMessage(chat, { text });
    console.info('[OWNER_SEND_DIAG]', JSON.stringify({
      target: jidKind(chat),
      acceptedTarget: jidKind(result?.key?.remoteJid),
      accepted: Boolean(result?.key?.id)
    }));
    return result;
  } catch (error) {
    console.warn('[OWNER_SEND_DIAG]', JSON.stringify({ target: jidKind(chat), accepted: false, error: error?.name || 'SendError' }));
    throw error;
  }
};

const pendingRulebookImports = new Map();
const RULEBOOK_IMPORT_TTL_MS = 10 * 60 * 1000;

/**
 * Resolve only read-only owner information requests from a private voice
 * transcript. State-changing controls still require their explicit text
 * command or the existing dedicated voice-moderation confirmation flow.
 */
export function parseVoiceInfoCommand(transcript) {
  let value = String(transcript || '').trim().replace(/[.!?]+$/g, '').trim();
  if (!value) return null;
  value = value.replace(/^(?:(?:please|can you|could you|would you)\s+)?(?:show me|tell me|give me|read out|what is|what's|whats|check)\s+/i, '').trim();
  value = value.replace(/^(?:the|my|your)\s+/i, '').trim();
  const normalized = value.toLowerCase();

  if (/^(help|commands|owner help|control panel)$/.test(normalized)) return 'help';
  if (/^(status|bot status|system status|current status)$/.test(normalized)) return 'status';
  if (/^(groups|list groups|my groups|which groups)$/.test(normalized)) return 'groups';
  if (/^(features|capabilities|what can you do|available features)$/.test(normalized)) return 'features';
  if (/^(ai status|ai mode|which ai|which ai model)$/.test(normalized)) return 'ai status';

  const groupMatch = value.match(/^(?:group\s+)?(.+?)\s+(status|memory|learned|rules|pending)$/i);
  if (groupMatch) return `group ${groupMatch[1].trim()} ${groupMatch[2].toLowerCase()}`;

  const groupInfoMatch = value.match(/^(?:group info|groupinfo)\s+(.+)$/i);
  if (groupInfoMatch) return `groupinfo ${groupInfoMatch[1].trim()}`;

  const memoryMatch = value.match(/^(?:group )?memory\s+(?:for |of )?(.+)$/i);
  if (memoryMatch) return `memory ${memoryMatch[1].trim()}`;

  const learnedMatch = value.match(/^(?:group )?learned(?: words)?\s+(?:for |of )?(.+)$/i);
  if (learnedMatch) return `learned ${learnedMatch[1].trim()}`;

  const rulesMatch = value.match(/^(?:what are )?(?:the )?rules\s+(?:for |in |of )(.+)$/i);
  if (rulesMatch) {
    const groupName = rulesMatch[1].trim().replace(/^group\s+/i, '');
    return `group ${groupName} rules`;
  }

  return null;
}

export function parseRulebookImportCommand(commandText) {
  const match = String(commandText || '').trim().match(/^group\s+(.+?)\s+import-rules(?:\s*\r?\n([\s\S]+))?$/i);
  return match ? { groupName: match[1].trim(), rulebook: match[2] || null } : null;
}

async function listGroups(sock) {
  return await sock.groupFetchAllParticipating();
}
function normalizeGroupName(value) {
  return String(value || '').normalize('NFKC').toLocaleLowerCase()
    .replace(/[’']/g, '')
    .replace(/[^\p{L}\p{N}]+/gu, ' ')
    .trim().replace(/\s+/g, ' ');
}

export function findGroup(groups, name) {
  const needle = normalizeGroupName(name);
  if (!needle) return null;
  const entries = Object.entries(groups);
  const exact = entries.filter(([, group]) => normalizeGroupName(group.subject) === needle);
  if (exact.length === 1) return exact[0];
  if (exact.length > 1) return null;
  const partial = entries.filter(([, group]) => {
    const subject = normalizeGroupName(group.subject);
    return subject.includes(needle) || needle.includes(subject);
  });
  return partial.length === 1 ? partial[0] : null;
}

async function resolveGroup(sock, name, chat) {
  let groups;
  try { groups = await listGroups(sock); }
  catch (error) {
    console.error('Owner command could not fetch WhatsApp groups:', error.message);
    await send(sock, chat, 'I could not load your groups right now. Please try again.');
    return null;
  }
  const match = findGroup(groups, name);
  if (!match) {
    const needle = normalizeGroupName(name);
    const close = Object.values(groups).filter(g => {
      const subject = normalizeGroupName(g.subject);
      return subject.includes(needle) || needle.includes(subject);
    });
    await send(sock, chat, close.length
      ? 'That group name is not exact. Use !groups to copy its exact name.'
      : 'I could not find that group. Use !groups to see the names.');
    return null;
  }
  return { id: match[0], group: match[1], groups };
}
function formatGroupMenu(name, prefix) {
  return `Group: ${name}
${prefix}group ${name} status
${prefix}group ${name} on|off
${prefix}group ${name} tone adaptive|funny|calm|direct
${prefix}group ${name} memory
${prefix}group ${name} learned
${prefix}group ${name} rules
${prefix}group ${name} import-rules (paste the full rulebook on the next line)
${prefix}group ${name} pending
${prefix}group ${name} rule add <text>
${prefix}group ${name} approve <id>
${prefix}group ${name} reject <id>
${prefix}group ${name} rule remove <id>
${prefix}group ${name} warnings 2567XXXXXXXX
${prefix}group ${name} warn 2567XXXXXXXX [reason]
${prefix}group ${name} kick 2567XXXXXXXX
${prefix}group ${name} ban 2567XXXXXXXX
${prefix}group ${name} unban 2567XXXXXXXX
${prefix}group ${name} reset confirm`;
}
async function groupMemory(groupId) {
  const [data, words, bans] = await Promise.all([
    getGroup(groupId), getGroupStyle(groupId), getBans(groupId)
  ]);
  const warningCount = Object.values(data.warnings || {}).reduce((sum, list) => sum + (Array.isArray(list) ? list.length : 0), 0);
  const learnedCount = Object.keys(data.learnedWords || {}).length;
  const memoryCount = Array.isArray(data.memoryFacts) ? data.memoryFacts.length : 0;
  const ruleCount = Array.isArray(data.rules) ? data.rules.length : 0;
  const pendingRuleCount = Array.isArray(data.pendingRuleSuggestions) ? data.pendingRuleSuggestions.length : 0;
  return `Stored group information:
Tone: ${data.profile?.tone || 'adaptive'}
Learned vocabulary: ${learnedCount} words
Warnings recorded: ${warningCount}
Bot-managed bans: ${Object.keys(bans).length}
Admin-saved long-term notes: ${memoryCount}
Approved group rules: ${ruleCount}
Pending rule suggestions: ${pendingRuleCount}
Top words: ${words.join(', ') || 'none'}
Raw chat transcripts are not stored.`;
}
async function memberForNumber(sock, groupId, number) {
  const wanted = digits(number);
  if (!wanted) return null;
  const metadata = await sock.groupMetadata(groupId);
  const participants = metadata.participants || [];
  const participant = participants.find(p =>
    [p.phoneNumber, p.id, p.jid, p.lid].some(value => sameNumber(value, wanted))
  );
  if (!participant) return { jid: phoneJid(number), aliases: [phoneJid(number)].filter(Boolean), present: false, botAdmin: participants.some(p => p.admin && (p.id === sock.user?.id || p.jid === sock.user?.id)) };
  const aliases = [...new Set([participant.id, participant.jid, participant.lid, participant.phoneNumber, phoneJid(participant.phoneNumber || number)].filter(Boolean))];
  const bot = participants.find(p => sameIdentity(p, sock));
  return { jid: participant.id || participant.jid || phoneJid(number), aliases, present: true, botAdmin: Boolean(bot?.admin), participant };
}

async function importGroupRulebookCommand(sock, chat, groupName, rulebook) {
  const resolved = await resolveGroup(sock, groupName, chat);
  if (!resolved) return;
  try {
    const saved = await importGroupRulebook(resolved.id, rulebook);
    await send(sock, chat, `Imported the complete rulebook [${saved.id}] for "${resolved.group.subject}". Formatting and line breaks were preserved.`);
  } catch (error) {
    await send(sock, chat, error.message);
  }
}

async function groupCommand(sock, chat, prefix, args, resolvedGroupId = null) {
  const groups = await listGroups(sock);
  const input = args.join(' ').trim();
  const entries = Object.entries(groups);
  const matches = entries
    .filter(([, candidate]) => input.toLocaleLowerCase().startsWith(String(candidate.subject || '').toLocaleLowerCase()))
    .sort((a, b) => String(b[1].subject || '').length - String(a[1].subject || '').length);
  const exact = matches.filter(([, candidate]) =>
    normalizeGroupName(input.slice(0, String(candidate.subject || '').length)) === normalizeGroupName(candidate.subject)
  );
  const selected = resolvedGroupId && groups[resolvedGroupId]
    ? [resolvedGroupId, groups[resolvedGroupId]]
    : exact.length === 1 ? exact[0] : matches.length === 1 ? matches[0] : null;
  if (!selected) return send(sock, chat, matches.length
    ? 'That group name is ambiguous. Use the exact group name.'
    : 'I could not match that group name. Use !groups first.');
  const [groupId, group] = selected;
  const rest = input.slice(String(group.subject || '').length).trim();
  const [actionRaw, ...params] = rest.split(/\s+/);
  const action = (actionRaw || '').toLowerCase();
  if (!action) return send(sock, chat, formatGroupMenu(group.subject, prefix));


  if (action === 'status') {
    const [settings, profile, bans] = await Promise.all([getBotSettings(), getGroupProfile(groupId), getBans(groupId)]);
    const enabled = Object.hasOwn(settings.groupOverrides || {}, groupId) ? settings.groupOverrides[groupId] : settings.groupsEnabled !== false;
    const metadata = await sock.groupMetadata(groupId);
    const bot = (metadata.participants || []).find(p => p.admin && sameIdentity(p, sock));
    return send(sock, chat, `${group.subject}
Bot: ${enabled ? 'ON' : 'OFF'}
Tone: ${profile.tone || 'adaptive'}
Members: ${metadata.participants?.length || 0}
Bot admin: ${bot ? 'yes' : 'no'}
Bot-managed bans: ${Object.keys(bans).length}`);
  }
  if (action === 'on' || action === 'off') {
    const enabled = action === 'on';
    await updateBotSettings(s => ({ ...s, groupOverrides: { ...(s.groupOverrides || {}), [groupId]: enabled } }));
    return send(sock, chat, `Spi_tech is now ${enabled ? 'ON' : 'OFF'} in "${group.subject}".`);
  }
  if (action === 'tone') {
    const tone = (params[0] || '').toLowerCase();
    if (!['adaptive','funny','calm','direct'].includes(tone)) return send(sock, chat, `Choose: ${prefix}group ${group.subject} tone adaptive|funny|calm|direct`);
    await setGroupTone(groupId, tone);
    return send(sock, chat, `Tone for "${group.subject}" is now ${tone}.`);
  }
  if (action === 'memory') return send(sock, chat, await groupMemory(groupId));
  if (action === 'learned') {
    const words = await getGroupStyle(groupId);
    return send(sock, chat, `Learned words for "${group.subject}": ${words.join(', ') || 'none'}`);
  }
  if (action === 'rules') {
    const rules = await getGroupRules(groupId);
    const lines = rules.map((rule) => `• [${rule.id}] ${rule.text}`);
    return send(sock, chat, lines.length
      ? `Approved rules for "${group.subject}" (${rules.length}/50):\n${lines.join('\n')}`
      : `No approved rules yet for "${group.subject}". Add one with: !group ${group.subject} rule add <text>`);
  }
  if (action === 'pending') {
    const pending = await getPendingRuleSuggestions(groupId);
    const lines = pending.map((item) => `• [${item.id}] ${item.text}`);
    return send(sock, chat, lines.length
      ? `Pending rule suggestions for "${group.subject}":\n${lines.join('\n')}\nApprove: !group ${group.subject} approve <id>\nReject: !group ${group.subject} reject <id>`
      : `No pending rule suggestions for "${group.subject}".`);
  }
  if (action === 'rule') {
    const subAction = (params[0] || '').toLowerCase();
    const value = params.slice(1).join(' ').trim();
    if (subAction === 'add') {
      if (!value) return send(sock, chat, `Usage: !group ${group.subject} rule add <rule text>`);
      try {
        const rule = await addApprovedGroupRule(groupId, value);
        return send(sock, chat, `Approved rule [${rule.id}] saved for "${group.subject}".`);
      } catch (error) { return send(sock, chat, error.message); }
    }
    if (subAction === 'remove') {
      if (!value) return send(sock, chat, `Usage: !group ${group.subject} rule remove <rule-id>`);
      const removed = await removeGroupRule(groupId, value);
      return send(sock, chat, removed ? `Removed rule ${value} from "${group.subject}".` : `I could not find rule ${value}.`);
    }
    return send(sock, chat, `Use: !group ${group.subject} rule add <text> or rule remove <id>`);
  }
  if (action === 'approve' || action === 'reject') {
    const suggestionId = params[0] || '';
    if (!suggestionId) return send(sock, chat, `Usage: !group ${group.subject} ${action} <suggestion-id>`);
    if (action === 'approve') {
      try {
        const rule = await approveRuleSuggestion(groupId, suggestionId);
        return send(sock, chat, rule
          ? `Suggestion approved as rule [${rule.id}] for "${group.subject}".`
          : `I could not find pending suggestion ${suggestionId}.`);
      } catch (error) { return send(sock, chat, error.message); }
    }
    const rejected = await rejectRuleSuggestion(groupId, suggestionId);
    return send(sock, chat, rejected ? `Suggestion ${suggestionId} rejected.` : `I could not find pending suggestion ${suggestionId}.`);
  }
  if (action === 'reset') {
    if ((params[0] || '').toLowerCase() !== 'confirm') return send(sock, chat, `This clears ALL stored data for "${group.subject}", including rules and imported rulebooks, warnings, bans, memory, learned words and group settings. To confirm: ${prefix}group ${group.subject} reset confirm`);
    await resetGroupData(groupId);
    return send(sock, chat, `Stored group data reset for "${group.subject}".`);
  }
  if (['warnings','warn','kick','ban','unban'].includes(action)) {
    const { number, reason } = parsePhoneAndReason(params);
    if (!number) return send(sock, chat, `Use an international number, e.g. ${prefix}group ${group.subject} ${action} 256749341328 (spaces are also allowed: +256 749 341328)`);
    const member = await memberForNumber(sock, groupId, number);
    if (action === 'warnings') {
      const counts = await Promise.all(member.aliases.map(alias => getWarningCount(groupId, alias)));
      return send(sock, chat, `Warnings for ${number}: ${Math.max(0, ...counts)}`);
    }
    if (action === 'unban') {
      const bans = await getBans(groupId);
      let removed = false;
      for (const key of Object.keys(bans)) if (sameNumber(key.split('@')[0], number)) removed = (await removeBan(groupId, key)) || removed;
      return send(sock, chat, removed ? `Ban lifted for ${number}.` : `${number} was not on the bot-managed ban list.`);
    }
    if (action === 'warn') {
      if (!member.present) return send(sock, chat, 'That exact phone number is not a current participant in this group. No warning was issued.');
      await warnMember(sock, groupId, member.jid, reason || 'Owner warning');
      return send(sock, chat, `Warning issued to ${number} in "${group.subject}".`);
    }
    if (!member.botAdmin) return send(sock, chat, 'I need to be a group admin before I can remove members.');
    if (action === 'ban') {
      for (const alias of member.aliases) await addBan(groupId, alias, 'Owner-issued ban');
    }
    if (!member.present) return send(sock, chat, 'That member is not currently in the group. The ban was saved if you chose ban.');
    try {
      await removeMember(sock, groupId, member.jid);
      return send(sock, chat, action === 'ban' ? `${number} removed and added to the bot-managed ban list.` : `${number} removed from the group once.`);
    } catch (error) {
      console.error('Remote owner moderation failed:', error.message);
      return send(sock, chat, action === 'ban' ? 'The ban was saved, but removal failed. Check my admin permissions.' : 'Removal failed. Check my admin permissions.');
    }
  }
  return send(sock, chat, formatGroupMenu(group.subject, prefix));
}

export async function handlePendingRulebookImport(sock, chat, text, prefix = '!') {
  const pending = pendingRulebookImports.get(chat);
  if (!pending) return false;
  if (Date.now() > pending.expiresAt) { pendingRulebookImports.delete(chat); return false; }
  const value = String(text || '').trim();
  if (!value) return false;
  if (value.toLowerCase() === (prefix + 'cancel').toLowerCase() || value.toLowerCase() === 'cancel') {
    pendingRulebookImports.delete(chat);
    await send(sock, chat, 'Rulebook import cancelled.');
    return true;
  }
  if (value.startsWith(prefix)) return false;
  pendingRulebookImports.delete(chat);
  try {
    const saved = await importGroupRulebook(pending.groupId, value);
    await send(sock, chat, 'Imported the complete rulebook [' + saved.id + '] for "' + pending.groupName + '". Formatting and line breaks were preserved.');
  } catch (error) { await send(sock, chat, error.message || 'I could not import that rulebook.'); }
  return true;
}

export async function handleOwnerVoiceModerationCommand(sock, chat, command, prefix = '!') {
  const resolved = await resolveGroup(sock, command.groupName, chat);
  if (!resolved) return true;
  const args = [
    resolved.group.subject,
    command.action,
    command.number,
    command.reason || ''
  ].filter(Boolean);
  await groupCommand(sock, chat, prefix, args, resolved.id);
  return true;
}

export function parseGroupResetCommand(commandText) {
  const match = String(commandText || '').trim().match(/^group\s+(.+?)\s+reset(?:\s+(confirm))?$/i);
  return match
    ? { groupName: match[1].trim(), confirmed: Boolean(match[2]) }
    : null;
}

// Normalize invisible formatting and Unicode whitespace inserted by WhatsApp.
export function normalizeOwnerCommandText(commandText) {
  return String(commandText || '')
    .normalize('NFKC')
    .replace(/[\u200B-\u200D\u2060\uFEFF]/g, '')
    .replace(/\p{Cf}/gu, '')
    .replace(/[\u00A0\u2000-\u200A\u202F\u205F\u3000]/g, ' ')
    .trim()
    .replace(/\s+/g, ' ');
}

export function parseOwnerCommand(commandText) {
  const normalized = normalizeOwnerCommandText(commandText);
  const [rawAction, ...args] = normalized.split(' ');
  return { action: (rawAction || '').toLowerCase(), args };
}

export async function handleOwnerCommand(sock, chat, commandText, prefix = '!') {
  const rawCommand = normalizeOwnerCommandText(commandText);

  const abbieProfileCommand = rawCommand.match(/^abbie-profile(?:\s+(show|set|reset)(?:\s+([a-zA-Z.]+)(?:\s+([\s\S]+))?)?)?$/i);
  if (abbieProfileCommand) {
    const mode = (abbieProfileCommand[1] || 'help').toLowerCase();
    if (mode === 'show') {
      const profile = await getAbbieCharacterProfile();
      await send(sock, chat, 'Abbie character profile (defaults plus saved owner changes):\\n' + formatAbbieCharacterProfile(profile));
      return true;
    }
    if (mode === 'set') {
      const field = abbieProfileCommand[2];
      const value = abbieProfileCommand[3];
      if (!field || !value) {
        await send(sock, chat, 'Use: ' + prefix + 'abbie-profile set <field> <value>. For list fields, separate items with |. Example: ' + prefix + 'abbie-profile set preferences.favouriteColour lavender');
        return true;
      }
      try {
        const profile = await setAbbieCharacterProfileField(field, value);
        await send(sock, chat, 'Saved your explicit Abbie profile change. It is stored persistently and will remain after a restart. Current value: ' + JSON.stringify(field.split('.').reduce((value, part) => value?.[part], profile)));
      } catch (error) {
        await send(sock, chat, error.message || 'I could not save that profile change.');
      }
      return true;
    }
    if (mode === 'reset') {
      if ((abbieProfileCommand[2] || '').toLowerCase() !== 'confirm') {
        await send(sock, chat, 'This removes saved profile overrides and restores the original questionnaire defaults. Nothing changes yet. Confirm with: ' + prefix + 'abbie-profile reset confirm');
        return true;
      }
      await resetAbbieCharacterProfile();
      await send(sock, chat, 'Abbie character profile restored to the original owner-selected defaults. This reset is saved persistently.');
      return true;
    }
    await send(sock, chat, 'Abbie profile controls (owner only):\\n' + prefix + 'abbie-profile show\\n' + prefix + 'abbie-profile set <field> <value>\\n' + prefix + 'abbie-profile reset confirm\\nUse dotted field names from the profile JSON. List values use | between items.');
    return true;
  }
  // Handle resets before the generic group-action tokenizer. This keeps
  // multi-word group names intact and guarantees a reply for both success
  // and failure instead of silently falling through the normal command path.
  const resetMatch = rawCommand.match(/^group\s+(.+?)\s+reset(?:\s+(confirm))?$/i);
  if (resetMatch) {
    const groupName = resetMatch[1].trim();
    const confirmed = Boolean(resetMatch[2]);
    try {
      const resolved = await resolveGroup(sock, groupName, chat);
      if (!resolved) return true;
      if (!confirmed) {
        await send(sock, chat, `This permanently clears ALL stored data for "${resolved.group.subject}", including approved rules, imported rulebooks, pending suggestions, warnings, moderation history, bans, learned words, memory, activity data and group-specific settings. Confirm with: ${prefix}group ${resolved.group.subject} reset confirm`);
        return true;
      }

      console.info(`Owner requested full reset for group "${resolved.group.subject}".`);
      await resetGroupData(resolved.id);

      const [bans, settings] = await Promise.all([
        getBans(resolved.id),
        getBotSettings()
      ]);
      if (Object.keys(bans).length || Object.hasOwn(settings.groupOverrides || {}, resolved.id)) {
        throw new Error('The reset could not be verified; some group data remains stored.');
      }

      console.info(`Full group reset completed for "${resolved.group.subject}".`);
      await send(sock, chat, `Full reset completed for "${resolved.group.subject}". All stored group data was cleared, including its rules and imported rulebook.`);
    } catch (error) {
      console.error('Owner full group reset failed:', error);
      try {
        await send(sock, chat, `I could not complete the full reset for "${groupName}". Nothing should be treated as reset until verified. Error: ${error.message || 'unknown error'}`);
      } catch (sendError) {
        console.error('Could not send group reset error reply:', sendError.message);
      }
    }
    return true;
  }

  const importCommand = parseRulebookImportCommand(rawCommand);
  if (importCommand) {
    if (importCommand.rulebook) {
      pendingRulebookImports.delete(chat);
      await importGroupRulebookCommand(sock, chat, importCommand.groupName, importCommand.rulebook);
    } else {
      const resolved = await resolveGroup(sock, importCommand.groupName, chat);
      if (!resolved) return true;
      pendingRulebookImports.set(chat, { groupId: resolved.id, groupName: resolved.group.subject, expiresAt: Date.now() + RULEBOOK_IMPORT_TTL_MS });
      await send(sock, chat, 'Ready to import rules for "' + resolved.group.subject + '". Send the complete rulebook in your next message (up to 5,000 characters). Keep all its lines in that message. Send ' + prefix + 'cancel to cancel.');
    }
    return true;
  }
  const { action, args } = parseOwnerCommand(rawCommand);
  if (action === 'vault') {
    const mode = (args[0] || 'help').toLowerCase();
    const ownerAliases = [chat];
    try {
      if (mode === 'add') {
        const match = rawCommand.match(/^vault\s+add\s+(nursery|secondary|primary)\s+([^|]+)\|\s*([^|]+)\|\s*([\s\S]+)$/i);
        if (!match) {
          await send(sock, chat, 'Use: !vault add <nursery|secondary|primary> <label> | <matching phrases separated by ;> | <answer>');
          return true;
        }
        const saved = await addVaultRecord(match[1], match[2], match[3].split(';'), match[4], ownerAliases);
        await send(sock, chat, 'Saved encrypted vault record "' + saved.label + '" in the selected private compartment.');
        return true;
      }
      if (mode === 'list') {
        const records = await listVaultRecords(args[1]);
        await send(sock, chat, records.length
          ? 'Private records in ' + args[1] + ':\n' + records.map((item) => '• ' + item.label).join('\n')
          : 'That private compartment currently has no records.');
        return true;
      }
      if (mode === 'remove') {
        const match = rawCommand.match(/^vault\s+remove\s+(nursery|secondary|primary)\s+(.+)$/i);
        if (!match) {
          await send(sock, chat, 'Use: !vault remove <nursery|secondary|primary> <record label>');
          return true;
        }
        const removed = await removeVaultRecord(match[1], match[2], ownerAliases);
        await send(sock, chat, removed ? 'That encrypted record was removed.' : 'I could not find that record in the selected compartment.');
        return true;
      }
      if (mode === 'key' && (args[1] || '').toLowerCase() === 'create') {
        const match = rawCommand.match(/^vault\s+key\s+create\s+(nursery|secondary|primary)(?:\s+([^\s]+))?$/i);
        if (!match) {
          await send(sock, chat, 'Use: !vault key create <vault> [your password]');
          return true;
        }
        const vault = match[1].toLowerCase();
        const customPassword = match[2]?.trim() || null;
        const key = await createVaultAccessKey(vault, ownerAliases, customPassword);
        const passwordNotice = customPassword
          ? 'Your chosen password is now active. Spi_tech will not display it again.'
          : 'Generated password:\\n\\n' + key;
        await send(sock, chat, 'A shared ' + vault + ' access password was created. Anyone who has it can answer a matching question in a private chat. It verifies one question only. ' + passwordNotice + '\\n\\nCreating a new password replaces the previous password for this compartment.');
        return true;
      }
      if (mode === 'key' && (args[1] || '').toLowerCase() === 'revoke') {
        const vault = (args[2] || '').toLowerCase();
        const revoked = await revokeVaultAccessKey(vault, ownerAliases);
        await send(sock, chat, revoked ? 'The shared password and all older access passwords have been revoked for this compartment.' : 'No active access password was found for that compartment.');
        return true;
      }
      if (mode === 'help') {
        await send(sock, chat, 'Private Vault owner commands\n!vault add <vault> <label> | <matching phrases; separated> | <answer>\n!vault list <vault>\n!vault remove <vault> <label>\n!vault key create <vault> [newpassword]\n!vault key revoke <vault>\n\nAnyone with a compartment password can use it in a private chat. Each password verifies one question only; it never opens a vault permanently. Creating a new password replaces the previous password for that compartment. Custom passwords must be 12–128 printable ASCII characters with no spaces; use !vault key create <vault> [newpassword] whenever you want to change it. Do not store passwords, PINs, OTPs, banking credentials, or recovery secrets here.');
        return true;
      }
      await send(sock, chat, 'Use !vault help for private vault commands.');
    } catch (error) {
      console.error('Private vault owner command failed:', error?.message || 'unknown error');
      await send(sock, chat, 'I could not complete that private vault operation. Check that the three independent vault encryption keys and persistent database are configured correctly.');
    }
    return true;
  }
  console.info('[OWNER_COMMAND_ROUTE_DIAG]', JSON.stringify({
    action,
    mode: action === 'core' ? (args[0] || 'status').toLowerCase() : undefined,
    argumentCount: args.length
  }));
  if (!action) return true;

  if (action === 'news') {
    const mode = (args[0] || 'status').toLowerCase();
    const settings = await getBotSettings();
    if (mode === 'status') {
      await send(sock, chat, formatUgandaNewsStatus(settings));
      return true;
    }
    if (mode === 'on' || mode === 'off') {
      await updateBotSettings((current) => ({
        ...current,
        worldNews: { ...(current.worldNews || {}), enabled: mode === 'on' }
      }));
      await send(sock, chat, `Uganda news monitoring is now ${mode.toUpperCase()}.`);
      return true;
    }
    if (mode === 'alerts' && ['on', 'off'].includes((args[1] || '').toLowerCase())) {
      const enabled = args[1].toLowerCase() === 'on';
      await updateBotSettings((current) => ({
        ...current,
        worldNews: { ...(current.worldNews || {}), alertsEnabled: enabled }
      }));
      await send(sock, chat, `Uganda reported-news alerts are now ${enabled ? 'ON' : 'OFF'}.`);
      return true;
    }
    if (mode === 'now') {
      try {
        const articles = await fetchTopUgandaNews();
        await send(sock, chat, await createUgandaNewsBriefing(articles, 'Uganda news — on demand'));
      } catch (error) {
        console.error('Owner requested Uganda news briefing failed:', error.message);
        await send(sock, chat, 'I could not retrieve fresh Uganda news right now. Please try again shortly.');
      }
      return true;
    }
    await send(sock, chat, `Use: ${prefix}news status|on|off|now|alerts on|alerts off`);
    return true;
  }
  if (action === 'help') {
    await send(sock, chat, `Spi_tech owner control centre
1. Global controls: ${prefix}start, ${prefix}stop, ${prefix}start private, ${prefix}stop private, ${prefix}status
2. Groups: ${prefix}groups, ${prefix}group <group name>
3. AI: ${prefix}ai auto|groq|gemini|status\n4. AI Core: ${prefix}core status|memory|plan|proposals|restart confirm|clear confirm (or clean confirm)|diff <id>|retry <id>|approve <id>|reject <id> (sandbox-tested patches; owner approval required)
5. Information: ${prefix}groupinfo <name>, ${prefix}memory <name>, ${prefix}learned <name>, ${prefix}features
6. World news: ${prefix}news status|on|off|now (daily private briefing at 8:00 AM Kampala time)
7. Private check-ins: ${prefix}checkins on|off|status (available to every member in private chat)
8. Reset: ${prefix}resetgroup <name> confirm

Group actions: ${prefix}group <name> on|off|status|tone|memory|learned|rules|pending|import-rules|rule add|rule remove|approve|reject|warnings|warn|kick|ban|unban|reset. Only you can approve or change official group rules.
Only your verified private chat can use owner controls. Check-in settings are personal and private.`);
    return true;
  }
  if (action === 'status') {
    const settings = await getBotSettings();
    const overrides = Object.values(settings.groupOverrides || {});
    await send(sock, chat, `Spi_tech status
All groups: ${settings.groupsEnabled === false ? 'OFF' : 'ON'}
All private chats: ${settings.privateEnabled ? 'ON' : 'OFF'}
AI mode: ${settings.aiMode || 'auto'}
Group overrides: ${overrides.filter(Boolean).length} ON, ${overrides.filter(v => !v).length} OFF`);
    return true;
  }
  if (action === 'start' || action === 'stop') {
    const enabled = action === 'start';
    const target = args.join(' ').trim();
    if (!target) {
      await updateBotSettings(s => ({ ...s, groupsEnabled: enabled, privateEnabled: enabled, groupOverrides: {} }));
      await send(sock, chat, `Spi_tech is now ${enabled ? 'ON' : 'PAUSED'} in all groups and private chats.`);
      return true;
    }
    if (target.toLowerCase() === 'private') {
      await updateBotSettings(s => ({ ...s, privateEnabled: enabled }));
      await send(sock, chat, `Spi_tech is now ${enabled ? 'ON' : 'OFF'} in all private chats.`);
      return true;
    }
    const resolved = await resolveGroup(sock, target, chat);
    if (!resolved) return true;
    await updateBotSettings(s => ({ ...s, groupOverrides: { ...(s.groupOverrides || {}), [resolved.id]: enabled } }));
    await send(sock, chat, `Spi_tech is now ${enabled ? 'ON' : 'OFF'} in "${resolved.group.subject}".`);
    return true;
  }
  if (action === 'core') {
    const requestedMode = (args[0] || 'status').toLowerCase();
    // Accept the owner's natural "clean" wording as an alias for "clear".
    const mode = requestedMode === 'clean' ? 'clear' : requestedMode;
    if (mode === 'status') {
      await send(sock, chat, formatAICoreStatus(await getAICoreState()));
      return true;
    }
    if (mode === 'memory' && (args[1] || '').toLowerCase() === 'journal') {
      try {
        const query = args.slice(2).join(' ').trim();
        const records = await searchCloudMemoryMessages({
          conversationId: 'spi-tech:autonomous-core',
          query,
          limit: 8,
          order: 'relevance'
        });
        if (!records.length) {
          await send(sock, chat, query
            ? 'No Autonomous Core journal entries matched that search.'
            : 'The Autonomous Core journal has no searchable entries yet.');
          return true;
        }
        const lines = records.map((record, index) => {
          let entry = {};
          try { entry = JSON.parse(record.text || '{}'); } catch {}
          const details = entry.details || {};
          const parts = [
            (index + 1) + '. ' + String(entry.event || 'journal event'),
            'Work item: ' + String(entry.workItemId || 'unknown')
          ];
          if (entry.proposalId) parts.push('Proposal: ' + String(entry.proposalId));
          if (details.component) parts.push('Component: ' + String(details.component));
          if (details.eventType) parts.push('Issue: ' + String(details.eventType));
          if (details.status) parts.push('Status: ' + String(details.status));
          if (details.verification) parts.push('Verification: ' + String(details.verification));
          if (details.title) parts.push('Title: ' + String(details.title).slice(0, 180));
          if (details.summary) parts.push('Summary: ' + String(details.summary).slice(0, 240));
          if (Array.isArray(details.sources) && details.sources.length) {
            parts.push('Sources: ' + details.sources.slice(0, 3).map((source) => String(source.title || source.url || 'source').slice(0, 100)).join('; '));
          }
          return parts.join('\n');
        });
        await send(sock, chat, 'Autonomous Core journal' + (query ? ' — ' + query : '') + '\n\n' + lines.join('\n\n'));
      } catch (error) {
        console.error('Autonomous Core journal search failed:', error.message);
        await send(sock, chat, 'The Autonomous Core journal could not be searched. Existing archived records were not changed.');
      }
      return true;
    }
    if (mode === 'memory') {
      try {
        const [configuration, archive] = await Promise.all([
          Promise.resolve(getCloudMemoryConfigurationStatus()),
          getCloudMemoryStatus()
        ]);
        const missing = configuration.missing.length ? '\nMissing: ' + configuration.missing.join(', ') : '';
        const bytes = Number(archive.archivedBytes || 0);
        await send(sock, chat, [
          'Cloud Monster Memory — Autonomous Core journal',
          'Provider: ' + (configuration.provider || 'not selected'),
          'Storage configured: ' + (archive.configured ? 'YES' : 'NO'),
          'Archived messages: ' + Number(archive.archivedMessages || 0),
          'Pending encrypted messages: ' + Number(archive.pendingMessages || 0),
          'Archive size: ' + bytes + ' bytes',
          'Private chat archive: ' + (archive.archivePrivateChats ? 'ON' : 'OFF')
        ].join('\n') + missing);
      } catch (error) {
        console.error('Cloud memory status failed:', error.message);
        await send(sock, chat, 'Cloud memory status could not be read. Check the storage configuration and database connection.');
      }
      return true;
    }
    if (mode === 'restart') {
      if ((args[1] || '').toLowerCase() !== 'confirm') {
        await send(sock, chat, `This restarts AI Core's planning cycle and makes the next scheduler tick eligible to start a fresh planning run. Saved proposals, approvals, and prepared patches are preserved. To proceed: ${prefix}core restart confirm`);
        return true;
      }
      try {
        const restarted = await restartAICorePlanning();
        await send(sock, chat, `AI Core planning cycle restarted at ${restarted.restartedAt}. Saved proposals and patches were preserved. The scheduler can begin a fresh planning cycle on its next tick.`);
      } catch (error) {
        console.error('AI Core restart failed:', error.message);
        await send(sock, chat, 'AI Core could not restart its planning cycle. Existing proposals were not intentionally changed.');
      }
      return true;
    }
    if (mode === 'clear') {
      if ((args[1] || '').toLowerCase() !== 'confirm') {
        const state = await getAICoreState();
        await send(sock, chat, `This permanently clears all ${state.proposals.length} saved AI Core proposal(s), including rejected/approved decisions and prepared patches. AI Core settings and its audit history remain. To proceed: ${prefix}core clear confirm`);
        return true;
      }
      try {
        const cleared = await clearAICoreProposals();
        await send(sock, chat, `AI Core clean slate created: cleared ${cleared.clearedCount} saved proposal(s). Saved proposals: ${cleared.state.proposals.length}. Settings and audit history were preserved; the next automatic planning cycle will follow the normal interval.`);
      } catch (error) {
        console.error('AI Core proposal clear failed:', error.message);
        await send(sock, chat, 'AI Core could not clear its saved proposals. No intentional changes were made.');
      }
      return true;
    }
    if (mode === 'plan') {
      try {
        const proposal = await createAICoreProposal();
        if (!proposal) {
          await send(sock, chat, 'I could not create a valid proposal. Check the configured AI provider; nothing was changed.');
        } else if (!isAICoreCodePreparationConfigured()) {
          await send(sock, chat, `Proposal [${proposal.id}] saved. Isolated sandbox configuration is still required before code preparation can start.`);
        } else {
          await queueAICoreProposalPreparation(proposal.id);
          await send(sock, chat, `Proposal [${proposal.id}] saved and queued for isolated code preparation. I'll notify you only after its patch has been tested.`);
        }
      } catch (error) {
        console.error('AI Core planning failed:', error.message);
        await send(sock, chat, 'AI Core planning failed temporarily. No live code was changed.');
      }
      return true;
    }
    if (mode === 'proposals') {
      const state = await getAICoreState();
      const lines = state.proposals.slice(0, 10).map((item) => `[${item.id}] ${item.title} — ${item.status}${item.codePreparation?.status ? ` (tests: ${item.codePreparation.status})` : ''}`);
      await send(sock, chat, lines.length ? `Recent AI Core proposals:\n${lines.join('\n')}\nUse ${prefix}core diff <id> to inspect a patch.` : 'No AI Core proposals have been saved yet.');
      return true;
    }
    if (mode === 'diff') {
      const proposal = await getAICoreProposal(args[1]);
      if (!proposal?.codePreparation?.patch) {
        await send(sock, chat, 'No prepared patch is available for that proposal.');
        return true;
      }
      const diff = formatAICoreProposalDiff(proposal);
      for (let offset = 0; offset < diff.length; offset += 3000) {
        await send(sock, chat, diff.slice(offset, offset + 3000));
      }
      return true;
    }
    if (mode === 'retry') {
      const id = args[1] || '';
      if (!id) {
        await send(sock, chat, `Usage: ${prefix}core retry <proposal-id>`);
        return true;
      }
      const queued = await queueAICoreProposalPreparation(id);
      await send(sock, chat, queued
        ? `Proposal [${id}] queued for a fresh isolated patch and test run. I'll notify you when it is ready.`
        : `Proposal [${id}] could not be queued. Check its status with ${prefix}core proposals.`);
      return true;
    }
    if (mode === 'approve' || mode === 'reject') {
      const id = args[1] || '';
      if (!id) {
        await send(sock, chat, `Usage: ${prefix}core ${mode} <proposal-id>`);
        return true;
      }
      const decision = mode === 'approve' ? 'approved_for_manual_work' : 'rejected';
      const updated = await decideAICoreProposal(id, decision);
      await send(sock, chat, updated
        ? mode === 'approve'
          ? `Proposal [${id}] approved for manual work. Nothing was executed or deployed.`
          : `Proposal [${id}] rejected.`
        : `I could not find a pending proposal [${id}].`);
      return true;
    }
    await send(sock, chat, `Use: ${prefix}core status|memory|plan|proposals|restart confirm|clear confirm|diff <id>|retry <id>|approve <id>|reject <id>`);
    return true;
  }
  if (action === 'ai') {
    const mode = (args[0] || 'status').toLowerCase();
    const settings = await getBotSettings();
    if (mode === 'status') {
      await send(sock, chat, `AI mode: ${settings.aiMode || 'auto'} (auto = Groq first, Gemini backup; optional OpenRouter last).`);
      return true;
    }
    if (!['auto','groq','gemini'].includes(mode)) {
      await send(sock, chat, `Choose: ${prefix}ai auto, ${prefix}ai groq, or ${prefix}ai gemini.`);
      return true;
    }
    await updateBotSettings(s => ({ ...s, aiMode: mode }));
    await send(sock, chat, `AI mode saved: ${mode}.${mode === 'auto' ? ' Groq first, Gemini backup.' : mode === 'groq' ? ' Groq only.' : ' Gemini only.'}`);
    return true;
  }
  if (action === 'groups') {
    let groups;
    try { groups = await listGroups(sock); }
    catch (error) { console.error('Owner groups command failed:', error.message); await send(sock, chat, 'I could not load groups right now.'); return true; }
    const rows = Object.values(groups).map(g => `• ${g.subject || '(unnamed group)'}`).sort();
    await send(sock, chat, rows.length ? `Your groups ( ${rows.length} ):\n${rows.join('\n')}\n\nUse ${prefix}group <exact group name> for controls.` : 'Spi_tech is not currently in any groups.');
    return true;
  }
  if (action === 'group') {
    try { await groupCommand(sock, chat, prefix, args); }
    catch (error) { console.error('Owner group command failed:', error.message); await send(sock, chat, 'That group action failed. Check the group name and my admin permissions, then try again.'); }
    return true;
  }
  if (['groupinfo','memory','learned','resetgroup'].includes(action)) {
    const name = args.join(' ').replace(/\s+confirm$/i, '').trim();
    if (!name) { await send(sock, chat, `Usage: ${prefix}${action} <exact group name>`); return true; }
    const resolved = await resolveGroup(sock, name, chat);
    if (!resolved) return true;
    if (action === 'groupinfo') {
      const metadata = await sock.groupMetadata(resolved.id);
      const settings = await getBotSettings();
      const enabled = Object.hasOwn(settings.groupOverrides || {}, resolved.id) ? settings.groupOverrides[resolved.id] : settings.groupsEnabled !== false;
      const bans = await getBans(resolved.id);
      await send(sock, chat, `Group: ${resolved.group.subject}
Members: ${metadata.participants?.length || 0}
Spi_tech: ${enabled ? 'ON' : 'OFF'}
Description: ${metadata.desc || 'not set'}
Bot-managed bans: ${Object.keys(bans).length}`);
      return true;
    }
    if (action === 'memory') { await send(sock, chat, await groupMemory(resolved.id)); return true; }
    if (action === 'learned') { await send(sock, chat, `Learned words: ${(await getGroupStyle(resolved.id)).join(', ') || 'none'}`); return true; }
    if (action === 'resetgroup') {
      if (!args.join(' ').toLowerCase().endsWith(' confirm')) {
        await send(sock, chat, `This clears all stored warnings, learned words, bot-managed bans and group settings for "${resolved.group.subject}". Confirm with ${prefix}resetgroup ${resolved.group.subject} confirm.`);
        return true;
      }
      await resetGroupData(resolved.id);
      await send(sock, chat, `Stored data reset for "${resolved.group.subject}".`);
      return true;
    }
  }
  if (action === 'features') {
    await send(sock, chat, `Spi_tech features
• WhatsApp group and private chat replies
• Owner controls and per-group enable/disable
• Group tone and learned vocabulary
• Warnings, one-time kicks and bot-managed rejoin bans
• Groq/Gemini AI selection with automatic fallback mode
• Group context, direct reply threads and idle conversation
• Group memory inspection, admin-saved notes and reset
• Private owner dashboard (when configured)
Note: group chat transcripts are held temporarily in RAM, not saved as permanent transcripts.`);
    return true;
  }
  return false;
}
