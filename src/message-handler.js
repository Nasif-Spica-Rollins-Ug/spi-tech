
import {
  containsLink,
  isLikelySpam,
  warnMember,
  removeMember,
  getWarningCount
} from './moderation.js';

import {
  learnWords,
  setGroupTone,
  clearLearnedStyle,
  addBan,
  removeBan,
  isBanned
} from './store.js';

import { think, rememberGroupMessage } from './brain.js';

const prefix = process.env.BOT_PREFIX || '!';
const bool = (value) => String(value).toLowerCase() === 'true';

const idleTimers = new Map();
const lastActivity = new Map();
const idleCooldowns = new Map();

const IDLE_MINUTES = Math.max(
  1,
  Number(process.env.IDLE_CHAT_MINUTES || 5)
);

const IDLE_COOLDOWN_MINUTES = Math.max(
  1,
  Number(process.env.IDLE_CHAT_COOLDOWN_MINUTES || 60)
);

function getText(message) {
  const m = message.message || {};

  return m.conversation
    || m.extendedTextMessage?.text
    || m.imageMessage?.caption
    || m.videoMessage?.caption
    || m.documentMessage?.caption
    || '';
}

function normalizeJid(value) {
  if (typeof value !== 'string' || !value) return null;

  return value
    .toLowerCase()
    .replace(/:\d+(?=@)/, '');
}

function identityKeys(...values) {
  const keys = new Set();

  for (const value of values.flat(Infinity)) {
    if (typeof value !== 'string') continue;

    const normalized = normalizeJid(value);
    if (normalized) keys.add(normalized);
  }

  return keys;
}

function participantKeys(participant) {
  return identityKeys(
    participant?.id,
    participant?.jid,
    participant?.lid,
    participant?.phoneNumber
  );
}

function identitiesMatch(first, second) {
  for (const key of first) {
    if (second.has(key)) return true;
  }

  return false;
}

function getBotKeys(sock) {
  return identityKeys(
    sock.user?.id,
    sock.user?.lid,
    sock.user?.phoneNumber
  );
}

// Temporary diagnostic helper.
function maskJid(value) {
  if (typeof value !== 'string') return null;

  const [number, domain] = value.split('@');

  return `${String(number).slice(-3)}@${domain || 'unknown'}`;
}

// Admin detection with diagnostic logging.
async function getGroupRoles(sock, groupId, sender) {
  try {
    const metadata = await sock.groupMetadata(groupId);
    const participants = metadata.participants || [];

    const senderKeys = identityKeys(sender);
    const botKeys = getBotKeys(sock);

    const senderParticipant = participants.find((participant) =>
      identitiesMatch(participantKeys(participant), senderKeys)
    );

    const botParticipant = participants.find((participant) =>
      identitiesMatch(participantKeys(participant), botKeys)
    );

    console.log('Spi_tech admin identity diagnostic:', {
      bot: {
        id: maskJid(sock.user?.id),
        lid: maskJid(sock.user?.lid),
        phoneNumber: maskJid(sock.user?.phoneNumber)
      },
      botMatched: Boolean(botParticipant),
      botIsAdmin: Boolean(botParticipant?.admin),
      adminParticipants: participants
        .filter((participant) => participant.admin)
        .map((participant) => ({
          id: maskJid(participant.id),
          lid: maskJid(participant.lid),
          phoneNumber: maskJid(participant.phoneNumber),
          admin: participant.admin
        }))
    });

    return {
      isAdmin: Boolean(senderParticipant?.admin),
      botIsAdmin: Boolean(botParticipant?.admin),
      participants
    };
  } catch (error) {
    console.error('Spi_tech group metadata error:', error.message);

    return {
      isAdmin: false,
      botIsAdmin: false,
      participants: []
    };
  }
}

function clearIdleTimer(groupId) {
  const timer = idleTimers.get(groupId);

  if (timer) clearTimeout(timer);

  idleTimers.delete(groupId);
}

