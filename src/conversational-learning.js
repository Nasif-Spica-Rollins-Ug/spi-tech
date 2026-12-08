import { createHash } from 'node:crypto';
import { Pool } from 'pg';

let pool = null;
let schemaReady = null;

const normalize = (value) => String(value || '').toLowerCase().normalize('NFKD')
  .replace(/[\u0300-\u036f]/g, '').replace(/[^\p{L}\p{N}]+/gu, ' ').trim().slice(0, 500);
const sha = (value) => createHash('sha256').update(String(value)).digest('hex');

function database() {
  if (!process.env.DATABASE_URL) return null;
  if (!pool) pool = new Pool({
    connectionString: process.env.DATABASE_URL,
    max: 2,
    idleTimeoutMillis: 30000,
    connectionTimeoutMillis: 8000,
    ssl: process.env.DATABASE_SSL === 'false' ? false : { rejectUnauthorized: false }
  });
  return pool;
}

async function ensureSchema() {
  const p = database();
  if (!p) return null;
  if (!schemaReady) {
    schemaReady = p.query(`
      CREATE TABLE IF NOT EXISTS public.spi_tech_conversation_lessons (
        id text PRIMARY KEY,
        scenario text NOT NULL,
        category text NOT NULL,
        lesson text NOT NULL,
        principles jsonb NOT NULL DEFAULT '[]'::jsonb,
        conditions jsonb NOT NULL DEFAULT '[]'::jsonb,
        exceptions jsonb NOT NULL DEFAULT '[]'::jsonb,
        sources jsonb NOT NULL DEFAULT '[]'::jsonb,
        confidence text NOT NULL CHECK (confidence IN ('low','medium','high')),
        created_at timestamptz NOT NULL DEFAULT now(),
        updated_at timestamptz NOT NULL DEFAULT now(),
        last_used_at timestamptz,
        usage_count integer NOT NULL DEFAULT 0
      );
      CREATE INDEX IF NOT EXISTS spi_tech_conversation_lessons_search_idx
        ON public.spi_tech_conversation_lessons USING GIN (
          to_tsvector('simple', coalesce(scenario, '') || ' ' || coalesce(category, '') ||
            ' ' || coalesce(lesson, '') || ' ' || coalesce(principles::text, '') ||
            ' ' || coalesce(conditions::text, ''))
        );
    `).catch((error) => { schemaReady = null; throw error; });
  }
  await schemaReady;
  return p;
}

export function parseConversationalLearningRequest(value, currentMessage = '', transcriptText = '') {
  const match = String(value || '').trim().match(/^\[\[SELF_LEARN:\s*([\s\S]{3,220}?)\s*\]\]$/i);
  if (!match) return null;
  const query = match[1].replace(/[\r\n]+/g, ' ').replace(/\s+/g, ' ').trim();
  if (query.length < 3 || /@|\b(?:phone|number|address|password|secret)\b/i.test(query) || /\b\d{4,}\b/.test(query)) return null;
  const normalizedQuery = normalize(query);
  const normalizedMessage = normalize(currentMessage);
  if (normalizedMessage.length >= 5 && normalizedQuery.includes(normalizedMessage)) return null;
  const ordinaryCapitalizedWords = new Set(['Today', 'Tomorrow', 'Yesterday', 'Good', 'Morning', 'Evening', 'Please', 'Thanks', 'Sorry', 'Hello', 'Hey', 'Hi']);
  const privateContext = String(currentMessage || '') + ' ' + String(transcriptText || '');
  const possibleNames = (privateContext.match(/\b[A-Z][a-z]{2,}\b/g) || [])
    .filter((word) => !ordinaryCapitalizedWords.has(word));
  const queryWords = new Set(normalizedQuery.split(' '));
  if (possibleNames.some((name) => queryWords.has(normalize(name)))) return null;
  return { query };
}

