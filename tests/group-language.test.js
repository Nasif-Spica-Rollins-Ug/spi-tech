import test from 'node:test';
import assert from 'node:assert/strict';
import { addNaturalLugandaPrefix } from '../src/local-engine.js';

test('casual group replies sometimes receive a short Luganda opening', () => {
  assert.match(addNaturalLugandaPrefix('Alright, go on.', 'haha'), /^Kale, /);
});

test('Luganda openings are occasional, not forced into every reply', () => {
  assert.equal(addNaturalLugandaPrefix('How are you?', 'hello'), 'How are you?');
});

test('questions are not prefixed with casual Luganda', () => {
  assert.equal(addNaturalLugandaPrefix('The answer is 42.', 'What is the answer?'), 'The answer is 42.');
});

test('serious or urgent messages are not prefixed', () => {
  assert.equal(addNaturalLugandaPrefix('Please get help now.', 'I am scared and need help'), 'Please get help now.');
});

test('existing Luganda openings are not duplicated', () => {
  assert.equal(addNaturalLugandaPrefix('Kale, alright.', 'haha'), 'Kale, alright.');
});

test('casual group questions can still receive a Luganda opening', () => {
  assert.match(addNaturalLugandaPrefix('I am good, you?', 'haha?'), /^Kale, /);
});

test('technical explanations stay clear without an unnecessary prefix', () => {
  assert.equal(addNaturalLugandaPrefix('Artificial intelligence is...', 'Explain artificial intelligence'), 'Artificial intelligence is...');
});

test('empty replies remain empty', () => {
  assert.equal(addNaturalLugandaPrefix('', 'haha'), '');
});
