import test from 'node:test';
import assert from 'node:assert/strict';
import { extractLearning } from '../src/learning.js';

test('extracts explicitly taught facts', () => {
  assert.deepEqual(extractLearning('Remember that our weekly meeting starts Friday at 6 PM.'), [
    { kind: 'fact', content: 'our weekly meeting starts Friday at 6 PM.' }
  ]);
});

test('extracts short definitions and group expressions', () => {
  assert.deepEqual(extractLearning('Mwasuze means good morning'), [
    { kind: 'definition', content: 'Mwasuze means good morning' }
  ]);
  assert.equal(extractLearning('In this group, "blue ticket" means the final approval.')[0].kind, 'expression');
});

test('ignores ordinary conversation and short ambiguous messages', () => {
  assert.deepEqual(extractLearning('How are you doing today?'), []);
  assert.deepEqual(extractLearning('lol'), []);
});

test('captures explicit corrections', () => {
  assert.deepEqual(extractLearning('Correction: the event is on Saturday, not Friday.'), [
    { kind: 'correction', content: 'the event is on Saturday, not Friday.' }
  ]);
});
