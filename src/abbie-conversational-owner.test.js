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
    ['Show the DIE HARDs group status', { command: 'group DIE HARDs status' }],
    ['Change your favourite colour to lavender', { command: 'abbie-profile set preferences.favouriteColour lavender' }],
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
  assert.equal(prepareConversationalOwnerRequest('owner-chat', 'yes', 1100).command, 'stop confirm');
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
