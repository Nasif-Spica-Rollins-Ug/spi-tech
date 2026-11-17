// Deterministic local response layer. Runs before Gemini in group and private chats.
// Keep vocabulary explicit and expandable; avoid matching substrings inside unrelated words.
function normalizeForMatching(input) {
  return String(input || '')
    .normalize('NFKC')
    .toLowerCase()
    .replace(/[0@]/g, (c) => c === '0' ? 'o' : 'a')
    .replace(/1/g, 'i')
    .replace(/\b(ph)uck\b/g, 'fuck')
    .replace(/[^\p{L}\p{N}]+/gu, ' ')
    .replace(/([\p{L}])\1{2,}/gu, '$1$1')
    .trim()
    .replace(/\s+/g, ' ');
}

const insultPatterns = [
  { pattern: /\b(go to hell|go to h e l l|g t h)\b/, replies: ['You first.', 'Lead the way.'] },
  { pattern: /\b(fuck you|fuck u|f u|fu|fuck off|f off|f off|piss off|motherfucker|mother fucker|muthafucka|mf|asshole|arsehole|bastard|dickhead|dumbass|jackass|piece of shit|son of a bitch|shithead|prick|wanker|twat)\b/, replies: ['Watch your mouth. Or don’t.', 'That your best shot?', 'You done?'] },
  { pattern: /\b(shut up|stfu|s t f u)\b/, replies: ['Make me.', 'You first.'] },
  { pattern: /\b(you are stupid|you re stupid|ur stupid|idiot|moron|fool|imbecile|clown)\b/, replies: ['Look who’s talking.', 'Try a better one.'] },
  { pattern: /\b(genda eyo|oli musiru|oli musiru nnyo|enda zako|potea|wewe ni mjinga|mjinga|malaya)\b/, replies: ['Sooka wewe.', 'Keep that energy.'] },
  { pattern: /\b(vete|va te faire foutre|idiot|imbecile|mierda|vete al carajo|filho da puta|vai se ferrar|puta)\b/, replies: ['That all you got?', 'Back at you.'] }
];

export function bluntComeback(input) {
  const value = normalizeForMatching(input);
  if (!value) return null;
  const compact = value.replace(/\s+/g, '');
  for (const item of insultPatterns) {
    if (item.pattern.test(value) || item.pattern.test(compact)) {
      const index = [...value].reduce((sum, char) => sum + char.codePointAt(0), 0) % item.replies.length;
      return item.replies[index];
    }
  }
  return null;
}

// Add one restrained Luganda touch to casual group banter. This is deliberately
// skipped for questions, serious/supportive messages, and technical requests.
export function addNaturalLugandaPrefix(reply, input) {
  const answer = String(reply || '').trim();
  const message = String(input || '').trim();
  if (!answer || !message || message.length > 160) return answer;
  if (/\b(emergency|urgent|hospital|sick|ill|pain|died|death|funeral|sorry for your loss|suicide|hurt|scared|afraid|help me|serious)\b/i.test(message)) return answer;
  if (/\b(explain in detail|step by step|artificial intelligence|programming|javascript|python|database|algorithm|equation|calculate|diagnosis|medical advice)\b/i.test(message)) return answer;
  if (/^(kale|yee|yyee|nedda|bambi|weewa|gyebale|oli otya)\b[,!\s]/i.test(answer)) return answer;
  // Keep Luganda occasional rather than mechanically prefixing every turn.
  const score = [...message.toLowerCase()].reduce((sum, char) => sum + char.codePointAt(0), 0);
  if (score % 3 !== 0) return answer;
  const prefix = /^(yes|yeah|yep|yup|sure|true|exactly)\b/i.test(message)
    ? 'Yee,'
    : /^(no|nope|nah|not really)\b/i.test(message)
      ? 'Nedda,'
      : 'Kale,';
  return `${prefix} ${answer}`;
}

export function localConversationReply(input, mood = 'neutral or unclear') {
  const value = normalizeForMatching(input);
  if (!value) return null;
  if (/^(hi|hey|hello|yo|hiya|heya)$/.test(value)) return 'Hey. What’s up?';
  if (/^(hello there)$/.test(value)) return 'How are you?';
  if (/^(thanks|thank you|thx|ty)$/.test(value)) return 'Anytime.';
  if (/^(sorry|my bad|apologies)$/.test(value)) return 'All good.';
  if (/^(lol|lmao|haha|hahaha)$/.test(value)) return '😂';
  if (/^(yes|yeah|yep|yup|sure)$/.test(value)) return 'Alright, go on.';
  if (/^(no|nope|nah)$/.test(value)) return 'Fair enough.';
  if (/^(what does that mean|what do you mean|meaning)$/.test(value)) return 'I mean exactly what I said.';
  if (/^(are you there|u there|you there)$/.test(value)) return 'I’m here.';
  if (/^(good morning|morning)$/.test(value)) return 'Morning.';
  if (/^(good night|night)$/.test(value)) return 'Good night.';
  if (/^(goodbye|bye|later|see you)$/.test(value)) return 'Take care.';
  if (mood === 'possibly urgent') return 'If someone is in danger, get nearby help now.';
  return null;
}
