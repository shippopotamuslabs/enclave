import { expect } from 'chai';
import 'mocha';
import {
    buildAnthropicBody,
    createAnthropicAdapter,
    joinAnthropicMessagesUrl,
    resolveAnthropicThinkingBudget,
    supportsAnthropicPromptCaching,
} from './anthropicAdapter';
import { GatewayUpstreamAttempt, GatewayUpstreamHttpError } from './gatewayBoundary';
import {
    parseEnclaveTurnRequestOrThrow,
    toServerTurnRequest,
} from './gatewayBoundary';
import { jsonResponse, sseResponse } from './httpTestFakes';

function attempt(response: Response): GatewayUpstreamAttempt {
    return { response, redact: (text) => text };
}

const MODEL = 'claude-sonnet-4-20250514';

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
    adapter: ReturnType<typeof createAnthropicAdapter>,
    request = serverRequest(),
) {
    const events: unknown[] = [];
    for await (const event of adapter.streamTurn(request)) {
        events.push(event);
    }
    return events;
}

function messageStart(usage: Record<string, unknown>, model = MODEL) {
    return {
        type: 'message_start',
        message: { id: 'msg-1', type: 'message', role: 'assistant', model, usage },
    };
}

function messageDelta(stopReason: string | null, usage: Record<string, unknown>) {
    return {
        type: 'message_delta',
        delta: { stop_reason: stopReason, stop_sequence: null },
        usage,
    };
}

