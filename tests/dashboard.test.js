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
