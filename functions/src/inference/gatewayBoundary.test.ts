import { expect } from 'chai';
import 'mocha';
import {
    GatewayProviderAdapter,
    INFERENCE_GATEWAY_FUNCTION_NAME,
    InvalidEnclaveTurnRequestError,
    parseEnclaveTurnRequest,
    parseEnclaveTurnRequestOrThrow,
    serializeEnclaveTurnStreamEvent,
    serializeServerTurnStreamEvent,
    toEnclaveTurnRequest,
    toEnclaveTurnStreamEvent,
    toServerTurnRequest,
    toServerTurnStreamEvent,
    EnclaveTurnRequest,
} from './gatewayBoundary';

function minimalBody(): Record<string, unknown> {
    return {
        model: 'openai/gpt-5',
        messages: [{ role: 'user', content: 'hi' }],
    };
}

function fullBody(): Record<string, unknown> {
    return {
        model: 'openai/gpt-5',
        credentialId: 'cred-1',
        systemPrompt: 'Be helpful.',
        volatileContext: 'Today is Tuesday.',
        messages: [
            { role: 'system', content: 'Extra system note.' },
            {
                role: 'user',
                parts: [
                    { type: 'text', text: 'What is in this image?' },
                    { type: 'image', url: 'https://example.com/cat.png', mimeType: 'image/png' },
                    { type: 'image', data: 'aGVsbG8=', mimeType: 'image/jpeg' },
                ],
            },
            {
                role: 'assistant',
                content: 'Let me check.',
                reasoningContent: 'thinking it over',
                toolCalls: [{ id: 'call-1', name: 'web_search', arguments: '{"query":"cats"}' }],
            },
            { role: 'tool', toolCallId: 'call-1', content: '{"results":[]}' },
            { role: 'assistant', content: 'No cats found.' },
        ],
        tools: [
            {
                name: 'web_search',
                description: 'Search the web.',
                parameters: { type: 'object', properties: { query: { type: 'string' } } },
            },
        ],
        toolChoice: { type: 'function', name: 'web_search' },
        temperature: 0.7,
        topP: 0.9,
        topK: 40,
        maxTokens: 2048,
        reasoningEffort: 'high',
        reasoningBudget: 1024,
        includeReasoningContent: true,
        openRouterRouting: {
            order: ['openai', 'anthropic'],
            allowFallbacks: false,
            requireParameters: true,
            zdr: true,
            dataCollection: 'deny',
            sort: 'price',
        },
        threadId: 'thread-1',
        stream: true,
    };
}

function expectInvalid(body: unknown): void {
    const result = parseEnclaveTurnRequest(body);
    expect(result.ok, JSON.stringify(body)).to.equal(false);
    if (!result.ok) {
        expect(result.status).to.equal(400);
        expect(result.code).to.equal('invalid_request');
        expect(result.message).to.be.a('string').with.lengthOf.above(0);
    }
}

function expectValid(body: unknown): EnclaveTurnRequest {
    const result = parseEnclaveTurnRequest(body);
    expect(result.ok, JSON.stringify(body)).to.equal(true);
    if (!result.ok) {
        throw new Error(result.message);
    }
    return result.request;
}

