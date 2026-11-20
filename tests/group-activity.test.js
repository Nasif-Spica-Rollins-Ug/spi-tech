import test from 'node:test';
import assert from 'node:assert/strict';
import {
  formatGroupActivityAnswer,
  hashActivityIdentity,
  isGroupActivityQuestion,
  summarizeGroupActivity
} from '../src/group-activity.js';

test('recognises member participation questions addressed to Spi_tech', () => {
  assert.equal(
    isGroupActivityQuestion('Spi_tech how many members are in this group and how many of them participate?'),
    true
  );
});

test('recognises direct group activity questions', () => {
  assert.equal(isGroupActivityQuestion('How active is this group?'), true);
  assert.equal(isGroupActivityQuestion('Show group activity stats'), true);
});

test('does not classify an unrelated question as a group activity request', () => {
  assert.equal(isGroupActivityQuestion('What movie should we watch tonight?'), false);
});

test('counts only distinct current members with messages in the rolling window', () => {
  const salt = 'test-group-salt';
  const currentMember = '256700000001@s.whatsapp.net';
  const formerMember = '256700000002@s.whatsapp.net';
  const activity = {
    salt,
    days: {
      '2026-11-20': {
        participants: {
          [hashActivityIdentity(currentMember, salt)]: 3,
          [hashActivityIdentity(formerMember, salt)]: 8
        }
      },
      '2026-10-01': {
        participants: {
          [hashActivityIdentity(currentMember, salt)]: 100
        }
      }
    }
  };

  const stats = summarizeGroupActivity(
    activity,
    [[currentMember], ['256700000003@s.whatsapp.net']],
    new Date('2026-11-20T12:00:00Z')
  );

  assert.equal(stats.totalMembers, 2);
  assert.equal(stats.activeMembers, 1);
  assert.equal(stats.messages, 3);
  assert.equal(stats.trackedSince, '2026-11-20');
});

test('formats member and participation figures clearly', () => {
  assert.match(
    formatGroupActivityAnswer({
      totalMembers: 20,
      activeMembers: 5,
      messages: 50,
      trackedSince: '2026-11-01',
      averageMessagesPerActiveMember: 10
    }),
    /20 members.*5 current members sent 50 messages \(25% of the group\).*10 messages per active member/
  );
});