describe('Anthropic adapter body (ENC-1502)', () => {
    it('builds system blocks with cache markers, tools, and sampling', () => {
        const body = buildAnthropicBody(
            serverRequest({
                systemPrompt: 'Be helpful.',
                messages: [
                    { role: 'system', content: 'Stay in scope.' },
                    { role: 'user', content: 'earlier' },
                    { role: 'assistant', content: 'checking' },
                    { role: 'user', content: 'live question' },
                ],
                tools: [
                    { name: 'z_tool', parameters: { type: 'object' } },
                    {
                        name: 'web_search',
                        description: 'Search.',
                        parameters: { type: 'object', properties: { q: { type: 'string' } } },
                    },
                ],
                temperature: 0.7,
                topP: 0.9,
                topK: 40,
                maxTokens: 2048,
            }),
        );
        expect(body.model).to.equal(MODEL);
        expect(body.stream).to.equal(true);
        expect(body.max_tokens).to.equal(2048);
        expect(body.system).to.deep.equal([
            { type: 'text', text: 'Be helpful.' },
            {
                type: 'text',
                text: 'Stay in scope.',
                cache_control: { type: 'ephemeral' },
            },
        ]);
        const messages = body.messages as Record<string, unknown>[];
        expect(messages).to.have.lengthOf(3);
        expect(messages[0]).to.deep.equal({
            role: 'user',
            content: [{ type: 'text', text: 'earlier' }],
        });
        expect(messages[1]).to.deep.equal({
            role: 'assistant',
            content: [
                { type: 'text', text: 'checking', cache_control: { type: 'ephemeral' } },
            ],
        });
        expect(messages[2]).to.deep.equal({
            role: 'user',
            content: [{ type: 'text', text: 'live question' }],
        });
        const tools = body.tools as Record<string, unknown>[];
        expect(tools.map((tool) => tool.name)).to.deep.equal(['web_search', 'z_tool']);
        expect(tools[0]).to.deep.equal({
            name: 'web_search',
            description: 'Search.',
            input_schema: { type: 'object', properties: { q: { type: 'string' } } },
        });
        expect(tools[1]).to.deep.equal({
            name: 'z_tool',
            input_schema: { type: 'object' },
            cache_control: { type: 'ephemeral' },
        });
        expect(body.temperature).to.equal(0.7);
        expect(body).to.not.have.property('top_p');
        expect(body.top_k).to.equal(40);
    });

    it('omits cache markers for models outside the historical allowlist', () => {
        expect(supportsAnthropicPromptCaching('anthropic/claude-sonnet-4-20250514')).to.equal(true);
        expect(supportsAnthropicPromptCaching('claude-haiku-4-5')).to.equal(true);
        expect(supportsAnthropicPromptCaching('some-other-model')).to.equal(false);
        const body = buildAnthropicBody(
            serverRequest({
                model: 'some-other-model',
                systemPrompt: 'Be helpful.',
                messages: [
                    { role: 'user', content: 'earlier' },
                    { role: 'assistant', content: 'checking' },
                    { role: 'user', content: 'live' },
                ],
                tools: [{ name: 'calc', parameters: { type: 'object' } }],
            }),
        );
        expect(JSON.stringify(body)).to.not.include('cache_control');
    });

    it('merges consecutive tool results and replays tool calls with parsed input', () => {
        const body = buildAnthropicBody(
            serverRequest({
                messages: [
                    { role: 'user', content: 'search please' },
                    {
                        role: 'assistant',
                        content: 'checking',
                        toolCalls: [
                            { id: 'toolu-1', name: 'web_search', arguments: '{"q":"cats"}' },
                            { id: 'toolu-2', name: 'calc', arguments: 'not json' },
                        ],
                    },
                    { role: 'tool', toolCallId: 'toolu-1', content: '{"results":[]}' },
                    { role: 'tool', toolCallId: 'toolu-2', content: '42' },
                    { role: 'user', content: 'and then?' },
                ],
            }),
        );
        const messages = body.messages as Record<string, unknown>[];
        expect(messages).to.have.lengthOf(3);
        expect(messages[1]).to.deep.equal({
            role: 'assistant',
            content: [
                { type: 'text', text: 'checking' },
                {
                    type: 'tool_use',
                    id: 'toolu-1',
                    name: 'web_search',
                    input: { q: 'cats' },
                },
                {
                    type: 'tool_use',
                    id: 'toolu-2',
                    name: 'calc',
                    input: {},
                    cache_control: { type: 'ephemeral' },
                },
            ],
        });
        expect(messages[2]).to.deep.equal({
            role: 'user',
            content: [
                { type: 'tool_result', tool_use_id: 'toolu-1', content: '{"results":[]}' },
                { type: 'tool_result', tool_use_id: 'toolu-2', content: '42' },
                { type: 'text', text: 'and then?' },
            ],
        });
    });

    it('merges consecutive same-role user messages into one wire message', () => {
        const body = buildAnthropicBody(
            serverRequest({
                messages: [
                    { role: 'user', content: 'one' },
                    { role: 'user', content: 'two' },
                ],
            }),
        );
        expect(body.messages).to.deep.equal([
            {
                role: 'user',
                content: [
                    { type: 'text', text: 'one' },
                    { type: 'text', text: 'two' },
                ],
            },
        ]);
    });

    it('builds image blocks from URL and base64 parts and prepends volatile text', () => {
        const body = buildAnthropicBody(
            serverRequest({
                volatileContext: 'Today is Tuesday.',
                messages: [
                    {
                        role: 'user',
                        parts: [
                            { type: 'text', text: 'What is this?' },
                            { type: 'image', url: 'https://example.com/cat.png' },
                            { type: 'image', data: 'aGVsbG8=', mimeType: 'image/jpeg' },
                            { type: 'image', data: 'data:image/webp;base64,d29ybGQ=' },
                        ],
                    },
                ],
            }),
        );
        const messages = body.messages as Record<string, unknown>[];
        expect(messages[0].content).to.deep.equal([
            { type: 'text', text: 'Today is Tuesday.\n\nWhat is this?' },
            { type: 'image', source: { type: 'url', url: 'https://example.com/cat.png' } },
            {
                type: 'image',
                source: { type: 'base64', media_type: 'image/jpeg', data: 'aGVsbG8=' },
            },
            {
                type: 'image',
                source: { type: 'base64', media_type: 'image/webp', data: 'd29ybGQ=' },
            },
        ]);
    });

    it('prepends volatile text to a string user message and appends when no user exists', () => {
        const withUser = buildAnthropicBody(
            serverRequest({
                volatileContext: '  volatile note  ',
                messages: [
                    { role: 'assistant', content: 'x' },
                    { role: 'user', content: 'live question' },
                ],
            }),
        );
        const withUserMessages = withUser.messages as Record<string, unknown>[];
        expect(withUserMessages).to.have.lengthOf(1);
        expect(withUserMessages[0].content).to.deep.equal([
            { type: 'text', text: 'volatile note\n\nlive question' },
        ]);

        const withoutUser = buildAnthropicBody(
            serverRequest({
                volatileContext: 'only this',
                messages: [{ role: 'assistant', content: 'x' }],
            }),
        );
        const withoutUserMessages = withoutUser.messages as Record<string, unknown>[];
        expect(withoutUserMessages.at(-1)).to.deep.equal({
            role: 'user',
            content: [{ type: 'text', text: 'only this' }],
        });
    });

    it('drops replayed reasoningContent (no signature in the boundary)', () => {
        const history = [
            {
                role: 'assistant',
                content: 'x',
                reasoningContent: 'hidden reasoning',
            },
            { role: 'user', content: 'hi' },
        ];
        for (const extra of [{}, { includeReasoningContent: true }]) {
            const body = buildAnthropicBody(serverRequest({ messages: history, ...extra }));
            expect(JSON.stringify(body)).to.not.include('"thinking"');
            expect(JSON.stringify(body)).to.not.include('hidden reasoning');
            expect(body.messages).to.deep.equal([
                { role: 'user', content: [{ type: 'text', text: 'hi' }] },
            ]);
        }
    });

    it('maps thinking budgets from effort and explicit budget (historical values)', () => {
        expect(resolveAnthropicThinkingBudget({})).to.equal(undefined);
        expect(resolveAnthropicThinkingBudget({ reasoningEffort: 'none' })).to.equal(undefined);
        expect(resolveAnthropicThinkingBudget({ reasoningEffort: 'low' })).to.equal(1024);
        expect(resolveAnthropicThinkingBudget({ reasoningEffort: 'medium' })).to.equal(1536);
        expect(resolveAnthropicThinkingBudget({ reasoningEffort: 'high' })).to.equal(2048);
        expect(resolveAnthropicThinkingBudget({ reasoningEffort: 'xhigh' })).to.equal(3072);
        expect(resolveAnthropicThinkingBudget({ reasoningBudget: 5000 })).to.equal(5000);
        expect(resolveAnthropicThinkingBudget({ reasoningBudget: 10 })).to.equal(1024);
        expect(resolveAnthropicThinkingBudget({ reasoningBudget: 0, reasoningEffort: 'low' })).to.equal(1024);
        expect(
            resolveAnthropicThinkingBudget({ reasoningBudget: 5000, reasoningEffort: 'low' }),
        ).to.equal(5000);
    });

    it('drops temperature/topP/topK while thinking is enabled and bumps max_tokens', () => {
        const body = buildAnthropicBody(
            serverRequest({
                temperature: 0.7,
                topP: 0.9,
                topK: 40,
                maxTokens: 512,
                reasoningEffort: 'low',
            }),
        );
        expect(body.thinking).to.deep.equal({ type: 'enabled', budget_tokens: 1024 });
        expect(body).to.not.have.property('temperature');
        expect(body).to.not.have.property('top_p');
        expect(body).to.not.have.property('top_k');
        expect(body.max_tokens).to.equal(5120);
    });

    it('enables thinking from an explicit budget alone and drops sampling there too', () => {
        const body = buildAnthropicBody(
            serverRequest({ temperature: 0.7, reasoningBudget: 2000 }),
        );
        expect(body.thinking).to.deep.equal({ type: 'enabled', budget_tokens: 2000 });
        expect(body).to.not.have.property('temperature');
        expect(body.max_tokens).to.equal(4096);
    });

    it('keeps sampling when thinking is absent or effort is none', () => {
        const absent = buildAnthropicBody(
            serverRequest({ temperature: 0.7, topP: 0.9, topK: 40 }),
        );
        expect(absent).to.not.have.property('thinking');
        expect(absent.temperature).to.equal(0.7);
        expect(absent).to.not.have.property('top_p');
        expect(absent.top_k).to.equal(40);

        const topPOnly = buildAnthropicBody(serverRequest({ topP: 0.9, topK: 40 }));
        expect(topPOnly).to.not.have.property('temperature');
        expect(topPOnly.top_p).to.equal(0.9);
        expect(topPOnly.top_k).to.equal(40);

        const none = buildAnthropicBody(
            serverRequest({ temperature: 0.7, reasoningEffort: 'none' }),
        );
        expect(none).to.not.have.property('thinking');
        expect(none.temperature).to.equal(0.7);
    });

    it('defaults max_tokens to 4096 and honors an explicit value', () => {
        expect(buildAnthropicBody(serverRequest()).max_tokens).to.equal(4096);
        expect(buildAnthropicBody(serverRequest({ maxTokens: 123 })).max_tokens).to.equal(123);
    });

    it('maps toolChoice to the Anthropic tool_choice shapes', () => {
        const tools = [{ name: 'calc', parameters: { type: 'object' } }];
        expect(
            buildAnthropicBody(serverRequest({ tools, toolChoice: 'auto' })).tool_choice,
        ).to.deep.equal({ type: 'auto' });
        expect(
            buildAnthropicBody(serverRequest({ tools, toolChoice: 'none' })).tool_choice,
        ).to.deep.equal({ type: 'none' });
        expect(
            buildAnthropicBody(serverRequest({ tools, toolChoice: 'required' })).tool_choice,
        ).to.deep.equal({ type: 'any' });
        expect(
            buildAnthropicBody(
                serverRequest({ tools, toolChoice: { type: 'function', name: 'calc' } }),
            ).tool_choice,
        ).to.deep.equal({ type: 'tool', name: 'calc' });
        expect(buildAnthropicBody(serverRequest({ tools }))).to.not.have.property('tool_choice');
    });

    it('downgrades forced tool_choice to auto while thinking is enabled', () => {
        const tools = [{ name: 'calc', parameters: { type: 'object' } }];
        const effort = { reasoningEffort: 'high' as const };
        expect(
            buildAnthropicBody(serverRequest({ tools, toolChoice: 'required', ...effort }))
                .thinking,
        ).to.deep.equal({ type: 'enabled', budget_tokens: 2048 });
        expect(
            buildAnthropicBody(serverRequest({ tools, toolChoice: 'required', ...effort }))
                .tool_choice,
        ).to.deep.equal({ type: 'auto' });
        expect(
            buildAnthropicBody(
                serverRequest({
                    tools,
                    toolChoice: { type: 'function', name: 'calc' },
                    ...effort,
                }),
            ).tool_choice,
        ).to.deep.equal({ type: 'auto' });
        expect(
            buildAnthropicBody(serverRequest({ tools, toolChoice: 'auto', ...effort }))
                .tool_choice,
        ).to.deep.equal({ type: 'auto' });
        expect(
            buildAnthropicBody(serverRequest({ tools, toolChoice: 'none', ...effort }))
                .tool_choice,
        ).to.deep.equal({ type: 'none' });
    });

    it('clamps temperature to [0, 1] at emission', () => {
        expect(buildAnthropicBody(serverRequest({ temperature: 1.5 })).temperature).to.equal(1);
        expect(buildAnthropicBody(serverRequest({ temperature: 0.7 })).temperature).to.equal(0.7);
    });

    it('drops leading assistant messages so the first wire message is user', () => {
        const body = buildAnthropicBody(
            serverRequest({
                model: 'some-other-model',
                messages: [
                    { role: 'assistant', content: 'stale opener' },
                    { role: 'user', content: 'hi' },
                    { role: 'assistant', content: 'ok' },
                    { role: 'user', content: 'next' },
                ],
            }),
        );
        expect(body.messages).to.deep.equal([
            { role: 'user', content: [{ type: 'text', text: 'hi' }] },
            { role: 'assistant', content: [{ type: 'text', text: 'ok' }] },
            { role: 'user', content: [{ type: 'text', text: 'next' }] },
        ]);
    });

    it('omits thinking when history contains a tool_use turn, keeps it for plain history', () => {
        const plain = buildAnthropicBody(
            serverRequest({ reasoningEffort: 'high', temperature: 0.7 }),
        );
        expect(plain.thinking).to.deep.equal({ type: 'enabled', budget_tokens: 2048 });
        expect(plain).to.not.have.property('temperature');

        const withToolUse = buildAnthropicBody(
            serverRequest({
                reasoningEffort: 'high',
                temperature: 0.7,
                messages: [
                    { role: 'user', content: 'search please' },
                    {
                        role: 'assistant',
                        content: 'checking',
                        toolCalls: [{ id: 'toolu-1', name: 'web_search', arguments: '{}' }],
                    },
                    { role: 'tool', toolCallId: 'toolu-1', content: 'done' },
                ],
            }),
        );
        expect(withToolUse).to.not.have.property('thinking');
        expect(withToolUse.temperature).to.equal(0.7);
    });

    it('omits tool_choice when tools are empty', () => {
        const body = buildAnthropicBody({
            model: MODEL,
            messages: [{ role: 'user', content: 'hi' }],
            tools: [],
            toolChoice: 'required',
            sampling: {},
            stream: true,
        });
        expect(body).to.not.have.property('tool_choice');
        expect(body).to.not.have.property('tools');
    });

    it('skips empty text parts in user and assistant messages', () => {
        const body = buildAnthropicBody(
            serverRequest({
                model: 'some-other-model',
                messages: [
                    {
                        role: 'user',
                        parts: [
                            { type: 'text', text: '' },
                            { type: 'text', text: 'hi' },
                        ],
                    },
                    {
                        role: 'assistant',
                        parts: [
                            { type: 'text', text: '' },
                            { type: 'text', text: 'ok' },
                        ],
                    },
                    { role: 'user', content: 'next' },
                ],
            }),
        );
        expect(body.messages).to.deep.equal([
            { role: 'user', content: [{ type: 'text', text: 'hi' }] },
            { role: 'assistant', content: [{ type: 'text', text: 'ok' }] },
            { role: 'user', content: [{ type: 'text', text: 'next' }] },
        ]);
    });

    it('drops leading orphan tool_result user messages until the first viable user', () => {
        const body = buildAnthropicBody(
            serverRequest({
                model: 'some-other-model',
                messages: [
                    {
                        role: 'assistant',
                        content: 'checking',
                        toolCalls: [{ id: 'toolu-1', name: 'calc', arguments: '{}' }],
                    },
                    { role: 'tool', toolCallId: 'toolu-1', content: '42' },
                    { role: 'assistant', content: 'mid' },
                    { role: 'user', content: 'hi' },
                ],
            }),
        );
        expect(body.messages).to.deep.equal([
            { role: 'user', content: [{ type: 'text', text: 'hi' }] },
        ]);
    });

    it('prepends volatile into the trailing tool_result user instead of the pre-breakpoint live user', () => {
        const body = buildAnthropicBody(
            serverRequest({
                volatileContext: 'volatile note',
                messages: [
                    { role: 'user', content: 'search please' },
                    {
                        role: 'assistant',
                        content: 'checking',
                        toolCalls: [{ id: 'toolu-1', name: 'web_search', arguments: '{}' }],
                    },
                    { role: 'tool', toolCallId: 'toolu-1', content: 'result' },
                ],
            }),
        );
        const messages = body.messages as Record<string, unknown>[];
        expect(messages).to.have.lengthOf(3);
        expect(messages[0].content).to.deep.equal([{ type: 'text', text: 'search please' }]);
        expect(messages[2].content).to.deep.equal([
            { type: 'text', text: 'volatile note' },
            { type: 'tool_result', tool_use_id: 'toolu-1', content: 'result' },
        ]);
    });

    it('falls back to a user message carrying system text for system-only history', () => {
        const body = buildAnthropicBody(
            serverRequest({
                systemPrompt: 'Prompt.',
                messages: [{ role: 'system', content: 'Only system.' }],
            }),
        );
        expect(body.messages).to.deep.equal([
            {
                role: 'user',
                content: [{ type: 'text', text: 'Prompt.\n\nOnly system.' }],
            },
        ]);
        const system = body.system as Record<string, unknown>[];
        expect(system.map((block) => block.text)).to.deep.equal(['Prompt.', 'Only system.']);
    });
});

