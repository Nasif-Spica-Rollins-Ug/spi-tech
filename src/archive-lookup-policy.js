const HISTORICAL_REFERENCE_CUES = /\b(?:remember|recall|earlier|previous(?:ly)?|before|last time|last week|yesterday|today|what did (?:i|we|you)|what was (?:i|we|you)|you said|we discussed|we talked about|as i said|same (?:thing|one|topic)|that message|that conversation|what happened|who said|what did i miss|continue from|pick up where|where did we leave off|go back to|bring back|first message|first one|very first|first ever|earliest one|oldest message|most earlier|first thing (?:i|we) (?:sent|said)|earliest thing|earliest message|last message|latest message|at what time did i send|what time did i send|when did i send|timestamp|beginning of (?:our|the) chat|start of (?:our|the) chat)\b/i;
const CHRONOLOGICAL_CUES = /\b(?:first|earliest|initial|oldest|last|latest|newest|most earlier|first ever|chronolog(?:y|ical)|at what time did i send|what time did i send|when did i send|timestamp)\b/i;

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
  const hasExplicitPeriod = /\\b(?:today|yesterday|last week)\\b/i.test(text);
  const chronological = CHRONOLOGICAL_CUES.test(text)
    && !(/\\blast week\\b/i.test(text) && !/\\blast (?:message|text|thing)\\b/i.test(text));
  if (!chronological && !hasExplicitPeriod) return { mode: 'relevance', query: text };

  let direction = null;
  if (/\b(?:you|you\s+first)\b.{0,45}\b(?:sent|said|wrote|messaged)\b|\b(?:first|earliest|oldest)\b.{0,35}\byou\s+(?:sent|said|wrote|messaged)\b/i.test(text)) {
    direction = 'incoming';
  } else if (/\bmy\b.{0,35}\b(?:message|text|thing|words)\b|\b(?:first|earliest|oldest|initial)\b.{0,45}\b(?:i\s+(?:sent|said|wrote|messaged)|my\s+(?:message|text))\b|\bwhat\s+did\s+i\s+(?:first\s+)?(?:send|say|write|message)\b/i.test(text)) {
    direction = 'outgoing';
  }

  const current = new Date(now);
  let parts;
  try { parts = zonedParts(current, timeZone); }
  catch { timeZone = 'UTC'; parts = zonedParts(current, timeZone); }

  let from = null;
  let to = null;
  const dayOffset = /\byesterday\b/i.test(text) ? -1 : 0;
  const explicitDay = /\b(?:today|yesterday)\b/i.test(text);
  const lastWeek = /\blast\s+week\b/i.test(text);
  if (explicitDay || lastWeek) {
    const localDate = new Date(Date.UTC(Number(parts.year), Number(parts.month) - 1, Number(parts.day) + (explicitDay ? dayOffset : -7)));
    const year = localDate.getUTCFullYear();
    const month = localDate.getUTCMonth() + 1;
    const day = localDate.getUTCDate();
    const start = localMidnightUtc(year, month, day, timeZone);
    const next = new Date(Date.UTC(year, month - 1, day + (lastWeek ? 7 : 1)));
    const end = localMidnightUtc(next.getUTCFullYear(), next.getUTCMonth() + 1, next.getUTCDate(), timeZone);
    from = start.toISOString();
    to = end.toISOString();
  }

  const wantsNewest = /\b(?:latest|newest|last message|last text|last thing)\b/i.test(text) || (/\blast\b/i.test(text) && !/\b(?:last time|last week)\b/i.test(text));
  return {
    mode: chronological ? 'chronological' : 'relevance',
    order: chronological ? (wantsNewest ? 'newest' : 'oldest') : 'relevance',
    from, to, direction: chronological ? direction : null,
    query: chronological ? '' : text
  };
}

export function shouldSearchCloudArchive(question) {
  return Boolean(classifyHistoricalArchiveRequest(question));
}
