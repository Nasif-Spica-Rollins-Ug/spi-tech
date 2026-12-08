const HISTORICAL_REFERENCE_CUES = /\b(?:remember|recall|earlier|previous(?:ly)?|before|last time|last week|yesterday|what did (?:i|we|you)|what was (?:i|we|you)|you said|we discussed|we talked about|as i said|same (?:thing|one|topic)|that message|that conversation|what happened|who said|what did i miss|continue from|pick up where|where did we leave off|go back to|bring back)\b/i;

export function shouldSearchCloudArchive(question) {
  const text = String(question || '').trim();
  return Boolean(text && HISTORICAL_REFERENCE_CUES.test(text));
}
