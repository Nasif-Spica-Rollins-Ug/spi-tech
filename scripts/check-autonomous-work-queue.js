import assert from 'node:assert/strict';
import { randomUUID } from 'node:crypto';
import { Pool } from 'pg';
import {
  observeAutonomousWorkSignals,
  processNextAutonomousWorkItem,
  closeAutonomousWorkPool
} from '../src/autonomous-work-engine.js';

if (!process.env.DATABASE_URL) throw new Error('DATABASE_URL is required for the autonomous queue integration test.');

const pool = new Pool({
  connectionString: process.env.DATABASE_URL,
  max: 2,
  ssl: process.env.DATABASE_SSL === 'false' ? false : { rejectUnauthorized: false }
});
const component = 'autonomous_queue_test_' + randomUUID().replaceAll('-', '');
let queueId = null;

try {
  await pool.query(`
    CREATE TABLE IF NOT EXISTS public.spi_tech_monitoring_events (
      id bigserial PRIMARY KEY,
      event_type text NOT NULL,
      scope text NOT NULL,
      outcome text NOT NULL,
      component text NOT NULL,
      duration_ms integer,
      created_at timestamptz NOT NULL DEFAULT now(),
      detail text
    )
  `);
  await pool.query(
    `INSERT INTO public.spi_tech_monitoring_events (event_type,scope,outcome,component)
     VALUES ('message_processing_failed','system','failed',$1),
            ('message_processing_failed','system','failed',$1),
            ('message_processing_failed','system','failed',$1)`,
    [component]
  );

  const observed = await observeAutonomousWorkSignals();
  assert.ok(observed.queued >= 1, 'three repeated failures should enqueue one task');

  const failed = await processNextAutonomousWorkItem(async (item) => {
    assert.equal(item.payload.component, component);
    throw new Error('intentional retry-path test');
  });
  assert.equal(failed.status, 'retry_scheduled');

  const queued = await pool.query(
    `SELECT id,status,attempts FROM public.spi_tech_autonomous_work_queue
      WHERE payload->>'component'=$1 ORDER BY created_at DESC LIMIT 1`,
    [component]
  );
  assert.equal(queued.rows[0]?.status, 'pending');
  assert.equal(Number(queued.rows[0]?.attempts), 1);
  queueId = queued.rows[0].id;

  await pool.query(
    'UPDATE public.spi_tech_autonomous_work_queue SET next_attempt_at=now() WHERE id=$1',
    [queueId]
  );

  const handlers = await Promise.all([
    processNextAutonomousWorkItem(async () => {
      await new Promise((resolve) => setTimeout(resolve, 100));
      return { verified: true, worker: 1 };
    }),
    processNextAutonomousWorkItem(async () => ({ verified: true, worker: 2 }))
  ]);
  assert.equal(handlers.filter(Boolean).length, 1, 'SKIP LOCKED must allow only one worker to claim the task');
  const completed = await pool.query(
    'SELECT status,result FROM public.spi_tech_autonomous_work_queue WHERE id=$1',
    [queueId]
  );
  assert.equal(completed.rows[0]?.status, 'completed');
  assert.equal(completed.rows[0]?.result?.verified, true);

  console.log('Autonomous work queue integration passed: event ingestion, retry persistence, and exclusive claiming.');
} finally {
  if (queueId) await pool.query('DELETE FROM public.spi_tech_autonomous_work_queue WHERE id=$1', [queueId]).catch(() => {});
  await pool.query('DELETE FROM public.spi_tech_monitoring_events WHERE component=$1', [component]).catch(() => {});
  await closeAutonomousWorkPool();
  await pool.end();
}
