import test from 'node:test';
import assert from 'node:assert/strict';
import {
  buildPrivateConversationTurn,
  parsePrivateConversationDecision,
  commitPrivateConversationTurn,
  getPrivateConversationState,
  clearPrivateConversationState
} from '../src/conversation-core.js';

const decision = (overrides = {}) => ({
  understanding: {
    intent: 'continue the previous topic',
    socialMeaning: 'the person is following up casually',
    tone: 'playful',
    responseStrategy: 'use the earlier context and respond directly',
    confidence: 0.9
  },
  reply: 'Haha, I remember what you mean.',
  conversationState: {
    summary: 'They are discussing their holiday plans.',
    activeTopic: 'holiday plans',
    openThreads: ['They have not chosen the dates yet.']
  },
  ...overrides
});

test('private conversation decisions accept plain text and valid JSON replies', () => {
  assert.equal(parsePrivateConversationDecision('not json').reply, 'not json');
  const parsed = parsePrivateConversationDecision(JSON.stringify({ reply: 'Hi' }));
  assert.equal(parsed.reply, 'Hi');
  assert.equal(parsed.understanding.intent, 'general conversation');
  const complete = parsePrivateConversationDecision(JSON.stringify(decision()));
  assert.equal(complete.reply, 'Haha, I remember what you mean.');
  assert.equal(complete.understanding.intent, 'continue the previous topic');
});


test('a valid reply survives incomplete optional analysis or missing conversation state', () => {
  clearPrivateConversationState();
  const partial = parsePrivateConversationDecision(JSON.stringify({
    understanding: { intent: 'casual follow-up' },
    reply: 'Yeah, that makes sense.'
  }));
  assert.ok(partial);
  assert.equal(partial.reply, 'Yeah, that makes sense.');
  assert.equal(partial.understanding.socialMeaning, 'casual follow-up');
  assert.equal(partial.understanding.responseStrategy, 'respond naturally to the latest message');

  const complete = parsePrivateConversationDecision(JSON.stringify(decision()));
  commitPrivateConversationTurn('chat-partial', complete, 1000);
  commitPrivateConversationTurn('chat-partial', partial, 2000);
  const state = getPrivateConversationState('chat-partial', 2000);
  assert.equal(state.activeTopic, 'holiday plans');
  assert.equal(state.summary, 'They are discussing their holiday plans.');
  assert.equal(state.turns, 2);
  clearPrivateConversationState();
});

test('a private decision still requires a non-empty user-facing reply', () => {
  assert.equal(parsePrivateConversationDecision(JSON.stringify({
    understanding: { intent: 'greeting' },
    conversationState: {}
  })), null);
});

test('private conversation state carries forward across turns and stays isolated by chat', () => {
  clearPrivateConversationState();
  const parsed = parsePrivateConversationDecision(JSON.stringify(decision()));
  commitPrivateConversationTurn('chat-a', parsed, 1000);
  const nextTurn = buildPrivateConversationTurn({
    chatId: 'chat-a',
    userText: 'What about the dates?',
    history: [{ role: 'user', parts: [{ text: 'We should travel during the holidays.' }] }],
    now: 2000
  });
  assert.equal(nextTurn.priorState.activeTopic, 'holiday plans');
  assert.equal(nextTurn.priorState.turns, 1);
  assert.equal(getPrivateConversationState('chat-b', 2000).turns, 0);
  clearPrivateConversationState();
});

test('private conversation state expires and is bounded to short-term context', () => {
  clearPrivateConversationState();
  const parsed = parsePrivateConversationDecision(JSON.stringify(decision()));
  commitPrivateConversationTurn('chat-expire', parsed, 1000);
  assert.equal(getPrivateConversationState('chat-expire', 1000 + 12 * 60 * 60 * 1000 + 1).turns, 0);
  clearPrivateConversationState();
});

test('private conversation memory drops secrets, contact details, and excessive open threads', () => {
  const parsed = parsePrivateConversationDecision(JSON.stringify(decision({
    conversationState: {
      summary: 'Their password is hunter2.',
      activeTopic: 'holiday plans',
      openThreads: ['Call me at +256 700 123456', 'Choose a date', 'Book transport', 'Pack bags']
    }
  })));
  assert.equal(parsed.conversationState.summary, '');
  assert.deepEqual(parsed.conversationState.openThreads, ['Choose a date', 'Book transport', 'Pack bags']);
});

test('private turn builder includes a bounded transcript and marks assistant messages', () => {
  const history = Array.from({ length: 20 }, (_, i) => ({
    role: i % 2 ? 'model' : 'user',
    parts: [{ text: 'message ' + i }]
  }));
  const turn = buildPrivateConversationTurn({
    chatId: 'chat-a',
    userText: 'latest',
    history,
    isOwner: true
  });
  assert.equal(turn.transcript.length, 16);
  assert.equal(turn.transcript[0].text, 'message 4');
  assert.equal(turn.transcript[1].role, 'assistant');
  assert.equal(turn.isOwner, true);
  assert.deepEqual(turn.identityContext.currentSpeaker, {
    name: 'Nasif Spica Rollins',
    relationshipToAbbie: 'older brother figure',
    isVerifiedCreator: true,
    addressDirectly: true
  });
  assert.equal(turn.identityContext.creator.isAlsoCreator, true);
  assert.equal(turn.identityContext.creator.relationshipNature, 'fictional family-style AI relationship, not biological siblinghood');
});

test('unverified private contacts do not inherit the Creator speaker identity', () => {
  const turn = buildPrivateConversationTurn({
    chatId: 'chat-contact',
    userText: 'How is Nasif?',
    isOwner: false
  });
  assert.equal(turn.identityContext.currentSpeaker.isVerifiedCreator, false);
  assert.equal(turn.identityContext.currentSpeaker.name, null);
  assert.equal(turn.identityContext.creator.name, 'Nasif Spica Rollins');
});

test('private conversation accepts a natural-language model reply without JSON metadata', () => {
  clearPrivateConversationState();
  const parsed = parsePrivateConversationDecision('Hey! I\'m doing good, how are you?');
  assert.ok(parsed);
  assert.equal(parsed.reply, "Hey! I'm doing good, how are you?");
  const withBraces = parsePrivateConversationDecision('That looks {fine} to me.');
  assert.equal(withBraces.reply, 'That looks {fine} to me.');
  assert.equal(parsed.preservePreviousState, true);
  assert.equal(parsed.understanding.intent, 'general conversation');
  clearPrivateConversationState();
});

test('private conversation still rejects malformed JSON rather than sending raw metadata', () => {
  assert.equal(parsePrivateConversationDecision('{"reply": "Hello"'), null);
});
