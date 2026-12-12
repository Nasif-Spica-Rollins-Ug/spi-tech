import { spawnSync } from 'node:child_process';

const result = spawnSync('yarn', ['audit', '--json'], {
  encoding: 'utf8',
  maxBuffer: 10 * 1024 * 1024
});

if (result.error) {
  console.error('Dependency audit could not start:', result.error.message);
  process.exit(1);
}

const records = String(result.stdout || '').split(/\r?\n/).filter(Boolean);
const advisories = [];
let parseFailures = 0;
for (const line of records) {
  try {
    const item = JSON.parse(line);
    if (item.type === 'auditAdvisory' && item.data?.advisory) advisories.push(item.data.advisory);
  } catch {
    parseFailures += 1;
  }
}

if (parseFailures > 0 || (!records.length && result.status !== 0)) {
  console.error('Dependency audit returned unreadable output; failing closed.');
  process.exit(1);
}

const counts = advisories.reduce((total, advisory) => {
  const severity = String(advisory.severity || 'unknown').toLowerCase();
  total[severity] = (total[severity] || 0) + 1;
  return total;
}, {});
console.log('Dependency audit severity counts:', JSON.stringify(counts));

const blocking = advisories.filter((advisory) =>
  ['high', 'critical'].includes(String(advisory.severity || '').toLowerCase())
);
if (blocking.length) {
  for (const advisory of blocking) {
    console.error('Blocking dependency advisory:', advisory.module_name, advisory.severity, advisory.title);
  }
  process.exit(1);
}

if (advisories.length) {
  console.warn('Only low/moderate dependency advisories were reported. They remain visible but do not block syntax and test execution.');
} else if (result.status !== 0) {
  console.error('Dependency audit exited unsuccessfully without parseable advisory details.');
  process.exit(1);
}
