import assert from 'node:assert/strict';
import { randomBytes } from 'node:crypto';
import { Pool } from 'pg';

if (!process.env.DATABASE_URL) {
  throw new Error('DATABASE_URL is required for the cross-instance store concurrency check.');
}

const suffix = randomBytes(6).toString('hex');
process.env.MINE_ARCHIVE_ENCRYPTION_KEY = randomBytes(32).toString('hex');
const verificationPool = new Pool({ connectionString: process.env.DATABASE_URL, ssl: process.env.DATABASE_SSL === 'false' ? false : { rejectUnauthorized: false } });
const [storeA, storeB] = await Promise.all([
  import(`../src/store.js?store-instance=a-${suffix}`),
  import(`../src/store.js?store-instance=b-${suffix}`)
]);
const groupId = `db-concurrency-${suffix}@g.us`;
const expected = 100;
const archiveMessageId = `archive-${suffix}`;
let archiveId = null;

try {
  await storeA.resetGroupData(groupId);
  await Promise.all(Array.from({ length: expected }, (_, index) => {
    const store = index % 2 === 0 ? storeA : storeB;
    return store.updateGroup(groupId, (group) => {
      group.concurrencyCheckCount = (group.concurrencyCheckCount || 0) + 1;
      return group;
    });
  }));

  const finalGroup = await storeA.getGroup(groupId);
  assert.equal(
    finalGroup.concurrencyCheckCount,
    expected,
    'Concurrent writes from independent store instances must not overwrite one another.'
  );
  console.log(`PostgreSQL cross-instance store check passed: ${expected} updates were preserved.`);

  const archiveWrite = await storeA.archiveMineMessage({
    conversationId: `mine:test:${suffix}`,
    persona: 'test',
    direction: 'incoming',
    messageId: archiveMessageId,
    timestamp: new Date(),
    content: 'private archive integration test',
    messageType: 'image',
    rawMessage: { imageMessage: { caption: 'private archive integration test' } },
    media: { mimeType: 'image/png', fileName: 'test.png', bytes: Buffer.from('mine-private-media-bytes') }
  });
  assert.equal(archiveWrite.saved, true, 'A new Mine archive message should be inserted once.');
  archiveId = archiveWrite.id;

  const stored = await verificationPool.query(
    'SELECT ciphertext FROM public.spi_tech_mine_archive WHERE id = $1',
    [archiveId]
  );
  assert.equal(stored.rowCount, 1);
  assert.equal(
    stored.rows[0].ciphertext.toString('utf8').includes('private archive integration test'),
    false,
    'Plaintext message content must not appear in the database ciphertext.'
  );

  const archivedMessages = await storeB.listMineArchiveMessages({ persona: 'test', limit: 10 });
  const archivedMessage = archivedMessages.find((item) => item.id === archiveId);
  assert.ok(archivedMessage, 'A separate store instance must be able to read the archive.');
  assert.equal(archivedMessage.content, 'private archive integration test');
  assert.equal(archivedMessage.media.bytes, Buffer.byteLength('mine-private-media-bytes'));
  assert.deepEqual(archivedMessage.rawMessage, { imageMessage: { caption: 'private archive integration test' } });

  const recoveredMedia = await storeB.getMineArchiveMedia(archiveId);
  assert.equal(recoveredMedia.bytes.toString(), 'mine-private-media-bytes');
  assert.equal(recoveredMedia.mimeType, 'image/png');
  console.log('PostgreSQL Mine archive check passed: encrypted message payload, raw message data and media survived cross-instance read.');

  const deleted = await storeB.deleteMineArchiveMessages([archiveId]);
  assert.equal(deleted, 1, 'Selective archive deletion should remove the selected message.');
  const afterDelete = await storeA.listMineArchiveMessages({ persona: 'test', limit: 10 });
  assert.equal(afterDelete.some((item) => item.id === archiveId), false);
  console.log('PostgreSQL Mine archive deletion check passed.');
} finally {
  if (archiveId) await storeA.deleteMineArchiveMessages([archiveId]).catch(() => {});
  await storeA.resetGroupData(groupId);
  await Promise.all([storeA.closeStore(), storeB.closeStore(), verificationPool.end()]);
}
