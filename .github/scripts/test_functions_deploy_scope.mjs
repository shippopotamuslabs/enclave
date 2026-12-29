// ENC-1335 offline tests for functions_deploy_scope.js.
// Run: node --test .github/scripts/test_functions_deploy_scope.mjs
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';

const require = createRequire(import.meta.url);
const { parseExportsByFile, buildImportersByFile, classifyPath, computeScope } = require('./functions_deploy_scope.js');

const byFile = new Map([
  ['functions/src/a.ts', ['fnA']],
  ['functions/src/b.ts', ['fnB']],
  ['functions/src/c.ts', ['fnC']],
  ['functions/src/d.ts', ['fnD', 'fnD2']],
  ['functions/src/h.ts', ['helperFn']],
]);
const endpointSet = new Set(['fnA', 'fnB', 'fnC', 'fnD', 'fnD2']);
const srcFiles = new Map([
  ['functions/src/a.ts', 'export const fnA = 1;\n'],
  ['functions/src/b.ts', "import {\n  fnA,\n} from './a';\nexport const fnB = fnA;\n"],
  ['functions/src/c.ts', "import { fnB } from './b';\nexport const fnC = fnB;\n"],
  ['functions/src/d.ts', 'export const fnD = 1;\nexport const fnD2 = 2;\n'],
  ['functions/src/h.ts', 'export const helperFn = 1;\n'],
  ['functions/src/helper.ts', 'export const x = 1;\n'],
]);
const importersByFile = buildImportersByFile(srcFiles);
const scope = (changed) => computeScope({ changed, byFile, endpointSet, importersByFile });

test('parseExportsByFile handles multi-name, multiline, and alias exports', () => {
  const parsed = parseExportsByFile([
    "export { fnA } from './a';",
    "export {\n  fnD,\n  fnD2 as renamed,\n} from './d';",
  ].join('\n'));
  assert.deepEqual(parsed.get('functions/src/a.ts'), ['fnA']);
  assert.deepEqual(parsed.get('functions/src/d.ts'), ['fnD', 'renamed']);
});

test('classifyPath separates ignore, force-full, and scoped-file', () => {
  assert.equal(classifyPath('README.md', byFile), 'ignore');
  assert.equal(classifyPath('firebase.json', byFile), 'force-full');
  assert.equal(classifyPath('functions/src/index.ts', byFile), 'force-full');
  assert.equal(classifyPath('functions/src/a.test.ts', byFile), 'force-full');
  assert.equal(classifyPath('functions/src/helper.ts', byFile), 'force-full');
  assert.equal(classifyPath('functions/package.json', byFile), 'force-full');
  assert.equal(classifyPath('functions/src/a.ts', byFile), 'scoped-file');
});

test('scoped single file with no dependents deploys only its exports', () => {
  const r = scope(['functions/src/d.ts']);
  assert.equal(r.mode, 'scoped');
  assert.deepEqual(r.names, ['fnD', 'fnD2']);
});

test('scoped expands to transitive dependents (b imports a, c imports b)', () => {
  const r = scope(['functions/src/a.ts']);
  assert.equal(r.mode, 'scoped');
  assert.deepEqual(r.names, ['fnA', 'fnB', 'fnC']);
});

test('leaf file with no importers stays single-function scoped', () => {
  const r = scope(['functions/src/c.ts']);
  assert.equal(r.mode, 'scoped');
  assert.deepEqual(r.names, ['fnC']);
});

test('changed file exporting a non-endpoint name forces full', () => {
  const r = scope(['functions/src/h.ts']);
  assert.equal(r.mode, 'full');
  assert.match(r.reason, /non-endpoint/);
});

test('helper, test, config, and workflow changes force full', () => {
  for (const p of [
    'functions/src/helper.ts',
    'functions/src/a.test.ts',
    'firebase.json',
    'functions/src/index.ts',
    '.github/workflows/functions-deploy.yml',
    '.github/scripts/functions_deploy_scope.js',
  ]) {
    assert.equal(scope([p]).mode, 'full', p);
  }
});

test('unrelated changes are ignored; no relevant changes force full', () => {
  assert.equal(scope(['docs/readme.md']).mode, 'full');
  const mixed = scope(['docs/readme.md', 'functions/src/d.ts']);
  assert.equal(mixed.mode, 'scoped');
  assert.deepEqual(mixed.names, ['fnD', 'fnD2']);
});