function scheduleIdleConversation(sock, groupId) {
  clearIdleTimer(groupId);

  const activityAt = lastActivity.get(groupId);

  const timer = setTimeout(async () => {
    idleTimers.delete(groupId);

    if (lastActivity.get(groupId) !== activityAt) return;

    const lastProactive = idleCooldowns.get(groupId) || 0;
    const cooldownMs = IDLE_COOLDOWN_MINUTES * 60 * 1000;

    if (Date.now() - lastProactive < cooldownMs) return;

    try {
      const answer = await think(groupId, '', {
        proactive: true,
        alreadyInContext: true
      });

      if (!answer || lastActivity.get(groupId) !== activityAt) return;

      await sock.sendMessage(groupId, { text: answer });
      idleCooldowns.set(groupId, Date.now());
    } catch (error) {
      console.error('Spi_tech idle conversation error:', error.message);
    }
  }, IDLE_MINUTES * 60 * 1000);

  idleTimers.set(groupId, timer);
}

export function clearIdleTimers() {
  for (const timer of idleTimers.values()) {
    clearTimeout(timer);
  }

  idleTimers.clear();
}

export async function handleMessage(sock, message) {
  const remoteJid = message.key?.remoteJid;
  const sender = message.key?.participant || message.key?.remoteJid;

  if (
    !remoteJid?.endsWith('@g.us') ||
    !sender ||
    message.key?.fromMe
  ) {
    return;
  }

  clearIdleTimer(remoteJid);
  lastActivity.set(remoteJid, Date.now());

  const text = getText(message).trim();

  if (!text) return;

  const isCommand = text.startsWith(prefix);

  const {
    isAdmin,
    botIsAdmin,
    participants
  } = await getGroupRoles(sock, remoteJid, sender);

  const botKeys = getBotKeys(sock);

  const mentionedJids =
    message.message?.extendedTextMessage?.contextInfo?.mentionedJid || [];

  const isMentioned = mentionedJids.some((id) =>
    identitiesMatch(identityKeys(id), botKeys)
  );

  if (!isCommand) {
    await learnWords(remoteJid, text);
  }

  // Automatic moderation.
  if (!isAdmin && !isCommand) {
    if (
      bool(process.env.AUTO_REMOVE_LINKS ?? 'true') &&
      containsLink(text)
    ) {
      if (botIsAdmin) {
        await sock.sendMessage(remoteJid, { delete: message.key });
        await warnMember(sock, remoteJid, sender, 'Unapproved link');
      } else {
        await sock.sendMessage(remoteJid, {
          text: 'I detected a link, but I need admin permissions to remove it.'
        });
      }

      return;
    }

    if (
      bool(process.env.AUTO_REMOVE_SPAM ?? 'true') &&
      isLikelySpam(text)
    ) {
      if (botIsAdmin) {
        await sock.sendMessage(remoteJid, { delete: message.key });
        await warnMember(sock, remoteJid, sender, 'Possible spam');
      }

      return;
    }
  }

  // Commands.
  if (isCommand) {
    const [rawCommand, ...args] = text
      .slice(prefix.length)
      .trim()
      .split(/\s+/);

    const command = (rawCommand || '').toLowerCase();
    const target = mentionedJids[0];

    if (command === 'help') {
      return sock.sendMessage(remoteJid, {
        text:
          `Commands:\n` +
          `${prefix}help\n` +
          `${prefix}ask your question\n` +
          `${prefix}warnings @member\n` +
          `${prefix}warn @member [reason] (admin)\n` +
          `${prefix}kick @member (admin)\n` +
          `${prefix}ban @member (admin)\n` +
          `${prefix}unban @member (admin)\n` +
          `${prefix}tone adaptive|funny|calm|direct (admin)\n` +
          `${prefix}clearstyle (admin)`
      });
    }

    if (command === 'ask') {
      const question = args.join(' ').trim();

      if (!question) {
        return sock.sendMessage(remoteJid, {
          text: `Add a question after ${prefix}ask.`
        });
      }

      const answer = await think(remoteJid, question);

      if (answer) {
        return sock.sendMessage(remoteJid, { text: answer });
      }

      return;
    }

    if (command === 'tone') {
      if (!isAdmin) {
        return sock.sendMessage(remoteJid, {
          text: 'Only group admins can change my group tone.'
        });
      }

      const tone = (args[0] || '').toLowerCase();

      if (!['adaptive', 'funny', 'calm', 'direct'].includes(tone)) {
        return sock.sendMessage(remoteJid, {
          text: `Choose: ${prefix}tone adaptive, funny, calm, or direct`
        });
      }

      await setGroupTone(remoteJid, tone);

      return sock.sendMessage(remoteJid, {
        text: `My conversation tone for this group is now: ${tone}.`
      });
    }

    if (command === 'clearstyle') {
      if (!isAdmin) {
        return sock.sendMessage(remoteJid, {
          text: 'Only group admins can clear learned group-style words.'
        });
      }

      await clearLearnedStyle(remoteJid);

      return sock.sendMessage(remoteJid, {
        text: 'Learned group-style word counts have been cleared.'
      });
    }

    if (command === 'warnings' && target) {
      const count = await getWarningCount(remoteJid, target);

      return sock.sendMessage(remoteJid, {
        text: `@${target.split('@')[0]} has ${count} warning(s).`,
        mentions: [target]
      });
    }

    if (['warn', 'kick', 'ban', 'unban'].includes(command)) {
      if (!isAdmin) {
        return sock.sendMessage(remoteJid, {
          text: 'Only group admins can use that command.'
        });
      }

      if (!target) {
        return sock.sendMessage(remoteJid, {
          text: `Mention a member. Example: ${prefix}${command} @member`
        });
      }

      const targetKeys = identityKeys(target);

      const botIsTarget = identitiesMatch(targetKeys, botKeys);
      const senderIsTarget = identitiesMatch(
        targetKeys,
        identityKeys(sender)
      );

      if (botIsTarget || senderIsTarget) {
        return sock.sendMessage(remoteJid, {
          text: 'You cannot target yourself or the bot.'
        });
      }

      if (!botIsAdmin) {
        return sock.sendMessage(remoteJid, {
          text: 'Please make me a group admin before using moderation actions.'
        });
      }

      const targetParticipant = participants.find((participant) =>
        identitiesMatch(participantKeys(participant), targetKeys)
      );

      const storedKeys = new Set([
        ...targetKeys,
        ...participantKeys(targetParticipant)
      ]);

      if (command === 'warn') {
        const reason = args.slice(1).join(' ') || 'Admin warning';
        await warnMember(sock, remoteJid, target, reason);
        return;
      }

      if (command === 'unban') {
        let removed = false;

        for (const key of storedKeys) {
          removed = (await removeBan(remoteJid, key)) || removed;
        }

        return sock.sendMessage(remoteJid, {
          text: removed
            ? `The bot-managed ban has been lifted for @${target.split('@')[0]}.`
            : 'That member was not on my bot-managed ban list.',
          mentions: [target]
        });
      }

      if (command === 'ban') {
        for (const key of storedKeys) {
          await addBan(remoteJid, key, 'Admin-issued ban');
        }
      }

      try {
        await removeMember(sock, remoteJid, target);

        return sock.sendMessage(remoteJid, {
          text: command === 'ban'
            ? `@${target.split('@')[0]} has been removed and added to my ban list. I will remove them again if they rejoin.`
            : `@${target.split('@')[0]} has been removed from the group.`,
          mentions: [target]
        });
      } catch (error) {
        console.error(`Spi_tech ${command} error:`, error.message);

        return sock.sendMessage(remoteJid, {
          text: command === 'ban'
            ? 'I saved the ban, but could not remove the member. Check my admin permissions.'
            : 'I could not remove that member. Check my admin permissions.'
        });
      }
    }

    return;
  }

  // Remember ordinary group messages in temporary memory.
  rememberGroupMessage(remoteJid, text);

  scheduleIdleConversation(sock, remoteJid);

  const botName = (process.env.BOT_NAME || 'Spi_tech').toLowerCase();
  const lowerText = text.toLowerCase();
  const addressedByName = lowerText.startsWith(botName);

  if (isMentioned || addressedByName) {
    const cleaned = addressedByName
      ? text.slice(botName.length).replace(/^[,: ]+/, '')
      : text;

    const answer = await think(remoteJid, cleaned || text, {
      alreadyInContext: true
    });

    if (answer) {
      await sock.sendMessage(remoteJid, { text: answer });
    }
  }
}

