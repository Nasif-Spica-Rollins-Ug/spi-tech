import test from 'node:test';
import assert from 'node:assert/strict';

import { clearAICoreProposalState, diagnoseCoreCodePatch, formatAICoreProposalDiff, formatAICoreProposalNotification, formatAICoreStatus, parseAICoreTargetFiles, parseCoreCodePatch, parseCoreProposal } from './ai-core.js';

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

test('status reports the sandbox configuration gate and live-code safety boundary', () => {
  const text = formatAICoreStatus({
    proposals: [{ status: 'proposed' }, { status: 'approved_for_manual_work' }],
    lastProposalAt: null
  });

  assert.match(text, /inside Spi_tech/);
  assert.match(text, /Automatic planning: PAUSED — sandbox configuration required/);
  assert.match(text, /patches are tested only in disposable sandboxes/);
});

test('owner notification clearly identifies a proposal as review-only', () => {
  const message = formatAICoreProposalNotification({
    id: '12',
    title: 'Improve startup checks',
    rationale: 'Detect missing configuration early.',
    plan: ['Add validation', 'Test expected cases'],
    codePreparation: { summary: 'Add validation tests.', risk: 'Low.', changedFiles: ['src/ai-core.js'], status: 'passed', testExitCode: 0, patch: 'diff --git a/src/ai-core.js b/src/ai-core.js' }
  });
  assert.match(message, /AI Core code improvement ready \[12\]/);
  assert.match(message, /Live Spi_tech is unchanged/i);
  assert.match(message, /Isolated tests: PASSED/);
  assert.match(message, /!core diff 12/);
  assert.match(message, /!core approve 12/);
  assert.match(message, /!core reject 12/);
});

test('accepts a bounded unified diff limited to src JavaScript files', () => {
  const result = parseCoreCodePatch(JSON.stringify({
    summary: 'Add a validation test.',
    risk: 'Low risk; test-only change.',
    patch: [
      'diff --git a/src/example.test.js b/src/example.test.js',
      'index 1111111..2222222 100644',
      '--- a/src/example.test.js',
      '+++ b/src/example.test.js',
      '@@ -1 +1,2 @@',
      ' import test from "node:test";',
      '+// new test'
    ].join('\n')
  }));
  assert.ok(result);
  assert.deepEqual(result.changedFiles, ['src/example.test.js']);
  assert.equal(parseCoreCodePatch(JSON.stringify({
    summary: 'Patch an unselected file.',
    risk: 'Low.',
    patch: [
      'diff --git a/src/example.test.js b/src/example.test.js',
      '--- a/src/example.test.js',
      '+++ b/src/example.test.js',
      '@@ -1 +1 @@',
      '-old',
      '+new'
    ].join('\n')
  }), ['src/other.js']), null);
});

test('rejects patches that target secrets, deployment files, or traversal paths', () => {
  const unsafe = [
    'diff --git a/.env b/.env',
    'diff --git a/src/../../auth.json b/src/../../auth.json',
    'diff --git a/render.yaml b/render.yaml',
    [
      'diff --git a/src/safe.js b/src/safe.js',
      '--- a/src/safe.js',
      '+++ b/.env',
      '@@ -1 +1 @@',
      '-old',
      '+new'
    ].join('\n')
  ];
  for (const header of unsafe) {
    assert.equal(parseCoreCodePatch(JSON.stringify({
      summary: 'Unsafe',
      risk: 'Unsafe',
      patch: header + '\n--- a/file\n+++ b/file\n@@ -1 +1 @@\n-a\n+b'
    })), null);
  }
});


test('diagnoses malformed code-model responses without exposing their contents', () => {
  assert.deepEqual(diagnoseCoreCodePatch(null), { ok: false, reason: 'empty_model_response' });
  assert.deepEqual(diagnoseCoreCodePatch('not JSON'), { ok: false, reason: 'missing_json_object' });
  assert.deepEqual(diagnoseCoreCodePatch('{broken}'), { ok: false, reason: 'invalid_json' });
  assert.deepEqual(diagnoseCoreCodePatch(JSON.stringify({ patch: '', summary: 'x', risk: 'y' })), { ok: false, reason: 'missing_patch' });
});

