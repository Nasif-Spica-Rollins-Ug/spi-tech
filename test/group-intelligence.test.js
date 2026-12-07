import test from 'node:test';
import assert from 'node:assert/strict';
import { mkdtemp, rm } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';

test('persistent group intelligence preserves identity, privacy, analytics and management data', async () => {
  const originalCwd = process.cwd();
  const previousDatabaseUrl = process.env.DATABASE_URL;
  const temp = await mkdtemp(join(tmpdir(), 'spi-group-intelligence-'));
  process.env.DATABASE_URL = '';
  process.chdir(temp);
  try {
    const api = await import('../src/group-intelligence.js?test=' + Date.now());
    const groupA = 'alpha@g.us';
    const groupB = 'beta@g.us';
    const roster = [{
      id: '256700000001@s.whatsapp.net',
      lid: '100000000001@lid',
      phoneNumber: '+256700000001',
      notify: 'Amina'
    }];

    await api.syncGroupRoster(groupA, roster);
    const publicDirectory = await api.getGroupMemberDirectory(groupA);
    const adminDirectory = await api.getGroupMemberDirectory(groupA, { includePrivate: true });
    assert.equal(publicDirectory.length, 1);
    assert.equal(publicDirectory[0].displayName, 'Amina');
    assert.equal(Object.hasOwn(publicDirectory[0], 'phoneNumber'), false);
    assert.equal(adminDirectory[0].phoneNumber, '+••••••••0001');

    const recorded = await api.recordGroupMemberMessage(groupA, {
      identities: ['100000000001@lid'],
      name: 'Amina',
      at: new Date('2026-12-07T10:00:00+03:00')
    });
    assert.ok(recorded.memberId);
    const privateRecognition = await api.touchKnownMemberFromPrivateChat(['256700000001@s.whatsapp.net']);
    assert.equal(privateRecognition.id, recorded.memberId);
    assert.equal(privateRecognition.groupCount, 1);
    assert.equal((await api.getGroupLeaderboard(groupA, 30))[0].messages, 1);

    // A verified alias bridge links the same person across groups, but the
    // two groups keep separate participation histories.
    await api.syncGroupRoster(groupB, roster);
    const groupBDirectory = await api.getGroupMemberDirectory(groupB);
    assert.equal(groupBDirectory.length, 1);
    assert.equal(groupBDirectory[0].memberId, recorded.memberId);
    assert.equal((await api.getGroupLeaderboard(groupB, 30)).length, 0);
    assert.equal((await api.touchKnownMemberFromPrivateChat(['100000000001@lid'])).groupCount, 2);

    const poll = await api.createGroupPoll(groupA, {
      question: 'Which day works?',
      options: ['Saturday', 'Sunday'],
      createdBy: recorded.memberId
    });
    assert.equal((await api.castGroupPollVote(groupA, poll.id, recorded.memberId, 1)).ok, true);
    assert.equal((await api.castGroupPollVote(groupA, poll.id, recorded.memberId, 2)).changed, true);
    const pollView = (await api.listGroupPolls(groupA))[0];
    assert.deepEqual(pollView.counts, [0, 1]);
    assert.equal(await api.closeGroupPoll(groupA, poll.id), true);
    assert.equal((await api.castGroupPollVote(groupA, poll.id, recorded.memberId, 1)).reason, 'closed');

    const decision = await api.addGroupDecision(groupA, 'The meeting will begin at 10 AM.', recorded.memberId);
    assert.equal((await api.listGroupDecisions(groupA))[0].id, decision.id);
    assert.match(api.parseKampalaDateTime('2027-01-01 12:00'), /^2027-01-01T09:00:00/);
    assert.throws(() => api.parseKampalaDateTime('2027-02-30 12:00'), /calendar date/);

    for (let i = 0; i < 11; i += 1) {
      await api.recordGroupMemberMessage(groupA, {
        identities: ['100000000001@lid'],
        name: 'Amina',
        at: new Date(new Date('2026-12-07T10:00:00+03:00').getTime() + i * 1000)
      });
    }
    const signals = await api.getGroupProtectionSignals(groupA);
    assert.ok(signals.some((signal) => signal.type === 'message_burst'));

    const summary = await api.getGroupSummary(groupA, 7);
    assert.doesNotMatch(summary, /Top contributors:/);
    const adminSummary = await api.getGroupSummary(groupA, 7, { includeLeaderboard: true });
    assert.match(adminSummary, /Top contributors:/);


    const weekly = await api.createWeeklyGroupReport(groupA, '2026-12-07');
    assert.equal(weekly.weekEnd, '2026-12-13');
    assert.ok(weekly.messages >= 12);
    assert.equal((await api.getWeeklyGroupReport(groupA, '2026-12-07')).weekStart, '2026-12-07');
    assert.match(api.formatWeeklyGroupReport(weekly), /WEEKLY GROUP REPORT/);
    await assert.rejects(api.createWeeklyGroupReport(groupA, '2026-12-08'), /Monday/);
    assert.deepEqual(
      api.getCompletedWeeklyReportWindow(new Date('2026-12-13T16:59:00.000Z')),
      { weekStart: '2026-11-30', weekEnd: '2026-12-06', key: '2026-11-30' }
    );
    assert.deepEqual(
      api.getCompletedWeeklyReportWindow(new Date('2026-12-13T17:00:00.000Z')),
      { weekStart: '2026-12-07', weekEnd: '2026-12-13', key: '2026-12-07' }
    );

    const report = await api.createMonthlyGroupReport(groupA, '2026-12');
    assert.ok(report.messages >= 12);
    assert.equal((await api.getMonthlyGroupReport(groupA, '2026-12')).month, '2026-12');

    // Conflicting alias sets are deliberately not merged into one person.
    const groupC = 'gamma@g.us';
    await api.syncGroupRoster(groupC, [
      { id: '256700000010@s.whatsapp.net', notify: 'Member One' },
      { id: '256700000011@s.whatsapp.net', notify: 'Member Two' }
    ]);
    const conflict = await api.upsertGroupMember(groupC, {
      identities: ['256700000010@s.whatsapp.net', '256700000011@s.whatsapp.net'],
      name: 'Ambiguous'
    });
    assert.equal(conflict.conflict, true);
    assert.equal((await api.getGroupMemberDirectory(groupC)).length, 2);

    // A due reminder waits while the group sleeps and is delivered once after wake.
    const { updateGroup } = await import('../src/store.js');
    const startsAt = new Date(Date.now() + 2 * 60 * 60 * 1000).toISOString();
    const event = await api.addGroupEvent(groupA, {
      title: 'Planning session',
      startsAt,
      reminderMinutes: 180
    });
    const sent = [];
    const fakeSock = { groupFetchAllParticipating: async () => ({ [groupA]: {}, [groupB]: {} }), sendMessage: async (jid, payload) => {
      sent.push({ jid, payload });
      return { key: { remoteJid: jid, id: 'sent-' + sent.length } };
    } };
    const { processGroupIntelligenceSchedules } = api;
    await processGroupIntelligenceSchedules(fakeSock);
    assert.equal(sent.length, 2);
    assert.ok(sent.every((item) => /WEEKLY GROUP REPORT/.test(item.payload.text)));
    assert.ok(sent.every((item) => item.jid !== groupC), 'stale groups must not receive scheduled reports');
    await updateGroup(groupA, (group) => ({ ...group, conversationSleeping: false }));
    await processGroupIntelligenceSchedules(fakeSock);
    assert.equal(sent.length, 3);
    await processGroupIntelligenceSchedules(fakeSock);
    assert.equal(sent.length, 4);
    assert.ok(event.id);

    await api.markGroupMemberLeft(groupA, ['100000000001@lid']);
    assert.equal((await api.getGroupMemberDirectory(groupA)).length, 0);
    assert.equal((await api.getGroupMemberDirectory(groupA, { includeInactive: true })).length, 1);

    const { resetGroupData } = await import('../src/store.js');
    await resetGroupData(groupA);
    assert.equal((await api.getGroupMemberDirectory(groupA, { includeInactive: true })).length, 0);
    const afterReset = await api.touchKnownMemberFromPrivateChat(['256700000001@s.whatsapp.net']);
    assert.equal(afterReset.groupCount, 1);
  } finally {
    process.chdir(originalCwd);
    if (previousDatabaseUrl === undefined) delete process.env.DATABASE_URL;
    else process.env.DATABASE_URL = previousDatabaseUrl;
    await rm(temp, { recursive: true, force: true });
  }
});


