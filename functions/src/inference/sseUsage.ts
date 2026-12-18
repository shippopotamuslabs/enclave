function isRecord(value: unknown): value is Record<string, unknown> {
    return typeof value === 'object' && value !== null && !Array.isArray(value);
}

/**
 * Incremental SSE usage extractor: consumes decoded text as it arrives,
 * splits on newlines, parses `data:` lines (ignoring `[DONE]` and
 * unparseable lines), and retains the last object carrying a usage field.
 */
export class SseUsageExtractor {
    usage?: Record<string, unknown>;
    private buffer = '';

    feed(text: string): void {
        this.buffer += text;
        let newline = this.buffer.indexOf('\n');
        while (newline >= 0) {
            this.processLine(this.buffer.slice(0, newline));
            this.buffer = this.buffer.slice(newline + 1);
            newline = this.buffer.indexOf('\n');
        }
    }

    flush(): void {
        if (this.buffer.length > 0) {
            this.processLine(this.buffer);
            this.buffer = '';
        }
    }

    private processLine(line: string): void {
        const trimmed = line.trim();
        if (!trimmed.startsWith('data:')) {
            return;
        }
        const payload = trimmed.slice('data:'.length).trim();
        if (payload === '[DONE]' || payload.length === 0) {
            return;
        }
        let parsed: unknown;
        try {
            parsed = JSON.parse(payload);
        } catch {
            return;
        }
        if (isRecord(parsed) && isRecord(parsed.usage)) {
            this.usage = parsed.usage;
        }
    }
}
