//! Transport adapter — translates `agent_core`'s `ModelRequest` into an
//! [`InferenceRequest`] and the engine's [`InferenceResponse`] back into a
//! `ModelResponse`. Inherent method: `agent_core` removed its host port
//! traits (ENC-285), so no trait impl remains to target.

use agent_core::events::AgentError;
use agent_core::message::AgentRole;
use agent_core::turn_io::{FinishReason as AgentFinishReason, ModelRequest, ModelResponse};
use std::sync::Arc;

use crate::engine::{
    FinishReason, InferenceEngine, InferenceMessageInput, InferenceRequest, InferenceToolCall,
    InferenceToolDefinition,
};

/// Sampling configuration for an [`EngineTransport`]. Grouped into a struct so
/// the builder API stays below clippy's `too_many_arguments` threshold and so
/// callers can construct/serialize a sampling profile independently of the
/// transport itself. Defaults mirror the Android defaults
/// (`llama-jni.cpp:906-909`).
#[derive(Debug, Clone, Copy)]
pub struct SamplingParams {
    pub temperature: f32,
    pub top_k: u32,
    pub top_p: f32,
    pub min_p: f32,
    pub repetition_penalty: f32,
    pub frequency_penalty: f32,
    pub presence_penalty: f32,
    pub max_tokens: u32,
}

impl Default for SamplingParams {
    fn default() -> Self {
        Self {
            temperature: 0.7,
            top_k: 40,
            top_p: 0.95,
            min_p: 0.05,
            repetition_penalty: 1.1,
            frequency_penalty: 0.05,
            presence_penalty: 0.05,
            max_tokens: 4096,
        }
    }
}

/// Transport that wraps an [`InferenceEngine`] for use with `agent_core`'s
/// `AgentEngine`. This is the Rust equivalent of the Android
/// `RustLoopInferenceService` + `LlamaInferenceServiceImpl::completeSingleTurn`
/// — it adapts the local engine to the agent-loop's model I/O contract.
pub struct EngineTransport {
    engine: Arc<dyn InferenceEngine>,
    /// System prompt to inject (from the model configuration).
    system_prompt: String,
    /// Sampling parameters (from the model configuration).
    sampling: SamplingParams,
    /// Reasoning budget (0 = thinking disabled).
    reasoning_budget: u32,
    /// Whether provider reasoning is replayed on assistant messages.
    include_reasoning_content: bool,
}

impl EngineTransport {
    pub fn new(engine: Arc<dyn InferenceEngine>) -> Self {
        Self {
            engine,
            system_prompt: String::new(),
            sampling: SamplingParams::default(),
            reasoning_budget: 0,
            include_reasoning_content: false,
        }
    }

    pub fn with_system_prompt(mut self, prompt: impl Into<String>) -> Self {
        self.system_prompt = prompt.into();
        self
    }

    pub fn with_sampling(mut self, sampling: SamplingParams) -> Self {
        self.sampling = sampling;
        self
    }

    pub fn with_reasoning_budget(mut self, budget: u32) -> Self {
        self.reasoning_budget = budget;
        self
    }

    pub fn with_include_reasoning_content(mut self, include: bool) -> Self {
        self.include_reasoning_content = include;
        self
    }

    /// Convert `agent_core`'s `ModelRequest` (session messages) into the
    /// engine's `InferenceRequest`, carrying tool-call metadata through.
    fn build_request(&self, model_request: &ModelRequest) -> InferenceRequest {
        let messages: Vec<InferenceMessageInput> = model_request
            .session_messages
            .iter()
            .map(|m| {
                let role = match m.role {
                    AgentRole::User => "user",
                    AgentRole::Assistant => "assistant",
                    AgentRole::System => "system",
                    AgentRole::Tool => "tool",
                    AgentRole::CompactSummary => "system",
                };
                InferenceMessageInput {
                    role: role.to_string(),
                    content: m.content.clone(),
                    tool_calls: m
                        .metadata
                        .raw_tool_calls()
                        .iter()
                        .map(|call| InferenceToolCall {
                            id: call.id.clone(),
                            name: call.name.clone(),
                            arguments_json: call.arguments_json.clone(),
                            thought_signature: call.thought_signature.clone(),
                        })
                        .collect(),
                    tool_call_id: m.metadata.call_id().map(str::to_string),
                    provider_reasoning_content: m
                        .metadata
                        .provider_reasoning_content()
                        .map(str::to_string),
                }
            })
            .collect();

        let tools: Vec<InferenceToolDefinition> = model_request
            .tool_schemas
            .iter()
            .map(|entry| InferenceToolDefinition {
                name: entry.name.as_str().to_string(),
                description: entry
                    .value
                    .get("description")
                    .and_then(serde_json::Value::as_str)
                    .filter(|s| !s.trim().is_empty())
                    .map(str::to_string),
                parameters_json: parameters_json_of(&entry.value),
            })
            .collect();

        InferenceRequest {
            system_prompt: if model_request.system_prompt.is_empty() {
                self.system_prompt.clone()
            } else {
                model_request.system_prompt.clone()
            },
            messages,
            tools,
            allow_tool_call: model_request.allow_tool_call,
            include_reasoning_content: self.include_reasoning_content,
            temperature: self.sampling.temperature,
            top_k: self.sampling.top_k,
            top_p: self.sampling.top_p,
            min_p: self.sampling.min_p,
            repetition_penalty: self.sampling.repetition_penalty,
            frequency_penalty: self.sampling.frequency_penalty,
            presence_penalty: self.sampling.presence_penalty,
            max_tokens: self.sampling.max_tokens,
            reasoning_budget: self.reasoning_budget,
            continuation: false,
            prev_message_count: 0,
            ..Default::default()
        }
    }
}

