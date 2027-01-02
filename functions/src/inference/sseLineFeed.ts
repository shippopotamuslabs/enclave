/**
 * Shared SSE text framing (ENC-1500 chomp): incremental line feed for
 * decoded SSE text, plus a drain wait that also wakes on disconnect.
 * `SseUsageExtractor` (proxy) and the ChatCompletions parser (gateway)
 * both split lines through `SseLineFeed`; the gateway additionally
 * waits on `waitForDrain` while the proxy keeps its own wake-on-close
 * drain handling in its forwarding loops.
 */

export type SseLineListener = (line: string) => void;

/** Splits decoded text on newlines as it arrives; `flush` emits any tail. */
export class SseLineFeed {
    private buffer = '';

    feed(text: string, onLine: SseLineListener): void {
        this.buffer += text;
        let newline = this.buffer.indexOf('\n');
        while (newline >= 0) {
            onLine(this.buffer.slice(0, newline));
            this.buffer = this.buffer.slice(newline + 1);
            newline = this.buffer.indexOf('\n');
        }
    }

    flush(onLine: SseLineListener): void {
        if (this.buffer.length > 0) {
            const line = this.buffer;
            this.buffer = '';
            onLine(line);
        }
    }
}

interface DrainWaitResponse {
    on(event: string, listener: (...args: unknown[]) => void): void;
    off?: (event: string, listener: (...args: unknown[]) => void) => void;
    removeListener?: (event: string, listener: (...args: unknown[]) => void) => void;
}

/**
 * Resolves when the response drains, closes, errors, or the abort
 * signal fires — whichever comes first. Listeners are removed on
 * settle when the response supports removal, so a disconnect can
 * never leave a write hanging on backpressure.
 */
export function waitForDrain(
    res: DrainWaitResponse,
    signal?: AbortSignal,
): Promise<void> {
    return new Promise<void>((resolve) => {
        let settled = false;
        const wake = (): void => {
            if (settled) return;
            settled = true;
            cleanup();
            resolve();
        };
        const cleanup = (): void => {
            const off = res.off?.bind(res) ?? res.removeListener?.bind(res);
            if (off) {
                off('drain', wake);
                off('close', wake);
                off('error', wake);
            }
            signal?.removeEventListener('abort', wake);
        };
        if (signal?.aborted) {
            resolve();
            return;
        }
        res.on('drain', wake);
        res.on('close', wake);
        res.on('error', wake);
        signal?.addEventListener('abort', wake, { once: true });
    });
}
