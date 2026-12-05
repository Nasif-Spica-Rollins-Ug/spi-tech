import test from 'node:test';
import assert from 'node:assert/strict';
import { shapePrivateSmallTalkReply } from '../src/conversation-core.js';

test('simple greetings do not acquire an automatic follow-up question', () => {
  assert.equal(
    shapePrivateSmallTalkReply('Hi', "Hey! 😊 How's it going?"),
    'Hey!'
  );
  assert.equal(
    shapePrivateSmallTalkReply('Morning to you', "Morning! ☀️ How's your day shaping up?"),
    'Morning!'
  );
});

test('short boredom remarks receive an acknowledgement without unsolicited advice', () => {
  assert.equal(
    shapePrivateSmallTalkReply(
      'It some kind of boring',
      "Sounds like a classic grey morning 😕 Any particular reason it's dull? Maybe try a playlist or a project!"
    ),
    'Sounds like a classic grey morning 😕'
  );
});

test('genuine requests for ideas are not shortened', () => {
  const answer = "Try stepping outside for a short walk, or pick one small thing you have been meaning to do.";
  assert.equal(
    shapePrivateSmallTalkReply("I'm bored, what should I do?", answer),
    answer
  );
});

test('ordinary questions and substantive messages are left intact', () => {
  const answer = "I'm doing well, thanks. How are you?";
  assert.equal(shapePrivateSmallTalkReply('How are you?', answer), answer);
  const detailed = "That sounds frustrating. The main issue is probably the timing, so it may help to check the schedule first.";
  assert.equal(shapePrivateSmallTalkReply('My whole morning has been difficult and I need help understanding why.', detailed), detailed);
});

test('a natural one-sentence small-talk reply remains unchanged', () => {
  assert.equal(
    shapePrivateSmallTalkReply('Hi', 'Hey 😊'),
    'Hey 😊'
  );
});
