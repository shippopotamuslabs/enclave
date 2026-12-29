'use strict';
// ENC-1335: decide scoped vs full Firebase Functions deploy for a push.
// Pure helpers are exported for test_functions_deploy_scope.mjs; main()
// runs only when invoked directly by the workflow.
//
// Scoped is safe only when every relevant changed file is a non-test
// .ts file that functions/src/index.ts re-exports directly, every
// changed export is a real endpoint, and the deploy list expands to
// every endpoint whose file transitively imports a changed file.
// Anything else deploys the full explicit endpoint list.
const fs = require('fs');
const path = require('path');
const { execFileSync } = require('child_process');

const WORKFLOW_PATH = '.github/workflows/functions-deploy.yml';
const SCOPE_SCRIPT = '.github/scripts/functions_deploy_scope.js';
const SCOPE_TEST = '.github/scripts/test_functions_deploy_scope.mjs';
const FORCES_FULL = new Set(['firebase.json', WORKFLOW_PATH, SCOPE_SCRIPT, SCOPE_TEST, 'functions/src/index.ts']);

function parseExportsByFile(indexSrc) {
  const byFile = new Map();
  const re = /export\s*\{([^}]*)\}\s*from\s*['"]([^'"]+)['"]/g;
  let m;
  while ((m = re.exec(indexSrc))) {
    const src = 'functions/src/' + m[2].replace(/^\.\//, '') + '.ts';
    for (let part of m[1].split(',')) {
      part = part.trim();
      if (!part) continue;
      const name = part.includes(' as ') ? part.split(' as ').pop().trim() : part;
      if (!byFile.has(src)) byFile.set(src, []);
      byFile.get(src).push(name);
    }
  }
  return byFile;
}

function parseImports(srcText, fromFile, knownFiles) {
  const specs = new Set();
  const patterns = [
    /(?:^|\n)\s*(?:import|export)[^\n]*?from\s*['"](\.[^'"]+)['"]/g,
    /(?:^|\n)\s*import\s*['"](\.[^'"]+)['"]/g,
    /require\(\s*['"](\.[^'"]+)['"]\s*\)/g,
  ];
  for (const re of patterns) {
    let m;
    while ((m = re.exec(srcText))) specs.add(m[1]);
  }
  const dir = path.posix.dirname(fromFile);
  const out = new Set();
  for (const spec of specs) {
    const base = path.posix.normalize(path.posix.join(dir, spec));
    const candidates = [base + '.ts', base + '/index.ts', base.replace(/\.js$/, '.ts'), base];
    for (const c of candidates) {
      if (knownFiles.has(c)) { out.add(c); break; }
    }
  }
  return out;
}

function buildImportersByFile(files) {
  const known = new Set(files.keys());
  const importers = new Map();
  for (const [file, text] of files) {
    for (const dep of parseImports(text, file, known)) {
      if (!importers.has(dep)) importers.set(dep, new Set());
      importers.get(dep).add(file);
    }
  }
  return importers;
}

function classifyPath(p, byFile) {
  if (!FORCES_FULL.has(p) && !p.startsWith('functions/')) return 'ignore';
  if (FORCES_FULL.has(p) || !p.startsWith('functions/src/') || p.endsWith('.test.ts') || !byFile.has(p)) return 'force-full';
  return 'scoped-file';
}

