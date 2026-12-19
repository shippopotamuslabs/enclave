import * as crypto from 'crypto';
import { APP_DOMAIN, isValidShareId } from './sharedChatUpload';

export const DEEP_LINK_SCHEME = 'enclave';

export interface ShareBootstrapData {
    shareId: string;
    encryptedPayload: string;
    iv: string;
    storageBucket: string;
    deepLinkScheme: string;
}

export interface ShareHttpResponse {
    status: number;
    headers: Record<string, string>;
    body: string;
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
            'img-src blob:',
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

export function renderShareNotFoundPage(nonce: string): string {
    return `<!DOCTYPE html>
<html>
<head>
    <meta charset="utf-8">
    <meta name="viewport" content="width=device-width, initial-scale=1">
    <title>Link Expired - Enclave</title>
    <style nonce="${escapeHtmlAttr(nonce)}">
        body { background-color: #18181B; color: #E4E4E7; font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, Helvetica, Arial, sans-serif; text-align: center; padding-top: 100px; }
        h1 { color: #F4A361; font-weight: 900; text-shadow: 3px 3px 0px #000000; font-size: 2.5em; letter-spacing: -1px; }
        a { display: inline-block; margin-top: 30px; padding: 16px 32px; background-color: #F4A361; color: #18181B; text-decoration: none; border-radius: 8px; font-weight: 900; font-size: 1.1em; text-transform: uppercase; border: 2px solid #18181B; box-shadow: 6px 6px 0px #000000; transition: transform 0.1s, box-shadow 0.1s; }
        a:active { transform: translate(4px, 4px); box-shadow: 2px 2px 0px #000000; }
    </style>
</head>
<body>
    <h1>Shared chat not found</h1>
    <p>It may have expired (7-day limit).</p>
    <a href="https://${APP_DOMAIN}">Download Enclave</a>
</body>
</html>`;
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

    function renderMarkdownInto(container, markdownText) {
        const lines = String(markdownText || '').replace(/\\r\\n?/g, '\\n').split('\\n');
        let i = 0;
        while (i < lines.length) {
            const line = lines[i];
            if (/^\\s*\`\`\`/.test(line)) {
                i += 1;
                const codeLines = [];
                while (i < lines.length && !/^\\s*\`\`\`/.test(lines[i])) { codeLines.push(lines[i]); i += 1; }
                if (i < lines.length) i += 1;
                const pre = document.createElement('pre');
                const code = document.createElement('code');
                code.textContent = codeLines.join('\\n');
                pre.appendChild(code);
                container.appendChild(pre);
                continue;
            }
            if (!line.trim()) { i += 1; continue; }
            const headingMatch = line.match(/^(#{1,6})\\s+(.*)$/);
            if (headingMatch) {
                const heading = document.createElement('h' + headingMatch[1].length);
                appendInlineNodes(heading, headingMatch[2]);
                container.appendChild(heading);
                i += 1;
                continue;
            }
            if (/^(\\s*[-*_]){3,}\\s*$/.test(line)) { container.appendChild(document.createElement('hr')); i += 1; continue; }
            if (/^>\\s?/.test(line)) {
                const bq = document.createElement('blockquote');
                const qLines = [];
                while (i < lines.length && /^>\\s?/.test(lines[i])) { qLines.push(lines[i].replace(/^>\\s?/, '')); i += 1; }
                const p = document.createElement('p');
                appendInlineNodes(p, qLines.join('\\n'));
                bq.appendChild(p);
                container.appendChild(bq);
                continue;
            }
            if (/^\\s*[-*+]\\s+/.test(line) || /^\\s*\\d+\\.\\s+/.test(line)) {
                const isOrdered = /^\\s*\\d+\\.\\s+/.test(line);
                const listEl = document.createElement(isOrdered ? 'ol' : 'ul');
                const itemRe = isOrdered ? /^\\s*\\d+\\.\\s+/ : /^\\s*[-*+]\\s+/;
                while (i < lines.length && itemRe.test(lines[i])) {
                    const li = document.createElement('li');
                    appendInlineNodes(li, lines[i].replace(itemRe, ''));
                    listEl.appendChild(li);
                    i += 1;
                }
                container.appendChild(listEl);
                continue;
            }
            const paraLines = [];
            while (i < lines.length && lines[i].trim() && !/^\\s*\`\`\`/.test(lines[i]) &&
                !/^(#{1,6})\\s+/.test(lines[i]) && !/^>\\s?/.test(lines[i]) &&
                !/^\\s*[-*+]\\s+/.test(lines[i]) && !/^\\s*\\d+\\.\\s+/.test(lines[i])) {
                paraLines.push(lines[i]);
                i += 1;
            }
            const p = document.createElement('p');
            appendInlineNodes(p, paraLines.join('\\n'));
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
        if (!keyBase64) {
            showErrorBox('Decryption Key Missing', 'This chat is end-to-end encrypted. You need the full link including the key to view it.');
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
                const blobUrl = await fetchAndDecryptMedia(item.storagePath, cryptoKey);
                if (blobUrl) {
                    const img = document.createElement('img');
                    img.src = blobUrl;
                    img.className = 'shared-image';
                    contentDiv.appendChild(img);
                }
            }
        }

        try {
            const normalizedKey = keyBase64.replace(/-/g, '+').replace(/_/g, '/');
            const cryptoKey = await window.crypto.subtle.importKey('raw', base64ToUint8Array(normalizedKey), { name: 'AES-GCM' }, false, ['decrypt']);
            const decryptedBuffer = await window.crypto.subtle.decrypt({ name: 'AES-GCM', iv: base64ToUint8Array(bootstrap.iv) }, cryptoKey, base64ToUint8Array(bootstrap.encryptedPayload));
            const sharedChat = JSON.parse(new TextDecoder().decode(decryptedBuffer));
            const messages = Array.isArray(sharedChat) ? sharedChat : (sharedChat.messages || []);
            const media = Array.isArray(sharedChat && sharedChat.media) ? sharedChat.media : [];
            const mediaMap = Object.create(null);
            for (const item of media) if (item && typeof item.id === 'string') mediaMap[item.id] = item;

            for (const m of messages) {
                if (!m || typeof m !== 'object') continue;
                const roleLower = typeof m.role === 'string' ? m.role.toLowerCase() : '';
                const messageDiv = document.createElement('div');
                messageDiv.className = roleLower === 'user' ? 'message user-message' : 'message assistant-message';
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
            showErrorBox('Decryption Failed', 'The key provided in the URL is incorrect or the data is corrupted.');
        }
    }
    run();
})();`;

export function renderSharePageHtml(bootstrap: ShareBootstrapData, nonce: string): string {
    const escapedNonce = escapeHtmlAttr(nonce);
    const deepLinkHref = escapeHtmlAttr(`${bootstrap.deepLinkScheme}://shared/${bootstrap.shareId}`);
    const serializedBootstrap = serializeJsonForHtml(bootstrap);

    return `<!DOCTYPE html>
<html>
<head>
    <meta charset="utf-8">
    <meta name="viewport" content="width=device-width, initial-scale=1">
    <title>Shared Chat - Enclave</title>
    <style nonce="${escapedNonce}">
        body { background-color: #18181B; color: #E4E4E7; font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, Helvetica, Arial, sans-serif; padding: 20px; max-width: 800px; margin: 0 auto; }
        .message { margin-bottom: 32px; position: relative; }
        .user-message { width: 85%; max-width: 85%; margin-left: auto; margin-right: 0; background-color: #27272A; border: 2px solid #52525B; padding: 20px; border-radius: 20px 20px 4px 20px; box-shadow: 6px 6px 0px #000000; }
        .assistant-message { padding: 0 20px; }
        .content { line-height: 1.6; font-size: 1.05em; }
        .content p { margin: 0 0 16px 0; }
        .content p:last-child { margin-bottom: 0; }
        .content pre { background-color: #000; padding: 16px; border-radius: 8px; overflow-x: auto; border: 2px solid #52525B; box-shadow: 4px 4px 0px #000000; }
        .content code { font-family: "SFMono-Regular", Consolas, "Liberation Mono", Menlo, monospace; font-size: 0.9em; color: #F4A361; }
        .content pre code { color: #E4E4E7; padding: 0; background-color: transparent; }
        .content blockquote { border-left: 4px solid #F4A361; padding-left: 16px; margin: 0; font-style: italic; color: #A1A1AA; }
        .content a { color: #F4A361; }
        .button { display: block; width: fit-content; min-width: 220px; margin: 60px auto; padding: 16px 32px; background-color: #F4A361; color: #18181B; text-align: center; text-decoration: none; border-radius: 8px; font-weight: 900; font-size: 1.1em; text-transform: uppercase; border: 2px solid #18181B; box-shadow: 6px 6px 0px #000000; transition: transform 0.1s, box-shadow 0.1s; }
        .button:active { transform: translate(4px, 4px); box-shadow: 2px 2px 0px #000000; }
        .shared-image { width: 100%; border-radius: 8px; margin-bottom: 16px; border: 2px solid #52525B; box-shadow: 4px 4px 0px #000000; }
        .file-attachments { display: flex; flex-wrap: wrap; gap: 8px; margin-bottom: 16px; }
        .file-pill { background: #3F3F46; padding: 6px 12px; border-radius: 20px; font-size: 0.9em; border: 1px solid #52525B; display: flex; align-items: center; gap: 6px; }
        .file-pill::before { content: "\\1F4C4"; }
        .error-box { text-align: center; padding: 40px; background: #27272A; border-radius: 12px; border: 2px solid #52525B; box-shadow: 6px 6px 0px #000000; }
        .error-title { color: #DC2626; font-weight: 900; font-size: 1.2em; text-transform: uppercase; margin-bottom: 10px; }
        .header { text-align: center; margin-bottom: 60px; padding-bottom: 30px; border-bottom: 4px solid #000000; }
        .logo { color: #F4A361; font-size: 2.5em; font-weight: 900; letter-spacing: -1px; text-shadow: 3px 3px 0px #000000; }
        @media (max-width: 600px) { body { padding: 16px; } .user-message { padding: 16px; } .assistant-message { padding: 0; } }
    </style>
</head>
<body>
    <div class="header"><div class="logo">Enclave</div></div>
    <div id="messages"></div>
    <a href="${deepLinkHref}" id="open-enclave-btn" class="button">Open in Enclave</a>
    <script id="share-bootstrap" type="application/json">${serializedBootstrap}</script>
    <script nonce="${escapedNonce}">${CLIENT_SHARE_SCRIPT}</script>
</body>
</html>`;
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
