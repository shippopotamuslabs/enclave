import * as crypto from 'crypto';
import { APP_DOMAIN, isValidShareId } from './sharedChatUpload';

export const DEEP_LINK_SCHEME = 'enclave';

export interface ShareBootstrapData {
    shareId: string;
    encryptedPayload: string;
    iv: string;
    storageBucket: string;
    deepLinkScheme: string;
    // ENC-1378 v2 snapshots: server-decrypted payload + same-origin media URLs.
    sharedChat?: unknown;
    mediaUrls?: Record<string, string>;
}

export interface ShareHttpResponse {
    status: number;
    headers: Record<string, string>;
    body: string;
    // ENC-1378 media route: raw bytes; `body` stays empty for byte responses.
    bodyBytes?: Buffer;
}

export interface ShareDocumentLookup {
    getById(shareId: string): Promise<Record<string, unknown> | null>;
}

export function serializeJsonForHtml(value: unknown): string {
    return JSON.stringify(value)
        .replace(/</g, '\\u003c')
        .replace(/>/g, '\\u003e')
        .replace(/&/g, '\\u0026')
        .replace(/\u2028/g, '\\u2028')
        .replace(/\u2029/g, '\\u2029');
}

export function escapeHtmlAttr(value: string): string {
    return value
        .replace(/&/g, '&amp;')
        .replace(/"/g, '&quot;')
        .replace(/'/g, '&#39;')
        .replace(/</g, '&lt;')
        .replace(/>/g, '&gt;');
}

export function buildShareSecurityHeaders(nonce: string): Record<string, string> {
    return {
        'Content-Type': 'text/html; charset=utf-8',
        'Content-Security-Policy': [
            "default-src 'none'",
            `script-src 'nonce-${nonce}'`,
            `style-src 'nonce-${nonce}'`,
            "img-src blob: 'self'",
            'connect-src https://firebasestorage.googleapis.com',
            "base-uri 'none'",
            "form-action 'none'",
            "frame-ancestors 'none'",
            "object-src 'none'",
        ].join('; '),
        'Referrer-Policy': 'no-referrer',
        'X-Content-Type-Options': 'nosniff',
        'X-Frame-Options': 'DENY',
        'Cache-Control': 'no-store',
    };
}

export interface ShareHttpRequest {
    query?: Record<string, unknown>;
    path?: string;
    url?: string;
}

export function extractShareIdFromRequest(req: ShareHttpRequest): string | null {
    const queryId = req.query?.id;
    if (typeof queryId === 'string' && queryId.trim().length > 0) return queryId.trim();
    const parts = (typeof req.path === 'string' ? req.path : '').split('/').filter(Boolean);
    const shareIdx = parts.indexOf('share');
    if (shareIdx >= 0 && parts[shareIdx + 1]) return parts[shareIdx + 1].split('?')[0];
    const last = parts[parts.length - 1];
    return last && last !== 'share' ? last.split('?')[0] : null;
}

// Design roles come from the Gospels semantic color table
// (contracts/gospel/design/colors.md). Values are named per mode in that
// table; do not derive one mode from the other.
const SHARE_PAGE_CSS = `
:root {
    color-scheme: light;
    --bg-base: #F4F4F8;
    --bg-subtle: #ECECF1;
    --surface-1: #FFFFFF;
    --surface-2: #EFEFF4;
    --border-default: #C6C7D1;
    --border-subtle: #E2E2EA;
    --text-primary: #1B1C22;
    --text-secondary: #494B5C;
    --text-tertiary: #63667A;
    --accent-base: #5457E8;
    --accent-hover: #4849D6;
    --accent-active: #3739B8;
    --accent-border-subtle: #7A7CFF;
    --accent-deep: #2F31A0;
    --accent-muted-bg: rgba(84, 87, 232, 0.12);
    --on-accent: #FFFFFF;
    --on-accent-active: #FFFFFF;
    --code-text: #2F31A0;
    --danger: #C02E3A;
    --card-shadow: 0 1px 2px rgba(27, 28, 34, 0.05), 0 8px 24px rgba(27, 28, 34, 0.07);
}
@media (prefers-color-scheme: dark) {
    :root {
        color-scheme: dark;
        --bg-base: #0D0E11;
        --bg-subtle: #111216;
        --surface-1: #181A20;
        --surface-2: #1F222A;
        --border-default: #2A2E39;
        --border-subtle: #20222E;
        --text-primary: #EDEEF0;
        --text-secondary: #A1A5B0;
        --text-tertiary: #858994;
        --accent-base: #7A7CFF;
        --accent-hover: #8D8FFF;
        --accent-active: #5F62B9;
        --accent-border-subtle: #4B4EBF;
        --accent-deep: #3B3BAA;
        --accent-muted-bg: rgba(122, 124, 255, 0.15);
        --on-accent: #0D0E11;
        --on-accent-active: #FFFFFF;
        --code-text: #C5C7DD;
        --danger: #E07A7A;
        --card-shadow: none;
    }
}
* { box-sizing: border-box; }
body {
    background-color: var(--bg-base);
    color: var(--text-primary);
    font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, Helvetica, Arial, sans-serif;
    margin: 0;
    padding: 0 20px 64px;
    -webkit-font-smoothing: antialiased;
}
.page { max-width: 720px; margin: 0 auto; }
.site-header {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 16px;
    padding: 24px 0 16px;
    border-bottom: 1px solid var(--border-subtle);
}
.brand { display: flex; align-items: center; gap: 12px; }
.brand-mark {
    width: 36px; height: 36px;
    border-radius: 10px;
    background-color: var(--accent-base);
    color: var(--on-accent);
    font-size: 1.15rem; font-weight: 600;
    display: flex; align-items: center; justify-content: center;
    flex: none;
}
.wordmark { font-size: 1.3rem; font-weight: 600; letter-spacing: -0.01em; }
.page-label {
    font-size: 0.8rem; font-weight: 600;
    letter-spacing: 0.06em;
    color: var(--text-tertiary);
    white-space: nowrap;
}
.privacy-note { color: var(--text-secondary); font-size: 0.95rem; line-height: 1.6; margin: 20px 0 8px; }
main { padding-top: 24px; }
.status { color: var(--text-tertiary); text-align: center; padding: 48px 0; }
.message { margin-bottom: 40px; }
.role-label {
    font-size: 0.78rem; font-weight: 600;
    letter-spacing: 0.06em;
    color: var(--text-tertiary);
    margin-bottom: 8px;
}
.user-message { width: 88%; margin-left: auto; }
.user-message .role-label { text-align: right; }
.user-message .content {
    background-color: var(--surface-1);
    border: 1px solid var(--border-default);
    border-radius: 18px;
    padding: 20px 24px;
    box-shadow: var(--card-shadow);
}
.assistant-message .content { padding: 0 4px; }
.content { line-height: 1.7; font-size: 1.05rem; font-weight: 400; overflow-wrap: break-word; }
.content p { margin: 0 0 16px; }
.content p:last-child { margin-bottom: 0; }
.content h1, .content h2, .content h3, .content h4, .content h5, .content h6 { line-height: 1.3; font-weight: 600; margin: 28px 0 12px; }
.content h1 { font-size: 1.55rem; }
.content h2 { font-size: 1.35rem; }
.content h3 { font-size: 1.18rem; }
.content h4, .content h5, .content h6 { font-size: 1.05rem; }
.content ul, .content ol { margin: 0 0 16px; padding-left: 24px; }
.content li { margin-bottom: 6px; }
.content li > ul, .content li > ol { margin: 6px 0 0; }
.content li.task { list-style: none; margin-left: -24px; }
.content li.task input { margin-right: 8px; accent-color: var(--accent-base); }
.content strong { font-weight: 600; }
.content a { color: var(--accent-base); text-underline-offset: 3px; }
.content a:hover { color: var(--accent-hover); }
.content hr { border: none; border-top: 1px solid var(--border-default); margin: 28px 0; }
.content blockquote {
    border-left: 3px solid var(--accent-border-subtle);
    padding-left: 16px;
    margin: 0 0 16px;
    color: var(--text-secondary);
}
.content code {
    font-family: ui-monospace, "SFMono-Regular", Consolas, "Liberation Mono", Menlo, monospace;
    font-size: 0.88em;
    color: var(--code-text);
    background-color: var(--surface-2);
    padding: 2px 6px;
    border-radius: 6px;
}
.code-block { margin: 0 0 16px; }
.code-head {
    font-family: ui-monospace, "SFMono-Regular", Consolas, Menlo, monospace;
    font-size: 0.75rem;
    letter-spacing: 0.04em;
    color: var(--text-tertiary);
    background-color: var(--surface-2);
    border: 1px solid var(--border-subtle);
    border-bottom: none;
    border-radius: 12px 12px 0 0;
    padding: 8px 16px;
}
.content pre {
    background-color: var(--bg-subtle);
    border: 1px solid var(--border-subtle);
    border-radius: 12px;
    padding: 16px;
    overflow-x: auto;
    margin: 0;
}
.code-block pre { border-radius: 0 0 12px 12px; }
.content > pre { margin-bottom: 16px; }
.content pre code { color: var(--text-primary); background-color: transparent; padding: 0; font-size: 0.88rem; line-height: 1.6; }
.table-wrap { overflow-x: auto; margin: 0 0 16px; }
.content table { border-collapse: collapse; width: 100%; font-size: 0.95rem; }
.content th, .content td { border: 1px solid var(--border-subtle); padding: 8px 12px; text-align: left; vertical-align: top; }
.content th { background-color: var(--surface-2); font-weight: 600; }
.shared-image { width: 100%; border-radius: 12px; margin-bottom: 16px; border: 1px solid var(--border-subtle); display: block; }
.file-attachments { display: flex; flex-wrap: wrap; gap: 8px; margin-bottom: 16px; }
.file-pill {
    background-color: var(--surface-2);
    color: var(--text-secondary);
    padding: 6px 14px;
    border-radius: 999px;
    font-size: 0.88rem;
    border: 1px solid var(--border-subtle);
}
.error-box {
    background-color: var(--surface-1);
    border: 1px solid var(--border-default);
    border-radius: 16px;
    box-shadow: var(--card-shadow);
    padding: 32px;
    text-align: left;
    margin-top: 24px;
}
.error-title { color: var(--danger); font-weight: 600; font-size: 1.15rem; margin: 0 0 8px; }
.error-box p { color: var(--text-secondary); line-height: 1.6; margin: 0; }
.site-footer { margin-top: 56px; padding-top: 32px; border-top: 1px solid var(--border-subtle); text-align: center; }
.button {
    display: inline-flex;
    align-items: center;
    justify-content: center;
    min-height: 48px;
    min-width: 220px;
    padding: 12px 32px;
    background-color: var(--accent-base);
    color: var(--on-accent);
    text-align: center;
    text-decoration: none;
    border-radius: 999px;
    font-weight: 600;
    font-size: 1rem;
    transition: background-color 0.15s ease;
}
.button:hover { background-color: var(--accent-hover); }
.button:active { background-color: var(--accent-active); color: var(--on-accent-active); }
.button:focus-visible, .content a:focus-visible { outline: 3px solid var(--accent-base); outline-offset: 2px; }
.footer-note { color: var(--text-tertiary); font-size: 0.88rem; margin: 20px 0 0; }
.notfound { padding-top: 64px; }
@media (max-width: 600px) {
    body { padding: 0 16px 48px; }
    .user-message { width: 94%; }
    .user-message .content { padding: 16px 20px; }
    .button { width: 100%; }
}
@media (prefers-reduced-motion: reduce) {
    .button { transition: none; }
}
`;

function renderPageShell(title: string, nonce: string, bodyHtml: string): string {
    return `<!DOCTYPE html>
<html lang="en">
<head>
    <meta charset="utf-8">
    <meta name="viewport" content="width=device-width, initial-scale=1">
    <meta name="color-scheme" content="light dark">
    <title>${escapeHtmlAttr(title)}</title>
    <style nonce="${escapeHtmlAttr(nonce)}">${SHARE_PAGE_CSS}</style>
</head>
<body>
    <div class="page">
        <header class="site-header">
            <div class="brand"><div class="brand-mark" aria-hidden="true">E</div><div class="wordmark">Enclave</div></div>
            <div class="page-label">Shared chat</div>
        </header>
${bodyHtml}
    </div>
</body>
</html>`;
}

export function renderShareNotFoundPage(nonce: string): string {
    return renderPageShell(
        'Shared chat not found - Enclave',
        nonce,
        `        <main class="notfound">
            <div class="error-box">
                <p class="error-title">Shared chat not found</p>
                <p>This link points to a shared chat that has expired or never existed. Shared chats expire 7 days after they are created. Ask the sender for a new link, or open the chat in the app.</p>
            </div>
        </main>
        <footer class="site-footer">
            <a class="button" href="https://${APP_DOMAIN}">Download Enclave</a>
        </footer>`,
    );
}

const CLIENT_SHARE_SCRIPT = `(() => {
    const bootstrapEl = document.getElementById('share-bootstrap');
    const messagesContainer = document.getElementById('messages');

    function showErrorBox(titleText, bodyText) {
        while (messagesContainer.firstChild) messagesContainer.removeChild(messagesContainer.firstChild);
        const box = document.createElement('div');
        box.className = 'error-box';
        const titleEl = document.createElement('p');
        titleEl.className = 'error-title';
        titleEl.textContent = titleText;
        const bodyEl = document.createElement('p');
        bodyEl.textContent = bodyText;
        box.appendChild(titleEl);
        box.appendChild(bodyEl);
        messagesContainer.appendChild(box);
    }

    function appendInlineNodes(parent, text) {
        const tokenRegex = /\\x60([^\\x60]+)\\x60|\\[([^\\]]+)\\]\\(([^)\\s]+)\\)|\\*\\*([^*]+)\\*\\*|__([^_]+)__|~~([^~]+)~~|\\*([^*]+)\\*|_([^_]+)_/g;
        let lastIndex = 0;
        let match;
        while ((match = tokenRegex.exec(text)) !== null) {
            if (match.index > lastIndex) parent.appendChild(document.createTextNode(text.slice(lastIndex, match.index)));
            if (match[1] !== undefined) {
                const code = document.createElement('code');
                code.textContent = match[1];
                parent.appendChild(code);
            } else if (match[2] !== undefined && match[3] !== undefined) {
                let safeHref = null;
                try {
                    const parsedUrl = new URL(match[3]);
                    if (parsedUrl.protocol === 'https:' || parsedUrl.protocol === 'http:') safeHref = parsedUrl.href;
                } catch (_err) { safeHref = null; }
                if (safeHref) {
                    const a = document.createElement('a');
                    a.href = safeHref;
                    a.target = '_blank';
                    a.rel = 'noopener noreferrer';
                    a.textContent = match[2];
                    parent.appendChild(a);
                } else {
                    parent.appendChild(document.createTextNode(match[0]));
                }
            } else if (match[4] !== undefined || match[5] !== undefined) {
                const strong = document.createElement('strong');
                strong.textContent = match[4] !== undefined ? match[4] : match[5];
                parent.appendChild(strong);
            } else if (match[6] !== undefined) {
                const del = document.createElement('del');
                del.textContent = match[6];
                parent.appendChild(del);
            } else if (match[7] !== undefined || match[8] !== undefined) {
                const em = document.createElement('em');
                em.textContent = match[7] !== undefined ? match[7] : match[8];
                parent.appendChild(em);
            }
            lastIndex = tokenRegex.lastIndex;
        }
        if (lastIndex < text.length) parent.appendChild(document.createTextNode(text.slice(lastIndex)));
    }

    function splitTableRow(line) {
        let text = line.trim();
        if (text.startsWith('|')) text = text.slice(1);
        if (text.endsWith('|') && !text.endsWith('\\\\|')) text = text.slice(0, -1);
        const cells = [];
        let current = '';
        let inCode = false;
        for (let c = 0; c < text.length; c += 1) {
            const ch = text[c];
            if (ch === '\\\\' && text[c + 1] === '|') { current += '|'; c += 1; continue; }
            if (ch === '\`') { inCode = !inCode; current += ch; continue; }
            if (ch === '|' && !inCode) { cells.push(current.trim()); current = ''; continue; }
            current += ch;
        }
        cells.push(current.trim());
        return cells;
    }

    function isTableSeparator(line) {
        if (!line || !line.includes('-')) return false;
        const cells = splitTableRow(line);
        return cells.length > 0 && cells.every((cell) => /^:?-+:?$/.test(cell));
    }

    function renderListInto(container, lines, start) {
        const itemRe = /^(\\s*)([-*+]|\\d+\\.)\\s+(.*)$/;
        const stack = [];
        let i = start;
        let match;
        while (i < lines.length && (match = itemRe.exec(lines[i])) !== null) {
            const indent = match[1].length;
            const ordered = /^\\d/.test(match[2]);
            let itemText = match[3];
            while (stack.length > 0 && stack[stack.length - 1].indent > indent) stack.pop();
            if (stack.length > 0 && stack[stack.length - 1].indent === indent && stack[stack.length - 1].ordered !== ordered) stack.pop();
            if (stack.length === 0 || stack[stack.length - 1].indent < indent) {
                const listEl = document.createElement(ordered ? 'ol' : 'ul');
                if (stack.length > 0 && stack[stack.length - 1].lastLi) {
                    stack[stack.length - 1].lastLi.appendChild(listEl);
                } else {
                    container.appendChild(listEl);
                }
                stack.push({ indent: indent, ordered: ordered, listEl: listEl, lastLi: null });
            }
            const top = stack[stack.length - 1];
            const li = document.createElement('li');
            const taskMatch = itemText.match(/^\\[([ xX])\\]\\s+(.*)$/);
            if (taskMatch) {
                li.className = 'task';
                const checkbox = document.createElement('input');
                checkbox.setAttribute('type', 'checkbox');
                checkbox.setAttribute('disabled', '');
                if (taskMatch[1].toLowerCase() === 'x') checkbox.setAttribute('checked', '');
                li.appendChild(checkbox);
                itemText = taskMatch[2];
            }
            appendInlineNodes(li, itemText);
            top.listEl.appendChild(li);
            top.lastLi = li;
            i += 1;
        }
        return i;
    }

    function blockStartsAt(lines, idx) {
        const line = lines[idx];
        if (/^\\s*\`\`\`/.test(line)) return 'fence';
        if (/^(#{1,6})\\s+/.test(line)) return 'heading';
        if (/^(\\s*[-*_]){3,}\\s*$/.test(line)) return 'hr';
        if (/^>\\s?/.test(line)) return 'quote';
        if (line.trim().startsWith('|') && idx + 1 < lines.length && isTableSeparator(lines[idx + 1])) return 'table';
        if (/^\\s*([-*+]|\\d+\\.)\\s+/.test(line)) return 'list';
        return null;
    }

    function renderTableInto(container, lines, start) {
        const headerCells = splitTableRow(lines[start]);
        let i = start + 2;
        const rows = [];
        while (i < lines.length && lines[i].trim().startsWith('|')) { rows.push(splitTableRow(lines[i])); i += 1; }
        const wrap = document.createElement('div');
        wrap.className = 'table-wrap';
        const table = document.createElement('table');
        const thead = document.createElement('thead');
        const headRow = document.createElement('tr');
        for (const cell of headerCells) {
            const th = document.createElement('th');
            appendInlineNodes(th, cell);
            headRow.appendChild(th);
        }
        thead.appendChild(headRow);
        table.appendChild(thead);
        const tbody = document.createElement('tbody');
        for (const row of rows) {
            const tr = document.createElement('tr');
            for (const cell of row) {
                const td = document.createElement('td');
                appendInlineNodes(td, cell);
                tr.appendChild(td);
            }
            tbody.appendChild(tr);
        }
        table.appendChild(tbody);
        wrap.appendChild(table);
        container.appendChild(wrap);
        return i;
    }

    function renderMarkdownInto(container, markdownText) {
        const lines = String(markdownText || '').replace(/\\r\\n?/g, '\\n').split('\\n');
        let i = 0;
        while (i < lines.length) {
            const line = lines[i];
            if (!line.trim()) { i += 1; continue; }
            const kind = blockStartsAt(lines, i);
            if (kind === 'fence') {
                const rawLang = (line.match(/^\\s*\`\`\`\\s*(.+?)\\s*$/) || [])[1] || '';
                const lang = /^[A-Za-z0-9#+.-]+$/.test(rawLang) ? rawLang : '';
                i += 1;
                const codeLines = [];
                while (i < lines.length && !/^\\s*\`\`\`/.test(lines[i])) { codeLines.push(lines[i]); i += 1; }
                if (i < lines.length) i += 1;
                const pre = document.createElement('pre');
                const code = document.createElement('code');
                code.textContent = codeLines.join('\\n');
                pre.appendChild(code);
                if (lang) {
                    const wrap = document.createElement('div');
                    wrap.className = 'code-block';
                    const head = document.createElement('div');
                    head.className = 'code-head';
                    head.textContent = lang;
                    wrap.appendChild(head);
                    wrap.appendChild(pre);
                    container.appendChild(wrap);
                } else {
                    container.appendChild(pre);
                }
                continue;
            }
            if (kind === 'heading') {
                const headingMatch = line.match(/^(#{1,6})\\s+(.*)$/);
                const heading = document.createElement('h' + headingMatch[1].length);
                appendInlineNodes(heading, headingMatch[2]);
                container.appendChild(heading);
                i += 1;
                continue;
            }
            if (kind === 'hr') { container.appendChild(document.createElement('hr')); i += 1; continue; }
            if (kind === 'quote') {
                const bq = document.createElement('blockquote');
                const groups = [[]];
                while (i < lines.length && /^>\\s?/.test(lines[i])) {
                    const qText = lines[i].replace(/^>\\s?/, '');
                    if (qText.trim()) groups[groups.length - 1].push(qText);
                    else groups.push([]);
                    i += 1;
                }
                for (const group of groups) {
                    if (!group.length) continue;
                    const p = document.createElement('p');
                    appendInlineNodes(p, group.join(' '));
                    bq.appendChild(p);
                }
                container.appendChild(bq);
                continue;
            }
            if (kind === 'table') { i = renderTableInto(container, lines, i); continue; }
            if (kind === 'list') { i = renderListInto(container, lines, i); continue; }
            const paraLines = [];
            while (i < lines.length && lines[i].trim() && !blockStartsAt(lines, i)) {
                paraLines.push(lines[i]);
                i += 1;
            }
            if (!paraLines.length) { paraLines.push(lines[i]); i += 1; }
            const p = document.createElement('p');
            appendInlineNodes(p, paraLines.join(' '));
            container.appendChild(p);
        }
    }

    function base64ToUint8Array(base64) {
        let padded = base64;
        while (padded.length % 4 !== 0) padded += '=';
        const bin = atob(padded);
        const bytes = new Uint8Array(bin.length);
        for (let i = 0; i < bin.length; i += 1) bytes[i] = bin.charCodeAt(i);
        return bytes;
    }

    function extractHashParam(hashStr, name) {
        if (!hashStr || !hashStr.startsWith('#')) return null;
        const parts = hashStr.slice(1).split('&');
        for (const part of parts) {
            const eqIdx = part.indexOf('=');
            const k = eqIdx >= 0 ? part.slice(0, eqIdx) : part;
            if (k === name) {
                const v = eqIdx >= 0 ? part.slice(eqIdx + 1) : '';
                return v ? decodeURIComponent(v) : null;
            }
        }
        return null;
    }

    async function run() {
        const bootstrap = JSON.parse(bootstrapEl.textContent);
        let keyBase64 = null;
        try {
            keyBase64 = extractHashParam(window.location.hash || '', 'key');
        } catch (_err) {
            keyBase64 = null;
        }

        if (keyBase64) {
            const btn = document.getElementById('open-enclave-btn');
            if (btn) btn.href = bootstrap.deepLinkScheme + '://shared/' + encodeURIComponent(bootstrap.shareId) + '#key=' + encodeURIComponent(keyBase64);
        }
        if (!keyBase64 && bootstrap.sharedChat === undefined) {
            showErrorBox('Decryption key missing', 'This chat is end-to-end encrypted, and the key sits in the link itself. Ask the sender for the full link, including the part after the # sign.');
            return;
        }

        const mediaPathRegex = new RegExp('^shared_chat_media/' + bootstrap.shareId + '/[A-Za-z0-9][A-Za-z0-9._-]{0,127}$');
        async function fetchAndDecryptMedia(storagePath, cryptoKey) {
            if (typeof storagePath !== 'string' || storagePath.includes('..') || !mediaPathRegex.test(storagePath)) return null;
            try {
                const url = 'https://firebasestorage.googleapis.com/v0/b/' + encodeURIComponent(bootstrap.storageBucket) + '/o/' + encodeURIComponent(storagePath) + '?alt=media';
                const response = await fetch(url);
                if (!response.ok) throw new Error('Failed to fetch media');
                const encryptedBytes = new Uint8Array(await response.arrayBuffer());
                const decrypted = await window.crypto.subtle.decrypt({ name: 'AES-GCM', iv: encryptedBytes.slice(0, 12) }, cryptoKey, encryptedBytes.slice(12));
                return URL.createObjectURL(new Blob([decrypted]));
            } catch (_err) { return null; }
        }

        async function appendMediaImages(contentDiv, ids, mediaMap, cryptoKey) {
            if (!Array.isArray(ids)) return;
            for (const id of ids) {
                const item = typeof id === 'string' ? mediaMap[id] : null;
                if (!item) continue;
                const directUrl = bootstrap.mediaUrls && typeof id === 'string' ? bootstrap.mediaUrls[id] : null;
                const blobUrl = directUrl || (cryptoKey ? await fetchAndDecryptMedia(item.storagePath, cryptoKey) : null);
                if (blobUrl) {
                    const img = document.createElement('img');
                    img.src = blobUrl;
                    img.className = 'shared-image';
                    img.alt = 'Shared image';
                    contentDiv.appendChild(img);
                }
            }
        }

        try {
            let cryptoKey = null;
            let sharedChat;
            if (bootstrap.sharedChat !== undefined) {
                sharedChat = bootstrap.sharedChat;
            } else {
                const normalizedKey = keyBase64.replace(/-/g, '+').replace(/_/g, '/');
                cryptoKey = await window.crypto.subtle.importKey('raw', base64ToUint8Array(normalizedKey), { name: 'AES-GCM' }, false, ['decrypt']);
                const decryptedBuffer = await window.crypto.subtle.decrypt({ name: 'AES-GCM', iv: base64ToUint8Array(bootstrap.iv) }, cryptoKey, base64ToUint8Array(bootstrap.encryptedPayload));
                sharedChat = JSON.parse(new TextDecoder().decode(decryptedBuffer));
            }
            const messages = Array.isArray(sharedChat) ? sharedChat : (sharedChat.messages || []);
            const media = Array.isArray(sharedChat && sharedChat.media) ? sharedChat.media : [];
            const mediaMap = Object.create(null);
            for (const item of media) if (item && typeof item.id === 'string') mediaMap[item.id] = item;

            while (messagesContainer.firstChild) messagesContainer.removeChild(messagesContainer.firstChild);
            for (const m of messages) {
                if (!m || typeof m !== 'object') continue;
                const roleLower = typeof m.role === 'string' ? m.role.toLowerCase() : '';
                const isUser = roleLower === 'user';
                const messageDiv = document.createElement('div');
                messageDiv.className = isUser ? 'message user-message' : 'message assistant-message';
                const label = document.createElement('div');
                label.className = 'role-label';
                label.textContent = isUser ? 'You' : 'Enclave';
                messageDiv.appendChild(label);
                const contentDiv = document.createElement('div');
                contentDiv.className = 'content';
                const attachedIds = Array.isArray(m.attachedImageMediaIds) ? m.attachedImageMediaIds : (m.attachedImageMediaId ? [m.attachedImageMediaId] : []);
                await appendMediaImages(contentDiv, attachedIds, mediaMap, cryptoKey);
                await appendMediaImages(contentDiv, m.generatedMediaIds, mediaMap, cryptoKey);
                if (Array.isArray(m.fileAttachments) && m.fileAttachments.length > 0) {
                    const filesDiv = document.createElement('div');
                    filesDiv.className = 'file-attachments';
                    for (const f of m.fileAttachments) {
                        const pill = document.createElement('div');
                        pill.className = 'file-pill';
                        const span = document.createElement('span');
                        span.textContent = f && f.name !== undefined ? String(f.name) : '';
                        pill.appendChild(span);
                        filesDiv.appendChild(pill);
                    }
                    contentDiv.appendChild(filesDiv);
                }
                renderMarkdownInto(contentDiv, typeof m.content === 'string' ? m.content : '');
                messageDiv.appendChild(contentDiv);
                messagesContainer.appendChild(messageDiv);
            }
        } catch (_err) {
            showErrorBox('Decryption failed', 'The key in this link does not match this chat, or the chat data is damaged. Ask the sender for a fresh link.');
        }
    }
    run();
})();`;

export function renderSharePageHtml(bootstrap: ShareBootstrapData, nonce: string): string {
    const escapedNonce = escapeHtmlAttr(nonce);
    const deepLinkHref = escapeHtmlAttr(`${bootstrap.deepLinkScheme}://shared/${bootstrap.shareId}`);
    const serializedBootstrap = serializeJsonForHtml(bootstrap);

    return renderPageShell(
        'Shared Chat - Enclave',
        nonce,
        `        <p class="privacy-note">End-to-end encrypted. The key sits in this link and never leaves your browser, and the chat decrypts here on your device.</p>
        <main>
            <div id="messages"><p class="status">Decrypting in your browser…</p></div>
        </main>
        <footer class="site-footer">
            <a href="${deepLinkHref}" id="open-enclave-btn" class="button">Open in Enclave</a>
            <p class="footer-note">Shared chats expire 7 days after they are created.</p>
        </footer>
    <script id="share-bootstrap" type="application/json">${serializedBootstrap}</script>
    <script nonce="${escapedNonce}">${CLIENT_SHARE_SCRIPT}</script>`,
    );
}

export async function handleShareHttpRequest(
    req: ShareHttpRequest,
    lookup: ShareDocumentLookup,
    resolveBucketName: () => string,
    options: { generateNonce?: () => string; nowMs?: number } = {},
): Promise<ShareHttpResponse> {
    const shareId = extractShareIdFromRequest(req);
    if (!isValidShareId(shareId)) {
        return {
            status: 400,
            headers: {
                'Content-Type': 'text/plain; charset=utf-8',
                'Referrer-Policy': 'no-referrer',
                'X-Content-Type-Options': 'nosniff',
                'Cache-Control': 'no-store',
            },
            body: 'Invalid share ID',
        };
    }

    const nonce = options.generateNonce?.() ?? crypto.randomBytes(16).toString('base64');
    const headers = buildShareSecurityHeaders(nonce);
    const nowMs = options.nowMs ?? Date.now();
    const data = await lookup.getById(shareId);
    if (
        !data ||
        data.revoked === true ||
        data.status === 'pending' ||
        (typeof data.expiresAt === 'number' && data.expiresAt <= nowMs)
    ) {
        return { status: 404, headers, body: renderShareNotFoundPage(nonce) };
    }
    if (
        typeof data.encryptedPayload !== 'string' ||
        data.encryptedPayload.length === 0 ||
        typeof data.iv !== 'string' ||
        data.iv.length === 0
    ) {
        return { status: 404, headers, body: renderShareNotFoundPage(nonce) };
    }

    return {
        status: 200,
        headers,
        body: renderSharePageHtml(
            {
                shareId,
                encryptedPayload: data.encryptedPayload,
                iv: data.iv,
                storageBucket: resolveBucketName(),
                deepLinkScheme: DEEP_LINK_SCHEME,
            },
            nonce,
        ),
    };
}
