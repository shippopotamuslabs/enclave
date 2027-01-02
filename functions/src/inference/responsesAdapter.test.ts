import { expect } from 'chai';
import 'mocha';
import {
    buildResponsesBody,
    buildResponsesSessionHeaders,
    createResponsesAdapter,
    RESPONSES_SESSION_HEADER,
} from './responsesAdapter';
import { GatewayUpstreamAttempt, GatewayUpstreamHttpError } from './chatCompletionsAdapter';
import {
    parseEnclaveTurnRequestOrThrow,
    ServerTurnRequest,
    toServerTurnRequest,
} from './gatewayBoundary';
import { jsonResponse, sseResponse } from './httpTestFakes';

function attempt(response: Response): GatewayUpstreamAttempt {
    return { response, redact: (text) => text };
}

function serverRequest(overrides: Record<string, unknown> = {}) {
    return toServerTurnRequest(
        parseEnclaveTurnRequestOrThrow({
            model: 'gpt-5',
            messages: [{ role: 'user', content: 'hi' }],
            stream: true,
            ...overrides,
        }),
    );
}

async function collect(
    adapter: ReturnType<typeof createResponsesAdapter>,
    request = serverRequest(),
) {
    const events: unknown[] = [];
    for await (const event of adapter.streamTurn(request)) {
        events.push(event);
    }
    return events;
}

const COMPLETED = {
    type: 'response.completed',
    response: {
        id: 'resp-1',
        model: 'gpt-5',
        status: 'completed',
        output: [],
        usage: {
            input_tokens: 12,
            output_tokens: 7,
            input_tokens_details: { cached_tokens: 3 },
            output_tokens_details: { reasoning_tokens: 2 },
        },
    },
};

