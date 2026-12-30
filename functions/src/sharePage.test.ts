import { expect } from 'chai';
import 'mocha';
import * as vm from 'vm';
import { runShareHttpRequest, ShareFunctionDeps } from './shareFunction';
import { renderSharePageHtml } from './sharePage';

const VALID_SHARE_ID = '550e8400-e29b-41d4-a716-446655440000';

function depsFor(doc: Record<string, unknown> | null): ShareFunctionDeps {
    return {
        lookup: { getById: async () => doc },
        // Snapshot deps present (never reached for non-v2 docs).
        dekStore: {} as never,
        kms: {} as never,
        storage: {} as never,
    };
}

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
    const windowObj: Record<string, unknown> = {
        location: {
            search: locationOpts.search,
            hash: locationOpts.hash,
        },
    };

    const context = vm.createContext({
        window: windowObj,
        document,
        URLSearchParams,
        URL,
        Blob,
        TextDecoder,
        Uint8Array,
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

function renderWith(chat: unknown, mediaUrls: Record<string, string> = {}, nonce = 'nonce-test'): string {
    return renderSharePageHtml(
        {
            shareId: VALID_SHARE_ID,
            deepLinkScheme: 'enclave',
            sharedChat: chat,
            mediaUrls,
        },
        nonce,
    );
}

const noFetch = async () => ({ ok: false, arrayBuffer: async () => new ArrayBuffer(0) });

describe('sharePage (ENC-1380: server-loaded payload, no browser key path)', () => {
    // 400 invalid-id coverage lives in shareFunction.test.ts (no lookup).
    it('returns 404 with CSP and Referrer-Policy for missing or expired shares', async () => {
        const res = await runShareHttpRequest(
            { method: 'GET', path: `/share/${VALID_SHARE_ID}`, query: {} },
            depsFor({
                id: VALID_SHARE_ID,
                expiresAt: 1000,
            }),
        );

        expect(res.status).to.equal(404);
        expect(res.headers['Content-Security-Policy']).to.include("default-src 'none'");
        expect(res.headers['Content-Security-Policy']).to.include("script-src 'nonce-");
        expect(res.headers['Referrer-Policy']).to.equal('no-referrer');
        expect(res.headers['X-Content-Type-Options']).to.equal('nosniff');
        expect(res.headers['X-Frame-Options']).to.equal('DENY');
        expect(res.body).to.include('Shared chat not found');
    });

    it('returns 404 for pending, revoked, and legacy (no payloadEnvelope) docs', async () => {
        const docs: Array<Record<string, unknown>> = [
            { id: VALID_SHARE_ID, status: 'pending', expiresAt: Date.now() + 60_000 },
            { id: VALID_SHARE_ID, status: 'ready', revoked: true, expiresAt: Date.now() + 60_000 },
            { id: VALID_SHARE_ID, status: 'ready', expiresAt: Date.now() + 60_000 },
        ];
        for (const doc of docs) {
            const res = await runShareHttpRequest(
                { method: 'GET', path: `/share/${VALID_SHARE_ID}`, query: {} },
                depsFor(doc),
            );
            expect(res.status).to.equal(404);
            expect(res.body).to.include('Shared chat not found');
            expect(res.body).to.not.include('share-bootstrap');
        }
    });

    it('emits strict CSP, server-encryption privacy note, and escapes script breakout sequences', () => {
        const html = renderWith(
            {
                id: VALID_SHARE_ID,
                messages: [
                    { role: 'user', content: '</script><script>window.__xss=1</script>' },
                ],
                media: [],
            },
            {},
            'nonce-abc',
        );

        expect(html).to.not.include('cdn.jsdelivr.net');
        expect(html).to.not.include('innerHTML');
        expect(html).to.not.include('</script><script>window.__xss=1');
        expect(html).to.include('\\u003c/script\\u003e\\u003cscript\\u003ewindow.__xss=1');
        expect(html).to.include(
            'Shared chats are encrypted on the server and expire 7 days after creation; revoke the link any time from the app.',
        );
        expect(html).to.not.include('End-to-end encrypted');
        expect(html).to.not.include('crypto.subtle');
        expect(html).to.not.include('location.hash');
        expect(html).to.not.include('Decryption');
        expect(html).to.not.include('#key=');
        expect(html).to.include(`href="enclave://shared/${VALID_SHARE_ID}"`);
    });

    it('adversarial: stored XSS in markdown, links, filenames, and role renders inert with zero execution', async () => {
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

        const html = renderWith(maliciousChat, {}, 'nonce-xyz');
        const { windowObj, messagesEl } = await executeServedScript(
            html,
            { search: '', hash: '' },
            noFetch,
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

    it('v2 page renders text and same-origin media without any key or fetch', async () => {
        const mediaId = '6ba7b810-9dad-41d1-80b4-00c04fd430c8';
        const chat = {
            id: VALID_SHARE_ID,
            messages: [
                {
                    role: 'user',
                    content: 'Check **bold** and `inline`',
                    attachedImageMediaIds: ['img-1'],
                    fileAttachments: [{ name: 'notes.txt', content: 'abc' }],
                },
            ],
            media: [{ id: 'img-1' }],
        };
        const html = renderWith(chat, {
            'img-1': `/share/${VALID_SHARE_ID}/media/${mediaId}`,
        });

        const fetchedUrls: string[] = [];
        const { messagesEl, openBtnEl } = await executeServedScript(
            html,
            { search: '', hash: '' },
            async (url) => {
                fetchedUrls.push(url);
                return { ok: false, arrayBuffer: async () => new ArrayBuffer(0) };
            },
        );

        expect(fetchedUrls).to.have.length(0);
        // The script never rewrites the open-in-app button; the server-set
        // href (shareId only) stands.
        expect(openBtnEl.href).to.equal('');
        expect(html).to.include(`href="enclave://shared/${VALID_SHARE_ID}"`);
        expect(html).to.not.include('#key=');
        expect(messagesEl.textContent).to.include('notes.txt');
        expect(messagesEl.textContent).to.include('Check bold and inline');
        const imgElements: FakeElement[] = [];
        walkElements(messagesEl, (el) => {
            if (el.tagName === 'IMG') imgElements.push(el);
        });
        expect(imgElements).to.have.length(1);
        expect(imgElements[0].src).to.equal(`/share/${VALID_SHARE_ID}/media/${mediaId}`);
    });

    it('renders Gospel design tokens in both color schemes with no retired palette (ENC-1174)', () => {
        const html = renderWith({ id: VALID_SHARE_ID, messages: [], media: [] }, {}, 'nonce-1174');

        expect(html).to.include('@media (prefers-color-scheme: dark)');
        expect(html).to.include('--accent-base: #5457E8');
        expect(html).to.include('--accent-base: #7A7CFF');
        expect(html).to.include('border-radius: 999px');
        expect(html).to.not.include('#F4A361');
        expect(html).to.not.include('text-transform: uppercase; border');
        expect(html).to.include('Open in Enclave');
    });

    it('renders tables, task lists, nested lists, and labeled code blocks (ENC-1174)', async () => {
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

        const html = renderWith(chat, {}, 'nonce-md');
        const { messagesEl } = await executeServedScript(html, { search: '', hash: '' }, noFetch);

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

        const html = renderWith(chat, {}, 'nonce-edge');
        const { messagesEl } = await executeServedScript(html, { search: '', hash: '' }, noFetch);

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

    it('ignores ?key= and #key= in the URL: the payload renders from the bootstrap alone (ENC-1380)', async () => {
        const chat = {
            id: VALID_SHARE_ID,
            messages: [{ role: 'user', content: 'secret snapshot text' }],
            media: [],
        };
        const html = renderWith(chat, {}, 'nonce-key');

        expect(html).to.not.include('leaked-key-value');

        const fetchedUrls: string[] = [];
        const { messagesEl, openBtnEl } = await executeServedScript(
            html,
            { search: '?key=leaked-key-value', hash: '#key=leaked-key-value' },
            async (url) => {
                fetchedUrls.push(url);
                return { ok: false, arrayBuffer: async () => new ArrayBuffer(0) };
            },
        );

        expect(fetchedUrls).to.have.length(0);
        expect(openBtnEl.href).to.equal('');
        expect(messagesEl.textContent).to.include('secret snapshot text');
        expect(messagesEl.textContent).to.not.include('Decryption key missing');
        expect(messagesEl.textContent).to.not.include('leaked-key-value');
    });
});
