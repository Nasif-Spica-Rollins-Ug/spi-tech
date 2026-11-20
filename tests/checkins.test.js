import test from 'node:test';
import assert from 'node:assert/strict';
import {
  PRIVATE_INACTIVITY_MS,
  GROUP_INACTIVITY_MS,
  CHECKIN_COOLDOWN_MS,
  normalizeCheckinJid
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
});
