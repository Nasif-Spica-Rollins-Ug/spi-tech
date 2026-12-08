import test from 'node:test';
import assert from 'node:assert/strict';
import { recordGroupChatMessage, getRecentGroupChatMessages, clearGroupChatContext } from './group-chat-context.js';

test('group chat context keeps bounded, named messages and their timestamps', () => {
  const group = 'test@g.us';
  clearGroupChatContext(group);
  const nowSeconds = Math.floor(Date.now() / 1000);
  assert.equal(recordGroupChatMessage(group, { speaker: 'Nasif', text: 'Hello group', timestamp: nowSeconds }), true);
  assert.equal(recordGroupChatMessage(group, { speaker: 'Spi_tech', text: 'Welcome', role: 'bot' }), true);
  const messages = getRecentGroupChatMessages(group);
  assert.equal(messages.length, 2);
  assert.equal(messages[0].speaker, 'Nasif');
  assert.equal(messages[0].timestamp, nowSeconds * 1000);
  assert.equal(messages[1].role, 'bot');
  clearGroupChatContext(group);
});

test('private chats are never added to group image context', () => {
  assert.equal(recordGroupChatMessage('123@s.whatsapp.net', { speaker: 'Person', text: 'private message' }), false);
  assert.deepEqual(getRecentGroupChatMessages('123@s.whatsapp.net'), []);
});