describe('Responses adapter body (ENC-1501)', () => {
    it('builds instructions, input items, tools, sampling, and volatile prepend', () => {
        const request = serverRequest({
            systemPrompt: 'Be helpful.',
            volatileContext: 'Today is Tuesday.',
            messages: [
                { role: 'system', content: 'Stay in scope.' },
                { role: 'user', content: 'earlier' },
                {
                    role: 'assistant',
                    content: 'checking',
                    reasoningContent: 'hidden reasoning',
                    toolCalls: [{ id: 'call-1', name: 'web_search', arguments: '{"q":"cats"}' }],
                },
                { role: 'tool', toolCallId: 'call-1', content: '{"results":[]}' },
                {
                    role: 'user',
                    parts: [
                        { type: 'text', text: 'What is this?' },
                        { type: 'image', url: 'https://example.com/cat.png' },
                        { type: 'image', data: 'aGVsbG8=', mimeType: 'image/jpeg' },
                    ],
                },
            ],
            tools: [
                { name: 'z_tool', parameters: { type: 'object' } },
                { name: 'web_search', description: 'Search.', parameters: { type: 'object' } },
            ],
            toolChoice: { type: 'function', name: 'web_search' },
            temperature: 0.7,
            topP: 0.9,
            topK: 40,
            maxTokens: 2048,
            reasoningEffort: 'high',
            includeReasoningContent: true,
            openRouterRouting: { order: ['openai'], dataCollection: 'deny' },
        });
        const body = buildResponsesBody(request);
        expect(body.instructions).to.equal('Be helpful.');
        expect(body.model).to.equal('gpt-5');
        expect(body.stream).to.equal(true);
        const input = body.input as Record<string, unknown>[];
        expect(input[0]).to.deep.equal({
            role: 'system',
            content: [{ type: 'input_text', text: 'Stay in scope.' }],
        });
        expect(input[1]).to.deep.equal({
            role: 'user',
            content: [{ type: 'input_text', text: 'earlier' }],
        });
        expect(input.some((item) => item.type === 'reasoning')).to.equal(false);
        expect(input[2]).to.deep.equal({
            role: 'assistant',
            content: [{ type: 'output_text', text: 'checking' }],
        });
        expect(input[3]).to.deep.equal({
            type: 'function_call',
            call_id: 'call-1',
            name: 'web_search',
            arguments: '{"q":"cats"}',
        });
        expect(input[4]).to.deep.equal({
            type: 'function_call_output',
            call_id: 'call-1',
            output: '{"results":[]}',
        });
        const lastUserContent = input[5].content as Record<string, unknown>[];
        expect(lastUserContent[0]).to.deep.equal({
            type: 'input_text',
            text: 'Today is Tuesday.\n\nWhat is this?',
        });
        expect(lastUserContent[1]).to.deep.equal({
            type: 'input_image',
            image_url: 'https://example.com/cat.png',
        });
        expect(lastUserContent[2]).to.deep.equal({
            type: 'input_image',
            image_url: 'data:image/jpeg;base64,aGVsbG8=',
        });
        const tools = body.tools as Record<string, unknown>[];
        expect(tools.map((tool) => tool.name)).to.deep.equal(['web_search', 'z_tool']);
        expect(tools[0]).to.deep.equal({
            type: 'function',
            name: 'web_search',
            description: 'Search.',
            parameters: { type: 'object' },
        });
        expect(body).to.not.have.property('strict');
        expect(body.tool_choice).to.deep.equal({ type: 'function', name: 'web_search' });
        expect(body).to.deep.include({
            max_output_tokens: 2048,
            store: false,
        });
        expect(body).to.not.have.property('temperature');
        expect(body).to.not.have.property('top_p');
        expect(body).to.not.have.property('prompt_cache_key');
        expect(body.reasoning).to.deep.equal({ effort: 'high', summary: 'concise' });
        expect(body).to.not.have.property('top_k');
        expect(body).to.not.have.property('provider');
    });

    it('prepends volatile text to a string user message and appends when no user exists', () => {
        const withUser = buildResponsesBody(
            serverRequest({
                volatileContext: '  volatile note  ',
                messages: [
                    { role: 'assistant', content: 'x', reasoningContent: 'secret chain' },
                    { role: 'user', content: 'live question' },
                ],
            }),
        );
        const withUserInput = withUser.input as Record<string, unknown>[];
        expect(withUserInput[0]).to.deep.equal({
            role: 'assistant',
            content: [{ type: 'output_text', text: 'x' }],
        });
        expect(withUserInput[1]).to.deep.equal({
            role: 'user',
            content: [{ type: 'input_text', text: 'volatile note\n\nlive question' }],
        });

        const withoutUser = buildResponsesBody(
            serverRequest({
                volatileContext: 'only this',
                messages: [{ role: 'assistant', content: 'x' }],
            }),
        );
        const withoutUserInput = withoutUser.input as Record<string, unknown>[];
        expect(withoutUserInput.at(-1)).to.deep.equal({
            role: 'user',
            content: [{ type: 'input_text', text: 'only this' }],
        });
    });

    it('never emits synthetic reasoning items on replay', () => {
        for (const includeReasoningContent of [undefined, true] as const) {
            const body = buildResponsesBody(
                serverRequest({
                    includeReasoningContent,
                    messages: [
                        { role: 'assistant', content: 'x', reasoningContent: 'secret chain' },
                        { role: 'user', content: 'hi' },
                    ],
                }),
            );
            const input = body.input as Record<string, unknown>[];
            expect(input.some((item) => item.type === 'reasoning')).to.equal(false);
            expect(input[0]).to.deep.equal({
                role: 'assistant',
                content: [{ type: 'output_text', text: 'x' }],
            });
        }
    });

    it('skips image parts on assistant messages', () => {
        const body = buildResponsesBody(
            serverRequest({
                messages: [
                    {
                        role: 'assistant',
                        content: 'looking',
                        parts: [{ type: 'image', url: 'https://example.com/cat.png' }],
                    },
                    { role: 'user', content: 'hi' },
                ],
            }),
        );
        expect(JSON.stringify(body.input)).to.not.include('input_image');
        const input = body.input as Record<string, unknown>[];
        expect(input[0]).to.deep.equal({
            role: 'assistant',
            content: [{ type: 'output_text', text: 'looking' }],
        });
    });

    it('sets store false and prompt_cache_key from a valid threadId only', () => {
        const withThread = buildResponsesBody(serverRequest({ threadId: 'ses_abc-123' }));
        expect(withThread.store).to.equal(false);
        expect(withThread.prompt_cache_key).to.equal('ses_abc-123');

        const badThread = buildResponsesBody(serverRequest({ threadId: 'has space' }));
        expect(badThread.store).to.equal(false);
        expect(badThread).to.not.have.property('prompt_cache_key');

        const absent = buildResponsesBody(serverRequest());
        expect(absent).to.not.have.property('prompt_cache_key');
    });

    it('drops temperature and top_p when reasoning is enabled, keeps them when none', () => {
        const effort = buildResponsesBody(
            serverRequest({ reasoningEffort: 'high', temperature: 0.7, topP: 0.9 }),
        );
        expect(effort).to.not.have.property('temperature');
        expect(effort).to.not.have.property('top_p');
        expect(effort.reasoning).to.deep.equal({ effort: 'high', summary: 'concise' });

        const budget = buildResponsesBody(
            serverRequest({ reasoningBudget: 1024, temperature: 0.7, topP: 0.9 }),
        );
        expect(budget).to.not.have.property('temperature');
        expect(budget).to.not.have.property('top_p');
        expect(budget).to.not.have.property('reasoning');

        const none = buildResponsesBody(
            serverRequest({ reasoningEffort: 'none', temperature: 0.7, topP: 0.9 }),
        );
        expect(none).to.not.have.property('reasoning');
        expect(none.temperature).to.equal(0.7);
        expect(none.top_p).to.equal(0.9);
    });

    it('omits tool_choice when no tools are declared', () => {
        const body = buildResponsesBody(serverRequest({ toolChoice: 'auto' }));
        expect(body).to.not.have.property('tool_choice');
        expect(body).to.not.have.property('tools');
    });

    it('emits no empty assistant message for a tool-calls-only turn', () => {
        const literal: ServerTurnRequest = {
            model: 'gpt-5',
            messages: [
                { role: 'assistant', toolCalls: [{ id: 'call-9', name: 'calc', arguments: '{}' }] },
                { role: 'tool', toolCallId: 'call-9', content: '' },
                { role: 'user', content: 'next' },
            ],
            tools: [],
            sampling: {},
            stream: true,
        };
        const body = buildResponsesBody(literal);
        const input = body.input as Record<string, unknown>[];
        expect(input[0]).to.deep.equal({
            type: 'function_call',
            call_id: 'call-9',
            name: 'calc',
            arguments: '{}',
        });
        expect(input[1]).to.deep.equal({
            type: 'function_call_output',
            call_id: 'call-9',
            output: '{}',
        });
    });

    it('maps toolChoice strings and reasoning effort none', () => {
        for (const choice of ['auto', 'none', 'required'] as const) {
            const body = buildResponsesBody(
                serverRequest({
                    tools: [{ name: 'calc', parameters: { type: 'object' } }],
                    toolChoice: choice,
                }),
            );
            expect(body.tool_choice).to.equal(choice);
        }
        const noneBody = buildResponsesBody(serverRequest({ reasoningEffort: 'none' }));
        expect(noneBody).to.not.have.property('reasoning');
        const absentBody = buildResponsesBody(serverRequest());
        expect(absentBody).to.not.have.property('reasoning');
        expect(absentBody).to.not.have.property('instructions');
        expect(absentBody).to.not.have.property('tools');
    });
});

