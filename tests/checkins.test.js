import test from 'node:test';
import assert from 'node:assert/strict';
import {
  PRIVATE_INACTIVITY_MS,
  GROUP_INACTIVITY_MS,
  CHECKIN_COOLDOWN_MS,
  normalizeCheckinJid,
  isCheckinDue
} from '../src/checkins.js';

test('check-in thresholds are three days private and seven days per group', () => {
  assert.equal(PRIVATE_INACTIVITY_MS, 3 * 24 * 60 * 60 * 1000);
  assert.equal(GROUP_INACTIVITY_MS, 7 * 24 * 60 * 60 * 1000);
});

test('check-ins have a seven-day global cooldown', () => {
  assert.equal(CHECKIN_COOLDOWN_MS, 7 * 24 * 60 * 60 * 1000);
});

test('JID normalization removes device suffixes and ignores case', () => {
  assert.equal(normalizeCheckinJid('12345:7@S.WHATSAPP.NET'), '12345@s.whatsapp.net');
  assert.equal(normalizeCheckinJid('+256700123456'), '256700123456@s.whatsapp.net');
});

test('private check-in becomes due at exactly three days', () => {
  const now = new Date('2026-11-20T00:00:00.000Z');
  const lastActivityAt = new Date(now.getTime() - PRIVATE_INACTIVITY_MS).toISOString();
  assert.equal(isCheckinDue({ lastActivityAt, thresholdMs: PRIVATE_INACTIVITY_MS, now }), true);
});

test('group check-in is not due before seven full days', () => {
  const now = new Date('2026-11-20T00:00:00.000Z');
  const lastActivityAt = new Date(now.getTime() - GROUP_INACTIVITY_MS + 1).toISOString();
  assert.equal(isCheckinDue({ lastActivityAt, thresholdMs: GROUP_INACTIVITY_MS, now }), false);
});

test('a new activity or recent check-in prevents another message', () => {
  const now = new Date('2026-11-20T00:00:00.000Z');
  const lastActivityAt = new Date(now.getTime() - GROUP_INACTIVITY_MS).toISOString();
  assert.equal(isCheckinDue({ lastActivityAt, lastSentAt: now.toISOString(), thresholdMs: GROUP_INACTIVITY_MS, now }), false);
  assert.equal(isCheckinDue({ lastActivityAt, lastCheckinAt: now.toISOString(), thresholdMs: GROUP_INACTIVITY_MS, now }), false);
});
