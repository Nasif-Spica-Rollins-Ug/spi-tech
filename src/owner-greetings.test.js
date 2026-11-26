import test from 'node:test';
import assert from 'node:assert/strict';
import {
  createOwnerGreeting,
  findOwnerPrivateChatJid,
  isOwnerGreetingDue
} from './owner-greetings.js';

test('owner greeting waits until 9am Kampala time', () => {
  assert.equal(isOwnerGreetingDue({ now: new Date('2026-11-26T05:59:00.000Z') }), false);
  assert.equal(isOwnerGreetingDue({ now: new Date('2026-11-26T06:00:00.000Z') }), true);
});

test('recent owner activity suppresses a greeting for 24 hours', () => {
  assert.equal(isOwnerGreetingDue({
    lastActivityAt: '2026-11-26T05:00:00.000Z',
    now: new Date('2026-11-26T06:00:00.000Z')
  }), false);
});

test('a previous greeting suppresses another for 24 hours', () => {
  assert.equal(isOwnerGreetingDue({
    lastSentAt: '2026-11-25T06:00:00.000Z',
    now: new Date('2026-11-26T05:59:59.000Z')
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
