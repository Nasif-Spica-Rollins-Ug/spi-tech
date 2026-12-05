import test from 'node:test';
import assert from 'node:assert/strict';
import {
  sanitizeSpiTechMonitoringEvent,
  normalizeMonitoringPeriod,
  monitoringRange,
  normalizeMonitoringLimit
} from '../src/spi-tech-monitoring.js';

test('monitoring events keep only allowlisted operational metadata', () => {
  const event = sanitizeSpiTechMonitoringEvent({
    eventType: 'message_received',
    scope: 'group',
    outcome: 'ok',
    component: 'message handler',
    durationMs: 25,
    message: 'must never be stored',
    jid: '123@g.us',
    participant: '456@s.whatsapp.net'
  });

  assert.deepEqual(event, {
    eventType: 'message_received',
    scope: 'group',
    outcome: 'ok',
    component: 'message_handler',
    durationMs: 25,
    detail: null
  });
  assert.equal(Object.hasOwn(event, 'message'), false);
  assert.equal(Object.hasOwn(event, 'jid'), false);
});

test('WhatsApp delivery and read receipts are accepted by monitoring', () => {
  assert.equal(sanitizeSpiTechMonitoringEvent({ eventType: 'message_delivery' }).eventType, 'message_delivery');
  assert.equal(sanitizeSpiTechMonitoringEvent({ eventType: 'message_read' }).eventType, 'message_read');
});

test('message processing failures are accepted for failure breakdowns', () => {
  const event = sanitizeSpiTechMonitoringEvent({
    eventType: 'message_processing_failed',
    scope: 'private',
    outcome: 'failed',
    component: 'message_handler'
  });
  assert.equal(event.eventType, 'message_processing_failed');
  assert.equal(event.outcome, 'failed');
});

test('unknown event types and malformed records are rejected', () => {
  assert.equal(sanitizeSpiTechMonitoringEvent(null), null);
  assert.equal(sanitizeSpiTechMonitoringEvent({ eventType: 'message_body_saved' }), null);
});

test('monitoring period windows are bounded and deterministic', () => {
  const now = Date.parse('2026-12-15T12:00:00.000Z');
  assert.equal(normalizeMonitoringPeriod('year'), null);
  assert.equal(monitoringRange('day', now).from, '2026-12-14T21:00:00.000Z');
  assert.equal(monitoringRange('week', now).from, '2026-12-13T21:00:00.000Z');
  assert.equal(monitoringRange('month', now).from, '2026-11-30T21:00:00.000Z');
});

test('event page size is clamped', () => {
  assert.equal(normalizeMonitoringLimit('500'), 100);
  assert.equal(normalizeMonitoringLimit('-4'), 1);
  assert.equal(normalizeMonitoringLimit('invalid'), 30);
});

test('monitoring diagnostics accept only short non-sensitive operational metadata', () => {
  const event = sanitizeSpiTechMonitoringEvent({
    eventType: 'connection_changed', scope: 'system', outcome: 'disconnected',
    component: 'whatsapp', detail: 'status=401;reason=logged_out',
    message: 'private message', jid: '123@s.whatsapp.net'
  });
  assert.equal(event.detail, 'status=401;reason=logged_out');
  const unsafe = sanitizeSpiTechMonitoringEvent({
    eventType: 'connection_changed', detail: 'pairing code 12345678'
  });
  assert.equal(unsafe.detail, null);
});