test('diagnoses unsafe and out-of-context patch targets explicitly', () => {
  const patch = [
    'diff --git a/src/example.js b/src/example.js',
    '--- a/src/example.js',
    '+++ b/src/example.js',
    '@@ -1 +1 @@',
    '-old',
    '+new'
  ].join('\n');
  const response = JSON.stringify({ patch, summary: 'Update example.', risk: 'Low.' });
  assert.deepEqual(diagnoseCoreCodePatch(response, ['src/other.js']), {
    ok: false,
    reason: 'patch_targets_file_outside_selected_context'
  });
  assert.equal(diagnoseCoreCodePatch(JSON.stringify({
    patch: 'diff --git a/.env b/.env\n--- a/.env\n+++ b/.env\n@@ -1 +1 @@\n-a\n+b',
    summary: 'Unsafe.',
    risk: 'Unsafe.'
  })).reason, 'invalid_diff_headers_or_unsafe_paths');
});

test('formats a saved patch for owner inspection', () => {
  const output = formatAICoreProposalDiff({
    id: '7',
    title: 'Improve checks',
    codePreparation: {
      summary: 'Add a guard.',
      risk: 'Low.',
      status: 'passed',
      testExitCode: 0,
      patch: 'diff --git a/src/example.js b/src/example.js',
      testOutput: 'Tests: 12 passed.'
    }
  });
  assert.match(output, /diff --git a\/src\/example.js/);
  assert.match(output, /Sandbox tests: passed/);
  assert.match(output, /Tests: 12 passed/);
});

test('selects only exact existing source paths for patch context', () => {
  const allowed = ['src/message-handler.js', 'src/message-handler.test.js', 'src/index.js'];
  assert.deepEqual(
    parseAICoreTargetFiles(JSON.stringify({ files: ['src/message-handler.js', 'src/message-handler.test.js'] }), allowed),
    ['src/message-handler.js', 'src/message-handler.test.js']
  );
  assert.equal(parseAICoreTargetFiles(JSON.stringify({ files: ['src/../../.env'] }), allowed), null);
  assert.equal(parseAICoreTargetFiles(JSON.stringify({ files: ['package.json'] }), allowed), null);
  assert.equal(parseAICoreTargetFiles(JSON.stringify({ files: ['src/index.js', 'src/index.js'] }), allowed), null);
});

test('clears proposal history and patches while preserving Core settings and audit history', () => {
  const original = {
    automaticPlanningEnabled: false,
    nextId: 19,
    proposalGeneration: 2,
    proposals: [
      { id: '18', status: 'rejected', codePreparation: { patch: 'sensitive saved diff' } },
      { id: '17', status: 'approved_for_manual_work' }
    ],
    events: [{ type: 'previous_event', detail: 'Keep this audit record.' }],
    lastProposalAt: '2026-11-20T10:00:00.000Z',
    lastPlanningAttemptAt: '2026-11-20T10:00:00.000Z'
  };
  const cleared = clearAICoreProposalState(original, '2026-11-26T20:00:00.000Z');
  assert.deepEqual(cleared.proposals, []);
  assert.equal(cleared.nextId, 19);
  assert.equal(cleared.proposalGeneration, 3);
  assert.equal(cleared.automaticPlanningEnabled, false);
  assert.equal(cleared.lastProposalAt, null);
  assert.equal(cleared.lastPlanningAttemptAt, '2026-11-26T20:00:00.000Z');
  assert.ok(cleared.events.some((event) => event.type === 'previous_event'));
  assert.match(cleared.events[0].detail, /cleared 2 saved proposal/);
});
