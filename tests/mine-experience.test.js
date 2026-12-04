import test from 'node:test';
import assert from 'node:assert/strict';
import {
  MINE_CHECKIN_INACTIVITY_MS,
  MINE_CHECKIN_COOLDOWN_MS,
  normalizeMinePhone,
  isMineFeatureConfigured,
  isMineContact,
  activateMineOnInbound,
  optOutMine,
  optInMine,
  isMineCheckinDue,
  MINE_TEST_MODE_TTL_MS,
  enableMineTestMode,
  disableMineTestMode,
  isMineTestModeActive
} from '../src/mine-experience.js';

test('Mine accepts only an explicitly configured feature and valid recipient number', () => {
  assert.equal(isMineFeatureConfigured({ enabled: true, phoneNumber: '+256 700 123 456' }), true);
  assert.equal(isMineFeatureConfigured({ enabled: false, phoneNumber: '+256 700 123 456' }), false);
  assert.equal(isMineFeatureConfigured({ enabled: true, phoneNumber: 'not-a-number' }), false);
});

test('Mine phone normalization handles Uganda local-prefix formatting', () => {
  assert.equal(normalizeMinePhone('+256 0700 123 456'), '256700123456');
  assert.equal(normalizeMinePhone('256700123456:4@s.whatsapp.net'), '256700123456');
});

test('Mine contact matching is exact and never uses partial-number matching', () => {
  const input = { configuredNumber: '+256700123456', remoteJid: 'other@s.whatsapp.net', aliases: ['256700123456@s.whatsapp.net'] };
  assert.equal(isMineContact(input), true);
  assert.equal(isMineContact({ ...input, aliases: ['25670012345@s.whatsapp.net'] }), false);
  assert.equal(isMineContact({ ...input, aliases: ['2567001234567@s.whatsapp.net'] }), false);
});

test('the first inbound message activates Mine and later messages preserve activation time', () => {
  const first = activateMineOnInbound({}, {
    jid: '256700123456@s.whatsapp.net',
    aliases: ['256700123456:2@s.whatsapp.net'],
    now: new Date('2026-12-01T10:00:00Z')
  });
  assert.equal(first.enabled, true);
  assert.equal(first.activated, true);
  assert.equal(first.activatedAt, '2026-12-01T10:00:00.000Z');
  const second = activateMineOnInbound(first, {
    jid: first.jid,
    now: new Date('2026-12-02T10:00:00Z')
  });
  assert.equal(second.activated, false);
  assert.equal(second.activatedAt, first.activatedAt);
  assert.equal(second.lastActivityAt, '2026-12-02T10:00:00.000Z');
});

test('a deliberate opt-out prevents automatic reactivation until explicit opt-in', () => {
  const optedOut = optOutMine({ enabled: true }, new Date('2026-12-01T10:00:00Z'));
  const inbound = activateMineOnInbound(optedOut, {
    jid: '256700123456@s.whatsapp.net',
    now: new Date('2026-12-02T10:00:00Z')
  });
  assert.equal(inbound.enabled, false);
  assert.equal(inbound.optedOut, true);
  const optedIn = optInMine(inbound, new Date('2026-12-03T10:00:00Z'));
  assert.equal(optedIn.enabled, true);
  assert.equal(optedIn.optedOut, false);
});

test('Mine check-ins obey inactivity and cooldown limits', () => {
  const now = new Date('2026-12-05T00:00:00Z');
  assert.equal(MINE_CHECKIN_INACTIVITY_MS, 3 * 24 * 60 * 60 * 1000);
  assert.equal(MINE_CHECKIN_COOLDOWN_MS, 7 * 24 * 60 * 60 * 1000);
  assert.equal(isMineCheckinDue({ lastActivityAt: new Date(now - MINE_CHECKIN_INACTIVITY_MS).toISOString(), now }), true);
  assert.equal(isMineCheckinDue({ lastActivityAt: new Date(now - MINE_CHECKIN_INACTIVITY_MS).toISOString(), lastCheckinAt: now.toISOString(), now }), false);
});

test('owner Mine test mode expires after one hour and is independent of girlfriend opt-in state', () => {
  const started = new Date('2026-12-05T00:00:00.000Z');
  const state = enableMineTestMode({}, started);
  assert.equal(MINE_TEST_MODE_TTL_MS, 60 * 60 * 1000);
  assert.equal(isMineTestModeActive(state, new Date('2026-12-05T00:59:59.000Z')), true);
  assert.equal(isMineTestModeActive(state, new Date('2026-12-05T01:00:00.000Z')), false);
  assert.deepEqual(disableMineTestMode(), { enabled: false, startedAt: null, expiresAt: null });
});
