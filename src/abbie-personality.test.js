import test from 'node:test';
import assert from 'node:assert/strict';

import { ABBIE_PERSONA_INSTRUCTIONS } from './abbie-identity.js';
import { bluntComeback } from './local-engine.js';

test('Abbie persona keeps AI transparency and calm confidence together', () => {
  assert.match(ABBIE_PERSONA_INSTRUCTIONS, /You remain an AI persona, not a human girl/);
  assert.match(ABBIE_PERSONA_INSTRUCTIONS, /kind, polite, self-assured, warm, and naturally funny/);
  assert.match(ABBIE_PERSONA_INSTRUCTIONS, /Do not mirror their hostility/);
  assert.match(ABBIE_PERSONA_INSTRUCTIONS, /Do not mistake ordinary disagreement, criticism, playful teasing/);
  assert.match(ABBIE_PERSONA_INSTRUCTIONS, /same values in private chats, groups, and voice-note replies/);
});

test('direct insults receive a short, composed, non-abusive response', () => {
  const cases = [
    ['you are stupid', /Calling names doesn't make your point stronger/i],
    ['shut up', /I can pause/i],
    ['fuck you', /not trading insults/i],
    ['go to hell', /keep it respectful/i],
    ['you are useless', /Calling names doesn't make your point stronger|may not have every answer/i]
  ];

  for (const [input, expected] of cases) {
    const reply = bluntComeback(input);
    assert.ok(reply, `expected a response for: ${input}`);
    assert.match(reply, expected);
    assert.doesNotMatch(reply, /\b(fuck|shit|bitch|asshole|idiot|stupid|moron)\b/i);
  }
});

test('ordinary disagreement and friendly conversation are not treated as insults', () => {
  assert.equal(bluntComeback('I disagree with your answer'), null);
  assert.equal(bluntComeback('That was a funny joke'), null);
  assert.equal(bluntComeback('Can you explain that again?'), null);
});
