// ENC-951 tracking-issue updater for .github/workflows/security-dependencies.yml.
//
// Runs under actions/github-script (the workflow loads this file and
// passes it as the script; github-script injects github/context/core).
// Scheduled/dispatch runs only — the workflow gates the job — and
// only acts when the total advisory count is non-zero: opens ONE
// tracking issue (deduped by exact title among open issues) or
// comments an update on it. Zero findings = no create, no comment
// (no issue spam, ENC-951); the weekly run's step summaries are the
// clean-run proof. Non-numeric scan totals (a failed scan job whose
// outputs never landed) also skip here — the verdict job carries the
// red signal for that case.
//
// Totals/advisories arrive via env (CARGO_TOTAL, OSV_TOTAL,
// CATALOG_TOTAL, *_ADVISORY, RUN_URL) from the scan jobs' outputs.
// Tests: test_security_tracker.mjs (node --test, fake github/core).

const TITLE = 'Dependency advisories (weekly scan) — ENC-951 tracking';

module.exports = async ({ github, context, core }) => {
  const num = (v) => { const n = parseInt(v ?? '', 10); return Number.isFinite(n) ? n : NaN; };
  const cargo = num(process.env.CARGO_TOTAL);
  const osv = num(process.env.OSV_TOTAL);
  const catalog = num(process.env.CATALOG_TOTAL);
  if ([cargo, osv, catalog].some(Number.isNaN)) {
    core.warning(`Non-numeric scan totals (cargo=${process.env.CARGO_TOTAL}, osv=${process.env.OSV_TOTAL}, catalog=${process.env.CATALOG_TOTAL}); skipping issue update — verdict carries the failure signal.`);
    return;
  }
  const total = cargo + osv + catalog;
  if (total === 0) {
    core.info('Zero advisories across all ecosystems; no tracking-issue create/comment (by design, ENC-951). Proof is in the run step summaries.');
    return;
  }
  const body = [
    `Weekly dependency scan found **${total} advisory instances** (crates.io: ${cargo} · npm/PyPI/Gradle-lockfiles: ${osv} · Gradle catalog/Maven: ${catalog}).`,
    '',
    `Run: ${process.env.RUN_URL}`,
    '',
    'Counts are advisory instances from the run step summaries (full per-lockfile tables there). Advisory IDs below are capped per file; the run log has the rest.',
    '',
    process.env.CARGO_ADVISORY || '',
    '',
    process.env.OSV_ADVISORY || '',
    '',
    process.env.CATALOG_ADVISORY || '',
    '',
    '---',
    'Updated by `.github/workflows/security-dependencies.yml` (ENC-951) on scheduled runs with non-zero findings only. Clean weekly runs do not comment here; close this issue manually once remediated.',
  ].join('\n');
  // Paginated exact-title search: page 1 alone would miss the
  // tracking issue once a repo carries 100+ open issues (ENC-951).
  let existing = null;
  for (let page = 1; page <= 10 && !existing; page++) {
    const { data: batch } = await github.rest.issues.listForRepo({
      owner: context.repo.owner,
      repo: context.repo.repo,
      state: 'open',
      per_page: 100,
      page,
    });
    if (!batch.length) break;
    existing = batch.find((i) => i.title === TITLE) || null;
    if (batch.length < 100) break;
  }
  if (existing) {
    await github.rest.issues.createComment({
      owner: context.repo.owner,
      repo: context.repo.repo,
      issue_number: existing.number,
      body: `### Update — ${new Date().toISOString().slice(0, 10)}\n\n` + body,
    });
    core.info(`Updated tracking issue #${existing.number}`);
  } else {
    const { data: created } = await github.rest.issues.create({
      owner: context.repo.owner,
      repo: context.repo.repo,
      title: TITLE,
      body,
    });
    core.info(`Created tracking issue #${created.number}`);
  }
};
