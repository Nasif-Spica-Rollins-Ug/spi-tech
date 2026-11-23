import test from 'node:test';
import assert from 'node:assert/strict';
import { extractRuleSuggestion } from '../src/group-rules.js';

test('extracts only explicitly labelled group rule suggestions', () => {
  assert.equal(extractRuleSuggestion('Suggest a rule: No advertising without admin approval.'), 'No advertising without admin approval.');
  assert.equal(extractRuleSuggestion('Group rule: Keep discussion respectful.'), 'Keep discussion respectful.');
});

test('does not infer official rules from ordinary chat', () => {
  assert.equal(extractRuleSuggestion('People should probably be nicer here.'), null);
  assert.equal(extractRuleSuggestion('I think this group is funny.'), null);
});
