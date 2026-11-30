import assert from 'node:assert/strict';
import { randomBytes } from 'node:crypto';

if (!process.env.DATABASE_URL) {
  throw new Error('DATABASE_URL is required for the cross-instance store concurrency check.');
}

const suffix = randomBytes(6).toString('hex');
const [storeA, storeB] = await Promise.all([
  import(`../src/store.js?store-instance=a-${suffix}`),
  import(`../src/store.js?store-instance=b-${suffix}`)
]);
const groupId = `db-concurrency-${suffix}@g.us`;
const expected = 100;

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
} finally {
  await storeA.resetGroupData(groupId);
  await Promise.all([storeA.closeStore(), storeB.closeStore()]);
}
