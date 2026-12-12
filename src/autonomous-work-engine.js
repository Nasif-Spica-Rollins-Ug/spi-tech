import { randomUUID } from 'node:crypto';
import { Pool } from 'pg';

let pool;
let schemaReady;

function database() {
  if (!process.env.DATABASE_URL) throw new Error('Autonomous work queue requires DATABASE_URL.');
  if (!pool) pool = new Pool({
    connectionString: process.env.DATABASE_URL,
    max: 2,
    idleTimeoutMillis: 30000,
    connectionTimeoutMillis: 10000,
    ssl: process.env.DATABASE_SSL === 'false' ? false : { rejectUnauthorized: false }
  });
  return pool;
}

async function ensureSchema() {
  if (!schemaReady) schemaReady = (async () => {
    const db = database();
    await db.query(`
      CREATE TABLE IF NOT EXISTS public.spi_tech_autonomous_work_queue (
        id text PRIMARY KEY,
        dedupe_key text NOT NULL UNIQUE,
        work_type text NOT NULL,
        priority integer NOT NULL DEFAULT 50,
        status text NOT NULL DEFAULT 'pending'
          CHECK (status IN ('pending','claimed','completed','failed')),
        attempts integer NOT NULL DEFAULT 0,
        payload jsonb NOT NULL DEFAULT '{}'::jsonb,
        result jsonb,
        last_error text,
        next_attempt_at timestamptz NOT NULL DEFAULT now(),
        claimed_at timestamptz,
        created_at timestamptz NOT NULL DEFAULT now(),
        updated_at timestamptz NOT NULL DEFAULT now(),
        completed_at timestamptz
      )
    `);
    await db.query('CREATE INDEX IF NOT EXISTS spi_tech_autonomous_work_ready_idx ON public.spi_tech_autonomous_work_queue (status, priority DESC, next_attempt_at, created_at)');
  })().catch((error) => { schemaReady = null; throw error; });
  await schemaReady;
  return database();
}

// Only operational metadata is admitted. Conversation text, phone numbers,
// JIDs, message bodies, credentials and arbitrary event detail never enter tasks.
export function summarizeAutonomousWorkSignals(rows = []) {
  const grouped = new Map();
  for (const row of Array.isArray(rows) ? rows : []) {
    const eventType = String(row.event_type || '');
    const component = String(row.component || 'unknown').trim().toLowerCase().replace(/[^a-z0-9_.-]+/g, '_').slice(0, 80);
    if (!/failed|error/i.test(eventType) && String(row.outcome || '') !== 'failed') continue;
    if (!/^[a-z0-9_.-]{2,80}$/i.test(component)) continue;
    const key = eventType.slice(0, 80) + ':' + component;
    const current = grouped.get(key) || {
      eventType: eventType.slice(0, 80),
      component,
      count: 0,
      firstSeenAt: row.created_at || null,
      lastSeenAt: row.created_at || null,
      evidenceIds: []
    };
    current.count += 1;
    if (row.created_at && (!current.firstSeenAt || new Date(row.created_at) < new Date(current.firstSeenAt))) current.firstSeenAt = row.created_at;
    if (row.created_at && (!current.lastSeenAt || new Date(row.created_at) > new Date(current.lastSeenAt))) current.lastSeenAt = row.created_at;
    if (row.id !== undefined && current.evidenceIds.length < 20) current.evidenceIds.push(String(row.id));
    grouped.set(key, current);
  }
  return [...grouped.values()]
    .filter((item) => item.count >= 3)
    .map((item) => ({
      dedupeKey: [item.eventType, item.component, new Date(item.lastSeenAt || Date.now()).toISOString().slice(0, 13)].join(':'),
      workType: 'recurring_operational_failure',
      priority: Math.min(100, 60 + item.count),
      payload: {
        eventType: item.eventType,
        component: item.component,
        occurrences: item.count,
        firstSeenAt: item.firstSeenAt,
        lastSeenAt: item.lastSeenAt,
        evidenceEventIds: item.evidenceIds
      }
    }))
    .sort((a, b) => b.priority - a.priority);
}

