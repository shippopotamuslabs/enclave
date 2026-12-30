// Linear scan, not a repeated-group regex: the V8 regex engine overflows
// its stack on multi-megabyte base64 strings (one frame per 4-char group).
// Exported for the user-content chunk handlers (ENC-1385), which share the
// same strict-decoding need and must not allocate per group.
export function isStrictBase64(value: string): boolean {
    if (value.length === 0 || value.length % 4 !== 0) return false;
    let padding = 0;
    while (padding < value.length && value[value.length - 1 - padding] === '=') {
        padding += 1;
    }
    if (padding > 2) return false;
    const bodyEnd = value.length - padding;
    if (bodyEnd < 2) return false;
    for (let i = 0; i < bodyEnd; i += 1) {
        const c = value.charCodeAt(i);
        const valid =
            (c >= 65 && c <= 90) ||
            (c >= 97 && c <= 122) ||
            (c >= 48 && c <= 57) ||
            c === 43 ||
            c === 47;
        if (!valid) return false;
    }
    return true;
}
