import { Render } from '@renderinc/sdk';
import { execFile } from 'node:child_process';
import { promisify } from 'node:util';
import fs from 'node:fs/promises';
import os from 'node:os';
import path from 'node:path';

const execFileAsync = promisify(execFile);
const GROUP_NAME = 'spi-tech-ai-core';
const BUILD_NAME = 'spi-tech-ai-core-node20';
const SOURCE_IMAGE = 'node:20-bookworm';
const MAX_OUTPUT = 24000;

export function isAICoreCodePreparationConfigured() {
  return process.env.AI_CORE_CODE_PREPARATION_ENABLED === 'true'
    && Boolean(process.env.RENDER_API_KEY)
    && Boolean(process.env.RENDER_WORKSPACE_ID);
}

function changedFilesFromPatch(patch) {
  const files = [];
  let current = null;
  let oldHeader = false;
  let newHeader = false;
  for (const line of String(patch).split('\n')) {
    if (line.startsWith('diff --git ')) {
      if (current && (!oldHeader || !newHeader)) throw new Error('Patch file headers are incomplete.');
      const match = line.match(/^diff --git a\/(src\/[A-Za-z0-9_./-]+\.js) b\/(src\/[A-Za-z0-9_./-]+\.js)$/);
      if (!match || match[1] !== match[2] || match[1].split('/').includes('..')) {
        throw new Error('Patch contains a path outside the permitted src JavaScript files.');
      }
      current = match[1];
      files.push(current);
      oldHeader = false;
      newHeader = false;
    } else if (line.startsWith('--- ')) {
      if (!current || line !== `--- a/${current}` || oldHeader) throw new Error('Patch contains an unsafe old-file header.');
      oldHeader = true;
    } else if (line.startsWith('+++ ')) {
      if (!current || line !== `+++ b/${current}` || !oldHeader || newHeader) throw new Error('Patch contains an unsafe new-file header.');
      newHeader = true;
    } else if (line === 'GIT binary patch' || line.startsWith('Binary files ')) {
      throw new Error('Binary patches are not permitted.');
    }
  }
  if (!current || !oldHeader || !newHeader) throw new Error('Patch file headers are incomplete.');
  const unique = [...new Set(files)];
  if (unique.length < 1 || unique.length > 3) {
    throw new Error('Patch must change between 1 and 3 permitted src JavaScript files.');
  }
  return unique;
}

async function getSandboxGroup(sandboxes) {
  const groups = await sandboxes.listGroups({ limit: 100 });
  const existing = groups.find((entry) => entry.sandboxGroup?.name === GROUP_NAME)?.sandboxGroup;
  if (existing) return existing;
  return sandboxes.createGroup({
    name: GROUP_NAME,
    region: process.env.AI_CORE_SANDBOX_REGION || 'oregon'
  });
}

async function getNodeBuild(sandboxes, sandboxGroupId) {
  const build = await sandboxes.builds.create({
    sandboxGroupId,
    name: BUILD_NAME,
    sourceImage: SOURCE_IMAGE
  });
  if (build.status === 'succeeded') return build;
  if (build.status === 'failed') throw new Error('Render could not prepare the isolated Node.js test image.');
  const deadline = Date.now() + 5 * 60 * 1000;
  let current = build;
  while (Date.now() < deadline) {
    await new Promise((resolve) => setTimeout(resolve, 5000));
    current = await sandboxes.builds.get({ sandboxGroupId, buildId: build.id });
    if (current.status === 'succeeded') return current;
    if (current.status === 'failed') throw new Error('Render Node.js sandbox image build failed.');
  }
  throw new Error('Timed out waiting for the isolated Node.js test image.');
}

async function runSandboxCommand(sandboxes, sandboxId, command, timeoutMs = 360000) {
  let exitCode = null;
  let stdout = '';
  let stderr = '';
  const signal = AbortSignal.timeout(timeoutMs);
  const stream = await sandboxes.exec(sandboxId, command, undefined, signal);
  for await (const event of stream) {
    if (event.type === 'output') {
      if (event.stream === 'stderr') stderr = (stderr + event.data).slice(-MAX_OUTPUT);
      else stdout = (stdout + event.data).slice(-MAX_OUTPUT);
    } else if (event.type === 'exit') {
      exitCode = event.exit_code;
    }
  }
  if (exitCode === null) throw new Error('Sandbox command ended without a confirmed exit status.');
  return { exitCode, stdout, stderr };
}