describe('Responses session header (ENC-1501)', () => {
    it('accepts safe thread ids and rejects everything else', () => {
        expect(buildResponsesSessionHeaders({ threadId: 'ses_abc-123' })).to.deep.equal({
            [RESPONSES_SESSION_HEADER]: 'ses_abc-123',
        });
        expect(
            buildResponsesSessionHeaders({ threadId: '550e8400-e29b-41d4-a716-446655440000' }),
        ).to.deep.equal({
            [RESPONSES_SESSION_HEADER]: '550e8400-e29b-41d4-a716-446655440000',
        });
        expect(buildResponsesSessionHeaders({})).to.deep.equal({});
        expect(buildResponsesSessionHeaders({ threadId: undefined })).to.deep.equal({});
        expect(buildResponsesSessionHeaders({ threadId: '' })).to.deep.equal({});
        expect(buildResponsesSessionHeaders({ threadId: 'has space' })).to.deep.equal({});
        expect(buildResponsesSessionHeaders({ threadId: 'bad\r\nInjected: 1' })).to.deep.equal({});
        expect(buildResponsesSessionHeaders({ threadId: 'bad\u0001id' })).to.deep.equal({});
        expect(buildResponsesSessionHeaders({ threadId: '-leading-dash' })).to.deep.equal({});
        expect(buildResponsesSessionHeaders({ threadId: 't'.repeat(257) })).to.deep.equal({});
        expect(buildResponsesSessionHeaders({ threadId: 't'.repeat(256) })).to.deep.equal({
            [RESPONSES_SESSION_HEADER]: 't'.repeat(256),
        });
        expect(
            buildResponsesSessionHeaders(
                { threadId: 'ses_abc-123' },
                { customBaseUrl: false },
            ),
        ).to.deep.equal({});
        expect(
            buildResponsesSessionHeaders(
                { threadId: 'ses_abc-123' },
                { customBaseUrl: true },
            ),
        ).to.deep.equal({ [RESPONSES_SESSION_HEADER]: 'ses_abc-123' });
    });
});