export async function observeAutonomousWorkSignals() {
  const db = await ensureSchema();
  const events = await db.query(`
    SELECT id, event_type, outcome, component, created_at
      FROM public.spi_tech_monitoring_events
     WHERE created_at >= now() - interval '30 minutes'
       AND (event_type ILIKE '%failed%' OR event_type ILIKE '%error%' OR outcome = 'failed')
     ORDER BY created_at DESC
     LIMIT 500
  `);
  const candidates = summarizeAutonomousWorkSignals(events.rows);
  let inserted = 0;
  for (const candidate of candidates) {
    const result = await db.query(`
      INSERT INTO public.spi_tech_autonomous_work_queue
        (id, dedupe_key, work_type, priority, payload)
      VALUES ($1,$2,$3,$4,$5::jsonb)
      ON CONFLICT (dedupe_key) DO NOTHING
      RETURNING id
    `, [randomUUID(), candidate.dedupeKey, candidate.workType, candidate.priority, JSON.stringify(candidate.payload)]);
    inserted += result.rowCount || 0;
  }
  return { observedEvents: events.rowCount || 0, queued: inserted };
}

export async function processNextAutonomousWorkItem(handler) {
  if (typeof handler !== 'function') throw new TypeError('A work-item handler is required.');
  const db = await ensureSchema();
  const client = await db.connect();
  let item;
  try {
    await client.query('BEGIN');
    const claimed = await client.query(`
      WITH candidate AS (
        SELECT id FROM public.spi_tech_autonomous_work_queue
         WHERE ((status='pending' AND next_attempt_at <= now())
             OR (status='claimed' AND claimed_at < now() - interval '15 minutes'))
           AND attempts < 4
         ORDER BY priority DESC, created_at ASC
         LIMIT 1
         FOR UPDATE SKIP LOCKED
      )
      UPDATE public.spi_tech_autonomous_work_queue q
         SET status='claimed', attempts=q.attempts+1, claimed_at=now(), updated_at=now()
        FROM candidate WHERE q.id=candidate.id
      RETURNING q.id,q.work_type,q.priority,q.attempts,q.payload
    `);
    item = claimed.rows[0] || null;
    await client.query('COMMIT');
  } catch (error) {
    await client.query('ROLLBACK').catch(() => {});
    throw error;
  } finally {
    client.release();
  }
  if (!item) return null;

  const workItem = {
    id: item.id,
    type: item.work_type,
    priority: Number(item.priority),
    attempts: Number(item.attempts),
    payload: item.payload || {}
  };
  try {
    const result = await handler(workItem);
    await db.query(`
      UPDATE public.spi_tech_autonomous_work_queue
         SET status='completed', result=$2::jsonb, last_error=NULL,
             completed_at=now(), claimed_at=NULL, updated_at=now()
       WHERE id=$1
    `, [item.id, JSON.stringify(result || {})]);
    return { id: item.id, status: 'completed', result };
  } catch (error) {
    const message = String(error?.message || error).slice(0, 1200);
    await db.query(`
      UPDATE public.spi_tech_autonomous_work_queue
         SET status=CASE WHEN attempts >= 4 THEN 'failed' ELSE 'pending' END,
             last_error=$2,
             next_attempt_at=now() + (LEAST(60, power(2, attempts)::int) * interval '1 minute'),
             claimed_at=NULL, updated_at=now()
       WHERE id=$1
    `, [item.id, message]);
    console.warn('Autonomous work item failed and was scheduled for safe retry:', item.id, message);
    return { id: item.id, status: 'retry_scheduled', error: message };
  }
}

export async function updateAutonomousWorkPayload(id, payload) {
  const db = await ensureSchema();
  const result = await db.query(
    'UPDATE public.spi_tech_autonomous_work_queue SET payload=$2::jsonb,updated_at=now() WHERE id=$1 AND status=\'claimed\'',
    [String(id), JSON.stringify(payload || {})]
  );
  return (result.rowCount || 0) > 0;
}

export async function getAutonomousWorkQueueStatus() {
  const db = await ensureSchema();
  const result = await db.query(`
    SELECT status, COUNT(*)::int AS count
      FROM public.spi_tech_autonomous_work_queue
     GROUP BY status
  `);
  return Object.fromEntries(result.rows.map((row) => [row.status, Number(row.count)]));
}

export async function closeAutonomousWorkPool() {
  if (!pool) return;
  const active = pool;
  pool = null;
  schemaReady = null;
  await active.end();
}
