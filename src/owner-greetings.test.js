import test from 'node:test';
import assert from 'node:assert/strict';
import {
  createOwnerGreeting,
  findOwnerPrivateChatJid,
  getNextOwnerGreetingAt,
  isOwnerGreetingDue,
  OWNER_GREETING_MIN_INTERVAL_MS,
  OWNER_GREETING_MAX_INTERVAL_MS,
  OWNER_GREETING_QUIET_PERIOD_MS
} from './owner-greetings.js';

test('next check-in is randomized between 36 hours and five days', () => {
  const from = new Date('2026-11-26T06:00:00.000Z');
  const earliest = new Date(getNextOwnerGreetingAt(from, () => 0)).getTime();
  const latest = new Date(getNextOwnerGreetingAt(from, () => 0.999999)).getTime();
  assert.equal(earliest - from.getTime(), OWNER_GREETING_MIN_INTERVAL_MS);
  assert.ok(latest - from.getTime() <= OWNER_GREETING_MAX_INTERVAL_MS);
  assert.ok(latest > earliest);
});

test('owner greeting waits for both the randomized due time and 24 hours of quiet', () => {
  const lastActivityAt = '2026-11-26T06:00:00.000Z';
  const nextCheckInAt = '2026-11-27T18:00:00.000Z';
  assert.equal(isOwnerGreetingDue({
    lastActivityAt,
    nextCheckInAt,
    now: new Date('2026-11-27T17:59:59.000Z')
  }), false);
  assert.equal(isOwnerGreetingDue({
    lastActivityAt,
    nextCheckInAt,
    now: new Date('2026-11-27T18:00:00.000Z')
  }), true);
  assert.equal(isOwnerGreetingDue({
    lastActivityAt: '2026-11-27T12:00:00.000Z',
    nextCheckInAt,
    now: new Date('2026-11-27T18:00:00.000Z')
  }), false);
});

test('a recent previous greeting suppresses another greeting', () => {
  assert.equal(isOwnerGreetingDue({
    lastActivityAt: '2026-11-24T06:00:00.000Z',
    lastSentAt: '2026-11-27T12:00:00.000Z',
    nextCheckInAt: '2026-11-28T12:00:00.000Z',
    now: new Date('2026-11-28T12:00:01.000Z')
  }), false);
});

test('greetings vary and do not immediately repeat the previous text', () => {
  const first = createOwnerGreeting(null, () => 0);
  const next = createOwnerGreeting(first, () => 0);
  assert.notEqual(next, first);
});

test('owner matching accepts a verified private phone JID', () => {
  assert.equal(findOwnerPrivateChatJid({
    key: { remoteJid: '256700000001@s.whatsapp.net' }
  }, '256700000001'), '256700000001@s.whatsapp.net');
});

test('owner matching can use the alternate phone identity for a LID chat', () => {
  assert.equal(findOwnerPrivateChatJid({
    key: {
      remoteJid: '123456789012345@lid',
      remoteJidAlt: '256700000001@s.whatsapp.net'
    }
  }, '256700000001'), '123456789012345@lid');
});

test('owner matching never treats a group as an owner private chat', () => {
  assert.equal(findOwnerPrivateChatJid({
    key: {
      remoteJid: '120363000000000000@g.us',
      participant: '256700000001@s.whatsapp.net'
    }
  }, '256700000001'), null);
});

test('the randomized due time is never shorter than the quiet period', () => {
  assert.ok(OWNER_GREETING_MIN_INTERVAL_MS > OWNER_GREETING_QUIET_PERIOD_MS);
});
