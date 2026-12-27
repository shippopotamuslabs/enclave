import { expect } from 'chai';
import * as crypto from 'crypto';
import 'mocha';
import * as vm from 'vm';
import { handleShareHttpRequest, renderSharePageHtml } from './sharePage';
import {
    handleInitSharedChatUpload,
    handleUploadSharedChat,
    InMemorySharedChatRepository,
} from './sharedChatUpload';

const VALID_SHARE_ID = '550e8400-e29b-41d4-a716-446655440000';
const BUCKET_NAME = 'enclave-497101.firebasestorage.app';

interface FakeElement {
    tagName: string;
    className: string;
    id: string;
    href: string;
    src: string;
    target: string;
    rel: string;
    attributes: Record<string, string>;
    children: Array<FakeElement | FakeTextNode>;
    _textContent: string;
    textContent: string;
    readonly innerHTML: string;
    firstChild: FakeElement | FakeTextNode | null;
    appendChild(child: FakeElement | FakeTextNode): FakeElement | FakeTextNode;
    removeChild(child: FakeElement | FakeTextNode): FakeElement | FakeTextNode;
    setAttribute(name: string, value: string): void;
}

interface FakeTextNode {
    nodeType: 3;
    textContent: string;
}

function createFakeDom(html: string) {
    const bootstrapMatch = html.match(
        /<script id="share-bootstrap" type="application\/json">([\s\S]*?)<\/script>/,
    );
    if (!bootstrapMatch) {
        throw new Error('Missing share-bootstrap element in rendered HTML');
    }

    function makeElement(tagName: string, id = '', initialText = ''): FakeElement {
        const el: FakeElement = {
            tagName: tagName.toUpperCase(),
            className: '',
            id,
            href: '',
            src: '',
            target: '',
            rel: '',
            attributes: {},
            children: [],
            _textContent: initialText,
            get textContent() {
                if (this.children.length === 0) return this._textContent;
                return this.children
                    .map((c) => ('nodeType' in c ? c.textContent : c.textContent))
                    .join('');
            },
            set textContent(val: string) {
                this.children = [];
                this._textContent = String(val);
            },
            get innerHTML() {
                throw new Error('innerHTML should never be accessed or set');
            },
            set innerHTML(_v: string) {
                throw new Error('innerHTML mutation is forbidden');
            },
            get firstChild() {
                return this.children.length > 0 ? this.children[0] : null;
            },
            appendChild(child) {
                this.children.push(child);
                return child;
            },
            removeChild(child) {
                const idx = this.children.indexOf(child);
                if (idx >= 0) this.children.splice(idx, 1);
                return child;
            },
            setAttribute(name: string, value: string) {
                this.attributes[name] = String(value);
            },
        };
        return el;
    }

    const bootstrapEl = makeElement('script', 'share-bootstrap', bootstrapMatch[1]);
    const messagesEl = makeElement('div', 'messages');
    const openBtnEl = makeElement('a', 'open-enclave-btn');
    const byId: Record<string, FakeElement> = {
        'share-bootstrap': bootstrapEl,
        messages: messagesEl,
        'open-enclave-btn': openBtnEl,
    };

    const document = {
        getElementById(id: string) {
            return byId[id] || null;
        },
        createElement(tag: string) {
            return makeElement(tag);
        },
        createTextNode(text: string): FakeTextNode {
            return { nodeType: 3, textContent: String(text) };
        },
    };

    return { document, messagesEl, openBtnEl };
}

function walkElements(
    node: FakeElement | FakeTextNode,
    visitor: (el: FakeElement) => void,
): void {
    if ('nodeType' in node) return;
    visitor(node);
    for (const child of node.children) {
        walkElements(child, visitor);
    }
}

async function encryptAesGcmBase64(plaintextBytes: Uint8Array, rawKey: Uint8Array) {
    const iv = crypto.randomBytes(12);
    const cryptoKey = await crypto.webcrypto.subtle.importKey(
        'raw',
        rawKey,
        { name: 'AES-GCM' },
        false,
        ['encrypt'],
    );
    const cipherBuf = await crypto.webcrypto.subtle.encrypt(
        { name: 'AES-GCM', iv },
        cryptoKey,
        plaintextBytes,
    );
    return {
        ivBytes: new Uint8Array(iv),
        cipherBytes: new Uint8Array(cipherBuf),
        ivBase64: Buffer.from(iv).toString('base64'),
        cipherBase64: Buffer.from(cipherBuf).toString('base64'),
    };
}

