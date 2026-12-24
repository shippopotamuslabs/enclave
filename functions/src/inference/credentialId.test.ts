import { randomUUID } from 'node:crypto';
import { expect } from 'chai';
import 'mocha';
import { isValidCredentialId } from './credentialId';

/**
 * ENC-1020: the credential id validator is the single authority for
 * vault document-id validity — one safe path segment, traversal-free
 * by charset, Firestore-reserved shapes refused.
 */
describe('isValidCredentialId (ENC-1020)', () => {
    it('accepts vault-issued and well-formed ids', () => {
        expect(isValidCredentialId(randomUUID())).to.equal(true);
        expect(isValidCredentialId('550e8400-e29b-41d4-a716-446655440000')).to.equal(true);
        expect(isValidCredentialId('cred_1-2_A')).to.equal(true);
        expect(isValidCredentialId('cred-1')).to.equal(true);
        expect(isValidCredentialId('a')).to.equal(true);
        expect(isValidCredentialId('a'.repeat(256))).to.equal(true);
    });

    it('rejects traversal and multi-segment ids', () => {
        for (const bad of ['a/b', '.', '..', 'a/../b', 'a/b/c', 'users/x', 'a\\b', '../x']) {
            expect(isValidCredentialId(bad), JSON.stringify(bad)).to.equal(false);
        }
    });

    it('rejects whitespace, control chars, and empty ids', () => {
        for (const bad of ['a b', 'a\tb', 'a\nb', 'a\u0000b', ' lead', 'trail ', '']) {
            expect(isValidCredentialId(bad), JSON.stringify(bad)).to.equal(false);
        }
    });

    it('rejects over-length ids', () => {
        expect(isValidCredentialId('a'.repeat(257))).to.equal(false);
    });

    it('rejects the reserved __.*__ shape', () => {
        expect(isValidCredentialId('__x__')).to.equal(false);
        expect(isValidCredentialId('__proto__')).to.equal(false);
        expect(isValidCredentialId('____')).to.equal(false);
    });

    it('rejects non-strings', () => {
        for (const bad of [null, undefined, 123, true, {}, [], ['cred-1']]) {
            expect(isValidCredentialId(bad), String(bad)).to.equal(false);
        }
    });
});