describe('Responses adapter stream (ENC-1501)', () => {
    it('normalizes text, reasoning summary, usage, and done', async () => {
        const adapter = createResponsesAdapter({
            callUpstream: async () => attempt(sseResponse([
                    { type: 'response.created', response: { model: 'gpt-5', status: 'in_progress' } },
                    { type: 'response.reasoning_summary_text.delta', delta: 'thinking...' },
                    { type: 'response.output_text.delta', delta: 'Hel' },
                    { type: 'response.output_text.delta', delta: 'lo' },
                    COMPLETED,
                ])),
            inStreamErrorCode: 'byok_upstream_error',
        });
        const events = await collect(adapter);
        expect(events[0]).to.deep.equal({ type: 'thinking_delta', text: 'thinking...' });
        expect(events[1]).to.deep.equal({ type: 'text_delta', text: 'Hel' });
        expect(events[2]).to.deep.equal({ type: 'text_delta', text: 'lo' });
        expect(events[3]).to.deep.equal({
            type: 'usage',
            usage: { inputTokens: 12, outputTokens: 7, cachedTokens: 3, reasoningTokens: 2 },
        });
        expect(events[4]).to.deep.include({
            type: 'done',
            finishReason: 'stop',
            resolvedModelId: 'gpt-5',
        });
        expect(events).to.have.lengthOf(5);
    });

    it('normalizes parallel function calls with finals at output_item.done or completion', async () => {
        const adapter = createResponsesAdapter({
            callUpstream: async () => attempt(sseResponse([
                    {
                        type: 'response.output_item.added',
                        output_index: 0,
                        item: { id: 'fc-1', type: 'function_call', call_id: 'call-1', name: 'web_search', arguments: '' },
                    },
                    {
                        type: 'response.output_item.added',
                        output_index: 1,
                        item: { id: 'fc-2', type: 'function_call', call_id: 'call-2', name: 'calc', arguments: '' },
                    },
                    { type: 'response.function_call_arguments.delta', output_index: 0, item_id: 'fc-1', delta: '{"q"' },
                    { type: 'response.function_call_arguments.delta', output_index: 1, item_id: 'fc-2', delta: '{}' },
                    { type: 'response.function_call_arguments.delta', output_index: 0, item_id: 'fc-1', delta: ':"cats"}' },
                    {
                        type: 'response.output_item.done',
                        output_index: 0,
                        item: { id: 'fc-1', type: 'function_call', call_id: 'call-1', name: 'web_search', arguments: '{"q":"cats"}' },
                    },
                    {
                        type: 'response.completed',
                        response: {
                            model: 'gpt-5',
                            status: 'completed',
                            output: [
                                { id: 'fc-1', type: 'function_call', call_id: 'call-1', name: 'web_search', arguments: '{"q":"cats"}' },
                                { id: 'fc-2', type: 'function_call', call_id: 'call-2', name: 'calc', arguments: '{}' },
                            ],
                            usage: { input_tokens: 20, output_tokens: 9 },
                        },
                    },
                ])),
            inStreamErrorCode: 'byok_upstream_error',
        });
        const events = await collect(adapter);
        const deltas = events.filter(
            (event) => (event as { type: string }).type === 'tool_call_delta',
        ) as Record<string, unknown>[];
        expect(deltas.map((event) => event.index)).to.deep.equal([0, 1, 0, 1, 0]);
        expect(deltas[0]).to.deep.include({ id: 'call-1', name: 'web_search' });
        expect(deltas[1]).to.deep.include({ id: 'call-2', name: 'calc' });
        const calls = events.filter(
            (event) => (event as { type: string }).type === 'tool_call',
        );
        expect(calls).to.deep.equal([
            { type: 'tool_call', id: 'call-1', name: 'web_search', arguments: '{"q":"cats"}' },
            { type: 'tool_call', id: 'call-2', name: 'calc', arguments: '{}' },
        ]);
        expect(events.at(-1)).to.deep.include({ type: 'done', finishReason: 'tool_use' });
    });

    it('finishes max_tokens with usage on incomplete max_output_tokens', async () => {
        const adapter = createResponsesAdapter({
            callUpstream: async () => attempt(sseResponse([
                    { type: 'response.output_text.delta', delta: 'partial' },
                    {
                        type: 'response.incomplete',
                        response: {
                            model: 'gpt-5',
                            status: 'incomplete',
                            incomplete_details: { reason: 'max_output_tokens' },
                            usage: { input_tokens: 5, output_tokens: 100 },
                        },
                    },
                ])),
            inStreamErrorCode: 'byok_upstream_error',
        });
        const events = await collect(adapter);
        expect(events).to.deep.equal([
            { type: 'text_delta', text: 'partial' },
            { type: 'usage', usage: { inputTokens: 5, outputTokens: 100 } },
            { type: 'done', finishReason: 'max_tokens', resolvedModelId: 'gpt-5' },
        ]);
    });

    it('finishes other on incomplete content_filter and errors on other reasons', async () => {
        const filtered = createResponsesAdapter({
            callUpstream: async () => attempt(sseResponse([
                    { type: 'response.output_text.delta', delta: 'partial' },
                    {
                        type: 'response.incomplete',
                        response: {
                            model: 'gpt-5',
                            status: 'incomplete',
                            incomplete_details: { reason: 'content_filter' },
                            usage: { input_tokens: 5, output_tokens: 3 },
                        },
                    },
                ])),
            inStreamErrorCode: 'byok_upstream_error',
        });
        expect(await collect(filtered)).to.deep.equal([
            { type: 'text_delta', text: 'partial' },
            { type: 'usage', usage: { inputTokens: 5, outputTokens: 3 } },
            { type: 'done', finishReason: 'other', resolvedModelId: 'gpt-5' },
        ]);

        const other = createResponsesAdapter({
            callUpstream: async () => attempt(sseResponse([
                    { type: 'response.output_text.delta', delta: 'partial' },
                    {
                        type: 'response.incomplete',
                        response: {
                            model: 'gpt-5',
                            status: 'incomplete',
                            incomplete_details: { reason: 'unknown_reason' },
                        },
                    },
                ])),
            inStreamErrorCode: 'byok_upstream_error',
        });
        expect(await collect(other)).to.deep.equal([
            { type: 'text_delta', text: 'partial' },
            { type: 'error', code: 'byok_upstream_error', message: 'Upstream provider error.' },
        ]);
    });

    it('preserves the redacted provider message on response.failed', async () => {
        const adapter = createResponsesAdapter({
            callUpstream: async () => ({
                response: sseResponse([
                    { type: 'response.output_text.delta', delta: 'before' },
                    {
                        type: 'response.failed',
                        response: {
                            model: 'gpt-5',
                            status: 'failed',
                            error: { code: 'server_error', message: 'secret provider detail' },
                        },
                    },
                ]),
                redact: (text: string) => text.split('secret').join('[redacted]'),
            }),
            inStreamErrorCode: 'byok_upstream_error',
        });
        const events = await collect(adapter);
        expect(events).to.deep.equal([
            { type: 'text_delta', text: 'before' },
            { type: 'error', code: 'byok_upstream_error', message: '[redacted] provider detail' },
        ]);
        expect(JSON.stringify(events)).to.not.include('secret provider detail');
    });

    it('preserves the provider message on response.error', async () => {
        const adapter = createResponsesAdapter({
            callUpstream: async () => attempt(sseResponse([
                    { type: 'response.error', code: 'overloaded', message: 'try later', param: null },
                ])),
            inStreamErrorCode: 'provided_upstream_error',
        });
        const events = await collect(adapter);
        expect(events).to.deep.equal([
            { type: 'error', code: 'provided_upstream_error', message: 'try later' },
        ]);
    });

    it('errors instead of done when the stream truncates without a terminal event', async () => {
        const adapter = createResponsesAdapter({
            callUpstream: async () =>
                attempt(sseResponse([{ type: 'response.output_text.delta', delta: 'partial' }])),
            inStreamErrorCode: 'byok_upstream_error',
        });
        const events = await collect(adapter);
        expect(events).to.deep.equal([
            { type: 'text_delta', text: 'partial' },
            { type: 'error', code: 'byok_upstream_error', message: 'Upstream provider error.' },
        ]);

        const bodyless = createResponsesAdapter({
            callUpstream: async () => attempt(new Response(null, { status: 200 })),
            inStreamErrorCode: 'provided_upstream_error',
        });
        expect(await collect(bodyless)).to.deep.equal([
            { type: 'error', code: 'provided_upstream_error', message: 'Upstream provider error.' },
        ]);
    });

    it('ignores SSE event: lines and unknown event types', async () => {
        const raw =
            'event: response.output_text.delta\n' +
            'data: {"type":"response.output_text.delta","delta":"real"}\n\n' +
            'event: response.mystery\n' +
            'data: {"type":"response.mystery","delta":"noise"}\n\n' +
            `data: ${JSON.stringify(COMPLETED)}\n\n`;
        const adapter = createResponsesAdapter({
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

    it('throws the shared GatewayUpstreamHttpError on a non-2xx response', async () => {
        const adapter = createResponsesAdapter({
            callUpstream: async () => attempt(jsonResponse(404, { error: { message: 'no' } })),
            inStreamErrorCode: 'byok_upstream_error',
        });
        let caught: unknown;
        try {
            await collect(adapter);
        } catch (error) {
            caught = error;
        }
        expect(caught).to.be.instanceOf(GatewayUpstreamHttpError);
        expect((caught as GatewayUpstreamHttpError).response.status).to.equal(404);
    });

    it('emits tool calls seen only in the completed output array (ENC-1501 chomp)', async () => {
        const adapter = createResponsesAdapter({
            callUpstream: async () => attempt(sseResponse([
                    {
                        type: 'response.completed',
                        response: {
                            model: 'gpt-5',
                            status: 'completed',
                            output: [
                                { id: 'fc-1', type: 'function_call', call_id: 'call-1', name: 'web_search', arguments: '{"q":"cats"}' },
                            ],
                            usage: { input_tokens: 10, output_tokens: 5 },
                        },
                    },
                ])),
            inStreamErrorCode: 'byok_upstream_error',
        });
        const events = await collect(adapter);
        expect(events).to.deep.equal([
            { type: 'tool_call', id: 'call-1', name: 'web_search', arguments: '{"q":"cats"}' },
            { type: 'usage', usage: { inputTokens: 10, outputTokens: 5 } },
            { type: 'done', finishReason: 'tool_use', resolvedModelId: 'gpt-5' },
        ]);
    });

    it('indexes tool-call deltas by function-call ordinal, not output_index (ENC-1501 chomp)', async () => {
        const adapter = createResponsesAdapter({
            callUpstream: async () => attempt(sseResponse([
                    {
                        type: 'response.output_item.added',
                        output_index: 0,
                        item: { id: 'rs-1', type: 'reasoning', summary: [] },
                    },
                    { type: 'response.reasoning_summary_text.delta', item_id: 'rs-1', output_index: 0, delta: 'thinking' },
                    {
                        type: 'response.output_item.added',
                        output_index: 1,
                        item: { id: 'fc-1', type: 'function_call', call_id: 'call-1', name: 'web_search', arguments: '' },
                    },
                    {
                        type: 'response.output_item.added',
                        output_index: 2,
                        item: { id: 'fc-2', type: 'function_call', call_id: 'call-2', name: 'calc', arguments: '' },
                    },
                    { type: 'response.function_call_arguments.delta', output_index: 1, item_id: 'fc-1', delta: '{"q":"cats"}' },
                    { type: 'response.function_call_arguments.delta', output_index: 2, item_id: 'fc-2', delta: '{}' },
                    {
                        type: 'response.completed',
                        response: {
                            model: 'gpt-5',
                            status: 'completed',
                            output: [
                                { id: 'rs-1', type: 'reasoning', summary: [] },
                                { id: 'fc-1', type: 'function_call', call_id: 'call-1', name: 'web_search', arguments: '{"q":"cats"}' },
                                { id: 'fc-2', type: 'function_call', call_id: 'call-2', name: 'calc', arguments: '{}' },
                            ],
                            usage: { input_tokens: 20, output_tokens: 9 },
                        },
                    },
                ])),
            inStreamErrorCode: 'byok_upstream_error',
        });
        const events = await collect(adapter);
        expect(events[0]).to.deep.equal({ type: 'thinking_delta', text: 'thinking' });
        const deltas = events.filter(
            (event) => (event as { type: string }).type === 'tool_call_delta',
        ) as Record<string, unknown>[];
        expect(deltas.map((event) => event.index)).to.deep.equal([0, 1, 0, 1]);
        expect(deltas[0]).to.deep.include({ id: 'call-1', name: 'web_search' });
        expect(deltas[1]).to.deep.include({ id: 'call-2', name: 'calc' });
        const calls = events.filter(
            (event) => (event as { type: string }).type === 'tool_call',
        );
        expect(calls).to.deep.equal([
            { type: 'tool_call', id: 'call-1', name: 'web_search', arguments: '{"q":"cats"}' },
            { type: 'tool_call', id: 'call-2', name: 'calc', arguments: '{}' },
        ]);
        expect(events.at(-1)).to.deep.include({ type: 'done', finishReason: 'tool_use' });
    });

    it('resolves ordinals by item id before output_index and keeps accumulated arguments on empty done', async () => {
        const adapter = createResponsesAdapter({
            callUpstream: async () => attempt(sseResponse([
                    {
                        type: 'response.output_item.added',
                        output_index: 0,
                        item: { id: 'fc-1', type: 'function_call', call_id: 'call-1', name: 'web_search', arguments: '' },
                    },
                    { type: 'response.function_call_arguments.delta', output_index: 7, item_id: 'fc-1', delta: '{"q"' },
                    {
                        type: 'response.output_item.done',
                        output_index: 0,
                        item: { id: 'fc-1', type: 'function_call', call_id: 'call-1', name: 'web_search', arguments: '' },
                    },
                    {
                        type: 'response.completed',
                        response: {
                            model: 'gpt-5',
                            status: 'completed',
                            output: [
                                { id: 'fc-1', type: 'function_call', call_id: 'call-1', name: 'web_search', arguments: '' },
                            ],
                            usage: { input_tokens: 10, output_tokens: 5 },
                        },
                    },
                ])),
            inStreamErrorCode: 'byok_upstream_error',
        });
        const events = await collect(adapter);
        const deltas = events.filter(
            (event) => (event as { type: string }).type === 'tool_call_delta',
        ) as Record<string, unknown>[];
        expect(deltas.map((event) => event.index)).to.deep.equal([0, 0]);
        const calls = events.filter((event) => (event as { type: string }).type === 'tool_call');
        expect(calls).to.deep.equal([
            { type: 'tool_call', id: 'call-1', name: 'web_search', arguments: '{"q"' },
        ]);
    });
});
