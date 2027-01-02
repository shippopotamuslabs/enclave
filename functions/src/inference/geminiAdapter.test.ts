import { expect } from 'chai';
import 'mocha';
import {
    buildGeminiBody,
    createGeminiAdapter,
    joinGeminiUrl,
    resolveGeminiThinkingBudget,
} from './geminiAdapter';
import {
    GatewayUpstreamAttempt,
    GatewayUpstreamHttpError,
    parseEnclaveTurnRequestOrThrow,
    toServerTurnRequest,
} from './gatewayBoundary';
import { jsonResponse, sseResponse } from './httpTestFakes';

function attempt(response: Response): GatewayUpstreamAttempt {
    return { response, redact: (text) => text };
}

const MODEL = 'gemini-2.5-flash';
const CANONICAL_BASE = 'https://generativelanguage.googleapis.com/v1beta';

function serverRequest(overrides: Record<string, unknown> = {}) {
    return toServerTurnRequest(
        parseEnclaveTurnRequestOrThrow({
            model: MODEL,
            messages: [{ role: 'user', content: 'hi' }],
            stream: true,
            ...overrides,
        }),
    );
}

async function collect(
    adapter: ReturnType<typeof createGeminiAdapter>,
    request = serverRequest(),
) {
    const events: unknown[] = [];
    for await (const event of adapter.streamTurn(request)) {
        events.push(event);
    }
    return events;
}

function contentsOf(body: Record<string, unknown>): Record<string, unknown>[] {
    return body.contents as Record<string, unknown>[];
}

function partsOf(content: Record<string, unknown>): Record<string, unknown>[] {
    return content.parts as Record<string, unknown>[];
}

describe('Gemini streamGenerateContent URL join (ENC-1503)', () => {
    it('joins the canonical base and strips one leading models/ prefix', () => {
        const expected = `${CANONICAL_BASE}/models/gemini-2.5-flash:streamGenerateContent?alt=sse`;
        expect(joinGeminiUrl(CANONICAL_BASE, MODEL)).to.equal(expected);
        expect(joinGeminiUrl(CANONICAL_BASE, 'models/gemini-2.5-flash')).to.equal(expected);
        expect(joinGeminiUrl(`${CANONICAL_BASE}/`, MODEL)).to.equal(expected);
    });

    it('rejects traversal and delimiter models instead of joining', () => {
        const invalid = [
            '../x',
            'a/b',
            'a:b',
            'models/../x',
            '',
            'models/',
            'a\\b',
            'a?b',
            'a#b',
            'a b',
            'a\tb',
            '.',
            '..',
            'models/models/gemini-2.5-flash',
            'gemini-2.5-flash:streamGenerateContent',
        ];
        for (const model of invalid) {
            expect(joinGeminiUrl(CANONICAL_BASE, model), model).to.equal(undefined);
        }
    });

    it('escapes the model segment in the joined URL', () => {
        expect(joinGeminiUrl(CANONICAL_BASE, 'gemini-2.5-flash*')).to.equal(
            `${CANONICAL_BASE}/models/gemini-2.5-flash*:streamGenerateContent?alt=sse`,
        );
    });
});

describe('Gemini thinking budget (ENC-1503)', () => {
    it('prefers an explicit positive budget verbatim and maps effort otherwise', () => {
        expect(resolveGeminiThinkingBudget({})).to.equal(undefined);
        expect(resolveGeminiThinkingBudget({ reasoningEffort: 'none' })).to.equal(undefined);
        expect(resolveGeminiThinkingBudget({ reasoningEffort: 'low' })).to.equal(1024);
        expect(resolveGeminiThinkingBudget({ reasoningEffort: 'medium' })).to.equal(1536);
        expect(resolveGeminiThinkingBudget({ reasoningEffort: 'high' })).to.equal(2048);
        expect(resolveGeminiThinkingBudget({ reasoningEffort: 'xhigh' })).to.equal(3072);
        expect(resolveGeminiThinkingBudget({ reasoningBudget: 10 })).to.equal(10);
        expect(resolveGeminiThinkingBudget({ reasoningBudget: 5000 })).to.equal(5000);
        expect(
            resolveGeminiThinkingBudget({ reasoningBudget: 5000, reasoningEffort: 'low' }),
        ).to.equal(5000);
        expect(
            resolveGeminiThinkingBudget({ reasoningBudget: 0, reasoningEffort: 'low' }),
        ).to.equal(1024);
        expect(resolveGeminiThinkingBudget({ reasoningBudget: 0 })).to.equal(undefined);
    });
});

