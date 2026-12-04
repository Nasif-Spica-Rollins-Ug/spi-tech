import test from 'node:test';
import assert from 'node:assert/strict';
import {
  MINE_IDENTITY,
  MINE_FIRST_GREETING,
  MINE_AFFECTIONATE_NICKNAMES,
  MINE_CONVERSATION_PREFIX,
  getMineConversationKey,
  getMineTestConversationKey,
  minePrivateInstructions
} from '../src/mine-identity.js';

test('Mine has its own exact visible identity and approved greeting', () => {
  assert.equal(MINE_IDENTITY.displayName, 'Mine🥰😘');
  assert.equal(MINE_FIRST_GREETING, 'Hi lovie 🥰❤️, how are you doing?');
  assert.notEqual(MINE_IDENTITY.displayName, 'Abbie');
});

test('Mine knows all seven nicknames Spica uses for Spi_girl', () => {
  assert.deepEqual(MINE_AFFECTIONATE_NICKNAMES, [
    'Mayan🥰bae😘',
    'Lovie🥰',
    'Sweetie ❤️😘',
    'Honey 😍',
    'B.A.E🥰😍',
    'Babe♥️💋',
    'My Everything🥰😘'
  ]);
  const prompt = minePrivateInstructions();
  for (const nickname of MINE_AFFECTIONATE_NICKNAMES) {
    assert.ok(prompt.includes(nickname), `Missing nickname: ${nickname}`);
  }
  assert.match(prompt, /do not force a nickname into every message/);
});

test('Mine conversation keys are namespaced away from Abbie chat keys', () => {
  assert.equal(MINE_CONVERSATION_PREFIX, 'mine:');
  assert.equal(getMineConversationKey('256700000000@s.whatsapp.net'), 'mine:256700000000@s.whatsapp.net');
  assert.equal(getMineConversationKey(''), '');
});

test('Mine persona is transparent and never impersonates Spica', () => {
  const prompt = minePrivateInstructions();
  assert.match(prompt, /Your exact display name is Mine🥰😘/);
  assert.match(prompt, /not Spica himself/);
  assert.match(prompt, /Never impersonate Spica/);
  assert.match(prompt, /answer clearly and gently/);
});

test('Mine persona separates context access from permission to disclose', () => {
  const prompt = minePrivateInstructions();
  assert.match(prompt, /Having context is not permission to\s+disclose it/);
  assert.match(prompt, /passwords, authentication codes, financial secrets/);
  assert.match(prompt, /explicit, specific permission/);
});

test('Mine can use only approved style observations without turning them into a script', () => {
  const prompt = minePrivateInstructions({ learnedStyle: 'Uses short playful greetings.' });
  assert.match(prompt, /APPROVED COMMUNICATION-STYLE OBSERVATIONS/);
  assert.match(prompt, /Uses short playful greetings/);
  assert.match(prompt, /never as a script/);
});

test('Mine owner testing has a distinct conversation namespace and does not cast Spica as Spi_girl', () => {
  assert.equal(getMineTestConversationKey('256700000000'), 'mine:test:256700000000');
  const prompt = minePrivateInstructions({ testMode: true });
  assert.match(prompt, /current speaker is Spica, not Spi_girl/);
  assert.match(prompt, /Do not address Spica using the affectionate nicknames/);
  assert.match(prompt, /simulation of Mine's behaviour/);
});