describe('gatewayBoundary (ENC-1498)', () => {
    it('exposes the versioned function name constant', () => {
        expect(INFERENCE_GATEWAY_FUNCTION_NAME).to.equal('inferenceGateway');
    });

    describe('parseEnclaveTurnRequest valid', () => {
        it('parses a minimal request and defaults stream to true', () => {
            const request = expectValid(minimalBody());
            expect(request.model).to.equal('openai/gpt-5');
            expect(request.messages).to.deep.equal([{ role: 'user', content: 'hi' }]);
            expect(request.stream).to.equal(true);
            expect(request.credentialId).to.equal(undefined);
            expect(request.tools).to.equal(undefined);
        });

        it('parses a full request with every field', () => {
            const request = expectValid(fullBody());
            expect(request.credentialId).to.equal('cred-1');
            expect(request.systemPrompt).to.equal('Be helpful.');
            expect(request.volatileContext).to.equal('Today is Tuesday.');
            expect(request.threadId).to.equal('thread-1');
            expect(request.stream).to.equal(true);
            expect(request.temperature).to.equal(0.7);
            expect(request.topP).to.equal(0.9);
            expect(request.topK).to.equal(40);
            expect(request.maxTokens).to.equal(2048);
            expect(request.reasoningEffort).to.equal('high');
            expect(request.reasoningBudget).to.equal(1024);
            expect(request.includeReasoningContent).to.equal(true);
            expect(request.toolChoice).to.deep.equal({ type: 'function', name: 'web_search' });
            expect(request.tools?.[0].name).to.equal('web_search');
            expect(request.messages[2].reasoningContent).to.equal('thinking it over');
            expect(request.messages[2].toolCalls).to.deep.equal([
                { id: 'call-1', name: 'web_search', arguments: '{"query":"cats"}' },
            ]);
            expect(request.messages[3]).to.deep.equal({
                role: 'tool',
                toolCallId: 'call-1',
                content: '{"results":[]}',
            });
            expect(request.openRouterRouting).to.deep.include({
                allowFallbacks: false,
                dataCollection: 'deny',
                sort: 'price',
            });
        });

        it('accepts string toolChoice values and boundary numbers', () => {
            for (const toolChoice of ['auto', 'none']) {
                expectValid({ ...minimalBody(), toolChoice });
            }
            expectValid({
                ...minimalBody(),
                toolChoice: 'required',
                tools: [{ name: 'web_search', parameters: {} }],
            });
            expectValid({
                ...minimalBody(),
                messages: [{ role: 'user', content: 'hi', parts: [] }],
            });
            expectValid({
                ...minimalBody(),
                temperature: 0,
                topP: 0,
                topK: 1,
                maxTokens: 1,
                reasoningBudget: 0,
                reasoningEffort: 'none',
                stream: true,
            });
        });

        it('accepts empty-string content on tool messages', () => {
            const request = expectValid({
                ...minimalBody(),
                messages: [{ role: 'tool', toolCallId: 'c1', content: '' }],
            });
            expect(request.messages[0].content).to.equal('');
        });

        it('rejects explicit stream:false', () => {
            expectInvalid({ ...minimalBody(), stream: false });
        });

        it('trims stored identifiers', () => {
            const request = expectValid({
                model: '  openai/gpt-5  ',
                credentialId: '  cred-1  ',
                threadId: '  thread-1  ',
                messages: [
                    {
                        role: 'assistant',
                        toolCalls: [{ id: '  call-1  ', name: '  web_search  ', arguments: '{}' }],
                    },
                    { role: 'tool', toolCallId: '  call-1  ', content: '{}' },
                ],
                tools: [{ name: '  web_search  ', parameters: {} }],
            });
            expect(request.model).to.equal('openai/gpt-5');
            expect(request.credentialId).to.equal('cred-1');
            expect(request.threadId).to.equal('thread-1');
            expect(request.tools?.[0].name).to.equal('web_search');
            expect(request.messages[0].toolCalls?.[0]).to.deep.equal({
                id: 'call-1',
                name: 'web_search',
                arguments: '{}',
            });
            expect(request.messages[1].toolCallId).to.equal('call-1');
        });

        it('drops unknown top-level and routing keys instead of copying them', () => {
            const request = expectValid({
                ...minimalBody(),
                unknownField: 'x',
                openRouterRouting: { sort: 'latency', bogus: true },
            });
            expect(request).to.not.have.property('unknownField');
            expect(request.openRouterRouting).to.deep.equal({ sort: 'latency' });
        });
    });

    describe('parseEnclaveTurnRequest invalid', () => {
        it('rejects non-object roots', () => {
            for (const body of [null, undefined, 'text', 42, []]) {
                expectInvalid(body);
            }
        });

        it('rejects a missing, empty, blank, or non-string model', () => {
            expectInvalid({ messages: [{ role: 'user', content: 'hi' }] });
            expectInvalid({ ...minimalBody(), model: '' });
            expectInvalid({ ...minimalBody(), model: '   ' });
            expectInvalid({ ...minimalBody(), model: 42 });
        });

        it('rejects malformed credentialId values', () => {
            for (const credentialId of ['', 'a/b', '..', '__x__', 42, null]) {
                expectInvalid({ ...minimalBody(), credentialId });
            }
        });

        it('rejects non-string systemPrompt, volatileContext, and threadId', () => {
            expectInvalid({ ...minimalBody(), systemPrompt: 42 });
            expectInvalid({ ...minimalBody(), volatileContext: {} });
            expectInvalid({ ...minimalBody(), threadId: '' });
            expectInvalid({ ...minimalBody(), threadId: 42 });
        });

        it('rejects missing, empty, or non-array messages', () => {
            expectInvalid({ model: 'openai/gpt-5' });
            expectInvalid({ ...minimalBody(), messages: [] });
            expectInvalid({ ...minimalBody(), messages: 'hi' });
            expectInvalid({ ...minimalBody(), messages: [null] });
        });

        it('rejects unknown roles and role-less messages', () => {
            expectInvalid({ ...minimalBody(), messages: [{ role: 'admin', content: 'hi' }] });
            expectInvalid({ ...minimalBody(), messages: [{ content: 'hi' }] });
            expectInvalid({ ...minimalBody(), messages: [{ role: 42, content: 'hi' }] });
        });

        it('rejects messages with no body and non-string content', () => {
            expectInvalid({ ...minimalBody(), messages: [{ role: 'user' }] });
            expectInvalid({ ...minimalBody(), messages: [{ role: 'assistant', reasoningContent: 'x' }] });
            expectInvalid({ ...minimalBody(), messages: [{ role: 'user', content: 42 }] });
            expectInvalid({ ...minimalBody(), messages: [{ role: 'user', content: null }] });
        });

        it('rejects messages whose only body is empty parts or empty-string content', () => {
            expectInvalid({ ...minimalBody(), messages: [{ role: 'user', parts: [] }] });
            expectInvalid({
                ...minimalBody(),
                messages: [{ role: 'tool', toolCallId: 'c1', parts: [] }],
            });
            expectInvalid({ ...minimalBody(), messages: [{ role: 'user', content: '' }] });
            expectInvalid({
                ...minimalBody(),
                messages: [{ role: 'assistant', content: '', reasoningContent: 'x' }],
            });
        });

        it('rejects misplaced tool fields and tool messages without toolCallId', () => {
            expectInvalid({
                ...minimalBody(),
                messages: [{ role: 'user', content: 'hi', toolCalls: [{ id: 'c', name: 't', arguments: '{}' }] }],
            });
            expectInvalid({ ...minimalBody(), messages: [{ role: 'tool', content: '{}' }] });
            expectInvalid({
                ...minimalBody(),
                messages: [{ role: 'tool', toolCallId: '', content: '{}' }],
            });
            expectInvalid({
                ...minimalBody(),
                messages: [{ role: 'assistant', content: 'x', toolCallId: 'c1' }],
            });
            expectInvalid({
                ...minimalBody(),
                messages: [{ role: 'user', content: 'x', reasoningContent: 'y' }],
            });
        });

        it('carries an optional thoughtSignature on tool calls (ENC-1503 chomp)', () => {
            const withSig = expectValid({
                ...minimalBody(),
                messages: [
                    {
                        role: 'assistant',
                        toolCalls: [
                            {
                                id: 'c1',
                                name: 'web_search',
                                arguments: '{}',
                                thoughtSignature: 'sig-abc',
                            },
                            { id: 'c2', name: 'calc', arguments: '{}' },
                        ],
                    },
                ],
            });
            expect(withSig.messages[0].toolCalls).to.deep.equal([
                { id: 'c1', name: 'web_search', arguments: '{}', thoughtSignature: 'sig-abc' },
                { id: 'c2', name: 'calc', arguments: '{}' },
            ]);
            // Both boundary<->server mappers carry the field verbatim.
            const server = toServerTurnRequest(withSig);
            expect(server.messages[0].toolCalls?.[0].thoughtSignature).to.equal('sig-abc');
            expect(toEnclaveTurnRequest(server)).to.deep.equal(withSig);
        });

        it('rejects malformed assistant tool calls', () => {
            const wrap = (toolCalls: unknown) => ({
                ...minimalBody(),
                messages: [{ role: 'assistant', toolCalls }],
            });
            expectInvalid(wrap([]));
            expectInvalid(wrap('x'));
            expectInvalid(wrap([{ name: 't', arguments: '{}' }]));
            expectInvalid(wrap([{ id: 'c', arguments: '{}' }]));
            expectInvalid(wrap([{ id: 'c', name: 't', arguments: 42 }]));
            expectInvalid(wrap([{ id: 'c', name: 't', arguments: '{}', thoughtSignature: '' }]));
            expectInvalid(wrap([{ id: 'c', name: 't', arguments: '{}', thoughtSignature: '   ' }]));
            expectInvalid(wrap([{ id: 'c', name: 't', arguments: '{}', thoughtSignature: 42 }]));
            expectInvalid(wrap([null]));
        });

        it('rejects malformed content parts', () => {
            const wrap = (parts: unknown) => ({ ...minimalBody(), messages: [{ role: 'user', parts }] });
            expectInvalid(wrap('x'));
            expectInvalid(wrap([null]));
            expectInvalid(wrap([{ type: 'audio', data: 'x' }]));
            expectInvalid(wrap([{ type: 'text', text: 42 }]));
            expectInvalid(wrap([{ type: 'text' }]));
            expectInvalid(wrap([{ type: 'image' }]));
            expectInvalid(wrap([{ type: 'image', url: 'https://x/y.png', data: 'abc' }]));
            expectInvalid(wrap([{ type: 'image', url: '' }]));
            expectInvalid(wrap([{ type: 'image', data: 42 }]));
            expectInvalid(wrap([{ type: 'image', url: 'https://x/y.png', mimeType: 42 }]));
        });

        it('rejects malformed tools and duplicate tool names', () => {
            expectInvalid({ ...minimalBody(), tools: 'x' });
            expectInvalid({ ...minimalBody(), tools: [null] });
            expectInvalid({ ...minimalBody(), tools: [{ parameters: {} }] });
            expectInvalid({ ...minimalBody(), tools: [{ name: 't' }] });
            expectInvalid({ ...minimalBody(), tools: [{ name: 't', parameters: 'x' }] });
            expectInvalid({ ...minimalBody(), tools: [{ name: 't', description: 42, parameters: {} }] });
            expectInvalid({
                ...minimalBody(),
                tools: [
                    { name: 't', parameters: {} },
                    { name: 't', parameters: {} },
                ],
            });
        });

        it('rejects malformed toolChoice values', () => {
            expectInvalid({ ...minimalBody(), toolChoice: 'sometimes' });
            expectInvalid({ ...minimalBody(), toolChoice: 42 });
            expectInvalid({ ...minimalBody(), toolChoice: { type: 'function' } });
            expectInvalid({ ...minimalBody(), toolChoice: { type: 'tool', name: 't' } });
            expectInvalid({ ...minimalBody(), toolChoice: { type: 'function', name: '' } });
        });

        it('rejects toolChoice that forces an undeclared tool', () => {
            expectInvalid({ ...minimalBody(), toolChoice: 'required' });
            expectInvalid({ ...minimalBody(), toolChoice: 'required', tools: [] });
            expectInvalid({
                ...minimalBody(),
                toolChoice: { type: 'function', name: 'web_search' },
            });
            expectInvalid({
                ...minimalBody(),
                toolChoice: { type: 'function', name: 'web_search' },
                tools: [],
            });
            expectInvalid({
                ...minimalBody(),
                toolChoice: { type: 'function', name: 'web_search' },
                tools: [{ name: 'other_tool', parameters: {} }],
            });
        });

        it('rejects malformed sampling and reasoning options', () => {
            expectInvalid({ ...minimalBody(), temperature: -0.1 });
            expectInvalid({ ...minimalBody(), temperature: '0.7' });
            expectInvalid({ ...minimalBody(), temperature: Number.NaN });
            expectInvalid({ ...minimalBody(), topP: -0.1 });
            expectInvalid({ ...minimalBody(), topP: 1.01 });
            expectInvalid({ ...minimalBody(), topK: 0 });
            expectInvalid({ ...minimalBody(), topK: 1.5 });
            expectInvalid({ ...minimalBody(), maxTokens: 0 });
            expectInvalid({ ...minimalBody(), maxTokens: -5 });
            expectInvalid({ ...minimalBody(), maxTokens: 2.5 });
            expectInvalid({ ...minimalBody(), reasoningBudget: -1 });
            expectInvalid({ ...minimalBody(), reasoningBudget: 1.5 });
            expectInvalid({ ...minimalBody(), reasoningEffort: 'extreme' });
            expectInvalid({ ...minimalBody(), reasoningEffort: 42 });
            expectInvalid({ ...minimalBody(), includeReasoningContent: 'yes' });
            expectInvalid({ ...minimalBody(), stream: 'yes' });
        });

        it('rejects malformed routing preferences', () => {
            expectInvalid({ ...minimalBody(), openRouterRouting: 'x' });
            expectInvalid({ ...minimalBody(), openRouterRouting: { order: 'openai' } });
            expectInvalid({ ...minimalBody(), openRouterRouting: { order: [] } });
            expectInvalid({ ...minimalBody(), openRouterRouting: { only: ['bad/slug..x'] } });
            expectInvalid({ ...minimalBody(), openRouterRouting: { only: [''] } });
            expectInvalid({ ...minimalBody(), openRouterRouting: { allowFallbacks: 'no' } });
            expectInvalid({ ...minimalBody(), openRouterRouting: { dataCollection: 'maybe' } });
            expectInvalid({ ...minimalBody(), openRouterRouting: { sort: 'size' } });
        });

        it('throws a typed invalid_request error from parseEnclaveTurnRequestOrThrow', () => {
            expect(() => parseEnclaveTurnRequestOrThrow({})).to.throw(
                InvalidEnclaveTurnRequestError,
            );
            try {
                parseEnclaveTurnRequestOrThrow({});
                expect.fail('should have thrown');
            } catch (error) {
                expect(error).to.be.instanceOf(InvalidEnclaveTurnRequestError);
                const typed = error as InvalidEnclaveTurnRequestError;
                expect(typed.code).to.equal('invalid_request');
                expect(typed.status).to.equal(400);
            }
            expect(parseEnclaveTurnRequestOrThrow(minimalBody()).model).to.equal('openai/gpt-5');
        });
    });

    describe('boundary <-> internal mappers', () => {
        it('round-trips a full boundary request through the internal model', () => {
            const boundary = expectValid(fullBody());
            const server = toServerTurnRequest(boundary);
            expect(server.sampling.temperature).to.equal(0.7);
            expect(server.sampling.reasoningEffort).to.equal('high');
            expect(server.tools).to.have.lengthOf(1);
            expect(server.stream).to.equal(true);
            expect(toEnclaveTurnRequest(server)).to.deep.equal(boundary);
        });

        it('round-trips a minimal boundary request through the internal model', () => {
            const boundary = expectValid(minimalBody());
            const server = toServerTurnRequest(boundary);
            expect(server.tools).to.deep.equal([]);
            expect(server.sampling).to.deep.equal({});
            expect(toEnclaveTurnRequest(server)).to.deep.equal(boundary);
        });

        it('round-trips an internal request through the boundary model', () => {
            const server = toServerTurnRequest(expectValid(fullBody()));
            expect(toServerTurnRequest(toEnclaveTurnRequest(server))).to.deep.equal(server);
        });

        it('does not alias nested structures between boundary and internal models', () => {
            const boundary = expectValid(fullBody());
            const server = toServerTurnRequest(boundary);
            const firstPart = server.messages[1].parts?.[0];
            if (firstPart?.type !== 'text') {
                throw new Error('expected text part');
            }
            firstPart.text = 'mutated';
            expect(boundary.messages[1].parts?.[0]).to.deep.equal({
                type: 'text',
                text: 'What is in this image?',
            });
        });

        it('deep-clones tool parameters at parse and at both mappers', () => {
            interface NestedParameters {
                properties: { query: { type: string } };
            }
            const body = fullBody();
            const boundary = expectValid(body);
            const inputParameters = (
                body.tools as Array<{ parameters: NestedParameters }>
            )[0].parameters;
            inputParameters.properties.query.type = 'number';
            const boundaryParameters = boundary.tools?.[0].parameters as unknown as NestedParameters;
            expect(boundaryParameters.properties.query.type).to.equal('string');

            const server = toServerTurnRequest(boundary);
            const serverParameters = server.tools[0].parameters as unknown as NestedParameters;
            serverParameters.properties.query.type = 'boolean';
            expect(boundaryParameters.properties.query.type).to.equal('string');

            boundaryParameters.properties.query.type = 'integer';
            expect(serverParameters.properties.query.type).to.equal('boolean');

            const backAgain = toEnclaveTurnRequest(server);
            const backParameters = backAgain.tools?.[0].parameters as unknown as NestedParameters;
            backParameters.properties.query.type = 'array';
            expect(serverParameters.properties.query.type).to.equal('boolean');
        });

        it('round-trips stream events in both directions', () => {
            const events: Array<Parameters<typeof toServerTurnStreamEvent>[0]> = [
                { type: 'text_delta', text: 'hi' },
                { type: 'thinking_delta', text: 'hmm' },
                { type: 'tool_call_delta', index: 0, id: 'c1', name: 't', argumentsDelta: '{"q"' },
                { type: 'tool_call', id: 'c1', name: 't', arguments: '{"q":1}' },
                {
                    type: 'usage',
                    usage: { inputTokens: 10, outputTokens: 5, cachedTokens: 2, reasoningTokens: 3, costUsd: 0.001 },
                },
                { type: 'done', finishReason: 'tool_use', resolvedModelId: 'openai/gpt-5' },
                { type: 'error', code: 'rate_limited', message: 'Slow down.' },
            ];
            for (const event of events) {
                const server = toServerTurnStreamEvent(event);
                expect(toEnclaveTurnStreamEvent(server)).to.deep.equal(event);
                expect(toServerTurnStreamEvent(toEnclaveTurnStreamEvent(server))).to.deep.equal(server);
            }
        });
    });

    describe('SSE serialization', () => {
        it('serializes text_delta', () => {
            expect(serializeEnclaveTurnStreamEvent({ type: 'text_delta', text: 'hi' })).to.equal(
                'event: text_delta\ndata: {"type":"text_delta","text":"hi"}\n\n',
            );
        });

        it('serializes thinking_delta', () => {
            expect(
                serializeEnclaveTurnStreamEvent({ type: 'thinking_delta', text: 'hmm' }),
            ).to.equal('event: thinking_delta\ndata: {"type":"thinking_delta","text":"hmm"}\n\n');
        });

        it('serializes tool_call_delta with and without optional fields', () => {
            expect(
                serializeEnclaveTurnStreamEvent({
                    type: 'tool_call_delta',
                    index: 1,
                    id: 'c1',
                    name: 'web_search',
                    argumentsDelta: '{"q"',
                }),
            ).to.equal(
                'event: tool_call_delta\ndata: {"type":"tool_call_delta","index":1,"id":"c1","name":"web_search","argumentsDelta":"{\\"q\\""}\n\n',
            );
            expect(serializeEnclaveTurnStreamEvent({ type: 'tool_call_delta', index: 0 })).to.equal(
                'event: tool_call_delta\ndata: {"type":"tool_call_delta","index":0}\n\n',
            );
        });

        it('serializes tool_call', () => {
            expect(
                serializeEnclaveTurnStreamEvent({
                    type: 'tool_call',
                    id: 'c1',
                    name: 'web_search',
                    arguments: '{"q":1}',
                }),
            ).to.equal(
                'event: tool_call\ndata: {"type":"tool_call","id":"c1","name":"web_search","arguments":"{\\"q\\":1}"}\n\n',
            );
        });

        it('serializes usage with tokens and optional cost', () => {
            expect(
                serializeEnclaveTurnStreamEvent({
                    type: 'usage',
                    usage: { inputTokens: 10, outputTokens: 5, cachedTokens: 2, reasoningTokens: 3, costUsd: 0.001 },
                }),
            ).to.equal(
                'event: usage\ndata: {"type":"usage","usage":{"inputTokens":10,"outputTokens":5,"cachedTokens":2,"reasoningTokens":3,"costUsd":0.001}}\n\n',
            );
            expect(
                serializeEnclaveTurnStreamEvent({
                    type: 'usage',
                    usage: { inputTokens: 1, outputTokens: 1 },
                }),
            ).to.equal(
                'event: usage\ndata: {"type":"usage","usage":{"inputTokens":1,"outputTokens":1}}\n\n',
            );
        });

        it('serializes done with finishReason and resolvedModelId', () => {
            expect(
                serializeEnclaveTurnStreamEvent({
                    type: 'done',
                    finishReason: 'stop',
                    resolvedModelId: 'openai/gpt-5',
                }),
            ).to.equal(
                'event: done\ndata: {"type":"done","finishReason":"stop","resolvedModelId":"openai/gpt-5"}\n\n',
            );
            expect(
                serializeEnclaveTurnStreamEvent({ type: 'done', finishReason: 'max_tokens' }),
            ).to.equal('event: done\ndata: {"type":"done","finishReason":"max_tokens"}\n\n');
        });

        it('serializes error with a frozen-taxonomy code', () => {
            expect(
                serializeEnclaveTurnStreamEvent({
                    type: 'error',
                    code: 'invalid_request',
                    message: 'Bad request.',
                }),
            ).to.equal(
                'event: error\ndata: {"type":"error","code":"invalid_request","message":"Bad request."}\n\n',
            );
        });

        it('serializes internal events through the boundary mapper', () => {
            expect(
                serializeServerTurnStreamEvent({ type: 'text_delta', text: 'hi' }),
            ).to.equal('event: text_delta\ndata: {"type":"text_delta","text":"hi"}\n\n');
        });
    });

    describe('GatewayProviderAdapter seam', () => {
        it('consumes only internal models and yields internal events', async () => {
            const seenModels: string[] = [];
            const adapter: GatewayProviderAdapter = {
                id: 'fake',
                async *streamTurn(request) {
                    seenModels.push(request.model);
                    yield { type: 'text_delta', text: 'hello' };
                    yield { type: 'done', finishReason: 'stop', resolvedModelId: request.model };
                },
            };
            const server = toServerTurnRequest(expectValid(fullBody()));
            const chunks: string[] = [];
            for await (const event of adapter.streamTurn(server)) {
                chunks.push(serializeServerTurnStreamEvent(event));
            }
            expect(seenModels).to.deep.equal(['openai/gpt-5']);
            expect(chunks).to.deep.equal([
                'event: text_delta\ndata: {"type":"text_delta","text":"hello"}\n\n',
                'event: done\ndata: {"type":"done","finishReason":"stop","resolvedModelId":"openai/gpt-5"}\n\n',
            ]);
        });
    });
});