describe('Gemini adapter body (ENC-1503)', () => {
    it('joins systemPrompt and system messages into one systemInstruction part', () => {
        const body = buildGeminiBody(
            serverRequest({
                systemPrompt: 'Stay concise.',
                messages: [
                    { role: 'system', content: 'You are helpful.' },
                    { role: 'system', content: '   ' },
                    { role: 'user', content: 'hi' },
                ],
            }),
        );
        expect(body.systemInstruction).to.deep.equal({
            parts: [{ text: 'Stay concise.\n\nYou are helpful.' }],
        });
        expect(contentsOf(body)).to.deep.equal([
            { role: 'user', parts: [{ text: 'hi' }] },
        ]);

        const bare = buildGeminiBody(serverRequest());
        expect(bare).to.not.have.property('systemInstruction');
        expect(bare).to.not.have.property('generationConfig');
        expect(bare).to.not.have.property('tools');
        expect(bare).to.not.have.property('toolConfig');
        expect(bare).to.not.have.property('model');
    });

    it('maps user and assistant roles and drops assistant image parts', () => {
        const body = buildGeminiBody(
            serverRequest({
                messages: [
                    { role: 'user', content: 'question' },
                    {
                        role: 'assistant',
                        parts: [
                            { type: 'text', text: 'answer' },
                            { type: 'image', url: 'https://example.com/x.png' },
                        ],
                    },
                ],
            }),
        );
        expect(contentsOf(body)).to.deep.equal([
            { role: 'user', parts: [{ text: 'question' }] },
            { role: 'model', parts: [{ text: 'answer' }] },
        ]);
    });

    it('prepends volatile text to the last live user turn, not tool results', () => {
        const body = buildGeminiBody(
            serverRequest({
                volatileContext: 'Today is Tuesday.',
                messages: [
                    { role: 'user', content: 'search please' },
                    {
                        role: 'assistant',
                        toolCalls: [{ id: 'call-1', name: 'web_search', arguments: '{"q":"cats"}' }],
                    },
                    { role: 'tool', toolCallId: 'call-1', content: '{"results":[]}' },
                ],
            }),
        );
        const contents = contentsOf(body);
        expect(partsOf(contents[0])).to.deep.equal([
            { text: 'Today is Tuesday.\n\nsearch please' },
        ]);
        expect(contents[2].role).to.equal('user');
        expect(partsOf(contents[2])[0]).to.have.property('functionResponse');
    });

    it('unshifts volatile text onto an image-only user turn and appends without a user turn', () => {
        const imageOnly = buildGeminiBody(
            serverRequest({
                volatileContext: 'vol',
                messages: [
                    { role: 'user', parts: [{ type: 'image', url: 'https://example.com/cat.png' }] },
                ],
            }),
        );
        expect(partsOf(contentsOf(imageOnly)[0])).to.deep.equal([
            { text: 'vol' },
            { fileData: { mimeType: 'image/png', fileUri: 'https://example.com/cat.png' } },
        ]);

        const noUser = buildGeminiBody(
            serverRequest({
                volatileContext: 'only this',
                messages: [{ role: 'assistant', content: 'x' }],
            }),
        );
        expect(contentsOf(noUser).at(-1)).to.deep.equal({
            role: 'user',
            parts: [{ text: 'only this' }],
        });
    });

    it('builds fileData for image URLs and inlineData for base64 parts', () => {
        const body = buildGeminiBody(
            serverRequest({
                messages: [
                    {
                        role: 'user',
                        parts: [
                            { type: 'text', text: 'What is this?' },
                            { type: 'image', url: 'https://example.com/cat.png' },
                            { type: 'image', url: 'https://example.com/dog.jpg', mimeType: 'image/jpeg' },
                            { type: 'image', data: 'aGVsbG8=', mimeType: 'image/webp' },
                            { type: 'image', data: 'data:image/png;base64,d29ybGQ=' },
                            { type: 'image', data: 'cGxhaW4=' },
                        ],
                    },
                ],
            }),
        );
        expect(partsOf(contentsOf(body)[0])).to.deep.equal([
            { text: 'What is this?' },
            { fileData: { mimeType: 'image/png', fileUri: 'https://example.com/cat.png' } },
            { fileData: { mimeType: 'image/jpeg', fileUri: 'https://example.com/dog.jpg' } },
            { inlineData: { mimeType: 'image/webp', data: 'aGVsbG8=' } },
            { inlineData: { mimeType: 'image/png', data: 'd29ybGQ=' } },
            { inlineData: { mimeType: 'image/png', data: 'cGxhaW4=' } },
        ]);
    });

    it('replays assistant tool calls as functionCall parts with ids', () => {
        const body = buildGeminiBody(
            serverRequest({
                messages: [
                    { role: 'user', content: 'search please' },
                    {
                        role: 'assistant',
                        content: 'checking',
                        toolCalls: [
                            { id: 'call-1', name: 'web_search', arguments: '{"q":"cats"}' },
                            { id: 'call-2', name: 'calc', arguments: 'not json' },
                            { id: 'call-3', name: 'arr', arguments: '[1,2]' },
                        ],
                    },
                ],
            }),
        );
        const parts = partsOf(contentsOf(body)[1]);
        expect(parts[0]).to.deep.equal({ text: 'checking' });
        expect(parts[1]).to.deep.equal({
            functionCall: { name: 'web_search', args: { q: 'cats' }, id: 'call-1' },
        });
        expect(parts[2]).to.deep.equal({
            functionCall: { name: 'calc', args: {}, id: 'call-2' },
        });
        expect(parts[3]).to.deep.equal({
            functionCall: { name: 'arr', args: {}, id: 'call-3' },
        });
    });

    it('replays a captured thoughtSignature as a sibling of functionCall', () => {
        const body = buildGeminiBody(
            serverRequest({
                messages: [
                    { role: 'user', content: 'search please' },
                    {
                        role: 'assistant',
                        toolCalls: [
                            {
                                id: 'call-1',
                                name: 'web_search',
                                arguments: '{"q":"cats"}',
                                thoughtSignature: 'sig-abc',
                            },
                            { id: 'call-2', name: 'calc', arguments: '{}' },
                        ],
                    },
                ],
            }),
        );
        const parts = partsOf(contentsOf(body)[1]);
        expect(parts[0]).to.deep.equal({
            functionCall: { name: 'web_search', args: { q: 'cats' }, id: 'call-1' },
            thoughtSignature: 'sig-abc',
        });
        expect(
            (parts[0].functionCall as Record<string, unknown>).thoughtSignature,
        ).to.equal(undefined);
        expect(parts[1]).to.deep.equal({
            functionCall: { name: 'calc', args: {}, id: 'call-2' },
        });
        expect(parts[1]).to.not.have.property('thoughtSignature');
    });

    it('names functionResponse parts by preceding call lookup and wraps non-object content', () => {
        const body = buildGeminiBody(
            serverRequest({
                messages: [
                    { role: 'user', content: 'search please' },
                    {
                        role: 'assistant',
                        toolCalls: [
                            { id: 'call-1', name: 'web_search', arguments: '{"q":"cats"}' },
                            { id: 'call-2', name: 'calc', arguments: '{}' },
                        ],
                    },
                    { role: 'tool', toolCallId: 'call-1', content: '{"results":[]}' },
                    { role: 'tool', toolCallId: 'call-2', content: 'plain answer' },
                    { role: 'tool', toolCallId: 'missing-9', content: '[1,2]' },
                ],
            }),
        );
        const contents = contentsOf(body);
        expect(contents.map((content) => content.role)).to.deep.equal([
            'user',
            'model',
            'user',
        ]);
        expect(partsOf(contents[2])).to.deep.equal([
            { functionResponse: { name: 'web_search', response: { results: [] } } },
            { functionResponse: { name: 'calc', response: { result: 'plain answer' } } },
            { functionResponse: { name: 'missing-9', response: { result: '[1,2]' } } },
        ]);
    });

    it('merges consecutive user messages and drops leading assistant messages', () => {
        const body = buildGeminiBody(
            serverRequest({
                messages: [
                    { role: 'assistant', content: 'stale opener' },
                    { role: 'user', content: 'one' },
                    { role: 'user', content: 'two' },
                    { role: 'assistant', content: 'answer one' },
                    { role: 'assistant', content: 'answer two' },
                    { role: 'user', content: 'three' },
                ],
            }),
        );
        expect(contentsOf(body)).to.deep.equal([
            { role: 'user', parts: [{ text: 'one' }, { text: 'two' }] },
            { role: 'model', parts: [{ text: 'answer one' }, { text: 'answer two' }] },
            { role: 'user', parts: [{ text: 'three' }] },
        ]);
    });

    it('falls back to a user turn when dropping leading assistants empties contents', () => {
        const body = buildGeminiBody(
            serverRequest({
                messages: [{ role: 'assistant', content: 'only an opener' }],
            }),
        );
        expect(contentsOf(body)).to.deep.equal([
            { role: 'user', parts: [{ text: 'Continue.' }] },
        ]);
    });

    it('replays reasoningContent as a thought part only when includeReasoningContent is set', () => {
        const history = [
            { role: 'user', content: 'hi' },
            { role: 'assistant', content: 'answer', reasoningContent: 'hidden reasoning' },
            { role: 'user', content: 'next' },
        ];
        const withThought = buildGeminiBody(
            serverRequest({ messages: history, includeReasoningContent: true }),
        );
        expect(partsOf(contentsOf(withThought)[1])).to.deep.equal([
            { thought: true, text: 'hidden reasoning' },
            { text: 'answer' },
        ]);

        for (const extra of [{}, { includeReasoningContent: false }]) {
            const without = buildGeminiBody(serverRequest({ messages: history, ...extra }));
            expect(JSON.stringify(without)).to.not.include('hidden reasoning');
            expect(partsOf(contentsOf(without)[1])).to.deep.equal([{ text: 'answer' }]);
        }
    });

    it('falls back to a user turn carrying system text for system-only history', () => {
        const body = buildGeminiBody(
            serverRequest({
                systemPrompt: 'Prompt.',
                messages: [{ role: 'system', content: 'Only system.' }],
            }),
        );
        expect(contentsOf(body)).to.deep.equal([
            { role: 'user', parts: [{ text: 'Prompt.\n\nOnly system.' }] },
        ]);
        expect(body.systemInstruction).to.deep.equal({
            parts: [{ text: 'Prompt.\n\nOnly system.' }],
        });
    });

    it('builds sorted function declarations and maps toolChoice modes', () => {
        const tools = [
            { name: 'z_tool', parameters: { type: 'object' } },
            {
                name: 'web_search',
                description: 'Search.',
                parameters: { type: 'object', properties: { q: { type: 'string' } } },
            },
        ];
        const body = buildGeminiBody(serverRequest({ tools }));
        expect(body.tools).to.deep.equal([
            {
                functionDeclarations: [
                    {
                        name: 'web_search',
                        description: 'Search.',
                        parametersJsonSchema: {
                            type: 'object',
                            properties: { q: { type: 'string' } },
                        },
                    },
                    { name: 'z_tool', parametersJsonSchema: { type: 'object' } },
                ],
            },
        ]);
        expect(body).to.not.have.property('toolConfig');

        const configFor = (extra: Record<string, unknown>) =>
            buildGeminiBody(serverRequest({ tools, ...extra })).toolConfig;
        expect(configFor({ toolChoice: 'auto' })).to.deep.equal({
            functionCallingConfig: { mode: 'AUTO' },
        });
        expect(configFor({ toolChoice: 'none' })).to.deep.equal({
            functionCallingConfig: { mode: 'NONE' },
        });
        expect(configFor({ toolChoice: 'required' })).to.deep.equal({
            functionCallingConfig: { mode: 'ANY' },
        });
        expect(configFor({ toolChoice: { type: 'function', name: 'web_search' } })).to.deep.equal({
            functionCallingConfig: { mode: 'ANY', allowedFunctionNames: ['web_search'] },
        });

        const noTools = buildGeminiBody(serverRequest({ toolChoice: 'auto' }));
        expect(noTools).to.not.have.property('tools');
        expect(noTools).to.not.have.property('toolConfig');
    });

    it('packs all tools into one entry and passes raw JSON schema through parametersJsonSchema', () => {
        const schema = {
            $schema: 'https://json-schema.org/draft/2020-12/schema',
            type: 'object',
            additionalProperties: false,
            properties: { q: { type: 'string' } },
        };
        const body = buildGeminiBody(
            serverRequest({
                tools: [
                    { name: 'z_tool', parameters: { type: 'object' } },
                    { name: 'web_search', parameters: schema },
                ],
            }),
        );
        const tools = body.tools as Record<string, unknown>[];
        expect(tools).to.have.lengthOf(1);
        const declarations = tools[0].functionDeclarations as Record<string, unknown>[];
        expect(declarations.map((decl) => decl.name)).to.deep.equal(['web_search', 'z_tool']);
        expect(declarations[0].parametersJsonSchema).to.deep.equal(schema);
        expect(declarations[0]).to.not.have.property('parameters');
    });

    it('infers fileData mimeType from the URL extension and omits it when unknown', () => {
        const body = buildGeminiBody(
            serverRequest({
                messages: [
                    {
                        role: 'user',
                        parts: [
                            { type: 'image', url: 'https://example.com/photo.JPG?size=large' },
                            { type: 'image', url: 'https://example.com/scan.bmp' },
                            { type: 'image', url: 'https://example.com/no-extension' },
                        ],
                    },
                ],
            }),
        );
        expect(partsOf(contentsOf(body)[0])).to.deep.equal([
            {
                fileData: {
                    mimeType: 'image/jpeg',
                    fileUri: 'https://example.com/photo.JPG?size=large',
                },
            },
            { fileData: { fileUri: 'https://example.com/scan.bmp' } },
            { fileData: { fileUri: 'https://example.com/no-extension' } },
        ]);
    });

    it('drops leading functionResponse-only user contents until the first viable user', () => {
        const body = buildGeminiBody(
            serverRequest({
                messages: [
                    {
                        role: 'assistant',
                        toolCalls: [{ id: 'call-1', name: 'calc', arguments: '{}' }],
                    },
                    { role: 'tool', toolCallId: 'call-1', content: '42' },
                    { role: 'assistant', content: 'mid' },
                    { role: 'user', content: 'hi' },
                ],
            }),
        );
        expect(contentsOf(body)).to.deep.equal([{ role: 'user', parts: [{ text: 'hi' }] }]);
    });

    it('merges volatile text without creating consecutive user contents on a tool-result turn', () => {
        const body = buildGeminiBody(
            serverRequest({
                volatileContext: 'volatile note',
                messages: [
                    {
                        role: 'assistant',
                        toolCalls: [{ id: 'call-1', name: 'calc', arguments: '{}' }],
                    },
                    { role: 'tool', toolCallId: 'call-1', content: '42' },
                ],
            }),
        );
        const contents = contentsOf(body);
        expect(contents).to.deep.equal([
            { role: 'user', parts: [{ text: 'volatile note' }] },
        ]);
    });

    it('maps sampling into generationConfig with thinking only when enabled', () => {
        const body = buildGeminiBody(
            serverRequest({
                temperature: 0.7,
                topP: 0.9,
                topK: 40,
                maxTokens: 2048,
                reasoningEffort: 'high',
            }),
        );
        expect(body.generationConfig).to.deep.equal({
            temperature: 0.7,
            topP: 0.9,
            topK: 40,
            maxOutputTokens: 2048,
            thinkingConfig: { includeThoughts: true, thinkingBudget: 2048 },
        });

        const none = buildGeminiBody(
            serverRequest({ temperature: 0.7, reasoningEffort: 'none' }),
        );
        expect(none.generationConfig).to.deep.equal({ temperature: 0.7 });

        const budgetOnly = buildGeminiBody(serverRequest({ reasoningBudget: 1234 }));
        expect(budgetOnly.generationConfig).to.deep.equal({
            thinkingConfig: { includeThoughts: true, thinkingBudget: 1234 },
        });

        const off = buildGeminiBody(serverRequest({ reasoningBudget: 0 }));
        expect(off).to.not.have.property('generationConfig');
    });
});

