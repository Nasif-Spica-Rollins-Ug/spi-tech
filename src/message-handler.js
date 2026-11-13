import { containsLink, isLikelySpam, warnMember, removeMember, getWarningCount } from './moderation.js';
import { learnWords, setGroupTone, clearLearnedStyle } from './store.js';
import { think } from './brain.js';

const prefix = process.env.BOT_PREFIX || '!';
const bool = (value) => String(value).toLowerCase() === 'true';

function getText(message) {
  const m = message.message || {};
  return m.conversation
    || m.extendedTextMessage?.text
    || m.imageMessage?.caption
    || m.videoMessage?.caption
    || '';
}

async function getGroupRoles(sock, groupId, sender) {
  const metadata = await sock.groupMetadata(groupId);
  const participant = metadata.participants.find((p) => p.id === sender);
  const isAdmin = Boolean(participant?.admin);
  const botId = sock.user?.id?.split(':')[0] + '@s.whatsapp.net';
  const bot = metadata.participants.find((p) => p.id === botId);
  return { isAdmin, botIsAdmin: Boolean(bot?.admin) };
}

export async function handleMessage(sock, message) {
  const remoteJid = message.key?.remoteJid;
  const sender = message.key?.participant || message.key?.remoteJid;
  if (!remoteJid?.endsWith('@g.us') || !sender || message.key?.fromMe) return;

  const text = getText(message).trim();
  if (!text) return;

  const { isAdmin, botIsAdmin } = await getGroupRoles(sock, remoteJid, sender);
  const isCommand = text.startsWith(prefix);
  const isMentioned = (message.message?.extendedTextMessage?.contextInfo?.mentionedJid || [])
    .some((id) => id.includes(sock.user?.id?.split(':')[0] || '___'));

  // Group language learning stores aggregate word counts, never raw messages.
  if (!isCommand) await learnWords(remoteJid, text);

  // Moderation excludes admins.
  if (!isAdmin && !isCommand) {
    if (bool(process.env.AUTO_REMOVE_LINKS ?? 'true') && containsLink(text)) {
      if (botIsAdmin) {
        await sock.sendMessage(remoteJid, { delete: message.key });
        await warnMember(sock, remoteJid, sender, 'Unapproved link');
      } else {
        await sock.sendMessage(remoteJid, { text: 'I detected a link, but I need admin permissions to remove it.' });
      }
      return;
    }

    if (bool(process.env.AUTO_REMOVE_SPAM ?? 'true') && isLikelySpam(text)) {
      if (botIsAdmin) {
        await sock.sendMessage(remoteJid, { delete: message.key });
        await warnMember(sock, remoteJid, sender, 'Possible spam');
      }
      return;
    }
  }

  if (isCommand) {
    const [command, ...args] = text.slice(prefix.length).trim().split(/\s+/);
    const mentioned = message.message?.extendedTextMessage?.contextInfo?.mentionedJid || [];
    const target = mentioned[0];

    if (command === 'help') {
      return sock.sendMessage(remoteJid, {
        text: `Commands:\n${prefix}help\n${prefix}ask your question\n${prefix}warnings @member\n${prefix}warn @member [reason] (admin)\n${prefix}kick @member (admin)\n${prefix}ban @member (admin)\n${prefix}tone adaptive|funny|calm|direct (admin)\n${prefix}clearstyle (admin)`
      });
    }

    if (command === 'ask') {
      const answer = await think(remoteJid, args.join(' '));
      return sock.sendMessage(remoteJid, { text: answer });
    }

    if (command === 'tone') {
      if (!isAdmin) return sock.sendMessage(remoteJid, { text: 'Only group admins can change my group tone.' });
      const tone = (args[0] || '').toLowerCase();
      if (!['adaptive', 'funny', 'calm', 'direct'].includes(tone)) {
        return sock.sendMessage(remoteJid, { text: `Choose: ${prefix}tone adaptive, funny, calm, or direct` });
      }
      await setGroupTone(remoteJid, tone);
      return sock.sendMessage(remoteJid, { text: `My conversation tone for this group is now: ${tone}.` });
    }

    if (command === 'clearstyle') {
      if (!isAdmin) return sock.sendMessage(remoteJid, { text: 'Only group admins can clear learned group-style words.' });
      await clearLearnedStyle(remoteJid);
      return sock.sendMessage(remoteJid, { text: 'Learned group-style word counts have been cleared.' });
    }

    if (command === 'warnings' && target) {
      const count = await getWarningCount(remoteJid, target);
      return sock.sendMessage(remoteJid, { text: `@${target.split('@')[0]} has ${count} warning(s).`, mentions: [target] });
    }

    if (['warn', 'kick', 'ban'].includes(command)) {
      if (!isAdmin) return sock.sendMessage(remoteJid, { text: 'Only group admins can use that command.' });
      if (!target) return sock.sendMessage(remoteJid, { text: `Mention a member. Example: ${prefix}${command} @member` });
      if (target === sender) return sock.sendMessage(remoteJid, { text: 'You cannot target yourself.' });
      if (!botIsAdmin) return sock.sendMessage(remoteJid, { text: 'Please make me a group admin before using moderation actions.' });

      if (command === 'warn') {
        const reason = args.slice(1).join(' ') || 'Admin warning';
        await warnMember(sock, remoteJid, target, reason);
      } else {
        await removeMember(sock, remoteJid, target);
        await sock.sendMessage(remoteJid, { text: `Member removed by an admin command: ${command}.` });
      }
      return;
    }

    return;
  }

  // Only reply when mentioned or addressed by the configured bot name.
  const name = (process.env.BOT_NAME || 'Spi_tech').toLowerCase();
  if (isMentioned || text.toLowerCase().startsWith(name.toLowerCase())) {
    const cleaned = text.replace(new RegExp(`^${name}[,: ]*`, 'i'), '');
    const answer = await think(remoteJid, cleaned || text);
    await sock.sendMessage(remoteJid, { text: answer });
  }
}