async function executeServedScript(
    html: string,
    locationOpts: { search: string; hash: string },
    fetchFn: (url: string) => Promise<{ ok: boolean; arrayBuffer: () => Promise<ArrayBuffer> }>,
) {
    const scriptMatch = html.match(/<script nonce="[^"]+">([\s\S]*?)<\/script>/);
    if (!scriptMatch) {
        throw new Error('Missing nonce-gated inline script in HTML');
    }

    const { document, messagesEl, openBtnEl } = createFakeDom(html);
    let blobCounter = 0;
    const windowObj: Record<string, unknown> = {
        location: {
            search: locationOpts.search,
            hash: locationOpts.hash,
        },
        crypto: crypto.webcrypto,
    };

    const context = vm.createContext({
        window: windowObj,
        document,
        URLSearchParams,
        URL: class MockURL extends URL {
            static createObjectURL(_blob: Blob): string {
                blobCounter += 1;
                return `blob:https://enclave-app.com/mock-${blobCounter}`;
            }
        },
        Blob,
        TextDecoder,
        Uint8Array,
        atob: (b64: string) => Buffer.from(b64, 'base64').toString('binary'),
        decodeURIComponent,
        encodeURIComponent,
        fetch: fetchFn,
        console,
    });

    vm.runInContext(scriptMatch[1], context);
    // Allow async run() microtasks to settle
    for (let i = 0; i < 20; i += 1) {
        await new Promise((resolve) => setTimeout(resolve, 5));
    }

    return { windowObj, messagesEl, openBtnEl };
}

