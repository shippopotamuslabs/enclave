//! Engine abstraction — trait that wraps the actual model execution backend
//! (llama.cpp, ONNX Runtime, or HTTP API). Each engine implements
//! [`InferenceEngine`], which is the local model I/O surface. The
//! [`transport`] module adapts these to `agent_core`'s `AgentTransport` trait.

use enclave_desktop_domain::download::ModelFormat;
use std::sync::Arc;

use crate::InferenceError;

/// A tool call as replayed into a later request or returned by a turn.
#[derive(Debug, Clone, Default, PartialEq)]
pub struct InferenceToolCall {
    pub id: Option<String>,
    pub name: String,
    pub arguments_json: String,
    pub thought_signature: Option<String>,
}

/// One conversation message at the engine edge.
#[derive(Debug, Clone, Default, PartialEq)]
pub struct InferenceMessageInput {
    pub role: String,
    pub content: String,
    pub tool_calls: Vec<InferenceToolCall>,
    pub tool_call_id: Option<String>,
    pub provider_reasoning_content: Option<String>,
}

impl InferenceMessageInput {
    pub fn new(role: impl Into<String>, content: impl Into<String>) -> Self {
        Self {
            role: role.into(),
            content: content.into(),
            ..Default::default()
        }
    }
}

/// A tool declaration available to the model for one turn.
#[derive(Debug, Clone, PartialEq)]
pub struct InferenceToolDefinition {
    pub name: String,
    pub description: Option<String>,
    pub parameters_json: String,
}

/// Reasoning effort on the gateway wire (`none`/`low`/`medium`/`high`/`xhigh`).
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum ReasoningEffort {
    None,
    Low,
    Medium,
    High,
    XHigh,
}