// Enforce bot-managed bans when members rejoin.
export async function handleParticipantUpdate(sock, update) {
  const groupId = update?.id;
  const action = update?.action;
  const joinedParticipants = update?.participants || [];

  if (!groupId?.endsWith('@g.us') || action !== 'add') return;

  try {
    const metadata = await sock.groupMetadata(groupId);
    const botKeys = getBotKeys(sock);

    const botParticipant = (metadata.participants || []).find(
      (participant) =>
        identitiesMatch(participantKeys(participant), botKeys)
    );

    if (!botParticipant?.admin) return;

    for (const participantId of joinedParticipants) {
      const joinedKeys = identityKeys(participantId);

      const member = (metadata.participants || []).find(
        (participant) =>
          identitiesMatch(participantKeys(participant), joinedKeys)
      );

      const allKeys = new Set([
        ...joinedKeys,
        ...participantKeys(member)
      ]);

      let banned = false;

      for (const key of allKeys) {
        if (await isBanned(groupId, key)) {
          banned = true;
          break;
        }
      }

      if (!banned) continue;

      const memberJid = member?.id || participantId;

      console.log(
        'Spi_tech: Removing a member on the bot-managed ban list.'
      );

      try {
        await removeMember(sock, groupId, memberJid);
      } catch (error) {
        console.error(
          'Spi_tech could not enforce a rejoin ban:',
          error.message
        );
      }
    }
  } catch (error) {
    console.error(
      'Spi_tech participant update error:',
      error.message
    );
  }
}
t.',
          mentions: [target]
        });
      }

      if (command === 'ban') {
        for (const key of storedKeys) {
          await addBan(remoteJid, key, 'Admin-issued ban');
        }
      }

      try {
        await removeMember(sock, remoteJid, target);

        return sock.sendMessage(remoteJid, {
          text: command === 'ban'
            ? `@${target.split('@')[0]} has been removed and added to my ban list. I will remove them again if they rejoin.`
            : `@${target.split('@')[0]} has been removed from the group.`,
          mentions: [target]
        });
      } catch (error) {
        console.error(`Spi_tech ${command} error:`, error.message);

        return sock.sendMessage(remoteJid, {
          text: command === 'ban'
            ? 'I saved the ban, but could not remove the member. Check my admin permissions.'
            : 'I could not remove that member. Check my admin permissions.'
        });
      }
    }

    // Unknown commands are ignored; they do not trigger AI replies.
    return;
  }

  // Save ordinary human conversation in temporary context.
  rememberGroupMessage(remoteJid, text);

  // Only ordinary conversation can start a fresh idle timer.
  scheduleIdleConversation(sock, remoteJid);

  const botName = (process.env.BOT_NAME || 'Spi_tech').toLowerCase();
  const lowerText = text.toLowerCase();
  const addressedByName = lowerText.startsWith(botName);

  if (isMentioned || addressedByName) {
    const cleaned = addressedByName
      ? text.slice(botName.length).replace(/^[,: ]+/, '')
      : text;

    const answer = await think(remoteJid, cleaned || text, {
      alreadyInContext: true
    });

    if (answer) {
      await sock.sendMessage(remoteJid, { text: answer });
    }
  }
}

