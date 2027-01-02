import { expect } from 'chai';
import 'mocha';
import {
    buildPublicStorageMediaUrl,
    byokCredentialUpdate,
    inferenceProxy,
    providedExaContents,
    providedExaSearch,
    providedImageGeneration,
    providedLiveCatalog,
    providedUsage,
    providedVideoGeneration,
    providedWebExtract,
    providedWebSearch,
    providedXSearch,
    rebuildOpenRouterCatalog,
    revokeInferenceKey,
    rotateInferenceKey,
    share,
    usageLedgerApi,
    userContentDecrypt,
    userContentEncrypt,
    userContentEnroll,
} from './index';

describe('inference key provisioning exports', () => {
    it('exports the ENC-980 rotate/revoke callable functions', () => {
        expect(rotateInferenceKey).to.be.a('function');
        expect(revokeInferenceKey).to.be.a('function');
    });

    it('exports the ENC-740 inferenceProxy function', () => {
        expect(inferenceProxy).to.be.a('function');
    });

    it('exports the ENC-1499 byokCredentialUpdate function', () => {
        expect(byokCredentialUpdate).to.be.a('function');
    });

    it('exports the ENC-741 usageLedgerApi function', () => {
        expect(usageLedgerApi).to.be.a('function');
    });

    it('exports the ENC-1155 providedUsage function', () => {
        expect(providedUsage).to.be.a('function');
    });

    it('exports the ENC-1156 provided search functions', () => {
        expect(providedWebSearch).to.be.a('function');
        expect(providedWebExtract).to.be.a('function');
        expect(providedExaSearch).to.be.a('function');
        expect(providedExaContents).to.be.a('function');
        expect(providedXSearch).to.be.a('function');
    });

    it('exports the share function', () => {
        expect(share).to.be.a('function');
    });

    it('exports the ENC-1382 user-content functions', () => {
        expect(userContentEnroll).to.be.a('function');
        expect(userContentEncrypt).to.be.a('function');
        expect(userContentDecrypt).to.be.a('function');
    });

    it('exports the ENC-1164 provided media functions', () => {
        expect(providedImageGeneration).to.be.a('function');
        expect(providedVideoGeneration).to.be.a('function');
    });

    it('exports the ENC-1082 merged catalog endpoint and daily rebuild schedule', () => {
        expect(providedLiveCatalog).to.be.a('function');
        expect(rebuildOpenRouterCatalog).to.be.a('function');
    });
});

describe('buildPublicStorageMediaUrl', () => {
    it('uses the Firebase Storage bucket name, not legacy appspot.com', () => {
        const url = buildPublicStorageMediaUrl(
            'enclave-497101.firebasestorage.app',
            'shared_chat_media/share-1/media-1',
        );
        expect(url).to.equal(
            'https://firebasestorage.googleapis.com/v0/b/enclave-497101.firebasestorage.app/o/shared_chat_media%2Fshare-1%2Fmedia-1?alt=media',
        );
    });
});