function computeScope({ changed, byFile, endpointSet, importersByFile }) {
  const relevant = changed.filter((p) => classifyPath(p, byFile) !== 'ignore');
  if (relevant.length === 0) return { mode: 'full', reason: 'no relevant functions changes in diff; deploying full codebase' };
  const forced = relevant.filter((p) => classifyPath(p, byFile) === 'force-full');
  if (forced.length) return { mode: 'full', reason: `changed path forces full deploy (${forced[0]}); deploying full codebase` };
  const changedFiles = [...new Set(relevant)];
  const own = new Set();
  for (const f of changedFiles) byFile.get(f).forEach((n) => own.add(n));
  const nonEndpoint = [...own].filter((n) => !endpointSet.has(n)).sort();
  if (nonEndpoint.length) return { mode: 'full', reason: `changed file exports non-endpoint name(s) (${nonEndpoint.join(', ')}); deploying full codebase` };
  const affected = new Set(changedFiles);
  const queue = [...changedFiles];
  while (queue.length) {
    const cur = queue.shift();
    for (const importer of importersByFile.get(cur) || []) {
      if (!affected.has(importer)) { affected.add(importer); queue.push(importer); }
    }
  }
  const names = new Set();
  for (const f of affected) (byFile.get(f) || []).forEach((n) => { if (endpointSet.has(n)) names.add(n); });
  if (!names.size) return { mode: 'full', reason: 'scoped expansion produced no endpoints; deploying full codebase' };
  const expanded = affected.size > changedFiles.length;
  return {
    mode: 'scoped',
    names: [...names].sort(),
    reason: expanded
      ? `changed files map to exports; expanded to dependent importers (${affected.size} files)`
      : 'changed files map directly to exports with no dependent importers',
  };
}

function discoveredEndpoints() {
  const mod = require(process.cwd() + '/functions/lib/index.js');
  return Object.keys(mod).filter((k) => mod[k] && mod[k].__endpoint).sort();
}

function walkSrc(dir, base, out) {
  for (const e of fs.readdirSync(dir, { withFileTypes: true })) {
    const full = path.join(dir, e.name);
    const rel = base + '/' + e.name;
    if (e.isDirectory()) walkSrc(full, rel, out);
    else if (e.name.endsWith('.ts') && !e.name.endsWith('.test.ts')) out.set(rel, fs.readFileSync(full, 'utf8'));
  }
}

function main() {
  const setOut = (k, v) => fs.appendFileSync(process.env.GITHUB_OUTPUT, `${k}=${v}\n`);
  let scope = { mode: 'full', reason: 'workflow_dispatch or push range unavailable; deploying full codebase' };
  const after = process.env.AFTER_SHA || '';
  const prev = process.env.PREV_SUCCESS_SHA || '';
  const before = process.env.BEFORE_SHA || '';
  let start = '';
  if (/^[0-9a-f]{40}$/.test(prev) && prev !== after) start = prev;
  else if (/^[0-9a-f]{40}$/.test(before)) start = before;
  if (process.env.EVENT_NAME === 'push' && start && after) {
    let changed = null;
    try {
      changed = execFileSync('git', ['diff', '--name-only', start, after], { encoding: 'utf8' }).split('\n').filter(Boolean);
    } catch (e) {
      scope = { mode: 'full', reason: 'git diff failed; deploying full codebase' };
    }
    if (changed) {
      const byFile = parseExportsByFile(fs.readFileSync('functions/src/index.ts', 'utf8'));
      const srcFiles = new Map();
      walkSrc('functions/src', 'functions/src', srcFiles);
      scope = computeScope({
        changed,
        byFile,
        endpointSet: new Set(discoveredEndpoints()),
        importersByFile: buildImportersByFile(srcFiles),
      });
    }
  }
  let names = scope.names;
  if (!names) {
    names = discoveredEndpoints();
    if (!names.length) {
      console.error('::error::No function endpoints discovered in built functions/lib/index.js; refusing to deploy an empty scope.');
      process.exit(1);
    }
  }
  const only = 'functions:' + names.join(',functions:');
  setOut('only', only);
  setOut('mode', scope.mode);
  setOut('count', String(names.length));
  console.log(`Deploy mode=${scope.mode}; functions=${names.length}; reason=${scope.reason}`);
  fs.appendFileSync(process.env.GITHUB_STEP_SUMMARY, `| Deploy scope | ${scope.mode} |\n| Functions | ${names.length} |\n| Reason | ${scope.reason} |\n`);
}

module.exports = { parseExportsByFile, parseImports, buildImportersByFile, classifyPath, computeScope, FORCES_FULL };
if (require.main === module) main();
