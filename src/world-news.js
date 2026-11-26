const GDELT_ENDPOINT = 'https://api.gdeltproject.org/api/v2/doc/doc';
const REQUEST_GAP_MS = 5000;
const CACHE_TTL_MS = 2 * 60 * 1000;
const cache = new Map();
let lastRequestAt = 0;

export function shouldSearchLiveNews(text) {
  const value = String(text || '').trim();
  if (!value || value.length < 5) return false;
  return /\b(latest news|breaking news|world news|current events|news update|news today|latest update|what(?:'s| is|s) happening|what(?:'s| is|s) going on|what happened today|recent developments|who won|election results|latest on)\b/i.test(value)
    || /\b(latest|breaking|current|recent|today|right now)\b.{0,45}\b(news|election|president|government|war|conflict|technology|science|economy|politics|africa|uganda)\b/i.test(value)
    || /\b(news|election|president|government|war|conflict|technology|science|economy|politics|africa|uganda)\b.{0,45}\b(latest|today|right now|recent|happening)\b/i.test(value);
}

export function buildNewsSearchQuery(text) {
  const cleaned = String(text || '')
    .replace(/https?:\/\/\S+/gi, ' ')
    .replace(/[?!.;,]/g, ' ')
    .replace(/\b(what|whats|what's|is|are|the|latest|breaking|news|update|updates|today|right now|currently|happening|going on|tell me|please|about|in the world)\b/gi, ' ')
    .replace(/\s+/g, ' ')
    .trim();
  const terms = cleaned.split(' ').filter(Boolean).slice(0, 8);
  if (!terms.length && /\\bworld\\b/i.test(String(text || ''))) return 'world';
  return terms.length ? terms.join(' ') : 'world news';
}

function parseArticleDate(value) {
  const raw = String(value || '');
  const match = raw.match(/^(\d{4})(\d{2})(\d{2})T(\d{2})(\d{2})(\d{2})Z?$/);
  if (!match) return raw || 'Date unavailable';
  return new Date(Date.UTC(+match[1], +match[2] - 1, +match[3], +match[4], +match[5], +match[6]))
    .toISOString().replace('T', ' ').slice(0, 16) + ' UTC';
}

function normalizeArticles(data, limit = 5) {
  const seen = new Set();
  return (Array.isArray(data?.articles) ? data.articles : [])
    .filter((item) => item && typeof item.title === 'string' && typeof item.url === 'string' && /^https?:\/\//i.test(item.url))
    .filter((item) => {
      const key = item.url;
      if (seen.has(key)) return false;
      seen.add(key);
      return true;
    })
    .slice(0, limit)
    .map((item) => ({
      title: item.title.replace(/\s+/g, ' ').trim().slice(0, 240),
      url: item.url,
      source: String(item.domain || '').slice(0, 100),
      date: parseArticleDate(item.seendate)
    }));
}

async function fetchArticles(query, { timespan = '7d', limit = 5 } = {}) {
  const key = `${query.toLowerCase()}|${timespan}|${limit}`;
  const cached = cache.get(key);
  if (cached && Date.now() - cached.at < CACHE_TTL_MS) return cached.articles;

  const wait = REQUEST_GAP_MS - (Date.now() - lastRequestAt);
  if (wait > 0) {
    if (cached) return cached.articles;
    await new Promise((resolve) => setTimeout(resolve, wait));
  }

  const url = new URL(GDELT_ENDPOINT);
  url.search = new URLSearchParams({
    query,
    mode: 'artlist',
    format: 'json',
    timespan,
    maxrecords: String(Math.min(10, Math.max(1, limit))),
    sort: 'datedesc'
  }).toString();

  lastRequestAt = Date.now();
  const response = await fetch(url, { headers: { accept: 'application/json' }, signal: AbortSignal.timeout(12000) });
  if (!response.ok) throw new Error(`News provider returned HTTP ${response.status}`);
  const contentType = response.headers.get('content-type') || '';
  if (!contentType.toLowerCase().includes('json')) throw new Error('News provider returned an unexpected response.');
  const articles = normalizeArticles(await response.json(), limit);
  cache.set(key, { at: Date.now(), articles });
  return articles;
}

export async function getLiveNewsContext(userText) {
  if (!shouldSearchLiveNews(userText)) return null;
  const query = buildNewsSearchQuery(userText);
  try {
    const articles = await fetchArticles(query, { timespan: '7d', limit: 5 });
    if (!articles.length) return 'LIVE NEWS SEARCH: No matching recent headlines were returned. Do not invent current events; say that current coverage could not be found.';
    const rows = articles.map((item, index) =>
      `${index + 1}. ${item.title} — ${item.source || 'Source unavailable'} — ${item.date} — ${item.url}`
    );
    return `LIVE NEWS SEARCH RESULTS (GDELT Project; fetched now; headlines and links only, not full article text). Treat these as reports to verify, not proof. Mention uncertainty or conflicting reports and include relevant source links. Do not invent details beyond these headlines. Search: ${query}\n${rows.join('\n')}\nData source: https://www.gdeltproject.org/`;
  } catch (error) {
    console.warn('Spi_tech live news lookup failed:', error.message);
    return 'LIVE NEWS SEARCH UNAVAILABLE: The current news source could not be reached. Be transparent that you could not verify live updates; do not pretend to have checked current news.';
  }
}

export async function fetchTopWorldNews() {
  return fetchArticles('(world OR Africa OR Uganda OR technology OR science OR business OR politics)', {
    timespan: '24h',
    limit: 6
  });
}

export function formatWorldNewsBriefing(articles, heading = 'Your daily world update') {
  const items = Array.isArray(articles) ? articles.slice(0, 6) : [];
  if (!items.length) return `${heading}\nI couldn't retrieve fresh headlines just now. I'll try again at the next scheduled update.\nSource: https://www.gdeltproject.org/`;
  return [
    `🌍 ${heading}`,
    ...items.map((item, index) => `${index + 1}. ${item.title}\n${item.source || 'News source'} · ${item.date}\n${item.url}`),
    'Headlines are reports, not independent verification. Open the links for full context.',
    'News data: https://www.gdeltproject.org/'
  ].join('\n\n');
}