export function describeConversationTime(timestamp = Date.now(), timeZone = process.env.BOT_TIME_ZONE || 'Africa/Kampala') {
  const date = new Date(Number(timestamp) || Date.now());
  let hour = date.getUTCHours();
  let minute = date.getUTCMinutes();
  let zone = timeZone;
  try {
    const parts = new Intl.DateTimeFormat('en-GB', {
      timeZone, hour: '2-digit', minute: '2-digit', hourCycle: 'h23'
    }).formatToParts(date);
    hour = Number(parts.find((part) => part.type === 'hour')?.value ?? hour);
    minute = Number(parts.find((part) => part.type === 'minute')?.value ?? minute);
  } catch {
    zone = 'UTC';
  }
  const period = hour >= 0 && hour < 5 ? 'late night around midnight'
    : hour < 12 ? 'morning'
      : hour < 17 ? 'afternoon'
        : hour < 21 ? 'evening' : 'night';
  return { timeZone: zone, localTime: String(hour).padStart(2, '0') + ':' + String(minute).padStart(2, '0'), period, searchTerms: period + ' time of day' };
}

export function shouldSelfLearnLateNightGreeting({ message = '', timeContext = null, lessons = [] } = {}) {
  const isShortGreeting = /^(?:hi|hey|hello|yo|hiya|heya|good morning|morning|good afternoon|good evening|evening)[!. ]*$/i.test(String(message).trim());
  const hasReusableGreetingLesson = (Array.isArray(lessons) ? lessons : []).some((item) =>
    /greet|social opening/i.test(String(item?.scenario || '') + ' ' + String(item?.category || ''))
  );
  return Boolean(isShortGreeting && timeContext?.period === 'late night around midnight' && !hasReusableGreetingLesson);
}

export function buildConversationalLearningSearchText({ message = '', transcript = [], timeContext = null } = {}) {
  const value = String(message || '').toLowerCase();
  const terms = [value];
  if (/^(?:hi|hey|hello|yo|hiya|heya|good morning|morning|good afternoon|good evening|evening)[!. ]*$/i.test(value.trim())) {
    terms.push('greeting short social opening conversational response');
  }
  if (/\b(?:sad|upset|disappointed|depressed|worried|scared|anxious|hurt|lonely|crying)\b/i.test(value)) {
    terms.push('emotional support empathy responding to distress');
  }
  if (/\b(?:sorry|apolog(?:y|ise|ize|etic))\b/i.test(value)) terms.push('apology acknowledgement repair conversation');
  if (/\b(?:angry|annoyed|frustrated|mad)\b/i.test(value)) terms.push('conflict de escalation respectful response');
  if (/\b(?:thank|thanks|appreciate)\b/i.test(value)) terms.push('gratitude acknowledgement');
  if (/\b(?:urgent|emergency|danger|help now)\b/i.test(value)) terms.push('urgent safety support immediate response');
  if (timeContext?.period) terms.push(timeContext.period, timeContext.searchTerms || '');
  const recent = (Array.isArray(transcript) ? transcript : []).slice(-4)
    .map((entry) => String(entry?.text || '')).join(' ');
  terms.push(recent);
  return normalize(terms.join(' '));
}

function makeTsQuery(value) {
  const words = [...new Set(normalize(value).split(' ').filter((word) => word.length >= 3))].slice(0, 18);
  return words.map((word) => word.replace(/[^\p{L}\p{N}]/gu, '') + ':*').filter((word) => word.length > 2).join(' | ');
}

export async function retrieveConversationalLessons(searchText, limit = 4) {
  const tsQuery = makeTsQuery(searchText);
  if (!tsQuery) return [];
  try {
    const p = await ensureSchema();
    if (!p) return [];
    const result = await p.query(
      `SELECT id,scenario,category,lesson,principles,conditions,exceptions,sources,confidence
         FROM public.spi_tech_conversation_lessons
        WHERE to_tsvector('simple', coalesce(scenario, '') || ' ' || coalesce(category, '') ||
          ' ' || coalesce(lesson, '') || ' ' || coalesce(principles::text, '') ||
          ' ' || coalesce(conditions::text, '')) @@ to_tsquery('simple', $1)
        ORDER BY ts_rank_cd(
          to_tsvector('simple', coalesce(scenario, '') || ' ' || coalesce(category, '') ||
            ' ' || coalesce(lesson, '') || ' ' || coalesce(principles::text, '') ||
            ' ' || coalesce(conditions::text, '')),
          to_tsquery('simple', $1)
        ) DESC, updated_at DESC
        LIMIT $2`,
      [tsQuery, Math.max(1, Math.min(6, Number(limit) || 4))]
    );
    const ids = result.rows.map((row) => row.id);
    if (ids.length) await p.query(
      'UPDATE public.spi_tech_conversation_lessons SET last_used_at=now(), usage_count=usage_count+1 WHERE id = ANY($1::text[])',
      [ids]
    );
    return result.rows.map((row) => ({
      scenario: row.scenario,
      category: row.category,
      lesson: row.lesson,
      principles: Array.isArray(row.principles) ? row.principles : [],
      conditions: Array.isArray(row.conditions) ? row.conditions : [],
      exceptions: Array.isArray(row.exceptions) ? row.exceptions : [],
      sources: Array.isArray(row.sources) ? row.sources : [],
      confidence: row.confidence
    }));
  } catch (error) {
    console.warn('Spi_tech conversational learning retrieval failed:', error.message);
    return [];
  }
}

