import { createHash, randomBytes } from 'node:crypto';
import { expect } from 'chai';
import 'mocha';
import { createFakeKmsEnvelopeClient } from '../inference/byokTestFakes';
import {
    AadParts,
    aadFor,
    decryptUserContent,
    encryptUserContent,
    ENVELOPE_V2_PREFIX,
    generateWrappedUserDek,
    isEnvelopeV2,
    sha3_256Hex,
    withUserDek,
} from './contentEnvelope';
import { KmsEnvelopeClient } from '../inference/byokKms';

/** Content envelope tests (ENC-1361): fake KMS round-trip and seal checks. */

// Fixed 32-byte test master key for the fake KMS client.
const TEST_MASTER_KEY = Buffer.alloc(32, 0xab);
const AAD: AadParts = {
    uid: 'user-a',
    collection: 'messages',
    field: 'body',
    entityId: 'entity-1',
};

describe('contentEnvelope fake KMS round-trip', () => {
    it('generateWrappedUserDek + withUserDek round-trips the DEK', async () => {
        const kms = createFakeKmsEnvelopeClient(TEST_MASTER_KEY);
        const { dek, wrappedDekB64 } = await generateWrappedUserDek(kms);
        const expected = Buffer.from(dek);
        dek.fill(0);
        const restored = await withUserDek(kms, wrappedDekB64, (unwrapped) =>
            Buffer.from(unwrapped),
        );
        expect(restored).to.deep.equal(expected);
        expect(restored.length).to.equal(32);
    });

    it('zeroes the DEK buffer after withUserDek completes', async () => {
        const kms = createFakeKmsEnvelopeClient(TEST_MASTER_KEY);
        const { dek, wrappedDekB64 } = await generateWrappedUserDek(kms);
        dek.fill(0);
        let captured: Buffer | undefined;
        await withUserDek(kms, wrappedDekB64, (unwrapped) => {
            captured = unwrapped;
        });
        expect(captured).to.not.equal(undefined);
        expect([...captured!].every((byte) => byte === 0)).to.equal(true);
    });

    it('zeroes the DEK when wrapDek rejects', async () => {
        let captured: Buffer | undefined;
        const kms: KmsEnvelopeClient = {
            async wrapDek(dek) {
                captured = dek;
                throw new Error('wrap failed');
            },
            async unwrapDek() {
                throw new Error('unwrap not used');
            },
        };
        let caught: unknown;
        try {
            await generateWrappedUserDek(kms);
        } catch (error) {
            caught = error;
        }
        expect((caught as Error).message).to.equal('wrap failed');
        expect(captured).to.not.equal(undefined);
        expect(captured!.length).to.equal(32);
        expect([...captured!].every((byte) => byte === 0)).to.equal(true);
    });
});