describe('sharePage (ENC-345 XSS & share HTTP hardening)', () => {
    it('rejects invalid or traversal shareIds with 400 plain text', async () => {
        const res = await handleShareHttpRequest(
            { path: '/share/not-a-uuid', query: {} },
            { getById: async () => null },
            () => BUCKET_NAME,
        );

        expect(res.status).to.equal(400);
        expect(res.headers['Content-Type']).to.equal('text/plain; charset=utf-8');
        expect(res.body).to.equal('Invalid share ID');
    });

    it('returns 404 with CSP and Referrer-Policy for missing or expired shares', async () => {
        const res = await handleShareHttpRequest(
            { path: `/share/${VALID_SHARE_ID}`, query: {} },
            {
                getById: async () => ({
                    id: VALID_SHARE_ID,
                    expiresAt: 1000,
                    encryptedPayload: 'AAAA',
                    iv: 'AAAAAAAAAAAAAAAA',
                }),
            },
            () => BUCKET_NAME,
            { generateNonce: () => 'test-nonce-123', nowMs: 2000 },
        );

        expect(res.status).to.equal(404);
        expect(res.headers['Content-Security-Policy']).to.include("default-src 'none'");
        expect(res.headers['Referrer-Policy']).to.equal('no-referrer');
        expect(res.headers['X-Content-Type-Options']).to.equal('nosniff');
        expect(res.headers['X-Frame-Options']).to.equal('DENY');
    });

    it('returns 404 for pending unfinalized share docs (ENC-348)', async () => {
        const res = await handleShareHttpRequest(
            { path: `/share/${VALID_SHARE_ID}`, query: {} },
            {
                getById: async () => ({
                    id: VALID_SHARE_ID,
                    status: 'pending',
                    expiresAt: Date.now() + 60_000,
                    encryptedPayload: '',
                    iv: '',
                }),
            },
            () => BUCKET_NAME,
            { generateNonce: () => 'nonce-pending' },
        );

        expect(res.status).to.equal(404);
        expect(res.body).to.include('Shared chat not found');
    });

    it('emits strict CSP, no CDN scripts, and escapes script breakout sequences in JSON bootstrap', () => {
        const html = renderSharePageHtml(
            {
                shareId: VALID_SHARE_ID,
                encryptedPayload: '</script><script>window.__xss=1</script>',
                iv: '";alert(1);//',
                storageBucket: BUCKET_NAME,
                deepLinkScheme: 'enclave',
            },
            'nonce-abc',
        );

        expect(html).to.not.include('cdn.jsdelivr.net');
        expect(html).to.not.include('innerHTML');
        expect(html).to.not.include('</script><script>window.__xss=1');
        expect(html).to.include('\\u003c/script\\u003e\\u003cscript\\u003ewindow.__xss=1');
    });

    it('adversarial: stored XSS in markdown, links, filenames, and role renders inert with zero execution', async () => {
        const key = crypto.randomBytes(32);
        const keyUrlSafe = Buffer.from(key).toString('base64url');
        const maliciousChat = {
            id: VALID_SHARE_ID,
            messages: [
                {
                    role: 'user" onclick="window.__xss=99',
                    content: [
                        '<script>window.__xss=1</script>',
                        '<img src=x onerror="window.__xss=2">',
                        '<svg onload="window.__xss=3">',
                        '[evil1](javascript:alert(1))',
                        '[evil2](JaVaScRiPt:alert(1))',
                        '[evil3](data:text/html,<script>alert(1)</script>)',
                        '[safe](https://example.com/docs)',
                    ].join('\n\n'),
                    fileAttachments: [
                        { name: '<img src=x onerror="window.__xss=4">' },
                    ],
                },
            ],
            media: [],
        };

        const encrypted = await encryptAesGcmBase64(
            Buffer.from(JSON.stringify(maliciousChat), 'utf8'),
            key,
        );

        const res = await handleShareHttpRequest(
            { path: `/share/${VALID_SHARE_ID}`, query: {} },
            {
                getById: async () => ({
                    id: VALID_SHARE_ID,
                    expiresAt: Date.now() + 60_000,
                    encryptedPayload: encrypted.cipherBase64,
                    iv: encrypted.ivBase64,
                }),
            },
            () => BUCKET_NAME,
            { generateNonce: () => 'nonce-xyz' },
        );

        expect(res.status).to.equal(200);
        expect(res.headers['Content-Security-Policy']).to.include("script-src 'nonce-nonce-xyz'");
        expect(res.headers['Content-Security-Policy']).to.include("default-src 'none'");

        const { windowObj, messagesEl } = await executeServedScript(
            res.body,
            { search: '', hash: `#key=${keyUrlSafe}` },
            async () => ({ ok: false, arrayBuffer: async () => new ArrayBuffer(0) }),
        );

        expect(windowObj.__xss).to.equal(undefined);

        const tags: string[] = [];
        const hrefs: string[] = [];
        walkElements(messagesEl, (el) => {
            tags.push(el.tagName);
            expect(Object.keys(el.attributes).some((a) => a.startsWith('on'))).to.equal(false);
            if (el.tagName === 'A') {
                hrefs.push(el.href);
                expect(el.rel).to.equal('noopener noreferrer');
            }
        });

        expect(tags).to.not.include('SCRIPT');
        expect(tags).to.not.include('IMG');
        expect(tags).to.not.include('SVG');
        expect(hrefs).to.deep.equal(['https://example.com/docs']);
        expect(messagesEl.textContent).to.include('<script>window.__xss=1</script>');
        expect(messagesEl.textContent).to.include('[evil1](javascript:alert(1))');
        expect(messagesEl.textContent).to.include('<img src=x onerror="window.__xss=4">');
    });

    it('end-to-end: owner upload -> share HTTP response -> client decryption of text and media', async () => {
        const repository = new InMemorySharedChatRepository();
        const key = crypto.randomBytes(32);
        const keyUrlSafe = Buffer.from(key).toString('base64url');
        const mediaId = 'media-image-1.bin';
        const mediaPath = `shared_chat_media/${VALID_SHARE_ID}/${mediaId}`;
        const rawImageBytes = Buffer.from('PNG_PLAINTEXT_BYTES');
        const encryptedMedia = await encryptAesGcmBase64(rawImageBytes, key);
        const combinedMediaBytes = new Uint8Array(
            encryptedMedia.ivBytes.length + encryptedMedia.cipherBytes.length,
        );
        combinedMediaBytes.set(encryptedMedia.ivBytes, 0);
        combinedMediaBytes.set(encryptedMedia.cipherBytes, encryptedMedia.ivBytes.length);

        const chatJson = JSON.stringify({
            id: VALID_SHARE_ID,
            messages: [
                {
                    role: 'user',
                    content: 'Check **bold** and `inline`',
                    attachedImageMediaIds: ['img-1'],
                    fileAttachments: [{ name: 'notes.txt', content: 'abc' }],
                },
            ],
            media: [{ id: 'img-1', storagePath: mediaPath }],
        });
        const encryptedChat = await encryptAesGcmBase64(Buffer.from(chatJson, 'utf8'), key);

        await handleInitSharedChatUpload('owner-uid', repository, {
            generateShareId: () => VALID_SHARE_ID,
            nowMs: 1_700_000_000_000,
        });
        await handleUploadSharedChat(
            {
                shareId: VALID_SHARE_ID,
                encryptedPayload: encryptedChat.cipherBase64,
                iv: encryptedChat.ivBase64,
                mediaPaths: [mediaPath],
            },
            'owner-uid',
            repository,
            { nowMs: 1_700_000_001_000 },
        );

        const storedDoc = repository.getById(VALID_SHARE_ID)!;
        const res = await handleShareHttpRequest(
            { path: `/share/${VALID_SHARE_ID}`, query: {} },
            { getById: async () => storedDoc as unknown as Record<string, unknown> },
            () => BUCKET_NAME,
            { nowMs: 1_700_000_010_000 },
        );

        expect(res.status).to.equal(200);
        const fetchedUrls: string[] = [];
        const { messagesEl, openBtnEl } = await executeServedScript(
            res.body,
            { search: '', hash: `#key=${keyUrlSafe}` },
            async (url) => {
                fetchedUrls.push(url);
                return {
                    ok: true,
                    arrayBuffer: async () => combinedMediaBytes.buffer,
                };
            },
        );

        expect(fetchedUrls).to.deep.equal([
            `https://firebasestorage.googleapis.com/v0/b/${BUCKET_NAME}/o/${encodeURIComponent(mediaPath)}?alt=media`,
        ]);
        for (const url of fetchedUrls) {
            expect(url).to.not.include(keyUrlSafe);
        }
        expect(openBtnEl.href).to.equal(
            `enclave://shared/${VALID_SHARE_ID}#key=${encodeURIComponent(keyUrlSafe)}`,
        );
        expect(openBtnEl.href).to.not.include('?key=');
        expect(messagesEl.textContent).to.include('notes.txt');
        expect(messagesEl.textContent).to.include('Check bold and inline');
        const imgElements: FakeElement[] = [];
        walkElements(messagesEl, (el) => {
            if (el.tagName === 'IMG') imgElements.push(el);
        });
        expect(imgElements).to.have.length(1);
        expect(imgElements[0].src).to.match(/^blob:/);
    });

    it('renders Gospel design tokens in both color schemes with no retired palette (ENC-1174)', () => {
        const html = renderSharePageHtml(
            {
                shareId: VALID_SHARE_ID,
                encryptedPayload: 'AAAA',
                iv: 'AAAAAAAAAAAAAAAA',
                storageBucket: BUCKET_NAME,
                deepLinkScheme: 'enclave',
            },
            'nonce-1174',
        );

        expect(html).to.include('@media (prefers-color-scheme: dark)');
        expect(html).to.include('--accent-base: #5457E8');
        expect(html).to.include('--accent-base: #7A7CFF');
        expect(html).to.include('border-radius: 999px');
        expect(html).to.not.include('#F4A361');
        expect(html).to.not.include('text-transform: uppercase; border');
        expect(html).to.include('Open in Enclave');
    });

    it('renders tables, task lists, nested lists, and labeled code blocks (ENC-1174)', async () => {
        const key = crypto.randomBytes(32);
        const keyUrlSafe = Buffer.from(key).toString('base64url');
        const chat = {
            id: VALID_SHARE_ID,
            messages: [
                {
                    role: 'assistant',
                    content: [
                        '| Name | Value |',
                        '| --- | --- |',
                        '| Alpha | 1 |',
                        '',
                        '- [x] Finished step',
                        '- [ ] Pending step',
                        '',
                        '- Outer',
                        '  - Inner',
                        '',
                        '```ts',
                        'const x = 1;',
                        '```',
                    ].join('\n'),
                },
            ],
            media: [],
        };
        const encrypted = await encryptAesGcmBase64(
            Buffer.from(JSON.stringify(chat), 'utf8'),
            key,
        );

        const res = await handleShareHttpRequest(
            { path: `/share/${VALID_SHARE_ID}`, query: {} },
            {
                getById: async () => ({
                    id: VALID_SHARE_ID,
                    expiresAt: Date.now() + 60_000,
                    encryptedPayload: encrypted.cipherBase64,
                    iv: encrypted.ivBase64,
                }),
            },
            () => BUCKET_NAME,
            { generateNonce: () => 'nonce-md' },
        );

        expect(res.status).to.equal(200);
        const { messagesEl } = await executeServedScript(
            res.body,
            { search: '', hash: `#key=${keyUrlSafe}` },
            async () => ({ ok: false, arrayBuffer: async () => new ArrayBuffer(0) }),
        );

        const tags: string[] = [];
        const inputs: FakeElement[] = [];
        const codeHeads: FakeElement[] = [];
        walkElements(messagesEl, (el) => {
            tags.push(el.tagName);
            if (el.tagName === 'INPUT') inputs.push(el);
            if (el.className === 'code-head') codeHeads.push(el);
        });

        expect(tags).to.include('TABLE');
        expect(tags).to.include('TH');
        expect(tags).to.include('TD');
        expect(messagesEl.textContent).to.include('Alpha');
        expect(inputs).to.have.length(2);
        expect(inputs[0].attributes.type).to.equal('checkbox');
        expect(inputs[0].attributes.checked).to.equal('');
        expect(inputs[1].attributes.checked).to.equal(undefined);
        expect(codeHeads).to.have.length(1);
        expect(codeHeads[0].textContent).to.equal('ts');
        expect(messagesEl.textContent).to.include('Inner');
        expect(messagesEl.textContent).to.include('Enclave');
    });

    it('renderer edge cases: lone pipe line, odd fence info, marker switch, escaped pipes (ENC-1174)', async () => {
        const key = crypto.randomBytes(32);
        const keyUrlSafe = Buffer.from(key).toString('base64url');
        const chat = {
            id: VALID_SHARE_ID,
            messages: [
                {
                    role: 'assistant',
                    content: [
                        '| just a pipe line, not a table',
                        '',
                        '```{python}',
                        'x = 1',
                        '```',
                        '',
                        '- bullet',
                        '1. numbered',
                        '',
                        '| A | B |',
                        '| --- | --- |',
                        '| x\\|y | `a|b` |',
                    ].join('\n'),
                },
            ],
            media: [],
        };
        const encrypted = await encryptAesGcmBase64(
            Buffer.from(JSON.stringify(chat), 'utf8'),
            key,
        );

        const res = await handleShareHttpRequest(
            { path: `/share/${VALID_SHARE_ID}`, query: {} },
            {
                getById: async () => ({
                    id: VALID_SHARE_ID,
                    expiresAt: Date.now() + 60_000,
                    encryptedPayload: encrypted.cipherBase64,
                    iv: encrypted.ivBase64,
                }),
            },
            () => BUCKET_NAME,
            { generateNonce: () => 'nonce-edge' },
        );

        expect(res.status).to.equal(200);
        // Completing at all proves the paragraph fallthrough cannot hang.
        const { messagesEl } = await executeServedScript(
            res.body,
            { search: '', hash: `#key=${keyUrlSafe}` },
            async () => ({ ok: false, arrayBuffer: async () => new ArrayBuffer(0) }),
        );

        const tags: string[] = [];
        const cells: FakeElement[] = [];
        walkElements(messagesEl, (el) => {
            tags.push(el.tagName);
            if (el.tagName === 'TD') cells.push(el);
        });

        expect(messagesEl.textContent).to.include('| just a pipe line, not a table');
        expect(tags).to.include('PRE');
        expect(tags).to.include('UL');
        expect(tags).to.include('OL');
        expect(cells).to.have.length(2);
        expect(cells[0].textContent).to.equal('x|y');
        expect(cells[1].textContent).to.equal('a|b');
    });

    it('adversarial (ENC-347): rejects ?key= in query string client-side and issues no server redirect or echo', async () => {
        const key = crypto.randomBytes(32);
        const keyUrlSafe = Buffer.from(key).toString('base64url');
        const encryptedChat = await encryptAesGcmBase64(
            Buffer.from(JSON.stringify({ id: VALID_SHARE_ID, messages: [{ role: 'user', content: 'secret' }] }), 'utf8'),
            key,
        );

        const res = await handleShareHttpRequest(
            { path: `/share/${VALID_SHARE_ID}`, query: { key: keyUrlSafe } },
            {
                getById: async () => ({
                    id: VALID_SHARE_ID,
                    expiresAt: Date.now() + 60_000,
                    encryptedPayload: encryptedChat.cipherBase64,
                    iv: encryptedChat.ivBase64,
                }),
            },
            () => BUCKET_NAME,
            { generateNonce: () => 'nonce-347' },
        );

        expect(res.status).to.equal(200);
        expect(res.headers.Location).to.equal(undefined);
        expect(res.headers.location).to.equal(undefined);
        expect(res.headers['Referrer-Policy']).to.equal('no-referrer');
        expect(res.body).to.not.include(keyUrlSafe);

        const fetchedUrls: string[] = [];
        const { messagesEl, openBtnEl } = await executeServedScript(
            res.body,
            { search: `?key=${keyUrlSafe}`, hash: '' },
            async (url) => {
                fetchedUrls.push(url);
                return { ok: false, arrayBuffer: async () => new ArrayBuffer(0) };
            },
        );

        expect(fetchedUrls).to.have.length(0);
        expect(openBtnEl.href).to.equal('');
        expect(messagesEl.textContent).to.include('Decryption key missing');
        expect(messagesEl.textContent).to.not.include('secret');
    });
});