export async function testAICorePatchInSandbox(patch) {
  if (!isAICoreCodePreparationConfigured()) {
    throw new Error('Code preparation is not configured. Enable AI_CORE_CODE_PREPARATION_ENABLED and provide Render API/workspace credentials.');
  }
  const changedFiles = changedFilesFromPatch(patch);
  if (String(patch).length > 30000) throw new Error('Generated patch exceeds the 30 KB safety limit.');

  const tempDir = await fs.mkdtemp(path.join(os.tmpdir(), 'spi-tech-ai-core-'));
  const archivePath = path.join(tempDir, 'source.tar.gz');
  let sandboxId = null;
  let completed = false;
  let sandboxesClient = null;
  try {
    await execFileAsync('tar', [
      '-czf', archivePath,
      '--exclude=.env', '--exclude=.env.*',
      '--exclude=auth_info', '--exclude=data',
      '--exclude=node_modules', '--exclude=.git',
      'package.json', 'src', 'tests'
    ], { cwd: process.cwd(), timeout: 30000, maxBuffer: 1024 * 1024 });

    const render = new Render();
    const sandboxes = render.sandboxes;
    sandboxesClient = sandboxes;
    const group = await getSandboxGroup(sandboxes);
    const build = await getNodeBuild(sandboxes, group.id);
    let sandbox;
    try {
      sandbox = await sandboxes.create({
        sandboxGroupId: group.id,
        buildId: build.id,
        timeoutSeconds: 600,
        idleTimeoutSeconds: 300,
        networkPolicy: {
          type: 'allow-list',
          rules: [{ domain: 'registry.npmjs.org' }]
        },
        wait: { timeoutMs: 120000 }
      });
      sandboxId = sandbox.id;
    } catch (error) {
      sandboxId = error?.sandboxId || null;
      throw error;
    }

    await sandboxes.upload(sandboxId, '/tmp/spi-tech-source.tar.gz', await fs.readFile(archivePath));
    await sandboxes.upload(sandboxId, '/tmp/ai-core.patch', Buffer.from(String(patch), 'utf8'));

    const command = [
      'set -eu',
      'mkdir -p /workspace',
      'tar -xzf /tmp/spi-tech-source.tar.gz -C /workspace',
      'cd /workspace',
      'npm install --ignore-scripts --no-audit --no-fund --no-progress',
      'patch --dry-run -p1 < /tmp/ai-core.patch',
      'patch -p1 < /tmp/ai-core.patch',
      'npm test',
      ...changedFiles.map((file) => `node --check "${file}"`)
    ].join(' && ');
    const result = await runSandboxCommand(sandboxes, sandboxId, command);
    if (result.exitCode !== 0) {
      return { passed: false, changedFiles, sandboxId, ...result };
    }
    completed = true;
    return { passed: true, changedFiles, sandboxId, ...result };
  } finally {
    if (sandboxId && sandboxesClient) {
      let cleanupTimer;
      try {
        await Promise.race([
          sandboxesClient.terminate(sandboxId),
          new Promise((_, reject) => {
            cleanupTimer = setTimeout(() => reject(new Error('Sandbox cleanup deadline exceeded')), 15000);
          })
        ]);
      } catch (error) {
        console.error('AI Core sandbox cleanup could not be confirmed:', sandboxId, error.message);
        if (completed) throw new Error(`Tests passed, but sandbox cleanup is unconfirmed for ${sandboxId}.`);
      } finally {
        clearTimeout(cleanupTimer);
      }
    }
    await fs.rm(tempDir, { recursive: true, force: true }).catch((error) => {
      console.warn('AI Core temporary source cleanup failed:', error.message);
    });
  }
}