impl EngineTransport {
    pub fn complete_model_turn(&self, request: ModelRequest) -> Result<ModelResponse, AgentError> {
        let inference_request = self.build_request(&request);
        let response = self
            .engine
            .complete_turn(&inference_request)
            .map_err(|e| AgentError::Internal(e.to_string()))?;

        let finish_reason = match response.finish_reason {
            FinishReason::Stop => AgentFinishReason::Stop,
            FinishReason::ToolUse => AgentFinishReason::ToolUse,
            FinishReason::MaxTokens => AgentFinishReason::MaxTokens,
            FinishReason::Error => AgentFinishReason::Other("engine_error".into()),
        };

        Ok(ModelResponse {
            assistant_text: Some(response.text),
            tool_calls: response
                .tool_calls
                .into_iter()
                .map(|call| agent_core::turn_io::RawToolCall {
                    id: call.id,
                    name: call.name,
                    arguments_json: call.arguments_json,
                    thought_signature: call.thought_signature,
                })
                .collect(),
            finish_reason,
            provider_reasoning_content: response.reasoning,
        })
    }
}

fn parameters_json_of(value: &serde_json::Value) -> String {
    for key in ["parameters", "inputSchema", "input_schema"] {
        if let Some(params) = value.get(key).filter(|v| v.is_object()) {
            return params.to_string();
        }
    }
    if let Some(function) = value.get("function") {
        for key in ["parameters", "inputSchema", "input_schema"] {
            if let Some(params) = function.get(key).filter(|v| v.is_object()) {
                return params.to_string();
            }
        }
    }
    "{}".to_string()
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::engine::InferenceResponse;
    use crate::test_utils::MockEngine;
    use agent_core::message::{AgentMessage, AgentRole, MessageMeta};
    use agent_core::tool_schema::SchemaEntry;
    use agent_core::turn_io::RawToolCall;
    use enclave_desktop_domain::download::ModelFormat;
    use std::sync::Mutex;

    #[test]
    fn transport_adapts_engine_to_agent_core() {
        let engine = Arc::new(MockEngine::new(ModelFormat::GGUF));
        let transport = EngineTransport::new(engine).with_system_prompt("You are a test bot.");

        let request = ModelRequest {
            session_messages: vec![AgentMessage {
                id: "u1".into(),
                role: AgentRole::User,
                content: "Hello there".into(),
                metadata: MessageMeta::new(),
            }],
            system_prompt: String::new(),
            ..Default::default()
        };

        let response = transport
            .complete_model_turn(request)
            .expect("transport turn");

        assert!(response
            .assistant_text
            .as_deref()
            .unwrap()
            .contains("Hello there"));
        assert!(response.tool_calls.is_empty());
        assert!(matches!(response.finish_reason, AgentFinishReason::Stop));
    }

    #[test]
    fn transport_preserves_reasoning_content() {
        /// A mock engine that returns reasoning content.
        struct ReasoningEngine;
        impl InferenceEngine for ReasoningEngine {
            fn load_model(
                &self,
                _: &str,
                _: Option<&str>,
                _: u32,
            ) -> Result<(), crate::InferenceError> {
                Ok(())
            }
            fn complete_turn(
                &self,
                _: &InferenceRequest,
            ) -> Result<crate::engine::InferenceResponse, crate::InferenceError> {
                Ok(crate::engine::InferenceResponse {
                    text: "The answer is 42".into(),
                    reasoning: Some("Thinking about this...".into()),
                    finish_reason: FinishReason::Stop,
                    ..Default::default()
                })
            }
            fn clear_cache(&self) -> Result<(), crate::InferenceError> {
                Ok(())
            }
            fn context_usage(&self) -> Result<(u32, u32), crate::InferenceError> {
                Ok((0, 4096))
            }
            fn format(&self) -> ModelFormat {
                ModelFormat::GGUF
            }
        }

        let transport = EngineTransport::new(Arc::new(ReasoningEngine));
        let request = ModelRequest::default();
        let response = transport.complete_model_turn(request).expect("turn");
        assert_eq!(
            response.provider_reasoning_content.as_deref(),
            Some("Thinking about this...")
        );
    }

    struct CapturingEngine {
        captured: Arc<Mutex<Vec<InferenceRequest>>>,
        response: InferenceResponse,
    }

    impl InferenceEngine for CapturingEngine {
        fn load_model(
            &self,
            _: &str,
            _: Option<&str>,
            _: u32,
        ) -> Result<(), crate::InferenceError> {
            Ok(())
        }
        fn complete_turn(
            &self,
            request: &InferenceRequest,
        ) -> Result<InferenceResponse, crate::InferenceError> {
            self.captured.lock().expect("lock").push(request.clone());
            Ok(self.response.clone())
        }
        fn clear_cache(&self) -> Result<(), crate::InferenceError> {
            Ok(())
        }
        fn context_usage(&self) -> Result<(u32, u32), crate::InferenceError> {
            Ok((0, 4096))
        }
        fn format(&self) -> ModelFormat {
            ModelFormat::GGUF
        }
    }

    #[test]
    fn build_request_carries_metadata_tools_and_allow_flag() {
        let captured = Arc::new(Mutex::new(Vec::new()));
        let engine = CapturingEngine {
            captured: captured.clone(),
            response: InferenceResponse {
                tool_calls: vec![InferenceToolCall {
                    id: Some("c1".to_string()),
                    name: "web_search".to_string(),
                    arguments_json: "{}".to_string(),
                    thought_signature: Some("sig-1".to_string()),
                }],
                finish_reason: FinishReason::ToolUse,
                ..Default::default()
            },
        };
        let transport = EngineTransport::new(Arc::new(engine)).with_include_reasoning_content(true);

        let mut assistant_meta = MessageMeta::new();
        assistant_meta.set_raw_tool_calls(vec![RawToolCall {
            id: Some("c1".to_string()),
            name: "web_search".to_string(),
            arguments_json: r#"{"q":"x"}"#.to_string(),
            thought_signature: Some("sig-1".to_string()),
        }]);
        assistant_meta = assistant_meta.with_provider_reasoning_content("pondered");

        let mut tool_meta = MessageMeta::new();
        tool_meta.set_call_id("c1");

        let request = ModelRequest {
            session_messages: vec![
                AgentMessage {
                    id: "a1".into(),
                    role: AgentRole::Assistant,
                    content: "checking".into(),
                    metadata: assistant_meta,
                },
                AgentMessage {
                    id: "t1".into(),
                    role: AgentRole::Tool,
                    content: "{}".into(),
                    metadata: tool_meta,
                },
            ],
            tool_schemas: vec![SchemaEntry::from(serde_json::json!({
                "name": "web_search",
                "description": "Search the web",
                "parameters": {"type": "object", "properties": {"q": {"type": "string"}}}
            }))],
            allow_tool_call: false,
            ..Default::default()
        };

        let response = transport.complete_model_turn(request).expect("turn");
        assert_eq!(response.tool_calls.len(), 1);
        assert_eq!(
            response.tool_calls[0].thought_signature.as_deref(),
            Some("sig-1")
        );
        assert!(matches!(response.finish_reason, AgentFinishReason::ToolUse));

        let captured = captured.lock().expect("lock");
        let sent = captured.first().expect("one turn");
        assert!(sent.include_reasoning_content);
        assert!(!sent.allow_tool_call);
        let assistant = &sent.messages[0];
        assert_eq!(
            assistant.tool_calls[0].thought_signature.as_deref(),
            Some("sig-1")
        );
        assert_eq!(assistant.tool_calls[0].arguments_json, r#"{"q":"x"}"#);
        assert_eq!(
            assistant.provider_reasoning_content.as_deref(),
            Some("pondered")
        );
        assert_eq!(sent.messages[1].tool_call_id.as_deref(), Some("c1"));
        assert_eq!(sent.tools.len(), 1);
        assert_eq!(sent.tools[0].description.as_deref(), Some("Search the web"));
        assert_eq!(
            serde_json::from_str::<serde_json::Value>(&sent.tools[0].parameters_json)
                .expect("params json"),
            serde_json::json!({"type": "object", "properties": {"q": {"type": "string"}}})
        );
    }
}
