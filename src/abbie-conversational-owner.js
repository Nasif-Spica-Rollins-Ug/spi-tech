// Conversational owner interface for Abbie.
// This translates explicit natural-language requests into existing, allowlisted
// owner operations. It never grants authority: the caller must already have
// verified the sender as the owner in a private chat.
const pendingConfirmations = new Map();
const CONFIRMATION_TTL_MS = 2 * 60 * 1000;

const normalize = (value) => String(value || '')
  .normalize('NFKC')
  .replace(/[\u200B-\u200D\u2060\uFEFF]/g, '')
  .replace(/\p{Cf}/gu, '')
  .replace(/[\u00A0\u2000-\u200A\u202F\u205F\u3000]/g, ' ')
  .trim()
  .replace(/\s+/g, ' ');

function cleanRequest(input) {
  return normalize(input)
    .replace(/^(?:abbie[, ]+)+/i, '')
    .replace(/^(?:please[, ]+|could you[, ]+|can you[, ]+|would you[, ]+|i need you to[, ]+|i want you to[, ]+|help me[, ]+)/i, '')
    .replace(/[.!?]+$/g, '')
    .trim();
}

const dangerous = (command) => /^(?:stop(?:\s|$)|group\s+.+\s+(?:reset|kick|ban|unban|warn|rule remove|approve|reject)|resetgroup\s|core\s+(?:clear|clean|restart|approve|reject)|abbie-profile\s+reset|vault\s+(?:remove|key\s+(?:create|revoke))|phone\s+(?:lock|unlock|call|app|alarm|timer))/i.test(command);

function confirmationLabel(command) {
  if (/^group\s+.+\s+reset/i.test(command) || /^resetgroup/i.test(command)) return 'clear the selected group’s stored records and settings';
  if (/^core\s+(?:clear|clean)/i.test(command)) return 'permanently clear saved AI Core proposals and prepared patches';
  if (/^core\s+restart/i.test(command)) return 'restart AI Core’s planning cycle';
  if (/^abbie-profile\s+reset/i.test(command)) return 'restore Abbie’s original character-profile defaults';
  if (/^vault\s+key\s+(?:create|revoke)/i.test(command)) return 'change the selected private-vault access password';
  if (/^vault\s+remove/i.test(command)) return 'remove the selected private-vault record';
  if (/^group\s+.+\s+(?:kick|ban|unban|warn|approve|reject)/i.test(command)) return 'apply the requested group moderation or rule-approval action';
  if (/^phone\s+(?:lock|unlock)/i.test(command)) return 'change the paired phone’s screen lock state';
  if (/^phone\s+(?:call|app|alarm|timer)/i.test(command)) return 'send the requested action to the paired phone';
  if (/^stop/i.test(command)) return 'pause Spi_tech across the requested chats';
  return 'make this change';
}

const PROFILE_FIELD_ALIASES = Object.freeze({
  'favourite colour': 'preferences.favouriteColour',
  'favorite color': 'preferences.favouriteColour',
  'favourite food': 'preferences.foodPreference',
  'favorite food': 'preferences.foodPreference',
  'food preference': 'preferences.foodPreference',
  'music preference': 'preferences.musicPreference',
  'favourite drink': 'preferences.favouriteDrink',
  'favorite drink': 'preferences.favouriteDrink',
  'favourite artist': 'preferences.favouriteArtist',
  'favorite artist': 'preferences.favouriteArtist',
  'favourite song': 'preferences.favouriteSong',
  'favorite song': 'preferences.favouriteSong',
  'entertainment interests': 'preferences.entertainment',
  'hobbies': 'preferences.hobbies',
  'conversation topics': 'preferences.conversationTopics',
  'personality qualities': 'personality.qualities',
  'communication style': 'personality.communication',
  'opinions': 'personality.opinions',
  'problem solving style': 'personality.problemSolving',
  'humour': 'humour',
  'humor': 'humour',
  'values': 'values',
  'emotional expression': 'emotionalExpression.variation',
  'greeting style': 'socialBehaviour.greetings',
  'how you treat rude people': 'socialBehaviour.rudePeople',
  'growth goals': 'growth.goals',
  'interests': 'growth.interests',
  'creative interests': 'creativity'
});

