import { summarizeNewsWithAI } from './brain.js';

const GDELT_ENDPOINT = 'https://api.gdeltproject.org/api/v2/doc/doc';
const GOOGLE_NEWS_RSS = 'https://news.google.com/rss/search';
const REQUEST_GAP_MS = 5000;
const CACHE_TTL_MS = 3 * 60 * 1000;
const cache = new Map();
const providerFailures = new Map();
const PROVIDER_RETRY_BASE_MS = 15 * 60 * 1000;
const PROVIDER_RETRY_MAX_MS = 2 * 60 * 60 * 1000;
let lastRequestAt = 0;

export function providerRetryDelay(failureCount) {
  const count = Math.max(1, Math.floor(Number(failureCount) || 1));
  return Math.min(PROVIDER_RETRY_MAX_MS, PROVIDER_RETRY_BASE_MS * (2 ** (count - 1)));
}

async function runNewsProvider(provider) {
  const previous = providerFailures.get(provider.name);
  const now = Date.now();
  if (previous && previous.retryAt > now) {
    return { status: 'cooldown', retryInMs: previous.retryAt - now, failures: previous.failures };
  }
  try {
    const value = await provider.run();
    providerFailures.delete(provider.name);
    return { status: 'fulfilled', value };
  } catch (reason) {
    const failures = (previous?.failures || 0) + 1;
    const retryInMs = providerRetryDelay(failures);
    providerFailures.set(provider.name, { failures, retryAt: Date.now() + retryInMs });
    return { status: 'rejected', reason, retryInMs, failures };
  }
}

const FOOTBALL_COMPETITION_TERMS = /\b(?:football|soccer|uefa|fifa|premier league|champions league|europa league|conference league|la liga|bundesliga|serie a|ligue 1|fa cup|carabao cup|efl cup|afcon|caf champions league|club world cup)\b/i;
const FOOTBALL_CLUB_TERMS = /\b(?:ajax|dinamo zagreb|bayer leverkusen|leverkusen|thun|arsenal|chelsea|liverpool|manchester city|manchester united|man city|man utd|barcelona|real madrid|bayern munich|bayern|borussia dortmund|dortmund|paris saint germain|\bpsg\b|juventus|inter milan|ac milan|napoli|roma|tottenham|newcastle united|atletico madrid|benfica|porto|sporting lisbon|celtic|rangers|galatasaray|fenerbahce|besiktas|rb leipzig|eintracht frankfurt|atalanta|fiorentina|sevilla|valencia|villarreal|monaco|marseille|lyon|psv|feyenoord|club brugge|anderlecht|young boys|basel|red bull salzburg|shakhtar donetsk|dynamo kyiv|dinamo kiev)\b/i;
const FOOTBALL_NEWS_TERMS = /\b(?:football|soccer|transfer window|transfer news|footballer|striker|midfielder|goalkeeper|premier league|champions league|afcon|caf champions league|world cup qualifiers|football club|football federation|coach sacked|manager sacked)\b/i;


/**
 * Personal alert preference: exclude association-football news/trends while
 * keeping other sports such as boxing and wrestling eligible.
 */
export function isFootballTrend(value) {
  const title = String(value || '').trim();
  if (!title) return false;
  if (FOOTBALL_COMPETITION_TERMS.test(title) || FOOTBALL_NEWS_TERMS.test(title)) return true;
  return FOOTBALL_CLUB_TERMS.test(title);
}

