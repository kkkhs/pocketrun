const assert = require('node:assert/strict');
const {spawnSync} = require('node:child_process');

// Upstream html-minifier-terser has no patched release (>8.0.0) yet; Docusaurus
// only invokes it during static compilation of repository-owned Markdown/HTML
// with zero untrusted external input. Re-evaluate before expiration.
const ALLOWED_ADVISORIES = [
  {
    source: 1255115,
    name: 'html-minifier-terser',
    severity: 'high',
    url: 'https://github.com/advisories/GHSA-8hjf-fpv2-qp3w',
    range: '<=8.0.0',
    expires: '2027-02-28T00:00:00Z',
  },
  {
    source: 1255145,
    name: 'html-minifier-terser',
    severity: 'high',
    url: 'https://github.com/advisories/GHSA-fqqw-8w82-9whr',
    range: '<=8.0.0',
    expires: '2027-02-28T00:00:00Z',
  },
];
const allowedBySource = new Map(ALLOWED_ADVISORIES.map(item => [item.source, item]));
const severity = {info: 0, low: 1, moderate: 2, high: 3, critical: 4};

function evaluate(report, now = Date.now()) {
  if (report.error) throw new Error(JSON.stringify(report.error));
  const advisories = new Map();
  for (const vulnerability of Object.values(report.vulnerabilities ?? {})) {
    for (const via of vulnerability.via ?? []) {
      if (typeof via === 'object') advisories.set(via.source, via);
    }
  }
  const counts = report.metadata?.vulnerabilities ?? {};

  const blocking = [...advisories.values()].filter(
    advisory =>
      severity[advisory.severity] >= severity.high &&
      !allowedBySource.has(advisory.source),
  );
  if (blocking.length) {
    throw new Error(
      `Blocked advisories: ${blocking.map(advisory => advisory.url).join(', ')}`,
    );
  }

  const matchedAllowed = [];
  for (const expected of ALLOWED_ADVISORIES) {
    const actual = advisories.get(expected.source);
    if (!actual) continue;
    const matches =
      actual.name === expected.name &&
      actual.severity === expected.severity &&
      actual.url === expected.url &&
      actual.range === expected.range;
    if (!matches) {
      throw new Error(`The ${expected.name} advisory (${expected.url}) changed.`);
    }
    if (now >= Date.parse(expected.expires)) {
      throw new Error(`The temporary ${expected.url} exception expired.`);
    }
    matchedAllowed.push(expected);
  }

  const unaccountedSeverity =
    (counts.critical ?? 0) > 0 ||
    ((counts.high ?? 0) > 0 && matchedAllowed.length === 0);
  if (unaccountedSeverity) {
    throw new Error('High/critical nodes exist without an exact allowed root advisory.');
  }

  return {matchedAllowed, counts};
}

function selfTest() {
  const report = (advisories, overrides = {}) => ({
    vulnerabilities: {pkg: {via: advisories}},
    metadata: {
      vulnerabilities: {
        high: advisories.length > 0 ? 1 : 0,
        critical: 0,
        moderate: 0,
        ...overrides,
      },
    },
  });
  const validNow = Date.parse('2026-12-30T00:00:00Z');

  // Valid: both exact allowed advisories before expiration, single allowed advisory, or clean tree.
  assert.equal(evaluate(report(ALLOWED_ADVISORIES), validNow).matchedAllowed.length, 2);
  assert.equal(evaluate(report([ALLOWED_ADVISORIES[0]]), validNow).matchedAllowed.length, 1);
  assert.equal(evaluate(report([], {high: 0}), validNow).matchedAllowed.length, 0);

  // Tampered: range, url, name, or severity drift must fail.
  assert.throws(() => evaluate(report([{...ALLOWED_ADVISORIES[0], range: '<=9.0.0'}]), validNow));
  assert.throws(() => evaluate(report([{...ALLOWED_ADVISORIES[1], url: 'https://example.invalid'}]), validNow));
  assert.throws(() => evaluate(report([{...ALLOWED_ADVISORIES[0], name: 'other-pkg'}]), validNow));
  assert.throws(() => evaluate(report([{...ALLOWED_ADVISORIES[0], severity: 'critical'}]), validNow));

  // Expired: reaching expiration timestamp must fail for every allowed advisory.
  for (const allowed of ALLOWED_ADVISORIES) {
    assert.throws(() => evaluate(report([allowed]), Date.parse(allowed.expires)));
  }

  // New blocking high/critical advisories or unaccounted high/critical counts must fail.
  assert.throws(() =>
    evaluate(
      report([
        ...ALLOWED_ADVISORIES,
        {
          source: 99,
          name: 'new-vuln',
          severity: 'high',
          url: 'https://example.invalid/GHSA-new-high',
          range: '<1.0.0',
        },
      ]),
      validNow,
    ),
  );
  assert.throws(() =>
    evaluate(
      report(
        [
          {
            source: 100,
            name: 'new-crit',
            severity: 'critical',
            url: 'https://example.invalid/GHSA-new-crit',
            range: '<1.0.0',
          },
        ],
        {high: 0, critical: 1},
      ),
      validNow,
    ),
  );
  assert.throws(() => evaluate(report(ALLOWED_ADVISORIES, {critical: 1}), validNow));
  assert.throws(() => evaluate(report([], {high: 1}), validNow));
}

selfTest();
const result = spawnSync(
  process.platform === 'win32' ? 'npm.cmd' : 'npm',
  ['audit', '--json', '--registry=https://registry.npmjs.org'],
  {encoding: 'utf8', maxBuffer: 32 * 1024 * 1024},
);
if (result.error) throw result.error;
if (![0, 1].includes(result.status)) {
  console.error(result.stderr);
  throw new Error(`npm audit exited with unexpected status ${result.status}`);
}

let report;
try {
  report = JSON.parse(result.stdout);
} catch (error) {
  console.error(result.stdout);
  console.error(result.stderr);
  throw new Error(`npm audit did not return JSON: ${error.message}`);
}
const {matchedAllowed, counts} = evaluate(report);
for (const allowed of matchedAllowed) {
  console.warn(
    `Temporarily allowing ${allowed.url} (${allowed.name} ${allowed.range}) until ${allowed.expires.slice(0, 10)}: ` +
      'no upstream patched version (>8.0.0) exists, and PocketRun only minifies repository-owned static Markdown/HTML output with zero untrusted external input.',
  );
}
console.log(
  'Audit gate passed (0 blocking high/critical root advisories; ' +
    `${counts.high ?? 0} affected high-severity node(s) map only to ${matchedAllowed.length} exact temporary exception(s); ` +
    `${counts.moderate ?? 0} moderate).`,
);
