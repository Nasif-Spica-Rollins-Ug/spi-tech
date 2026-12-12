import test from 'node:test';
import assert from 'node:assert/strict';
import { summarizeAutonomousWorkSignals } from '../src/autonomous-work-engine.js';

test('autonomous work signal summarizer groups recurring failures without retaining private details', () => {
  const rows = [
    { id: 1, event_type: 'message_processing_failed', outcome: 'failed', component: 'message_handler', created_at: '2026-12-12T10:00:00Z', detail: 'private text must not be copied' },
    { id: 2, event_type: 'message_processing_failed', outcome: 'failed', component: 'message_handler', created_at: '2026-12-12T10:01:00Z' },
    { id: 3, event_type: 'message_processing_failed', outcome: 'failed', component: 'message_handler', created_at: '2026-12-12T10:02:00Z' },
    { id: 4, event_type: 'message_sent', outcome: 'sent', component: 'whatsapp', created_at: '2026-12-12T10:03:00Z' }
  ];
  const [item] = summarizeAutonomousWorkSignals(rows);
  assert.equal(item.workType, 'recurring_operational_failure');
  assert.equal(item.payload.eventType, 'message_processing_failed');
  assert.equal(item.payload.component, 'message_handler');
  assert.equal(item.payload.occurrences, 3);
  assert.deepEqual(item.payload.evidenceEventIds, ['1', '2', '3']);
  assert.equal(JSON.stringify(item).includes('private text'), false);
});

test('isolated or successful events do not create autonomous work', () => {
  assert.deepEqual(summarizeAutonomousWorkSignals([
    { event_type: 'message_processing_failed', outcome: 'failed', component: 'message_handler' },
    { event_type: 'message_sent', outcome: 'sent', component: 'whatsapp' }
  ]), []);
});

test('normalizes human-readable component labels without retaining unsafe characters', () => {
  const [item] = summarizeAutonomousWorkSignals([
    { event_type: 'runtime_error', outcome: 'failed', component: 'bad component name' },
    { event_type: 'runtime_error', outcome: 'failed', component: 'bad component name' },
    { event_type: 'runtime_error', outcome: 'failed', component: 'bad component name' }
  ]);
  assert.equal(item.payload.component, 'bad_component_name');
  assert.equal(item.payload.occurrences, 3);
});
