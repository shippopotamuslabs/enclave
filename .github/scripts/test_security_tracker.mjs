// Stdlib node test for security_tracker.js. Run:
//     node --test .github/scripts/test_security_tracker.mjs
// (Wired into CI by the script-tests job in security-dependencies.yml.)
// Fakes github/context/core; no network, no Octokit.

import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const require = createRequire(import.meta.url);
const here = path.dirname(fileURLToPath(import.meta.url));
const tracker = require(path.join(here, 'security_tracker.js'));

const TITLE = 'Dependency advisories (weekly scan) — ENC-951 tracking';

function fakes({ openIssues = [], createdNumber = 42 } = {}) {
  const calls = { create: [], comment: [], list: [], logs: [] };
  const github = {
    rest: {
      issues: {
        listForRepo: async (args) => { calls.list.push(args); return { data: openIssues }; },
        create: async (args) => { calls.create.push(args); return { data: { number: createdNumber } }; },
        createComment: async (args) => { calls.comment.push(args); return { data: {} }; },
      },
    },
  };
  const context = { repo: { owner: 'o', repo: 'r' } };
  const core = {
    info: (m) => calls.logs.push(['info', m]),
    warning: (m) => calls.logs.push(['warning', m]),
  };
  return { github, context, core, calls };
}

function setEnv(overrides = {}) {
  const env = {
    CARGO_TOTAL: '0', OSV_TOTAL: '0', CATALOG_TOTAL: '0',
    CARGO_ADVISORY: '', OSV_ADVISORY: '', CATALOG_ADVISORY: '',
    RUN_URL: 'https://example.invalid/run/1',
    ...overrides,
  };
  for (const [k, v] of Object.entries(env)) process.env[k] = v;
}

test('zero findings: no create, no comment, no list call', async () => {
  setEnv();
  const f = fakes();
  await tracker(f);
  assert.equal(f.calls.create.length, 0);
  assert.equal(f.calls.comment.length, 0);
  assert.equal(f.calls.list.length, 0);
});

test('non-numeric total: warns and skips', async () => {
  setEnv({ CARGO_TOTAL: '', OSV_TOTAL: '3' });
  const f = fakes();
  await tracker(f);
  assert.equal(f.calls.create.length, 0);
  assert.equal(f.calls.list.length, 0);
  assert.ok(f.calls.logs.some(([lvl]) => lvl === 'warning'));
});

test('findings with no open issue: creates with counts and run link', async () => {
  setEnv({ CARGO_TOTAL: '54', OSV_TOTAL: '229', CATALOG_TOTAL: '0', CARGO_ADVISORY: '#### crates.io — Cargo.lock' });
  const f = fakes();
  await tracker(f);
  assert.equal(f.calls.create.length, 1);
  assert.equal(f.calls.create[0].title, TITLE);
  assert.match(f.calls.create[0].body, /\*\*283 advisory instances\*\*/);
  assert.match(f.calls.create[0].body, /crates\.io: 54/);
  assert.match(f.calls.create[0].body, /example\.invalid\/run\/1/);
  assert.equal(f.calls.comment.length, 0);
});

test('findings with existing tracking issue: comments update, no create', async () => {
  setEnv({ OSV_TOTAL: '1' });
  const f = fakes({ openIssues: [{ number: 7, title: TITLE }, { number: 8, title: 'unrelated' }] });
  await tracker(f);
  assert.equal(f.calls.create.length, 0);
  assert.equal(f.calls.comment.length, 1);
  assert.equal(f.calls.comment[0].issue_number, 7);
  assert.match(f.calls.comment[0].body, /^### Update — /);
});
