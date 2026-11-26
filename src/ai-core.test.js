import test from 'node:test';
import assert from 'node:assert/strict';

import { formatAICoreProposalNotification, formatAICoreStatus, parseCoreProposal } from './ai-core.js';

test('parses a valid JSON proposal', () => {
  const result = parseCoreProposal(JSON.stringify({
    title: 'Improve startup checks',
    rationale: 'A clear startup check helps identify missing configuration early.',
    plan: ['Add a small validation helper', 'Cover expected cases with tests']
  }));

  assert.deepEqual(result, {
    title: 'Improve startup checks',
    rationale: 'A clear startup check helps identify missing configuration early.',
    plan: ['Add a small validation helper', 'Cover expected cases with tests']
  });
});

test('parses a fenced proposal and cleans numbered steps', () => {
  const result = parseCoreProposal(`\`\`\`json
{
  "title": "Improve reliability",
  "rationale": "Make a bounded reliability improvement.",
  "plan": ["1. Add a timeout", "2) Test the timeout"]
}
\`\`\``);

  assert.deepEqual(result.plan, ['Add a timeout', 'Test the timeout']);
});

test('rejects incomplete or malformed proposals', () => {
  assert.equal(parseCoreProposal('not JSON'), null);
  assert.equal(parseCoreProposal('{"title":"Missing plan","rationale":"No steps"}'), null);
  assert.equal(parseCoreProposal('{"title":"x","rationale":"y","plan":["only one"]}'), null);
});

test('caps proposal field lengths and number of steps', () => {
  const result = parseCoreProposal(JSON.stringify({
    title: 'T'.repeat(220),
    rationale: 'R'.repeat(1200),
    plan: Array.from({ length: 8 }, (_, index) => 'Step ' + index + ' '.repeat(400))
  }));

  assert.equal(result.title.length, 180);
  assert.equal(result.rationale.length, 900);
  assert.equal(result.plan.length, 6);
  assert.ok(result.plan.every((step) => step.length <= 350));
});

test('status clearly states automatic proposal planning is enabled but execution remains disabled', () => {
  const text = formatAICoreStatus({
    proposals: [{ status: 'proposed' }, { status: 'approved_for_manual_work' }],
    lastProposalAt: null
  });

  assert.match(text, /inside Spi_tech/);
  assert.match(text, /Automatic planning: ON/);
  assert.match(text, /no code changes, merges, deployments or WhatsApp group actions are executed/);
});

test('owner notification clearly identifies a proposal as review-only', () => {
  const message = formatAICoreProposalNotification({
    id: '12',
    title: 'Improve startup checks',
    rationale: 'Detect missing configuration early.',
    plan: ['Add validation', 'Test expected cases']
  });
  assert.match(message, /AI Core proposal ready \[12\]/);
  assert.match(message, /no code has been changed or deployed/i);
  assert.match(message, /!core approve 12/);
  assert.match(message, /!core reject 12/);
});