describe('Anthropic messages URL join (ENC-1502)', () => {
    it('joins canonical, custom /v1, and bare bases exactly once', () => {
        expect(joinAnthropicMessagesUrl('https://api.anthropic.com/v1')).to.equal(
            'https://api.anthropic.com/v1/messages',
        );
        expect(joinAnthropicMessagesUrl('https://proxy.example.com/v1')).to.equal(
            'https://proxy.example.com/v1/messages',
        );
        expect(joinAnthropicMessagesUrl('https://proxy.example.com/v1/')).to.equal(
            'https://proxy.example.com/v1/messages',
        );
        expect(joinAnthropicMessagesUrl('https://proxy.example.com')).to.equal(
            'https://proxy.example.com/v1/messages',
        );
        expect(joinAnthropicMessagesUrl('https://proxy.example.com/')).to.equal(
            'https://proxy.example.com/v1/messages',
        );
        expect(joinAnthropicMessagesUrl('https://proxy.example.com/V1')).to.equal(
            'https://proxy.example.com/V1/messages',
        );
        expect(joinAnthropicMessagesUrl('https://proxy.example.com/api')).to.equal(
            'https://proxy.example.com/api/v1/messages',
        );
    });
});

describe('Anthropic adapter stream (ENC-1502)', () => {
    it('normalizes thinking, text, merged usage with cache reads, and done', async () => {
        const adapter = createAnthropicAdapter({
            callUpstream: async () =>
                attempt(
                    sseResponse([
                        messageStart({
                            input_tokens: 100,
                            output_tokens: 1,
                            cache_creation_input_tokens: 5,
                            cache_read_input_tokens: 40,
                        }),
                        { type: 'ping' },
                        {
                            type: 'content_block_start',
                            index: 0,
                            content_block: { type: 'thinking', thinking: 'hmm', signature: 'sig' },
                        },
                        {
                            type: 'content_block_delta',
                            index: 0,
                            delta: { type: 'thinking_delta', thinking: ' more' },
                        },
                        {
                            type: 'content_block_delta',
                            index: 0,
                            delta: { type: 'signature_delta', signature: 'sig' },
                        },
                        { type: 'content_block_stop', index: 0 },
                        {
                            type: 'content_block_start',
                            index: 1,
                            content_block: { type: 'text', text: 'Hel' },
                        },
                        {
                            type: 'content_block_delta',
                            index: 1,
                            delta: { type: 'text_delta', text: 'lo' },
                        },
                        { type: 'content_block_stop', index: 1 },
                        messageDelta('end_turn', { output_tokens: 50 }),
                        { type: 'message_stop' },
                    ]),
                ),
            inStreamErrorCode: 'byok_upstream_error',
        });
        const events = await collect(adapter);
        expect(events[0]).to.deep.equal({ type: 'thinking_delta', text: 'hmm' });
        expect(events[1]).to.deep.equal({ type: 'thinking_delta', text: ' more' });
        expect(events[2]).to.deep.equal({ type: 'text_delta', text: 'Hel' });
        expect(events[3]).to.deep.equal({ type: 'text_delta', text: 'lo' });
        expect(events[4]).to.deep.equal({
            type: 'usage',
            usage: { inputTokens: 100, outputTokens: 50, cachedTokens: 40 },
        });
        expect(events[5]).to.deep.include({
            type: 'done',
            finishReason: 'stop',
            resolvedModelId: MODEL,
        });
        expect(events).to.have.lengthOf(6);
    });

    it('extracts reasoning tokens from non-standard gateway usage fields (nested wins)', async () => {
        const topLevel = createAnthropicAdapter({
            callUpstream: async () =>
                attempt(
                    sseResponse([
                        messageStart({ input_tokens: 10, output_tokens: 1 }),
                        messageDelta('end_turn', {
                            output_tokens: 20,
                            reasoning_tokens: 7,
                        }),
                        { type: 'message_stop' },
                    ]),
                ),
            inStreamErrorCode: 'byok_upstream_error',
        });
        const topEvents = await collect(topLevel);
        expect(topEvents[0]).to.deep.equal({
            type: 'usage',
            usage: { inputTokens: 10, outputTokens: 20, reasoningTokens: 7 },
        });

        const nested = createAnthropicAdapter({
            callUpstream: async () =>
                attempt(
                    sseResponse([
                        messageStart({ input_tokens: 10, output_tokens: 1 }),
                        messageDelta('end_turn', {
                            output_tokens: 20,
                            reasoning_tokens: 7,
                            completion_tokens_details: { reasoning_tokens: 3 },
                        }),
                        { type: 'message_stop' },
                    ]),
                ),
            inStreamErrorCode: 'byok_upstream_error',
        });
        const nestedEvents = await collect(nested);
        expect(nestedEvents[0]).to.deep.equal({
            type: 'usage',
            usage: { inputTokens: 10, outputTokens: 20, reasoningTokens: 3 },
        });
    });

    it('keeps cache_read_input_tokens unclamped when it exceeds input_tokens', async () => {
        const adapter = createAnthropicAdapter({
            callUpstream: async () =>
                attempt(
                    sseResponse([
                        messageStart({
                            input_tokens: 10,
                            output_tokens: 1,
                            cache_read_input_tokens: 40,
                        }),
                        messageDelta('end_turn', { output_tokens: 5 }),
                        { type: 'message_stop' },
                    ]),
                ),
            inStreamErrorCode: 'byok_upstream_error',
        });
        const events = await collect(adapter);
        expect(events[0]).to.deep.equal({
            type: 'usage',
            usage: { inputTokens: 10, outputTokens: 5, cachedTokens: 40 },
        });
    });

    it('normalizes parallel tool calls with ordinals past a thinking block', async () => {
        const adapter = createAnthropicAdapter({
            callUpstream: async () =>
                attempt(
                    sseResponse([
                        messageStart({ input_tokens: 20, output_tokens: 1 }),
                        {
                            type: 'content_block_start',
                            index: 0,
                            content_block: { type: 'thinking', thinking: 'plan' },
                        },
                        { type: 'content_block_stop', index: 0 },
                        {
                            type: 'content_block_start',
                            index: 1,
                            content_block: {
                                type: 'tool_use',
                                id: 'toolu-1',
                                name: 'web_search',
                                input: {},
                            },
                        },
                        {
                            type: 'content_block_start',
                            index: 2,
                            content_block: {
                                type: 'tool_use',
                                id: 'toolu-2',
                                name: 'calc',
                                input: {},
                            },
                        },
                        {
                            type: 'content_block_delta',
                            index: 1,
                            delta: { type: 'input_json_delta', partial_json: '{"q"' },
                        },
                        {
                            type: 'content_block_delta',
                            index: 2,
                            delta: { type: 'input_json_delta', partial_json: '{}' },
                        },
                        {
                            type: 'content_block_delta',
                            index: 1,
                            delta: { type: 'input_json_delta', partial_json: ':"cats"}' },
                        },
                        { type: 'content_block_stop', index: 1 },
                        { type: 'content_block_stop', index: 2 },
                        messageDelta('tool_use', { output_tokens: 9 }),
                        { type: 'message_stop' },
                    ]),
                ),
            inStreamErrorCode: 'byok_upstream_error',
        });
        const events = await collect(adapter);
        const deltas = events.filter(
            (event) => (event as { type: string }).type === 'tool_call_delta',
        ) as Record<string, unknown>[];
        expect(deltas.map((event) => event.index)).to.deep.equal([0, 1, 0, 1, 0]);
        expect(deltas[0]).to.deep.include({ id: 'toolu-1', name: 'web_search' });
        expect(deltas[1]).to.deep.include({ id: 'toolu-2', name: 'calc' });
        const calls = events.filter((event) => (event as { type: string }).type === 'tool_call');
        expect(calls).to.deep.equal([
            { type: 'tool_call', id: 'toolu-1', name: 'web_search', arguments: '{"q":"cats"}' },
            { type: 'tool_call', id: 'toolu-2', name: 'calc', arguments: '{}' },
        ]);
        expect(events.at(-1)).to.deep.include({ type: 'done', finishReason: 'tool_use' });
    });

    it('normalizes finish reasons from message_delta stop_reason', async () => {
        const cases: [string | null, string][] = [
            ['end_turn', 'stop'],
            ['stop_sequence', 'stop'],
            ['tool_use', 'tool_use'],
            ['max_tokens', 'max_tokens'],
            ['pause_turn', 'other'],
            [null, 'other'],
        ];
        for (const [raw, expected] of cases) {
            const adapter = createAnthropicAdapter({
                callUpstream: async () =>
                    attempt(
                        sseResponse([
                            messageStart({ input_tokens: 3, output_tokens: 1 }),
                            messageDelta(raw, { output_tokens: 4 }),
                            { type: 'message_stop' },
                        ]),
                    ),
                inStreamErrorCode: 'byok_upstream_error',
            });
            const events = await collect(adapter);
            expect(events.at(-1), `stop_reason ${raw}`).to.deep.include({
                type: 'done',
                finishReason: expected,
            });
        }
    });

    it('yields a redacted terminal error for an SSE error event', async () => {
        const adapter = createAnthropicAdapter({
            callUpstream: async () => ({
                response: sseResponse([
                    {
                        type: 'content_block_delta',
                        index: 0,
                        delta: { type: 'text_delta', text: 'before' },
                    },
                    {
                        type: 'error',
                        error: { type: 'overloaded_error', message: 'key sk-secret-123 down' },
                    },
                    { type: 'message_stop' },
                ]),
                redact: (text) => text.split('sk-secret-123').join('[redacted]'),
            }),
            inStreamErrorCode: 'byok_upstream_error',
        });
        const events = await collect(adapter);
        expect(events).to.deep.equal([
            { type: 'text_delta', text: 'before' },
            { type: 'error', code: 'byok_upstream_error', message: 'key [redacted] down' },
        ]);
    });

    it('errors instead of done when the stream truncates without message_stop', async () => {
        const adapter = createAnthropicAdapter({
            callUpstream: async () =>
                attempt(
                    sseResponse([
                        {
                            type: 'content_block_delta',
                            index: 0,
                            delta: { type: 'text_delta', text: 'partial' },
                        },
                        messageDelta('end_turn', { output_tokens: 4 }),
                    ]),
                ),
            inStreamErrorCode: 'byok_upstream_error',
        });
        const events = await collect(adapter);
        expect(events).to.deep.equal([
            { type: 'text_delta', text: 'partial' },
            { type: 'error', code: 'byok_upstream_error', message: 'Upstream provider error.' },
        ]);

        const bodyless = createAnthropicAdapter({
            callUpstream: async () => attempt(new Response(null, { status: 200 })),
            inStreamErrorCode: 'byok_upstream_error',
        });
        expect(await collect(bodyless)).to.deep.equal([
            { type: 'error', code: 'byok_upstream_error', message: 'Upstream provider error.' },
        ]);
    });

    it('throws GatewayUpstreamHttpError on a non-2xx response', async () => {
        const adapter = createAnthropicAdapter({
            callUpstream: async () =>
                attempt(jsonResponse(529, { type: 'error', error: { message: 'overloaded' } })),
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
        expect((caught as GatewayUpstreamHttpError).response.status).to.equal(529);
    });

    it('parses signature_delta accumulation and redacted_thinking blocks cleanly', async () => {
        const adapter = createAnthropicAdapter({
            callUpstream: async () =>
                attempt(
                    sseResponse([
                        messageStart({ input_tokens: 10, output_tokens: 1 }),
                        {
                            type: 'content_block_start',
                            index: 0,
                            content_block: { type: 'thinking', thinking: 'plan' },
                        },
                        {
                            type: 'content_block_delta',
                            index: 0,
                            delta: { type: 'signature_delta', signature: 'sig-part-1' },
                        },
                        {
                            type: 'content_block_delta',
                            index: 0,
                            delta: { type: 'signature_delta', signature: 'sig-part-2' },
                        },
                        { type: 'content_block_stop', index: 0 },
                        {
                            type: 'content_block_start',
                            index: 1,
                            content_block: { type: 'redacted_thinking', data: 'opaque-redacted' },
                        },
                        { type: 'content_block_stop', index: 1 },
                        {
                            type: 'content_block_start',
                            index: 2,
                            content_block: { type: 'text', text: 'done' },
                        },
                        { type: 'content_block_stop', index: 2 },
                        messageDelta('end_turn', { output_tokens: 3 }),
                        { type: 'message_stop' },
                    ]),
                ),
            inStreamErrorCode: 'byok_upstream_error',
        });
        const events = await collect(adapter);
        expect(events[0]).to.deep.equal({ type: 'thinking_delta', text: 'plan' });
        expect(events[1]).to.deep.equal({ type: 'text_delta', text: 'done' });
        expect(events.at(-1)).to.deep.include({ type: 'done', finishReason: 'stop' });
        expect(JSON.stringify(events)).to.not.include('opaque-redacted');
        expect(JSON.stringify(events)).to.not.include('sig-part');
    });

    it('emits {} arguments for a zero-arg tool call with no input deltas', async () => {
        const adapter = createAnthropicAdapter({
            callUpstream: async () =>
                attempt(
                    sseResponse([
                        messageStart({ input_tokens: 5, output_tokens: 1 }),
                        {
                            type: 'content_block_start',
                            index: 0,
                            content_block: { type: 'tool_use', id: 'toolu-0', name: 'ping', input: {} },
                        },
                        { type: 'content_block_stop', index: 0 },
                        messageDelta('tool_use', { output_tokens: 2 }),
                        { type: 'message_stop' },
                    ]),
                ),
            inStreamErrorCode: 'byok_upstream_error',
        });
        const events = await collect(adapter);
        const calls = events.filter((event) => (event as { type: string }).type === 'tool_call');
        expect(calls).to.deep.equal([
            { type: 'tool_call', id: 'toolu-0', name: 'ping', arguments: '{}' },
        ]);
    });

    it('ignores null and non-numeric delta usage fields when merging', async () => {
        const adapter = createAnthropicAdapter({
            callUpstream: async () =>
                attempt(
                    sseResponse([
                        messageStart({ input_tokens: 100, output_tokens: 1 }),
                        messageDelta('end_turn', {
                            input_tokens: null,
                            output_tokens: 50,
                            cache_read_input_tokens: 'many',
                        }),
                        { type: 'message_stop' },
                    ]),
                ),
            inStreamErrorCode: 'byok_upstream_error',
        });
        const events = await collect(adapter);
        expect(events[0]).to.deep.equal({
            type: 'usage',
            usage: { inputTokens: 100, outputTokens: 50 },
        });
    });

    it('ignores SSE event: lines, ping, and unknown event types', async () => {
        const raw =
            'event: ping\n' +
            'data: {"type":"ping"}\n\n' +
            'event: content_block_delta\n' +
            'data: {"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":"real"}}\n\n' +
            'data: {"type":"mystery","delta":{"text":"noise"}}\n\n' +
            `data: ${JSON.stringify(messageDelta('end_turn', { output_tokens: 2 }))}\n\n` +
            'data: {"type":"message_stop"}\n\n';
        const adapter = createAnthropicAdapter({
            callUpstream: async () =>
                attempt(
                    new Response(raw, {
                        status: 200,
                        headers: { 'Content-Type': 'text/event-stream' },
                    }),
                ),
            inStreamErrorCode: 'byok_upstream_error',
        });
        const events = await collect(adapter);
        expect(events[0]).to.deep.equal({ type: 'text_delta', text: 'real' });
        expect(events.at(-1)).to.deep.include({ type: 'done', finishReason: 'stop' });
        expect(JSON.stringify(events)).to.not.include('noise');
    });
});