function decodeEntities(value) {
  return String(value || '')
    .replace(/&amp;/g, '&').replace(/&quot;/g, '"').replace(/&#39;|&apos;/g, "'")
    .replace(/&lt;/g, '<').replace(/&gt;/g, '>')
    .replace(/&#(\d+);/g, (_, n) => String.fromCodePoint(Number(n)))
    .replace(/&#x([\da-f]+);/gi, (_, n) => String.fromCodePoint(parseInt(n, 16)));
}

function cleanText(value, max = 9000) {
  return decodeEntities(String(value || ''))
    .replace(/<script\b[^>]*>[\s\S]*?<\/script>/gi, ' ')
    .replace(/<style\b[^>]*>[\s\S]*?<\/style>/gi, ' ')
    .replace(/<[^>]+>/g, ' ')
    .replace(/\s+/g, ' ')
    .trim().slice(0, max);
}

function parseXmlItems(xml) {
  return [...String(xml || '').matchAll(/<(item|entry)\b[^>]*>([\s\S]*?)<\/\1>/gi)].map((match) => {
    const body = match[2];
    const get = (tag) => {
      const found = body.match(new RegExp('<' + tag + '(?:\\s[^>]*)?>([\\s\\S]*?)<\\/' + tag + '>', 'i'));
      return found ? cleanText(found[1], 1200) : '';
    };
    const linkTag = body.match(/<link\b[^>]*href=["']([^"']+)["'][^>]*\/?\s*>/i);
    return {
      title: get('title'),
      url: linkTag?.[1] || get('link'),
      description: get('description') || get('summary') || get('content'),
      date: get('pubDate') || get('published') || get('updated'),
      source: get('source')
    };
  }).filter((item) => item.title && /^https?:\/\//i.test(item.url));
}

async function fetchText(url, timeout = 12000) {
  const response = await fetch(url, {
    headers: { accept: 'text/html,application/rss+xml,application/xml,application/json;q=0.9,*/*;q=0.8', 'user-agent': 'Spi_tech Uganda News Monitor/1.0' },
    signal: AbortSignal.timeout(timeout),
    redirect: 'follow'
  });
  if (!response.ok) throw new Error(`News source returned HTTP ${response.status}`);
  return { text: await response.text(), url: response.url, contentType: response.headers.get('content-type') || '' };
}

async function fetchGdelt(query, timespan = '24h', limit = 12) {
  const key = `gdelt|${query}|${timespan}|${limit}`;
  const cached = cache.get(key);
  if (cached && Date.now() - cached.at < CACHE_TTL_MS) return cached.items;
  const wait = REQUEST_GAP_MS - (Date.now() - lastRequestAt);
  if (wait > 0) await new Promise((resolve) => setTimeout(resolve, wait));
  const url = new URL(GDELT_ENDPOINT);
  url.search = new URLSearchParams({ query, mode: 'artlist', format: 'json', timespan, maxrecords: String(limit), sort: 'datedesc' }).toString();
  lastRequestAt = Date.now();
  const response = await fetch(url, { headers: { accept: 'application/json' }, signal: AbortSignal.timeout(12000) });
  if (!response.ok) throw new Error(`GDELT returned HTTP ${response.status}`);
  const data = await response.json();
  const items = (Array.isArray(data.articles) ? data.articles : []).filter((a) => a?.title && /^https?:\/\//i.test(a.url || '')).map((a) => ({
    title: cleanText(a.title, 240), url: a.url, source: a.domain || '', date: a.seendate || '', description: '', id: a.url
  }));
  cache.set(key, { at: Date.now(), items });
  return items;
}

async function fetchGoogleNews(query = 'Uganda', limit = 12) {
  const url = new URL(GOOGLE_NEWS_RSS);
  url.search = new URLSearchParams({ q: query, hl: 'en-UG', gl: 'UG', ceid: 'UG:en' }).toString();
  const { text: xml } = await fetchText(url.toString());
  return parseXmlItems(xml).slice(0, limit).map((item) => ({
    ...item, source: item.source || 'Google News result', id: item.url
  }));
}

function parseDate(value) {
  if (!value) return null;
  const compact = String(value).match(/^(\d{4})(\d{2})(\d{2})T(\d{2})(\d{2})(\d{2})Z?$/);
  const date = compact ? new Date(Date.UTC(+compact[1], +compact[2] - 1, +compact[3], +compact[4], +compact[5], +compact[6])) : new Date(value);
  return Number.isNaN(date.getTime()) ? null : date.toISOString();
}

export function normalizeArticles(items, limit = 10, now = Date.now()) {
  const seen = new Set();
  const maxAgeMs = 48 * 60 * 60 * 1000;
  const maxFutureMs = 15 * 60 * 1000;
  return items.map((item) => ({
    ...item,
    title: cleanText(item.title, 240),
    description: cleanText(item.description, 900),
    date: parseDate(item.date),
    source: cleanText(item.source || new URL(item.url).hostname, 100),
    id: item.id || item.url
  })).filter((item) => {
    if (!item.title || !item.date || !(String(item.url || '').startsWith('https://') || String(item.url || '').startsWith('http://'))) return false;
    const publishedAt = new Date(item.date).getTime();
    if (!Number.isFinite(publishedAt) || publishedAt < now - maxAgeMs || publishedAt > now + maxFutureMs) return false;
    const key = item.title.toLowerCase().replace(/[^a-z0-9]+/g, ' ').trim();
    if (!key || seen.has(key)) return false;
    seen.add(key);
    return true;
  }).sort((a, b) => new Date(b.date).getTime() - new Date(a.date).getTime()).slice(0, limit);
}

function extractArticleText(html) {
  const jsonLd = [...String(html).matchAll(/<script[^>]+type=["']application\/ld\+json["'][^>]*>([\s\S]*?)<\/script>/gi)];
  for (const match of jsonLd) {
    try {
      const parsed = JSON.parse(match[1].trim());
      const records = Array.isArray(parsed) ? parsed : [parsed];
      for (const record of records) {
        const articleBody = record.articleBody || record.description;
        if (articleBody && String(articleBody).length > 250) return cleanText(articleBody, 9000);
      }
    } catch {}
  }
  const article = html.match(/<article\b[^>]*>([\s\S]*?)<\/article>/i)?.[1];
  const region = article || html;
  const paragraphs = [...region.matchAll(/<p\b[^>]*>([\s\S]*?)<\/p>/gi)]
    .map((match) => cleanText(match[1], 1200))
    .filter((paragraph) => paragraph.length > 55);
  return paragraphs.join('\n').slice(0, 9000);
}

async function enrichArticle(item, failures) {
  if (item.description && item.description.length > 300) return item;
  try {
    const { text: html, url } = await fetchText(item.url, 10000);
    const body = extractArticleText(html);
    return { ...item, url, description: body || item.description || '' };
  } catch (error) {
    const status = String(error.message || '').match(/HTTP (\d{3})/)?.[1] || error.name || 'Unknown';
    failures.push({ source: item.source, status });
    // Article text is optional. Keep the validated headline and publisher link.
    return item;
  }
}

export function shouldSearchLiveNews(text) {
  const value = String(text || '').trim();
  if (!value || value.length < 5) return false;
  return /\b(latest news|breaking news|uganda news|news in uganda|trending in uganda|uganda trends|what(?:'s| is|s) happening|what happened today|recent developments|latest on)\b/i.test(value)
    || /\b(latest|breaking|current|recent|today|right now|trending)\b.{0,50}\b(news|election|president|government|economy|politics|uganda|kampala)\b/i.test(value)
    || /\b(news|election|president|government|economy|politics|uganda|kampala)\b.{0,50}\b(latest|today|right now|recent|happening|trending)\b/i.test(value);
}

export function buildNewsSearchQuery(text) {
  const cleaned = String(text || '').replace(/https?:\/\/\S+/gi, ' ').replace(/[?!.;,]/g, ' ')
    .replace(/\b(what|whats|what's|is|are|the|latest|breaking|news|update|updates|today|right now|currently|happening|going on|tell me|please|about|in uganda|uganda)\b/gi, ' ')
    .replace(/\s+/g, ' ').trim();
  return cleaned || 'Uganda';
}

export async function getUgandaNews({ timespan = '24h', limit = 8, enrich = true } = {}) {
  const providers = [
    { name: 'GDELT', run: () => fetchGdelt('Uganda', timespan, Math.min(20, limit * 2)) },
    { name: 'Google News RSS', run: () => fetchGoogleNews('Uganda', Math.min(20, limit * 2)) }
  ];
  const results = await Promise.all(providers.map(runNewsProvider));
  const combined = [];
  const failures = [];
  const cooldowns = [];
  results.forEach((result, index) => {
    const provider = providers[index].name;
    if (result.status === 'fulfilled') {
      console.info('Spi_tech news provider result:', { provider, articleCount: result.value.length });
      combined.push(...result.value);
      return;
    }
    if (result.status === 'rejected') {
      failures.push({
        provider,
        failureType: result.reason?.name || 'Error',
        detail: String(result.reason?.message || result.reason || 'Unknown failure').slice(0, 240),
        retryInMs: result.retryInMs
      });
    } else if (result.status === 'cooldown') {
      cooldowns.push({ provider, retryInMs: result.retryInMs, failures: result.failures });
    }
  });
  if (!combined.length) {
    const details = [...failures, ...cooldowns].map((item) => {
      const reason = item.detail || `cooldown; retry in ${Math.ceil(item.retryInMs / 1000)} seconds`;
      return `${item.provider}: ${reason}`;
    }).join('; ');
    throw new Error(`Uganda news sources are temporarily unavailable. ${details}`);
  }
  // A provider outage is degraded-but-handled when another source supplied
  // usable articles. Record it as information and back off before retrying.
  failures.forEach((failure) => console.info('Spi_tech news provider temporarily unavailable; fallback source used:', failure));
  const articles = normalizeArticles(combined, limit);
  console.info('Spi_tech fresh news articles after validation:', { articleCount: articles.length, received: combined.length });
  if (!enrich) return articles;
  const enrichmentFailures = [];
  const enriched = await Promise.all(articles.map((item) => enrichArticle(item, enrichmentFailures)));
  if (enrichmentFailures.length) {
    console.info('Spi_tech retained publisher headlines where article text was unavailable:', {
      count: enrichmentFailures.length,
      sources: [...new Set(enrichmentFailures.map((item) => item.source))],
      statuses: [...new Set(enrichmentFailures.map((item) => item.status))]
    });
  }
  return enriched;
}

export async function getLiveNewsContext(userText) {
  if (!shouldSearchLiveNews(userText)) return null;
  try {
    const articles = await getUgandaNews({ timespan: '24h', limit: 6, enrich: true });
    return await createUgandaNewsBriefing(articles, 'Live Uganda news context');
  } catch (error) {
    console.warn('Spi_tech Uganda live news lookup failed:', error.message);
    return 'LIVE UGANDA NEWS UNAVAILABLE: Current Uganda news sources could not be reached. Be transparent and do not invent current events.';
  }
}

export async function fetchTopUgandaNews() {
  const articles = await getUgandaNews({ timespan: '24h', limit: 12, enrich: true });
  return articles.filter((article) => !isFootballTrend(`${article.title || ''} ${article.description || ''}`)).slice(0, 7);
}

export async function fetchUgandaBreakingNews() {
  const articles = await getUgandaNews({ timespan: '6h', limit: 18, enrich: true });
  return articles.filter((article) => !isFootballTrend(`${article.title || ''} ${article.description || ''}`)).slice(0, 12);
}

export async function createUgandaNewsBriefing(articles, heading = 'Uganda News') {
  const valid = Array.isArray(articles) ? articles.filter((item) => item?.title && item?.url && !isFootballTrend(`${item.title} ${item.description || ''}`)) : [];
  if (!valid.length) return `${heading}\nI couldn't retrieve fresh Uganda news right now. I'll try again later.`;
  const evidence = valid.map((item, index) =>
    `STORY ${index + 1}\nHeadline: ${item.title}\nPublisher: ${item.source}\nPublished/seen: ${item.date || 'Not supplied'}\nArticle text or available description: ${item.description || 'Full article text was not accessible; only the headline is available.'}\nLink: ${item.url}`
  ).join('\n\n');
  const prompt = `Prepare a useful Uganda-focused news briefing for a WhatsApp reader in simple English. These must be actual reported events from the supplied publisher articles, never search trends, keywords, speculation or social-media chatter. Use ONLY the supplied evidence. For each story explain what happened, who/where is involved, when it happened, and why it matters when the source supports that. Prioritize meaningful public-interest developments across government, public safety, courts, business, economy, health, education, infrastructure and other important areas. Do not invent details, causes, quotes, figures, motives or consequences. Distinguish confirmed facts from allegations and claims. If the supplied evidence is only a headline, explicitly say the full report could not be accessed and do not fill in missing details. Combine duplicate coverage. Give 4-7 useful stories with a short factual summary and the publisher name for each. Do not include URLs, hyperlinks, Markdown links, or clickable links anywhere in the briefing. Finish with a brief note only if important details remain unclear. Keep it readable and informative, not just a list of headlines.\n\nSOURCE MATERIAL:\n${evidence}`;
  const summary = await summarizeNewsWithAI(prompt);
  if (summary) return `🇺🇬 ${heading}\n\n${summary}`;
  return `🇺🇬 ${heading}\n\n${valid.map((item, i) => `${i + 1}. ${item.title}\n${item.description ? item.description.slice(0, 700) : 'The full article could not be accessed; this is a headline only.'}\nSource: ${item.source}\n${item.url}`).join('\n\n')}`;
}

export async function createBreakingNewsAlert(articles) {
  const valid = (articles || []).filter((item) => !isFootballTrend(`${item?.title || ''} ${item?.description || ''}`)).slice(0, 5);
  if (!valid.length) return null;
  const evidence = valid.map((item) => `Headline: ${item.title}\nPublisher: ${item.source}\nPublished: ${item.date || 'Not supplied'}\nReported details: ${item.description || 'Only the headline was accessible; do not infer further details.'}\nArticle: ${item.url}`).join('\n\n');
  const prompt = `Write a concise but informative Uganda news alert based on these actual publisher reports. Summarize what each report says, not just its headline. Use ONLY the supplied article details; never invent missing facts. Clearly distinguish allegations from confirmed information. If only a headline is available, say so plainly. Include the publisher name with every story. Do not include URLs, hyperlinks, Markdown links, or clickable links anywhere in the alert. Do not include search trends, trending topics, predictions or unrelated commentary.\n\n${evidence}`;
  const summary = await summarizeNewsWithAI(prompt);
  return summary ? `🚨 🇺🇬 UGANDA UPDATE\n\n${summary}` : `🚨 🇺🇬 Uganda update\n${valid.map((item) => `• ${item.title}\n${item.description ? item.description.slice(0, 700) : 'The full report could not be accessed; this is a headline only.'}\nSource: ${item.source}\n${item.url}`).join('\n\n')}`;
}

export function isImportantUgandaStory(article) {
  const text = String(article?.title || '').toLowerCase();
  return /\b(death|killed|crash|explosion|fire|flood|storm|earthquake|attack|arrest|missing|outbreak|epidemic|court|ruling|parliament|president|election|minister|bank of uganda|fuel|tax|shutdown|strike|emergency|warning|security|school closure|power outage)\b/i.test(text);
}

/**
 * Keep news messages readable without exposing publisher URLs or clickable links.
 * Publisher names remain in the surrounding story metadata.
 */
export function removeNewsLinks(value) {
  return String(value || '')
    .replace(/\\[([^\\]]+)\\]\\(https?:\\/\\/[^)]+\\)/gi, '$1')
    .replace(/<a\\b[^>]*>([\\s\\S]*?)<\\/a>/gi, '$1')
    .replace(/https?:\\/\\/[^\\s<>()]+/gi, '')
    .replace(/[ \\t]+([,.;!?])/g, '$1')
    .replace(/[ \\t]{2,}/g, ' ')
    .replace(/\\n[ \\t]+/g, '\\n')
    .replace(/\\n{3,}/g, '\\n\\n')
    .trim();
}

export function articleFingerprint(article) {
  return String(article?.title || '').toLowerCase().replace(/[^a-z0-9]+/g, ' ').trim().slice(0, 180);
}

export function formatUgandaNewsStatus(settings = {}) {
  const news = settings.worldNews || {};
  return `Uganda news monitoring: ${news.enabled === false ? 'OFF' : 'ON'}\nReported-news alerts: ${news.alertsEnabled === false ? 'OFF' : 'ON'}\nDaily briefing: 8:00 AM Kampala time\nSources: published news reports from GDELT and Google News\nDelivery: your private WhatsApp chat only\nNote: monitoring is best-effort while the hosting service is awake. Search trends are not sent as news.`
}