impl ReasoningEffort {
    pub fn wire_value(&self) -> &'static str {
        match self {
            ReasoningEffort::None => "none",
            ReasoningEffort::Low => "low",
            ReasoningEffort::Medium => "medium",
            ReasoningEffort::High => "high",
            ReasoningEffort::XHigh => "xhigh",
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum DataCollectionPolicy {
    Allow,
    Deny,
}

impl DataCollectionPolicy {
    pub fn wire_value(&self) -> &'static str {
        match self {
            DataCollectionPolicy::Allow => "allow",
            DataCollectionPolicy::Deny => "deny",
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum RoutingSort {
    Price,
    Latency,
    Throughput,
}

impl RoutingSort {
    pub fn wire_value(&self) -> &'static str {
        match self {
            RoutingSort::Price => "price",
            RoutingSort::Latency => "latency",
            RoutingSort::Throughput => "throughput",
        }
    }
}

/// OpenRouter routing preferences carried on gateway turns.
#[derive(Debug, Clone, Default, PartialEq)]
pub struct GatewayRoutingPreferences {
    pub order: Option<Vec<String>>,
    pub only: Option<Vec<String>>,
    pub allow_fallbacks: Option<bool>,
    pub require_parameters: Option<bool>,
    pub zdr: Option<bool>,
    pub data_collection: Option<DataCollectionPolicy>,
    pub sort: Option<RoutingSort>,
}

/// A request to generate a model response — the host-side equivalent of
/// `agent_core`'s `ModelRequest`, simplified for the engine layer.
#[derive(Debug, Clone)]
pub struct InferenceRequest {
    /// System prompt (e.g. "You are Enclave, a helpful AI assistant.").
    pub system_prompt: String,
    /// Conversation history, oldest first.
    pub messages: Vec<InferenceMessageInput>,
    /// Per-turn volatile context (gateway `volatileContext`).
    pub volatile_context: Option<String>,
    /// Image URIs attached to the last user message on gateway turns.
    pub image_uris: Vec<String>,
    /// Tool declarations for this turn.
    pub tools: Vec<InferenceToolDefinition>,
    /// Whether the model may call tools this turn.
    pub allow_tool_call: bool,
    /// Gateway reasoning effort; `None` omits the field.
    pub reasoning_effort: Option<ReasoningEffort>,
    /// Whether provider reasoning is replayed on assistant messages.
    pub include_reasoning_content: bool,
    /// OpenRouter routing preferences for gateway turns.
    pub open_router_routing: Option<GatewayRoutingPreferences>,
    /// Conversation id sent as gateway `threadId`.
    pub thread_id: Option<String>,
    /// Sampling temperature (0.0 = greedy, 1.0 = creative).
    pub temperature: f32,
    /// Top-k sampling (0 = disabled).
    pub top_k: u32,
    /// Top-p (nucleus) sampling.
    pub top_p: f32,
    /// Min-p sampling.
    pub min_p: f32,
    /// Repetition penalty (1.0 = disabled).
    pub repetition_penalty: f32,
    /// Frequency penalty (0.0 = disabled). Reduces the likelihood of
    /// repeating tokens proportional to how often they've appeared.
    pub frequency_penalty: f32,
    /// Presence penalty (0.0 = disabled). Reduces the likelihood of
    /// repeating any token that has appeared at least once.
    pub presence_penalty: f32,
    /// Maximum tokens to generate.
    pub max_tokens: u32,
    /// Reasoning budget in tokens (0 = thinking disabled).
    pub reasoning_budget: u32,
    /// Whether this is a continuation of a prior turn (KV-cache delta mode).
    pub continuation: bool,
    /// Number of prior messages already in the KV cache (for delta mode).
    pub prev_message_count: usize,
}

impl Default for InferenceRequest {
    fn default() -> Self {
        Self {
            system_prompt: String::new(),
            messages: Vec::new(),
            volatile_context: None,
            image_uris: Vec::new(),
            tools: Vec::new(),
            allow_tool_call: true,
            reasoning_effort: None,
            include_reasoning_content: false,
            open_router_routing: None,
            thread_id: None,
            temperature: 0.7,
            top_k: 40,
            top_p: 0.95,
            min_p: 0.05,
            repetition_penalty: 1.1,
            // Android parity defaults (`llama-jni.cpp:907-908`).
            frequency_penalty: 0.05,
            presence_penalty: 0.05,
            max_tokens: 4096,
            reasoning_budget: 0,
            continuation: false,
            prev_message_count: 0,
        }
    }
}

/// Normalized token usage for one gateway turn.
#[derive(Debug, Clone, Copy, Default, PartialEq)]
pub struct InferenceUsage {
    pub input_tokens: u32,
    pub output_tokens: u32,
    pub cached_tokens: Option<u32>,
    pub reasoning_tokens: Option<u32>,
    pub cost_usd: Option<f64>,
}

/// The engine's response — mirrors `agent_core`'s `ModelResponse`.
#[derive(Debug, Clone, Default)]
pub struct InferenceResponse {
    /// The assistant's text output.
    pub text: String,
    /// Reasoning/thinking content (if the model produces it).
    pub reasoning: Option<String>,
    /// Why generation stopped (stop token, max tokens, etc.).
    pub finish_reason: FinishReason,
    /// Structured tool calls emitted by the model, if any.
    pub tool_calls: Vec<InferenceToolCall>,
    /// Token usage reported by the transport, if any.
    pub usage: Option<InferenceUsage>,
    /// Server-resolved model id (gateway `done` event), if any.
    pub resolved_model_id: Option<String>,
}

#[derive(Debug, Clone, Copy, Default, PartialEq, Eq)]
pub enum FinishReason {
    #[default]
    Stop,
    ToolUse,
    MaxTokens,
    Error,
}

/// Trait that every model engine implements. The engine is responsible for
/// loading the model file and running inference. This is the Rust equivalent
/// of the Android `RustCompatibleInferenceService::completeSingleTurn`.
pub trait InferenceEngine: Send + Sync {
    /// Load (or verify already loaded) a model at the given path with the
    /// given context window size. Idempotent — subsequent calls with the same
    /// path are no-ops.
    fn load_model(
        &self,
        model_path: &str,
        mmproj_path: Option<&str>,
        context_window: u32,
    ) -> Result<(), InferenceError>;

    /// Run a single inference turn. Returns the complete response (engines
    /// handle streaming internally; the caller gets the final result).
    fn complete_turn(
        &self,
        request: &InferenceRequest,
    ) -> Result<InferenceResponse, InferenceError>;

    /// Run a single inference turn, invoking `on_token` for each decoded
    /// token piece as it is generated. The final assembled
    /// [`InferenceResponse`] (with reasoning split out) is still returned.
    ///
    /// The default implementation falls back to [`Self::complete_turn`] and
    /// emits the whole text as a single token — engines that decode
    /// token-by-token (e.g. [`LlamaEngine`](crate::llama_engine::LlamaEngine))
    /// override this to stream incrementally. This mirrors the Android
    /// `NativeTokenCallback.onToken` bridge point in
    /// `JniLlamaEngine.generateWithOptions`.
    fn complete_turn_streaming(
        &self,
        request: &InferenceRequest,
        on_token: &(dyn Fn(&str) + Send + Sync),
    ) -> Result<InferenceResponse, InferenceError> {
        let response = self.complete_turn(request)?;
        on_token(&response.text);
        Ok(response)
    }

    /// Clear the KV cache (start a fresh conversation).
    fn clear_cache(&self) -> Result<(), InferenceError>;

    /// Get the current context usage (tokens used / total).
    fn context_usage(&self) -> Result<(u32, u32), InferenceError>;

    /// The format this engine handles.
    fn format(&self) -> ModelFormat;

    /// Request that any in-flight generation stops after its current token.
    /// The interrupted turn returns [`FinishReason::Stop`].
    ///
    /// Safe to call from any thread; ignored if no generation is running. The
    /// default is a no-op for engines that can't interrupt a turn in progress
    /// (e.g. `ApiTransport`, which blocks on a server round-trip). Local
    /// engines that decode token-by-token override this to flip a flag checked
    /// every iteration — see `LlamaEngine::request_stop`. This mirrors
    /// Android's `nativeStopCompletion` flipping the `g_generating` atomic
    /// (`llama-jni.cpp:1617-1624`, checked at `1384`).
    fn request_stop(&self) {}
}

/// True when `endpoint` names a local/self-hosted host (`localhost`,
/// `127.0.0.1`, `::1`, or a `*.local` name). Cloud `api://` endpoints route
/// to the gateway engine instead of a direct provider call.
pub fn is_local_self_hosted_endpoint(endpoint: &str) -> bool {
    match endpoint_host(endpoint).as_deref() {
        Some("localhost") | Some("127.0.0.1") | Some("::1") => true,
        Some(host) => host.ends_with(".local"),
        None => false,
    }
}

fn endpoint_host(endpoint: &str) -> Option<String> {
    let trimmed = endpoint.trim();
    let after_scheme = trimmed.split("://").nth(1).unwrap_or(trimmed);
    let authority = after_scheme.split(['/', '?', '#']).next()?;
    let hostport = authority.rsplit('@').next()?;
    if let Some(rest) = hostport.strip_prefix('[') {
        rest.split(']').next().map(|h| h.to_lowercase())
    } else {
        Some(
            hostport
                .split(':')
                .next()
                .unwrap_or(hostport)
                .to_lowercase(),
        )
    }
}

/// Factory that selects the right engine for a model format. Mirrors the
/// Android `InferenceFactoryPort` / `InferenceFactoryImpl`.
pub struct InferenceFactory {
    /// The local llama.cpp engine (if compiled with the `llama` feature).
    #[cfg(feature = "llama")]
    llama_engine: Option<Arc<dyn InferenceEngine>>,
    /// Direct OpenAI-compatible transport for local/self-hosted endpoints.
    api_engine: Option<Arc<dyn InferenceEngine>>,
    /// Normalized gateway transport for cloud `api://` models.
    gateway_engine: Option<Arc<dyn InferenceEngine>>,
}

impl InferenceFactory {
    pub fn new() -> Self {
        Self {
            #[cfg(feature = "llama")]
            llama_engine: None,
            api_engine: None,
            gateway_engine: None,
        }
    }

    /// Create a factory with the local `LlamaEngine` pre-registered (only
    /// available when compiled with the `llama` feature). The API engine
    /// must still be added via `with_api` if cloud/Ollama is desired.
    #[cfg(feature = "llama")]
    pub fn with_default_llama() -> Self {
        Self::new().with_llama(Arc::new(crate::llama_engine::LlamaEngine::new()))
    }

    /// Register a local llama.cpp engine.
    #[cfg(feature = "llama")]
    pub fn with_llama(mut self, engine: Arc<dyn InferenceEngine>) -> Self {
        self.llama_engine = Some(engine);
        self
    }

    /// Register the direct API transport engine (local/self-hosted only).
    pub fn with_api(mut self, engine: Arc<dyn InferenceEngine>) -> Self {
        self.api_engine = Some(engine);
        self
    }

    /// Register the gateway engine (cloud `api://` models).
    pub fn with_gateway(mut self, engine: Arc<dyn InferenceEngine>) -> Self {
        self.gateway_engine = Some(engine);
        self
    }

    /// Select the engine for the given model format.
    pub fn resolve(&self, format: ModelFormat) -> Result<Arc<dyn InferenceEngine>, InferenceError> {
        match format {
            ModelFormat::GGUF | ModelFormat::GGML => {
                #[cfg(feature = "llama")]
                {
                    self.llama_engine
                        .as_ref()
                        .cloned()
                        .ok_or(InferenceError::NoModel)
                }
                #[cfg(not(feature = "llama"))]
                {
                    Err(InferenceError::Engine(
                        "llama.cpp engine not compiled in (enable the `llama` feature)".into(),
                    ))
                }
            }
            ModelFormat::ONNX => {
                #[cfg(feature = "onnx")]
                {
                    Err(InferenceError::Engine(
                        "ONNX engine not yet implemented (feature is enabled)".into(),
                    ))
                }
                #[cfg(not(feature = "onnx"))]
                {
                    Err(InferenceError::Engine(
                        "ONNX engine not compiled in (enable the `onnx` feature)".into(),
                    ))
                }
            }
        }
    }

    /// Get the direct API transport engine (local/self-hosted endpoints).
    pub fn api_engine(&self) -> Result<Arc<dyn InferenceEngine>, InferenceError> {
        self.api_engine.clone().ok_or(InferenceError::NoModel)
    }

    /// Select the API engine for `endpoint`: direct transport for
    /// local/self-hosted hosts, gateway transport for cloud endpoints.
    pub fn resolve_api(&self, endpoint: &str) -> Result<Arc<dyn InferenceEngine>, InferenceError> {
        if is_local_self_hosted_endpoint(endpoint) {
            self.api_engine()
        } else {
            self.gateway_engine.clone().ok_or(InferenceError::NoModel)
        }
    }
}

impl Default for InferenceFactory {
    fn default() -> Self {
        Self::new()
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn factory_resolves_gguf_to_llama() {
        let factory = InferenceFactory::new();
        // Without the llama feature, GGUF resolution errors.
        let result = factory.resolve(ModelFormat::GGUF);
        #[cfg(feature = "llama")]
        {
            // With llama feature but no engine registered, errors with NoModel.
            assert!(result.is_err());
        }
        #[cfg(not(feature = "llama"))]
        {
            assert!(result.is_err());
        }
    }

    #[test]
    fn mock_engine_complete_turn() {
        let engine = crate::test_utils::MockEngine::new(ModelFormat::GGUF);
        let req = InferenceRequest {
            messages: vec![InferenceMessageInput::new("user", "Hello")],
            ..Default::default()
        };
        let resp = engine.complete_turn(&req).expect("turn");
        assert!(resp.text.contains("Hello"));
    }

    #[test]
    fn local_endpoint_predicate_matches_self_hosted_hosts() {
        for endpoint in [
            "http://localhost:11434/v1",
            "http://127.0.0.1:11434/v1",
            "http://[::1]:11434/v1",
            "https://myhost.local:8080/v1",
            "localhost:11434",
        ] {
            assert!(is_local_self_hosted_endpoint(endpoint), "{endpoint}");
        }
        for endpoint in [
            "https://api.openai.com/v1",
            "https://generativelanguage.googleapis.com/v1beta",
            "https://us-central1-enclave-497101.cloudfunctions.net",
            "",
        ] {
            assert!(!is_local_self_hosted_endpoint(endpoint), "{endpoint}");
        }
    }

    #[test]
    fn resolve_api_routes_local_to_direct_and_cloud_to_gateway() {
        let direct: Arc<dyn InferenceEngine> =
            Arc::new(crate::test_utils::MockEngine::new(ModelFormat::GGUF));
        let gateway: Arc<dyn InferenceEngine> =
            Arc::new(crate::test_utils::MockEngine::new(ModelFormat::ONNX));
        let factory = InferenceFactory::new()
            .with_api(direct.clone())
            .with_gateway(gateway.clone());

        assert!(Arc::ptr_eq(
            &factory
                .resolve_api("http://localhost:11434/v1")
                .expect("local"),
            &direct
        ));
        assert!(Arc::ptr_eq(
            &factory
                .resolve_api("https://api.openai.com/v1")
                .expect("cloud"),
            &gateway
        ));
    }

    #[test]
    fn resolve_gguf_unaffected_by_api_selection() {
        let factory = InferenceFactory::new().with_api(Arc::new(
            crate::test_utils::MockEngine::new(ModelFormat::GGUF),
        ));
        assert!(factory.resolve(ModelFormat::GGUF).is_err());
    }
}