describe('contentEnvelope encrypt/decrypt', () => {
    it('round-trips string and Buffer plaintexts with the v2 prefix', async () => {
        const kms = createFakeKmsEnvelopeClient(TEST_MASTER_KEY);
        const { dek, wrappedDekB64 } = await generateWrappedUserDek(kms);
        try {
            const fromString = encryptUserContent(dek, AAD, 'hello content');
            expect(fromString.envelope.startsWith(ENVELOPE_V2_PREFIX)).to.equal(true);
            expect(isEnvelopeV2(fromString.envelope)).to.equal(true);
            expect(decryptUserContent(dek, AAD, fromString.envelope).toString('utf8')).to.equal(
                'hello content',
            );

            const plain = randomBytes(64);
            const fromBuffer = encryptUserContent(dek, AAD, plain);
            expect(decryptUserContent(dek, AAD, fromBuffer.envelope)).to.deep.equal(plain);
        } finally {
            dek.fill(0);
        }
        expect(wrappedDekB64.length).to.be.greaterThan(0);
    });

    it('two encryptions of the same plaintext differ but both decrypt', async () => {
        const kms = createFakeKmsEnvelopeClient(TEST_MASTER_KEY);
        const { dek } = await generateWrappedUserDek(kms);
        try {
            const first = encryptUserContent(dek, AAD, 'same plaintext');
            const second = encryptUserContent(dek, AAD, 'same plaintext');
            expect(first.envelope).to.not.equal(second.envelope);
            expect(decryptUserContent(dek, AAD, first.envelope).toString('utf8')).to.equal(
                'same plaintext',
            );
            expect(decryptUserContent(dek, AAD, second.envelope).toString('utf8')).to.equal(
                'same plaintext',
            );
            expect(first.contentHashSha3Hex).to.equal(second.contentHashSha3Hex);
        } finally {
            dek.fill(0);
        }
    });

    it('binds ciphertext to AAD: wrong uid/collection/field/entityId each throw', async () => {
        const kms = createFakeKmsEnvelopeClient(TEST_MASTER_KEY);
        const { dek } = await generateWrappedUserDek(kms);
        try {
            const { envelope } = encryptUserContent(dek, AAD, 'bound content');
            expect(() =>
                decryptUserContent(dek, { ...AAD, uid: 'user-b' }, envelope),
            ).to.throw();
            expect(() =>
                decryptUserContent(dek, { ...AAD, collection: 'other' }, envelope),
            ).to.throw();
            expect(() =>
                decryptUserContent(dek, { ...AAD, field: 'title' }, envelope),
            ).to.throw();
            expect(() =>
                decryptUserContent(dek, { ...AAD, entityId: 'entity-2' }, envelope),
            ).to.throw();
        } finally {
            dek.fill(0);
        }
    });

    it('rejects AAD parts that are empty or contain the separator', async () => {
        const kms = createFakeKmsEnvelopeClient(TEST_MASTER_KEY);
        const { dek } = await generateWrappedUserDek(kms);
        try {
            expect(() => aadFor({ ...AAD, uid: '' })).to.throw();
            expect(() => aadFor({ ...AAD, collection: '' })).to.throw();
            expect(() => aadFor({ ...AAD, field: '' })).to.throw();
            expect(() => aadFor({ ...AAD, entityId: '' })).to.throw();
            expect(() => aadFor({ ...AAD, uid: 'us|er' })).to.throw();
            expect(() => aadFor({ ...AAD, entityId: 'a|b' })).to.throw();
            expect(() => encryptUserContent(dek, { ...AAD, field: 'a|b' }, 'x')).to.throw();
            expect(() => encryptUserContent(dek, { ...AAD, uid: '' }, 'x')).to.throw();
        } finally {
            dek.fill(0);
        }
    });

    it('throws when one base64 payload character is flipped', async () => {
        const kms = createFakeKmsEnvelopeClient(TEST_MASTER_KEY);
        const { dek } = await generateWrappedUserDek(kms);
        try {
            const { envelope } = encryptUserContent(dek, AAD, 'tamper target');
            const payload = envelope.slice(ENVELOPE_V2_PREFIX.length);
            const mid = Math.floor(payload.length / 2);
            const replacement = payload[mid] === 'A' ? 'B' : 'A';
            const tampered =
                ENVELOPE_V2_PREFIX +
                payload.slice(0, mid) +
                replacement +
                payload.slice(mid + 1);
            expect(tampered).to.not.equal(envelope);
            expect(() => decryptUserContent(dek, AAD, tampered)).to.throw();
        } finally {
            dek.fill(0);
        }
    });

    it('throws on a non-v2 prefix and isEnvelopeV2 reports false', async () => {
        const kms = createFakeKmsEnvelopeClient(TEST_MASTER_KEY);
        const { dek } = await generateWrappedUserDek(kms);
        try {
            const { envelope } = encryptUserContent(dek, AAD, 'prefix check');
            const legacy = `PCENC:v1:kms:${envelope.slice(ENVELOPE_V2_PREFIX.length)}`;
            expect(isEnvelopeV2(legacy)).to.equal(false);
            expect(isEnvelopeV2('plain text')).to.equal(false);
            expect(isEnvelopeV2(envelope)).to.equal(true);
            expect(() => decryptUserContent(dek, AAD, legacy)).to.throw();
            expect(() => decryptUserContent(dek, AAD, 'not-an-envelope')).to.throw();
        } finally {
            dek.fill(0);
        }
    });

    it('sha3_256Hex matches an independent node:crypto recompute', () => {
        const data = Buffer.from('hash me', 'utf8');
        const expected = createHash('sha3-256').update(data).digest('hex');
        expect(sha3_256Hex(data)).to.equal(expected);
        expect(sha3_256Hex('hash me')).to.equal(expected);
        expect(expected).to.match(/^[0-9a-f]{64}$/);
    });

    it('contentHashSha3Hex is the SHA3-256 of the plaintext bytes', async () => {
        const kms = createFakeKmsEnvelopeClient(TEST_MASTER_KEY);
        const { dek } = await generateWrappedUserDek(kms);
        try {
            const { contentHashSha3Hex } = encryptUserContent(dek, AAD, 'hash me');
            const expected = createHash('sha3-256').update('hash me', 'utf8').digest('hex');
            expect(contentHashSha3Hex).to.equal(expected);
        } finally {
            dek.fill(0);
        }
    });

    it('aadFor joins parts with the separator in order', () => {
        expect(aadFor(AAD).toString('utf8')).to.equal('user-a|messages|body|entity-1');
    });
});
