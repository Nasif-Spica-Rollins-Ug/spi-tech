import test from 'node:test';
import assert from 'node:assert/strict';
import { dashboardTokenMatches, validateDashboardSettings } from '../src/dashboard.js';

test('dashboard token comparison requires an exact match', () => {
  assert.equal(dashboardTokenMatches('a'.repeat(32), 'a'.repeat(32)), true);
  assert.equal(dashboardTokenMatches('a'.repeat(31), 'a'.repeat(32)), false);
  assert.equal(dashboardTokenMatches('', 'a'.repeat(32)), false);
  assert.equal(dashboardTokenMatches('a'.repeat(32), ''), false);
});

test('dashboard settings accept only known safe values', () => {
  assert.deepEqual(validateDashboardSettings({ groupsEnabled: false, aiMode: 'gemini' }), {
    groupsEnabled: false, aiMode: 'gemini'
  });
  assert.equal(validateDashboardSettings({ groupsEnabled: 'false' }), null);
  assert.equal(validateDashboardSettings({ aiMode: 'unknown' }), null);
  assert.equal(validateDashboardSettings({ ownerPhone: '123' }), null);
  assert.equal(validateDashboardSettings({}), null);
});

test('dashboard API responses are never cached, including rejected requests', async () => {
  const express = (await import('express')).default;
  const { registerDashboardRoutes } = await import('../src/dashboard.js');
  const previousToken = process.env.OWNER_DASHBOARD_TOKEN;
  process.env.OWNER_DASHBOARD_TOKEN = 'd'.repeat(40);
  const app = express();
  app.use(express.json());
  registerDashboardRoutes(app, () => ({}), async () => ({}));
  const server = app.listen(0, '127.0.0.1');

  try {
    await new Promise((resolve) => server.once('listening', resolve));
    const address = server.address();
    const response = await fetch(`http://127.0.0.1:${address.port}/api/dashboard/summary`, {
      headers: { Authorization: 'Bearer incorrect-token' }
    });
    assert.equal(response.status, 401);
    assert.match(response.headers.get('cache-control') || '', /no-store/);
    assert.equal(response.headers.get('vary'), 'Authorization');
    assert.equal(response.headers.get('x-content-type-options'), 'nosniff');
  } finally {
    await new Promise((resolve, reject) => server.close((error) => error ? reject(error) : resolve()));
    if (previousToken === undefined) delete process.env.OWNER_DASHBOARD_TOKEN;
    else process.env.OWNER_DASHBOARD_TOKEN = previousToken;
  }
});
