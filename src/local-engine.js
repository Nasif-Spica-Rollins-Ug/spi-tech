// Deterministic local response layer. Runs before Gemini in group and private chats.
// This is a casual-English signal list, not a grammar or professional-writing test.
const englishClueWords = new Set(`a about above after again against all am an and any are around as at be because been before being below between both but by can could did do does doing down during each few for from further get got had has have having he her here hers him his how i if in into is it its itself just me more most my myself no nor not of off on once only or other our ours out over own same she should so some such than that the their theirs them themselves then there these they this those through to too under until up very was we were what when where which while who whom why will with you your yours yes okay ok hi hey hello thanks thank thankyou please sorry morning evening tonight today tomorrow yesterday now later already really maybe probably still also people person group chat message messages meeting plan time thing things anyone someone somebody everybody everyone good great fine cool nice sure right correct exactly done work worked working go going come coming need want like know think thought understand understood mean means said says tell ask asking answer answers help explain happen happened happening use using make made take took see saw look looking say talk talking spoke speak speaking friend friends guys bro mate man woman women them us our their would may might must dont don't cant can't won't isn't aren't wasn't weren't didn't haven't hasn't what's who's how's i'm you're we're they're i've you've we've that's there's here's it'll we'll they'll im ur u r thats youre youre cuz coz gonna wanna gotta finna lowkey highkey tryna gotcha lemme gimme kinda sorta yall y'all ain't dunno cause bc btw rn idk ngl imo imho tbh fr ong bruh fam dude bro sis bestie mate lol lmao lmfao imfao rofl haha hahaha hehe omg omfg wtf tf af ffs smh istg fml asap lmk wyd wya hbu wbu hmu ikr nvm jk thx ty pls plz sry sup yup yep nah nope yea yeah ya luv lyk bcuz fkn fuck fucking fucked shit shitty damn hell bitch bastard ass asshole piss pissed crap dick dickhead dumbass mf stfu gtfo wth wdym 2moro 2day 2nite 4real b4 l8r dead crazy funny wild legit literally mood same bet slay sus cap nocap facts frfr period chill vibe vibes`.split(/\s+/));
const nonEnglishMarkers = new Set('kale yee nedda bambi weewa gyebale webale oli otya nnyo naye wano munange banange kati ate oba leka tugende tufunye mpola mukwano ssebo nyabo mazima awo eyo eno nze ggwe ffe mmwe bo tuli muli ndi ki kiki kubanga bwetyo genda zako musiru'.split(/\s+/));

/**
 * A permissive English/casual-text gate. It accepts slang, abbreviations,
 * typos, emojis, and ordinary profanity; it is not a grammar checker.
 * Known Luganda markers still cause mixed-language messages to be ignored.
 */
export function isLikelyEnglish(input) {
  const words = String(input || '').toLowerCase().match(/[\p{L}\p{N}']+/gu) || [];
  if (!words.length) return false;
  if (words.some((word) => nonEnglishMarkers.has(word))) return false;

  const shortEnglish = new Set([
    'hi', 'hey', 'hello', 'yo', 'sup', 'ok', 'okay', 'yes', 'yeah', 'yea',
    'yep', 'yup', 'no', 'nope', 'nah', 'lol', 'lmao', 'lmfao', 'imfao',
    'rofl', 'haha', 'hehe', 'omg', 'wtf', 'tf', 'bruh', 'bro', 'fam',
    'thanks', 'thank', 'thx', 'ty', 'please', 'pls', 'plz', 'sorry', 'sry',
    'morning', 'evening', 'night', 'bye', 'later', 'rn', 'idk', 'ngl',
    'fr', 'ong', 'ikr', 'smh', 'wyd', 'wya', 'hbu', 'wbu', 'hmu', 'lmk',
    'tbh', 'imo', 'nvm', 'jk', 'bet', 'facts', 'mood', 'same', 'cool',
    'nice', 'great', 'fine', 'done', 'guys', 'true', 'exactly', 'right',
    'welcome', 'congrats', 'congratulations', 'fuck', 'shit', 'damn',
    'hell', 'bitch', 'ass', 'af', 'ffs', 'stfu', 'gtfo', '2moro',
    '2day', '2nite', '4real', 'b4', 'l8r', 'u', 'ur', 'lyk', 'cuz',
    'coz', 'bc', 'yall', "y'all", "ain't", 'gonna', 'wanna', 'gotta',
    'finna', 'lowkey', 'highkey', 'fkn'
  ]);
  if (words.length <= 3) {
    return words.every((word) => shortEnglish.has(word) || englishClueWords.has(word));
  }

  const clues = words.filter((word) =>
    englishClueWords.has(word) || shortEnglish.has(word)
  ).length;
  return clues >= 1 && clues / words.length >= 0.2;
}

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
  { pattern: /\\b(go to hell|go to h e l l|g t h)\\b/, replies: ['I’ll keep it respectful. Try again without the insult.'] },
  { pattern: /\\b(fuck you|fuck u|f u|fu|fuck off|f off|piss off|motherfucker|mother fucker|muthafucka|mf|asshole|arsehole|bastard|dickhead|dumbass|jackass|piece of shit|son of a bitch|shithead|prick|wanker|twat)\\b/, replies: ['I’m happy to talk, but I’m not trading insults.'] },
  { pattern: /\\b(shut up|stfu|s t f u)\\b/, replies: ['I can pause. Let’s continue when we’re speaking respectfully.'] },
  { pattern: /\\b(you are stupid|you re stupid|ur stupid|you are useless|you re useless|ur useless|useless|idiot|moron|fool|imbecile|clown)\\b/, replies: ['Calling names doesn’t make your point stronger. Want to try again?'] },
  { pattern: /\\b(potea|wewe ni mjinga|mjinga|malaya)\\b/, replies: ['I’ll keep this respectful. Let’s try that again.'] },
  { pattern: /\\b(vete|va te faire foutre|idiot|imbecile|mierda|vete al carajo|filho da puta|vai se ferrar|puta)\\b/, replies: ['I’m here for a conversation, not an exchange of insults.'] }
];;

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

export function localConversationReply(input, mood = 'neutral or unclear') {
  const value = normalizeForMatching(input);
  if (!value) return null;
  // Introduce Abbie by her personal name when a private contact asks who
  // they are speaking with. The service label is not her personal identity.
  if (/^(who am i talking to|who am i talking too|who am i speaking to|who am i speaking too|who is this|who s this|who are you|what is your name|what s your name|whats your name|your name)$/.test(value)) {
    return "You're talking to Abbie 😊";
  }
  if (/^(is this abbie|are you abbie|is that abbie)$/.test(value)) {
    return "Yes, it's Abbie 😊";
  }
  // Answer origin/location questions honestly without the stilted "screen/chat
  // window" phrasing or implying that Abbie has a physical hometown.
  if (/^(from where|where are you from|where do you come from|where are you based|where are you located)$/.test(value)) {
    return "I'm Abbie, right here on WhatsApp. I don't have a hometown, though 😊";
  }
  if (/^(where are you|wya)$/.test(value)) {
    return "Right here chatting with you 😊";
  }
  if (/^(hi|hey|hello|yo|hiya|heya)$/.test(value)) return 'Hey! 👋';
  if (/^(hello there)$/.test(value)) return 'Hey there.';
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
