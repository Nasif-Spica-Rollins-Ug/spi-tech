import test from 'node:test';
import assert from 'node:assert/strict';
import { sendTextAndVoiceReply } from '../src/reply.js';
import { parseVoiceInfoCommand } from '../src/owner-commands.js';

test('conversational reply sends text before the matching voice reply', async () => {
  const events = [];
  const sock = {
    async sendMessage(jid, payload) {
      events.push({ type: 'text', jid, payload });
    }
  };
  const sent = await sendTextAndVoiceReply(sock, 'chat@s.whatsapp.net', 'Hello there', {
    voiceSender: async (_sock, jid, text) => {
      events.push({ type: 'voice', jid, text });
      return true;
    }
  });

  assert.equal(sent, true);
  assert.deepEqual(events, [
    { type: 'text', jid: 'chat@s.whatsapp.net', payload: { text: 'Hello there' } },
    { type: 'voice', jid: 'chat@s.whatsapp.net', text: 'Hello there' }
  ]);
});

test('voice delivery failure does not prevent or reject the written reply', async () => {
  const events = [];
  const sock = {
    async sendMessage(jid, payload) {
      events.push({ jid, payload });
    }
  };

  const sent = await sendTextAndVoiceReply(sock, 'chat@s.whatsapp.net', 'The answer', {
    voiceSender: async () => { throw new Error('speech provider unavailable'); }
  });

  assert.equal(sent, true);
  assert.deepEqual(events, [
    { jid: 'chat@s.whatsapp.net', payload: { text: 'The answer' } }
  ]);
});

test('empty replies are not sent in either format', async () => {
  let sends = 0;
  const sock = { async sendMessage() { sends += 1; } };
  const sent = await sendTextAndVoiceReply(sock, 'chat@s.whatsapp.net', '  ', {
    voiceSender: async () => { sends += 1; }
  });

  assert.equal(sent, false);
  assert.equal(sends, 0);
});

test('owner voice transcripts resolve read-only project information commands', () => {
  assert.equal(parseVoiceInfoCommand('show me the status'), 'status');
  assert.equal(parseVoiceInfoCommand('list groups'), 'groups');
  assert.equal(parseVoiceInfoCommand('group DIE HARDS status'), 'group DIE HARDS status');
  assert.equal(parseVoiceInfoCommand('DIE HARDS rules'), 'group DIE HARDS rules');
  assert.equal(parseVoiceInfoCommand('what are the rules for DIE HARDS'), 'group DIE HARDS rules');
  assert.equal(parseVoiceInfoCommand('what are the rules for group DIE HARDS'), 'group DIE HARDS rules');
  assert.equal(parseVoiceInfoCommand('start all groups'), null);
  assert.equal(parseVoiceInfoCommand('reset group DIE HARDS confirm'), null);
});