// Called when WhatsApp reports that members have joined a group.
export async function handleParticipantUpdate(sock, update) {
  const groupId = update?.id;
  const action = update?.action;
  const participants = update?.participants || [];

  if (!groupId?.endsWith('@g.us') || action !== 'add') return;

  try {
    const metadata = await sock.groupMetadata(groupId);
    const botKeys = getBotKeys(sock);

    const botParticipant = (metadata.participants || []).find(
      (participant) =>
        identitiesMatch(participantKeys(participant), botKeys)
    );

    if (!botParticipant?.admin) return;

    for (const participantId of participants) {
      const joinedKeys = identityKeys(participantId);

      const member = (metadata.participants || []).find(
        (participant) =>
          identitiesMatch(participantKeys(participant), joinedKeys)
      );

      const allKeys = new Set([
        ...joinedKeys,
        ...participantKeys(member)
      ]);

      let banned = false;

      for (const key of allKeys) {
        if (await isBanned(groupId, key)) {
          banned = true;
          break;
        }
      }

      if (!banned) continue;

      const memberJid =
        member?.id || participantId;

      console.log('Spi_tech: Removing a member on the bot-managed ban list.');

      try {
        await removeMember(sock, groupId, memberJid);
      } catch (error) {
        console.error(
          'Spi_tech could not enforce a rejoin ban:',
          error.message
        );
      }
    }
  } catch (error) {
    console.error('Spi_tech participant update error:', error.message);
  }
         }