test('weekly reports skip stale groups and do not retry a rejected group every minute', async () => {
  const originalCwd = process.cwd();
  const previousDatabaseUrl = process.env.DATABASE_URL;
  const temp = await mkdtemp(join(tmpdir(), 'spi-weekly-membership-'));
  process.env.DATABASE_URL = '';
  process.chdir(temp);
  try {
    const api = await import('../src/group-intelligence.js?weekly-membership=' + Date.now());
    const active = 'active@g.us';
    const stale = 'stale@g.us';
    await api.syncGroupRoster(active, []);
    await api.syncGroupRoster(stale, []);
    const sent = [];
    const sock = {
      groupFetchAllParticipating: async () => ({ [active]: {} }),
      sendMessage: async (jid, payload) => {
        sent.push({ jid, payload });
        if (jid === active) throw new Error('forbidden');
        return { key: { id: 'ok' } };
      }
    };
    const now = new Date('2026-12-13T17:00:00.000Z');
    await api.processGroupIntelligenceSchedules(sock, now);
    assert.equal(sent.length, 1);
    assert.equal(sent[0].jid, active);
    await api.processGroupIntelligenceSchedules(sock, new Date(now.getTime() + 60_000));
    assert.equal(sent.length, 1, 'a rejected send must respect its retry backoff');
    const saved = await api.getWeeklyGroupReport(active, '2026-12-07');
    assert.equal(saved.failureCount, 1);
    assert.equal(saved.lastError, 'forbidden');
    assert.ok(new Date(saved.retryAfter).getTime() > now.getTime());
  } finally {
    process.chdir(originalCwd);
    if (previousDatabaseUrl === undefined) delete process.env.DATABASE_URL;
    else process.env.DATABASE_URL = previousDatabaseUrl;
    await rm(temp, { recursive: true, force: true });
  }
});
