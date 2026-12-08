import test from 'node:test';
import assert from 'node:assert/strict';
import { prepareConversationalOwnerRequest, clearConversationalOwnerConfirmations } from './abbie-conversational-owner.js';

test('natural requests map to existing owner operations without a command prefix', () => {
  const cases = [
    ['Abbie, what can you do?', { handled: true }],
    ['Abbie, check your status', { command: 'status' }],
    ['Please switch the AI model to Gemini', { command: 'ai gemini' }],
    ['Ring my phone', { command: 'phone ring' }],
    ['Open mobile data settings', { command: 'phone mobile data' }],
    ['Show group DIE HARDs status', { command: 'group DIE HARDs status' }],
    ['Change your favourite colour to lavender', { command: 'abbie-profile set preferences.favouriteColour lavender' }],
    ['Change your favourite drink to tea', { command: 'abbie-profile set preferences.favouriteDrink tea' }],
    ['Change your communication style to casual and playful', { command: 'abbie-profile set personality.communication casual and playful' }],
    ['Turn Spi_tech off in group DIE HARDs', { command: 'group DIE HARDs off' }],
    ['Show secondary vault records', { command: 'vault list secondary' }]
  ];
  for (const [input, expected] of cases) {
    clearConversationalOwnerConfirmations();
    const result = prepareConversationalOwnerRequest('owner-chat', input);
    if (expected.handled) assert.equal(result.handled, true, input);
    else assert.equal(result.command, expected.command, input);
  }
});

test('discussion and vague suggestions do not mutate saved preferences', () => {
  clearConversationalOwnerConfirmations();
  assert.equal(prepareConversationalOwnerRequest('owner-chat', 'I think your favourite colour should be lavender'), null);
  assert.equal(prepareConversationalOwnerRequest('owner-chat', 'What do you think about lavender?'), null);
});

test('high-impact operations require a fresh explicit confirmation', () => {
  clearConversationalOwnerConfirmations();
  const request = prepareConversationalOwnerRequest('owner-chat', 'Pause Spi_tech everywhere', 1000);
  assert.match(request.reply, /Nothing has changed yet/);
  assert.equal(prepareConversationalOwnerRequest('owner-chat', 'yes', 1100).command, 'stop');
});

test('cancellation leaves a pending operation unapplied', () => {
  clearConversationalOwnerConfirmations();
  prepareConversationalOwnerRequest('owner-chat', 'Lock my phone', 1000);
  assert.match(prepareConversationalOwnerRequest('owner-chat', 'cancel', 1100).reply, /nothing was changed/i);
});

test('confirmation expires and cannot authorize a later operation', () => {
  clearConversationalOwnerConfirmations();
  prepareConversationalOwnerRequest('owner-chat', 'Pause Spi_tech everywhere', 1000);
  assert.equal(prepareConversationalOwnerRequest('owner-chat', 'confirm', 200000), null);
});


test('assistance request opens a natural help conversation', () => {
  clearConversationalOwnerConfirmations();
  const result = prepareConversationalOwnerRequest('owner-chat', 'Abbie, I need some assistance');
  assert.equal(result.handled, true);
  assert.match(result.reply, /Tell me what you need help with/);
});

test('phone and vault actions are confirmed without corrupting their arguments', () => {
  clearConversationalOwnerConfirmations();
  prepareConversationalOwnerRequest('owner-chat', 'Lock my phone', 1000);
  assert.equal(prepareConversationalOwnerRequest('owner-chat', 'confirm', 1100).command, 'phone lock');

  clearConversationalOwnerConfirmations();
  prepareConversationalOwnerRequest('owner-chat', 'Create a nursery vault password', 1000);
  assert.equal(prepareConversationalOwnerRequest('owner-chat', 'confirm', 1100).command, 'vault key create nursery');
});

test('confirmation is isolated to the same private chat', () => {
  clearConversationalOwnerConfirmations();
  prepareConversationalOwnerRequest('owner-chat-a', 'Pause Spi_tech everywhere', 1000);
  assert.equal(prepareConversationalOwnerRequest('owner-chat-b', 'confirm', 1100), null);
  assert.equal(prepareConversationalOwnerRequest('owner-chat-a', 'confirm', 1200).command, 'stop');
});

test('additional natural requests cover check-ins, news, group rules and pairing', () => {
  const cases = [
    ['Turn on my check ins', { checkinsCommand: 'on' }],
    ['Turn off Uganda news alerts', { command: 'news alerts off' }],
    ['Add this rule to group DIE HARDs: be respectful', { command: 'group DIE HARDs rule add be respectful' }],
    ['Pair my phone with Abbie using 12345678', { command: 'pair-device 12345678' }],
    ['Import the rulebook for group DIE HARDs', { command: 'group DIE HARDs import-rules' }]
  ];
  for (const [input, expected] of cases) {
    clearConversationalOwnerConfirmations();
    const result = prepareConversationalOwnerRequest('owner-chat', input);
    assert.deepEqual(result, expected, input);
  }
});


test('conversational group controls cover info, warnings and moderation confirmation', () => {
  const cases = [
    ['Show group DIE HARDs info', { command: 'groupinfo DIE HARDs' }],
    ['Warnings for 256749341328 in group DIE HARDs', { command: 'group DIE HARDs warnings 256749341328' }]
  ];
  for (const [input, expected] of cases) {
    clearConversationalOwnerConfirmations();
    assert.deepEqual(prepareConversationalOwnerRequest('owner-chat', input), expected, input);
  }
  clearConversationalOwnerConfirmations();
  const result = prepareConversationalOwnerRequest('owner-chat', 'Kick member 256749341328 from group DIE HARDs', 1000);
  assert.match(result.reply, /please confirm/i);
  assert.equal(prepareConversationalOwnerRequest('owner-chat', 'confirm', 1100).command, 'group DIE HARDs kick 256749341328');
});

test('saving a private vault record is explicitly confirmed and preserves its fields', () => {
  clearConversationalOwnerConfirmations();
  const result = prepareConversationalOwnerRequest('owner-chat', 'Save nursery vault record Example | sample;demo | safe placeholder', 1000);
  assert.match(result.reply, /please confirm/i);
  assert.equal(
    prepareConversationalOwnerRequest('owner-chat', 'confirm', 1100).command,
    'vault add nursery Example | sample;demo | safe placeholder'
  );
});