export function formatConversationalLessons(items = []) {
  if (!Array.isArray(items) || !items.length) return 'No matching saved conversational lessons were found.';
  return items.slice(0, 5).map((item, index) => [
    (index + 1) + '. Situation: ' + String(item.scenario || '').slice(0, 240),
    'Category: ' + String(item.category || 'general').slice(0, 80),
    'Reusable lesson: ' + String(item.lesson || '').slice(0, 1200),
    item.principles?.length ? 'Principles: ' + item.principles.slice(0, 5).join('; ') : '',
    item.conditions?.length ? 'Applies when: ' + item.conditions.slice(0, 4).join('; ') : '',
    item.exceptions?.length ? 'Exceptions: ' + item.exceptions.slice(0, 4).join('; ') : '',
    'Confidence: ' + String(item.confidence || 'low')
  ].filter(Boolean).join('\n')).join('\n\n');
}

export async function saveConversationalLesson(lesson = {}) {
  const scenario = String(lesson.scenario || '').replace(/[\r\n]+/g, ' ').trim().slice(0, 240);
  const category = String(lesson.category || 'general').trim().slice(0, 80);
  const text = String(lesson.lesson || '').replace(/[\r\n]+/g, ' ').trim().slice(0, 1200);
  if (scenario.length < 8 || text.length < 40) return false;
  const sources = (Array.isArray(lesson.sources) ? lesson.sources : []).map((item) => {
    const url = typeof item === 'string' ? item : item?.url;
    try {
      const parsed = new URL(String(url || ''));
      if (!['http:', 'https:'].includes(parsed.protocol)) return null;
      return { title: String(item?.title || parsed.hostname).slice(0, 180), url: parsed.toString(), source: String(item?.source || parsed.hostname).slice(0, 100) };
    } catch { return null; }
  }).filter(Boolean).slice(0, 6);
  if (!sources.length) return false;
  const cleanList = (value) => (Array.isArray(value) ? value : [])
    .map((item) => String(item || '').replace(/[\r\n]+/g, ' ').trim().slice(0, 220))
    .filter(Boolean).slice(0, 6);
  const principles = cleanList(lesson.principles);
  const conditions = cleanList(lesson.conditions);
  const exceptions = cleanList(lesson.exceptions);
  const confidence = sources.length >= 2 ? 'medium' : 'low';
  const id = sha(normalize(scenario));
  const p = await ensureSchema();
  if (!p) return false;
  await p.query(
    `INSERT INTO public.spi_tech_conversation_lessons
      (id,scenario,category,lesson,principles,conditions,exceptions,sources,confidence)
     VALUES ($1,$2,$3,$4,$5::jsonb,$6::jsonb,$7::jsonb,$8::jsonb,$9)
     ON CONFLICT (id) DO UPDATE SET
       scenario=EXCLUDED.scenario, category=EXCLUDED.category, lesson=EXCLUDED.lesson,
       principles=EXCLUDED.principles, conditions=EXCLUDED.conditions,
       exceptions=EXCLUDED.exceptions, sources=EXCLUDED.sources,
       confidence=EXCLUDED.confidence, updated_at=now()`,
    [id, scenario, category, text, JSON.stringify(principles), JSON.stringify(conditions),
      JSON.stringify(exceptions), JSON.stringify(sources), confidence]
  );
  return true;
}

export async function resetConversationalLessons() {
  const p = await ensureSchema();
  if (!p) return false;
  await p.query('DELETE FROM public.spi_tech_conversation_lessons');
  return true;
}