function chunk(
    parts: Record<string, unknown>[],
    extra: Record<string, unknown> = {},
): Record<string, unknown> {
    const { finishReason, ...rest } = extra;
    return {
        candidates: [
            {
                content: { role: 'model', parts },
                ...(finishReason !== undefined ? { finishReason } : {}),
            },
        ],
        ...rest,
    };
}

describe('Gemini adapter stream (ENC-1503)', () => {
    it('interleaves thought and text deltas and resolves the model version', async () => {
        const adapter = createGeminiAdapter({
            callUpstream: async () =>
                attempt(
                    sseResponse([
                        chunk([{ thought: true, text: 'hmm' }]),
                        chunk([{ text: 'Hel' }]),
                        chunk(
                            [
                                { thought: true, text: ' more' },
                                { text: 'lo' },
                            ],
                            { finishReason: 'STOP', modelVersion: MODEL },
                        ),
                    ]),
                ),
            inStreamErrorCode: 'byok_upstream_error',
        });
        const events = await collect(adapter);
        expect(events).to.deep.equal([
            { type: 'thinking_delta', text: 'hmm' },
            { type: 'text_delta', text: 'Hel' },
            { type: 'thinking_delta', text: ' more' },
            { type: 'text_delta', text: 'lo' },
            { type: 'done', finishReason: 'stop', resolvedModelId: MODEL },
        ]);
    });

    it('emits whole functionCall parts as tool_call events with encounter ordinals', async () => {
        const adapter = createGeminiAdapter({
            callUpstream: async () =>
                attempt(
                    sseResponse([
                        chunk([
                            { functionCall: { name: 'web_search', args: { q: 'cats' } } },
                        ]),
                        chunk(
                            [
                                { functionCall: { id: 'fc-9', name: 'calc', args: {} } },
                                { text: 'done' },
                            ],
                            { finishReason: 'STOP' },
                        ),
                    ]),
                ),
            inStreamErrorCode: 'byok_upstream_error',
        });
        const events = await collect(adapter);
        expect(events).to.deep.equal([
            { type: 'tool_call', id: 'call_0', name: 'web_search', arguments: '{"q":"cats"}' },
            { type: 'tool_call', id: 'fc-9', name: 'calc', arguments: '{}' },
            { type: 'text_delta', text: 'done' },
            { type: 'done', finishReason: 'tool_use' },
        ]);
        expect(
            events.filter((event) => (event as { type: string }).type === 'tool_call_delta'),
        ).to.have.lengthOf(0);
    });

    it('captures thoughtSignature from functionCall parts onto the tool_call event', async () => {
        const adapter = createGeminiAdapter({
            callUpstream: async () =>
                attempt(
                    sseResponse([
                        chunk([
                            {
                                functionCall: { name: 'web_search', args: { q: 'cats' } },
                                thoughtSignature: 'sig-part',
                            },
                            {
                                functionCall: {
                                    name: 'calc',
                                    args: {},
                                    thoughtSignature: 'sig-inner',
                                },
                            },
                            { functionCall: { name: 'plain', args: {} } },
                        ],
                        { finishReason: 'STOP' }),
                    ]),
                ),
            inStreamErrorCode: 'byok_upstream_error',
        });
        const events = await collect(adapter);
        expect(events[0]).to.deep.equal({
            type: 'tool_call',
            id: 'call_0',
            name: 'web_search',
            arguments: '{"q":"cats"}',
            thoughtSignature: 'sig-part',
        });
        expect(events[1]).to.deep.include({ name: 'calc', thoughtSignature: 'sig-inner' });
        expect(events[2]).to.deep.equal({
            type: 'tool_call',
            id: 'call_2',
            name: 'plain',
            arguments: '{}',
        });
        expect((events[2] as Record<string, unknown>).thoughtSignature).to.equal(undefined);
        expect(events.at(-1)).to.deep.include({ type: 'done', finishReason: 'tool_use' });
    });

    it('skips nameless functionCall parts without counting them as tool use', async () => {
        const adapter = createGeminiAdapter({
            callUpstream: async () =>
                attempt(
                    sseResponse([
                        chunk([{ functionCall: { args: { q: 'cats' } } }], {
                            finishReason: 'STOP',
                        }),
                    ]),
                ),
            inStreamErrorCode: 'byok_upstream_error',
        });
        expect(await collect(adapter)).to.deep.equal([
            { type: 'done', finishReason: 'stop' },
        ]);
    });

    it('normalizes Gemini finish reasons', async () => {
        const cases: [string, string][] = [
            ['STOP', 'stop'],
            ['MAX_TOKENS', 'max_tokens'],
            ['SAFETY', 'other'],
            ['RECITATION', 'other'],
        ];
        for (const [raw, expected] of cases) {
            const adapter = createGeminiAdapter({
                callUpstream: async () =>
                    attempt(
                        sseResponse([chunk([{ text: 'x' }], { finishReason: raw })]),
                    ),
                inStreamErrorCode: 'byok_upstream_error',
            });
            const events = await collect(adapter);
            expect(events.at(-1), raw).to.deep.include({
                type: 'done',
                finishReason: expected,
            });
        }
    });

    it('emits the last usageMetadata once before done, including cached and thoughts', async () => {
        const adapter = createGeminiAdapter({
            callUpstream: async () =>
                attempt(
                    sseResponse([
                        chunk([{ text: 'a' }], {
                            usageMetadata: { promptTokenCount: 10 },
                        }),
                        chunk([{ text: 'b' }], {
                            finishReason: 'STOP',
                            usageMetadata: {
                                promptTokenCount: 12,
                                candidatesTokenCount: 5,
                                cachedContentTokenCount: 3,
                                thoughtsTokenCount: 2,
                                totalTokenCount: 19,
                            },
                        }),
                    ]),
                ),
            inStreamErrorCode: 'byok_upstream_error',
        });
        const events = await collect(adapter);
        expect(events).to.deep.equal([
            { type: 'text_delta', text: 'a' },
            { type: 'text_delta', text: 'b' },
            {
                type: 'usage',
                usage: { inputTokens: 12, outputTokens: 5, cachedTokens: 3, reasoningTokens: 2 },
            },
            { type: 'done', finishReason: 'stop' },
        ]);
    });

    it('errors instead of done when the stream truncates without a finishReason', async () => {
        const adapter = createGeminiAdapter({
            callUpstream: async () =>
                attempt(sseResponse([chunk([{ text: 'partial' }])])),
            inStreamErrorCode: 'byok_upstream_error',
        });
        expect(await collect(adapter)).to.deep.equal([
            { type: 'text_delta', text: 'partial' },
            { type: 'error', code: 'byok_upstream_error', message: 'Upstream provider error.' },
        ]);

        const bodyless = createGeminiAdapter({
            callUpstream: async () => attempt(new Response(null, { status: 200 })),
            inStreamErrorCode: 'byok_upstream_error',
        });
        expect(await collect(bodyless)).to.deep.equal([
            { type: 'error', code: 'byok_upstream_error', message: 'Upstream provider error.' },
        ]);
    });

    it('turns a promptFeedback blockReason into a terminal error', async () => {
        const adapter = createGeminiAdapter({
            callUpstream: async () =>
                attempt(
                    sseResponse([
                        { promptFeedback: { blockReason: 'SAFETY', safetyRatings: [] } },
                    ]),
                ),
            inStreamErrorCode: 'byok_upstream_error',
        });
        expect(await collect(adapter)).to.deep.equal([
            { type: 'error', code: 'byok_upstream_error', message: 'Prompt blocked (SAFETY).' },
        ]);
    });

    it('yields a redacted terminal error for an in-stream error chunk', async () => {
        const adapter = createGeminiAdapter({
            callUpstream: async () => ({
                response: sseResponse([
                    chunk([{ text: 'before' }]),
                    { error: { code: 429, message: 'key [REDACTED] quota' } },
                    chunk([{ text: 'after' }], { finishReason: 'STOP' }),
                ]),
                redact: (text) => text.split('[REDACTED]').join('[redacted]'),
            }),
            inStreamErrorCode: 'byok_upstream_error',
        });
        expect(await collect(adapter)).to.deep.equal([
            { type: 'text_delta', text: 'before' },
            { type: 'error', code: 'byok_upstream_error', message: 'key [redacted] quota' },
        ]);
    });

    it('throws GatewayUpstreamHttpError on a non-2xx response', async () => {
        const adapter = createGeminiAdapter({
            callUpstream: async () =>
                attempt(jsonResponse(400, { error: { message: 'bad request' } })),
            inStreamErrorCode: 'byok_upstream_error',
        });
        let caught: unknown;
        try {
            for await (const _event of adapter.streamTurn(serverRequest())) {
            }
        } catch (error) {
            caught = error;
        }
        expect(caught).to.be.instanceOf(GatewayUpstreamHttpError);
        expect((caught as GatewayUpstreamHttpError).response.status).to.equal(400);
    });

    it('accepts bare JSON SSE lines without a data: prefix', async () => {
        const raw =
            `${JSON.stringify(chunk([{ text: 'real' }]))}\n\n` +
            `${JSON.stringify(chunk([], { finishReason: 'STOP' }))}\n\n`;
        const adapter = createGeminiAdapter({
            callUpstream: async () =>
                attempt(
                    new Response(raw, {
                        status: 200,
                        headers: { 'Content-Type': 'text/event-stream' },
                    }),
                ),
            inStreamErrorCode: 'byok_upstream_error',
        });
        expect(await collect(adapter)).to.deep.equal([
            { type: 'text_delta', text: 'real' },
            { type: 'done', finishReason: 'stop' },
        ]);
    });
});
