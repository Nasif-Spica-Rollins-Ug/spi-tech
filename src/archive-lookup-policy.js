const HISTORICAL_REFERENCE_CUES = /\b(?:remember|recall|earlier|previous(?:ly)?|before|last time|last week|yesterday|what did (?:i|we|you)|what was (?:i|we|you)|you said|we discussed|we talked about|as i said|same (?:thing|one|topic)|that message|that conversation|what happened|who said|what did i miss|continue from|pick up where|where did we leave off|go back to|bring back|first message|first one|very first|earliest one|first thing i sent|first thing we sent|earliest thing|earliest message|last message|latest message|at what time did i send|what time did i send|when did i send|timestamp)\b/i;
const CHRONOLOGICAL_CUES = /\b(?:first|earliest|initial|oldest|last|latest|newest|chronolog(?:y|ical)|at what time did i send|what time did i send|when did i send|timestamp)\b/i;

function zonedParts(date, timeZone) {
  const values = new Intl.DateTimeFormat('en-CA', {
    timeZone, year: 'numeric', month: '2-digit', day: '2-digit',
    hour: '2-digit', minute: '2-digit', second: '2-digit', hourCycle: 'h23'
  }).formatToParts(date);
  return Object.fromEntries(values.map((part) => [part.type, part.value]));
}

function localMidnightUtc(year, month, day, timeZone) {
  const utcGuess = Date.UTC(year, month - 1, day);
  const parts = zonedParts(new Date(utcGuess), timeZone);
  const representedUtc = Date.UTC(Number(parts.year), Number(parts.month) - 1, Number(parts.day),
    Number(parts.hour), Number(parts.minute), Number(parts.second));
  return new Date(utcGuess - (representedUtc - utcGuess));
}

export function classifyHistoricalArchiveRequest(question, now = Date.now(), timeZone = process.env.BOT_TIME_ZONE || 'Africa/Kampala') {
  const text = String(question || '').trim();
  if (!text || !HISTORICAL_REFERENCE_CUES.test(text)) return null;
  if (!CHRONOLOGICAL_CUES.test(text)) return { mode: 'relevance', query: text };
  const current = new Date(now);
  let parts;
  try { parts = zonedParts(current, timeZone); }
  catch { timeZone = 'UTC'; parts = zonedParts(current, timeZone); }
  const dayOffset = /\byesterday\b/i.test(text) ? -1 : 0;
  const localDate = new Date(Date.UTC(Number(parts.year), Number(parts.month) - 1, Number(parts.day) + dayOffset));
  const year = localDate.getUTCFullYear();
  const month = localDate.getUTCMonth() + 1;
  const day = localDate.getUTCDate();
  const start = localMidnightUtc(year, month, day, timeZone);
  const next = new Date(Date.UTC(year, month - 1, day + 1));
  const end = localMidnightUtc(next.getUTCFullYear(), next.getUTCMonth() + 1, next.getUTCDate(), timeZone);
  const wantsNewest = /\b(?:last|latest|newest)\b/i.test(text) && !/\b(?:last time|last week)\b/i.test(text);
  return { mode: 'chronological', order: wantsNewest ? 'newest' : 'oldest',
    from: start.toISOString(), to: end.toISOString(), query: '' };
}

export function shouldSearchCloudArchive(question) {
  return Boolean(classifyHistoricalArchiveRequest(question));
}
