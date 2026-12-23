/**
 * Keyword normalization for Enclave's streaming STT relay (ENC-1163),
 * ported from Bloviate's shared core (`shared/src/keywords.ts` in
 * bloviate/relay's sibling `shared/`): each term is trimmed first and
 * the caps apply to the trimmed term; empty-after-trim terms are
 * dropped; duplicates are removed keeping first occurrence — a
 * duplicate never counts against the cap. A term that is not a string,
 * trims to more than MAX_KEYWORD_CHARS, or is a new term past
 * MAX_KEYWORDS rejects the whole input — an over-limit vocabulary is
 * never silently truncated.
 */

export const MAX_KEYWORDS = 100;
export const MAX_KEYWORD_CHARS = 64;

export type KeywordNormalization =
  | { ok: true; keywords: string[] }
  | { ok: false; reason: "term" | "count" };

export function normalizeKeywords(rawTerms: readonly unknown[]): KeywordNormalization {
  const keywords: string[] = [];
  for (const term of rawTerms) {
    if (typeof term !== "string") {
      return { ok: false, reason: "term" };
    }
    const trimmed = term.trim();
    if (trimmed.length === 0) {
      continue;
    }
    if (trimmed.length > MAX_KEYWORD_CHARS) {
      return { ok: false, reason: "term" };
    }
    if (keywords.includes(trimmed)) {
      continue;
    }
    if (keywords.length >= MAX_KEYWORDS) {
      return { ok: false, reason: "count" };
    }
    keywords.push(trimmed);
  }
  return { ok: true, keywords };
}