function matchNaturalRequest(value) {
  let match;

  if (/^(?:help|i need some assistance|i need help|help me with something|can you assist me|what can you do|what are you able to do|show your capabilities|explain your controls)$/i.test(value)) {
    return { help: true };
  }
  if (/^(?:status|how are you running|how is the system|check the system|check your status|system status)$/i.test(value)) return { command: 'status' };
  if (/^(?:which groups|show my groups|list my groups|what groups are you in)$/i.test(value)) return { command: 'groups' };
  if (/^(?:ai status|which ai model are you using|what ai model are you using)$/i.test(value)) return { command: 'ai status' };
  if (/^(?:show|tell me) (?:your )?(?:character )?profile$/i.test(value) || /^what are your preferences$/i.test(value)) return { command: 'abbie-profile show' };
  if (/^(?:show|tell me) (?:the )?features$/i.test(value)) return { command: 'features' };
  if ((match = value.match(/^(?:pair|connect) (?:my )?(?:phone|android) (?:with abbie )?(?:using|with) (\\d{8})$/i))) return { command: 'pair-device ' + match[1] };

  if (/^(?:pause|stop|turn off|disable) spi[_ -]?tech(?: everywhere| in all chats)?$/i.test(value)) return { command: 'stop' };
  if (/^(?:resume|start|turn on|enable) spi[_ -]?tech(?: everywhere| in all chats)?$/i.test(value)) return { command: 'start' };
  if (/^(?:pause|stop|turn off|disable) (?:all )?private (?:chat )?replies$/i.test(value)) return { command: 'stop private' };
  if (/^(?:resume|start|turn on|enable) (?:all )?private (?:chat )?replies$/i.test(value)) return { command: 'start private' };

  if ((match = value.match(/^(?:switch|change|set) (?:the )?ai(?: model| provider)? to (auto|groq|gemini)$/i))) return { command: 'ai ' + match[1].toLowerCase() };

  if (/^(?:show|check) (?:uganda )?news (?:settings|status)$/i.test(value)) return { command: 'news status' };
  if (/^(?:turn on|enable|start) (?:uganda )?news monitoring$/i.test(value)) return { command: 'news on' };
  if (/^(?:turn off|disable|stop) (?:uganda )?news monitoring$/i.test(value)) return { command: 'news off' };
  if (/^(?:turn on|enable) (?:uganda )?news alerts$/i.test(value)) return { command: 'news alerts on' };
  if (/^(?:turn off|disable) (?:uganda )?news alerts$/i.test(value)) return { command: 'news alerts off' };
  if (/^(?:get|fetch|give me|show me) (?:the )?(?:latest )?(?:uganda )?news(?: briefing)?$/i.test(value)) return { command: 'news now' };

  if (/^(?:turn on|enable|start) (?:my )?check ins$/i.test(value)) return { checkins: 'on' };
  if (/^(?:turn off|disable|stop) (?:my )?check ins$/i.test(value)) return { checkins: 'off' };
  if (/^(?:show|check) (?:my )?check in settings|check in status$/i.test(value)) return { checkins: 'status' };

  if (/^(?:show|tell me) (?:the )?ai core status$/i.test(value)) return { command: 'core status' };
  if (/^(?:make|create|prepare) an? (?:ai core )?(?:improvement )?proposal$/i.test(value) || /^let ai core plan$/i.test(value)) return { command: 'core plan' };
  if (/^(?:show|list) (?:the )?(?:recent )?ai core proposals$/i.test(value)) return { command: 'core proposals' };
  if ((match = value.match(/^(?:show|inspect) (?:the )?(?:patch|diff) for (?:proposal )?([a-z0-9_-]+)$/i))) return { command: 'core diff ' + match[1] };
  if ((match = value.match(/^(?:retry|prepare again) (?:proposal )?([a-z0-9_-]+)$/i))) return { command: 'core retry ' + match[1] };
  if ((match = value.match(/^(approve|reject) (?:proposal )?([a-z0-9_-]+)$/i))) return { command: 'core ' + match[1].toLowerCase() + ' ' + match[2] };
  if (/^(?:restart|reset) ai core planning$/i.test(value)) return { command: 'core restart' };
  if (/^(?:clear|delete) (?:all )?(?:saved )?ai core proposals$/i.test(value)) return { command: 'core clear' };

  if (/^(?:ring|find|locate) (?:my )?phone$/i.test(value)) return { command: 'phone ring' };
  if (/^(?:stop|silence) (?:the )?(?:phone )?ringing$/i.test(value)) return { command: 'phone stop' };
  if (/^(?:lock|unlock) (?:my )?phone$/i.test(value)) return { command: 'phone ' + value.toLowerCase().split(' ')[0] };
  if (/^(?:turn up|increase) (?:the )?volume$/i.test(value)) return { command: 'phone volume up' };
  if (/^(?:turn down|decrease) (?:the )?volume$/i.test(value)) return { command: 'phone volume down' };
  if (/^(?:mute|silence) (?:my )?phone$/i.test(value)) return { command: 'phone mute' };
  if (/^(?:unmute|restore sound on) (?:my )?phone$/i.test(value)) return { command: 'phone unmute' };
  if (/^(?:open|show) (?:my )?phone settings$/i.test(value)) return { command: 'phone settings' };
  if (/^(?:open|play) (?:my )?music(?: player)?$/i.test(value)) return { command: 'phone music' };
  if (/^(?:open|show) (?:the )?camera$/i.test(value)) return { command: 'phone camera' };
  if (/^(?:open|show) (?:wi ?fi|wireless) settings$/i.test(value)) return { command: 'phone wifi' };
  if (/^(?:open|show) bluetooth settings$/i.test(value)) return { command: 'phone bluetooth' };
  if (/^(?:open|show) mobile data settings$/i.test(value)) return { command: 'phone mobile data' };
  if (/^(?:turn on|switch on|enable) (?:the )?flashlight$/i.test(value)) return { command: 'phone flashlight on' };
  if (/^(?:turn off|switch off|disable) (?:the )?flashlight$/i.test(value)) return { command: 'phone flashlight off' };
  if ((match = value.match(/^(?:call|phone) ([a-z0-9 +().'-]{2,60})$/i))) return { command: 'phone call ' + match[1].trim() };
  if ((match = value.match(/^(?:open|launch) (?:the )?app ([a-z0-9 _.-]{2,60})$/i))) return { command: 'phone app ' + match[1].trim() };
  if ((match = value.match(/^set (?:a )?timer for (.{2,40})$/i))) return { command: 'phone timer ' + match[1].trim() };
  if ((match = value.match(/^set (?:an )?alarm for (.{2,40})$/i))) return { command: 'phone alarm ' + match[1].trim() };
  if (/^(?:check|show) (?:my )?phone status|battery status|how much battery is left$/i.test(value)) return { command: 'phone-status' };

  if ((match = value.match(/^(?:turn|switch) (spi[_ -]?tech )?(on|off) in (?:the )?group (.+)$/i))) {
    return { command: 'group ' + match[3].trim() + ' ' + (match[2].toLowerCase() === 'on' ? 'on' : 'off') };
  }
  if ((match = value.match(/^(?:wake|activate|enable) (?:spi[_ -]?tech in )?(?:the )?group (.+)$/i))) return { command: 'group ' + match[1].trim() + ' on' };
  if ((match = value.match(/^(?:put|set) (?:spi[_ -]?tech in )?(?:the )?group (.+?) (?:to )?(?:sleep|off)$/i))) return { command: 'group ' + match[1].trim() + ' off' };
  if ((match = value.match(/^(?:show|check) (?:the )?group (.+?) status$/i))) return { command: 'group ' + match[1].trim() + ' status' };
  if ((match = value.match(/^(?:show|check) (?:the )?(.+?) group status$/i))) return { command: 'group ' + match[1].trim() + ' status' };
  if ((match = value.match(/^(?:show|check) status for (?:the )?group (.+)$/i))) return { command: 'group ' + match[1].trim() + ' status' };
  if ((match = value.match(/^(?:show|check) (?:the )?group (.+?) memory$/i))) return { command: 'group ' + match[1].trim() + ' memory' };
  if ((match = value.match(/^(?:show|check) (?:the )?group (.+?) rules$/i))) return { command: 'group ' + match[1].trim() + ' rules' };
  if ((match = value.match(/^(?:show|check) (?:the )?group (.+?) learned words$/i))) return { command: 'group ' + match[1].trim() + ' learned' };
  if ((match = value.match(/^change (?:the )?tone of (?:the )?group (.+?) to (adaptive|funny|calm|direct)$/i))) return { command: 'group ' + match[1].trim() + ' tone ' + match[2].toLowerCase() };
  if ((match = value.match(/^add (?:this )?rule to (?:the )?group (.+?):? (.+)$/i))) return { command: 'group ' + match[1].trim() + ' rule add ' + match[2].trim() };
  if ((match = value.match(/^remove rule ([a-z0-9_-]+) from (?:the )?group (.+)$/i))) return { command: 'group ' + match[2].trim() + ' rule remove ' + match[1] };
  if ((match = value.match(/^(?:import|load) (?:the )?(?:full )?rulebook for (?:the )?group (.+)$/i))) return { command: 'group ' + match[1].trim() + ' import-rules' };
  if ((match = value.match(/^(approve|reject) (?:rule )?suggestion ([a-z0-9_-]+) in (?:the )?group (.+)$/i))) return { command: 'group ' + match[3].trim() + ' ' + match[1].toLowerCase() + ' ' + match[2] };
  if ((match = value.match(/^(?:show|list) pending (?:rule )?suggestions in (?:the )?group (.+)$/i))) return { command: 'group ' + match[1].trim() + ' pending' };
  if ((match = value.match(/^(?:show|list) (?:the )?groups$/i))) return { command: 'groups' };
  if ((match = value.match(/^(?:show|check) (?:the )?group (.+?) information$/i))) return { command: 'groupinfo ' + match[1].trim() };
  if ((match = value.match(/^(?:show|check) (?:the )?memory for (?:the )?group (.+)$/i))) return { command: 'memory ' + match[1].trim() };
  if ((match = value.match(/^(?:show|check) learned words for (?:the )?group (.+)$/i))) return { command: 'learned ' + match[1].trim() };

  if ((match = value.match(/^(?:change|set|update) my favourite colour to (.{2,50})$/i))) return { command: 'abbie-profile set preferences.favouriteColour ' + match[1].trim() };
  if ((match = value.match(/^(?:change|set|update) your favourite colour to (.{2,50})$/i))) return { command: 'abbie-profile set preferences.favouriteColour ' + match[1].trim() };
  if ((match = value.match(/^(?:change|set|update) my favourite food to (.{2,50})$/i))) return { command: 'abbie-profile set preferences.foodPreference ' + match[1].trim() };
  if ((match = value.match(/^(?:change|set|update) your favourite food to (.{2,50})$/i))) return { command: 'abbie-profile set preferences.foodPreference ' + match[1].trim() };
  if ((match = value.match(/^(?:change|set|update) my music preference to (.{2,70})$/i))) return { command: 'abbie-profile set preferences.musicPreference ' + match[1].trim() };
  if ((match = value.match(/^(?:change|set|update) your music preference to (.{2,70})$/i))) return { command: 'abbie-profile set preferences.musicPreference ' + match[1].trim() };
  if ((match = value.match(/^(?:change|set|update) my hobbies to (.{2,100})$/i))) return { command: 'abbie-profile set preferences.hobbies ' + match[1].trim().replace(/,\s*/g, '|') };
  if ((match = value.match(/^(?:change|set|update) your hobbies to (.{2,100})$/i))) return { command: 'abbie-profile set preferences.hobbies ' + match[1].trim().replace(/,\s*/g, '|') };
  for (const [label, field] of Object.entries(PROFILE_FIELD_ALIASES)) {
    const escaped = label.replace(/[.*+?^${}()|[\]\\]/g, '\\  if (/^(?:restore|reset) your (?:original )?(?:character )?profile$/i.test(value)) return { command: 'abbie-profile reset' };');
    const profileChange = value.match(new RegExp('^(?:change|set|update) (?:your )?' + escaped + ' to (.{1,180})

  if ((match = value.match(/^show (nursery|primary|secondary) vault records$/i))) return { command: 'vault list ' + match[1].toLowerCase() };
  if ((match = value.match(/^remove (.+) from (nursery|primary|secondary) vault$/i))) return { command: 'vault remove ' + match[2].toLowerCase() + ' ' + match[1].trim() };
  if ((match = value.match(/^(?:create|generate) (?:a )?(nursery|primary|secondary) vault password$/i))) return { command: 'vault key create ' + match[1].toLowerCase() };
  if ((match = value.match(/^revoke (?:the )?(nursery|primary|secondary) vault password$/i))) return { command: 'vault key revoke ' + match[1].toLowerCase() };

  if ((match = value.match(/^reset (?:all )?stored data for (?:the )?group (.+)$/i))) return { command: 'group ' + match[1].trim() + ' reset' };
  if ((match = value.match(/^reset (?:all )?stored data for (?:the )?group (.+?) now$/i))) return { command: 'group ' + match[1].trim() + ' reset' };
  if ((match = value.match(/^warn ([0-9 +()-]{7,20}) in (?:the )?group (.+?)(?: because (.+))?$/i))) return { command: 'group ' + match[2].trim() + ' warn ' + match[1].trim() + (match[3] ? ' ' + match[3].trim() : '') };
  if ((match = value.match(/^(kick|ban|unban) ([0-9 +()-]{7,20}) (?:in|from) (?:the )?group (.+)$/i))) return { command: 'group ' + match[3].trim() + ' ' + match[1].toLowerCase() + ' ' + match[2].trim() };

  return null;
}

export function prepareConversationalOwnerRequest(chat, input, now = Date.now()) {
  const value = cleanRequest(input);
  if (!value) return null;

  const pending = pendingConfirmations.get(chat);
  if (pending && now > pending.expiresAt) pendingConfirmations.delete(chat);
  const active = pendingConfirmations.get(chat);

  if (active) {
    if (/^(?:yes|yes please|confirm|do it|go ahead|proceed|i confirm)$/i.test(value)) {
      pendingConfirmations.delete(chat);
      const needsToken = /^(?:group\s+.+\s+reset|resetgroup\s|core\s+(?:clear|clean|restart)|abbie-profile\s+reset)/i.test(active.command);
      return { command: active.command + (needsToken && !active.command.endsWith(' confirm') ? ' confirm' : ''), confirmed: true };
    }
    if (/^(?:no|no thanks|cancel|stop|don't|do not)$/i.test(value)) {
      pendingConfirmations.delete(chat);
      return { handled: true, reply: 'No problem. I cancelled that; nothing was changed.' };
    }
    if (/^(?:yes|no|confirm|cancel|go ahead|proceed)$/i.test(value)) {
      return { handled: true, reply: 'I’m not sure whether you want me to proceed. Please say “confirm” or “cancel”.' };
    }
    // Do not let an unrelated message inherit an old confirmation.
    pendingConfirmations.delete(chat);
  }

  const parsed = matchNaturalRequest(value);
  if (!parsed) return null;
  if (parsed.help) {
    return { handled: true, reply: 'Of course ❤️ Tell me what you need help with. I can check Spi_tech, group, AI and phone status; manage supported group settings, rules and moderation; adjust my saved character preferences; manage news and private check-ins; inspect AI Core proposals; manage private-vault access; search available conversation memory; and send supported actions to your paired Abbie phone. I’ll tell you when something needs your confirmation or when a feature is unavailable.' };
  }
  if (parsed.checkins) return { checkinsCommand: parsed.checkins };

  if (parsed.command && dangerous(parsed.command)) {
    pendingConfirmations.set(chat, { command: parsed.command, expiresAt: now + CONFIRMATION_TTL_MS });
    return {
      handled: true,
      reply: 'Before I do that, please confirm: I’m about to ' + confirmationLabel(parsed.command) + '. Nothing has changed yet. Reply “confirm” to proceed or “cancel” to leave everything as it is.'
    };
  }
  return parsed.command ? { command: parsed.command } : null;
}

export function clearConversationalOwnerConfirmations() {
  pendingConfirmations.clear();
}
, 'i'));
    if (profileChange) {
      const rawValue = profileChange[1].trim().replace(/,\\s*/g, '|');
      return { command: 'abbie-profile set ' + field + ' ' + rawValue };
    }
  }
  if (/^(?:restore|reset) your (?:original )?(?:character )?profile$/i.test(value)) return { command: 'abbie-profile reset' };

  if ((match = value.match(/^show (nursery|primary|secondary) vault records$/i))) return { command: 'vault list ' + match[1].toLowerCase() };
  if ((match = value.match(/^remove (.+) from (nursery|primary|secondary) vault$/i))) return { command: 'vault remove ' + match[2].toLowerCase() + ' ' + match[1].trim() };
  if ((match = value.match(/^(?:create|generate) (?:a )?(nursery|primary|secondary) vault password$/i))) return { command: 'vault key create ' + match[1].toLowerCase() };
  if ((match = value.match(/^revoke (?:the )?(nursery|primary|secondary) vault password$/i))) return { command: 'vault key revoke ' + match[1].toLowerCase() };

  if ((match = value.match(/^reset (?:all )?stored data for (?:the )?group (.+)$/i))) return { command: 'group ' + match[1].trim() + ' reset' };
  if ((match = value.match(/^reset (?:all )?stored data for (?:the )?group (.+?) now$/i))) return { command: 'group ' + match[1].trim() + ' reset' };
  if ((match = value.match(/^warn ([0-9 +()-]{7,20}) in (?:the )?group (.+?)(?: because (.+))?$/i))) return { command: 'group ' + match[2].trim() + ' warn ' + match[1].trim() + (match[3] ? ' ' + match[3].trim() : '') };
  if ((match = value.match(/^(kick|ban|unban) ([0-9 +()-]{7,20}) (?:in|from) (?:the )?group (.+)$/i))) return { command: 'group ' + match[3].trim() + ' ' + match[1].toLowerCase() + ' ' + match[2].trim() };

  return null;
}

export function prepareConversationalOwnerRequest(chat, input, now = Date.now()) {
  const value = cleanRequest(input);
  if (!value) return null;

  const pending = pendingConfirmations.get(chat);
  if (pending && now > pending.expiresAt) pendingConfirmations.delete(chat);
  const active = pendingConfirmations.get(chat);

  if (active) {
    if (/^(?:yes|yes please|confirm|do it|go ahead|proceed|i confirm)$/i.test(value)) {
      pendingConfirmations.delete(chat);
      const needsToken = /^(?:group\s+.+\s+reset|resetgroup\s|core\s+(?:clear|clean|restart)|abbie-profile\s+reset)/i.test(active.command);
      return { command: active.command + (needsToken && !active.command.endsWith(' confirm') ? ' confirm' : ''), confirmed: true };
    }
    if (/^(?:no|no thanks|cancel|stop|don't|do not)$/i.test(value)) {
      pendingConfirmations.delete(chat);
      return { handled: true, reply: 'No problem. I cancelled that; nothing was changed.' };
    }
    if (/^(?:yes|no|confirm|cancel|go ahead|proceed)$/i.test(value)) {
      return { handled: true, reply: 'I’m not sure whether you want me to proceed. Please say “confirm” or “cancel”.' };
    }
    // Do not let an unrelated message inherit an old confirmation.
    pendingConfirmations.delete(chat);
  }

  const parsed = matchNaturalRequest(value);
  if (!parsed) return null;
  if (parsed.help) {
    return { handled: true, reply: 'Of course ❤️ Tell me what you need help with. I can check Spi_tech, group, AI and phone status; manage supported group settings, rules and moderation; adjust my saved character preferences; manage news and private check-ins; inspect AI Core proposals; manage private-vault access; search available conversation memory; and send supported actions to your paired Abbie phone. I’ll tell you when something needs your confirmation or when a feature is unavailable.' };
  }
  if (parsed.checkins) return { checkinsCommand: parsed.checkins };

  if (parsed.command && dangerous(parsed.command)) {
    pendingConfirmations.set(chat, { command: parsed.command, expiresAt: now + CONFIRMATION_TTL_MS });
    return {
      handled: true,
      reply: 'Before I do that, please confirm: I’m about to ' + confirmationLabel(parsed.command) + '. Nothing has changed yet. Reply “confirm” to proceed or “cancel” to leave everything as it is.'
    };
  }
  return parsed.command ? { command: parsed.command } : null;
}

export function clearConversationalOwnerConfirmations() {
  pendingConfirmations.clear();
}
