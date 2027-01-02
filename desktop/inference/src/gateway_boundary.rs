//! Gateway wire DTOs and request mapper. Shapes mirror
//! `functions/src/inference/gatewayBoundary.ts` (`EnclaveTurnRequest`).

use serde::{Deserialize, Serialize};
use serde_json::Value;
use std::collections::BTreeSet;

use crate::engine::{
    GatewayRoutingPreferences, InferenceRequest, InferenceToolDefinition, InferenceUsage,
};
use crate::{non_blank, InferenceError};

/// Reasoning effort on the gateway wire (`none`/`low`/`medium`/`high`/`xhigh`).
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize)]
#[serde(rename_all = "lowercase")]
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

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize)]
#[serde(rename_all = "lowercase")]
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

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize)]
#[serde(rename_all = "lowercase")]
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

/// Gateway-only options for one turn; local engines ignore these.
#[derive(Debug, Clone, Default, PartialEq)]
pub struct GatewayTurnOptions {
    /// Per-turn volatile context (gateway `volatileContext`).
    pub volatile_context: Option<String>,
    /// Image URIs attached to the last user message.
    pub image_uris: Vec<String>,
    /// Gateway reasoning effort; `None` omits the field.
    pub reasoning_effort: Option<ReasoningEffort>,
    /// Whether provider reasoning is replayed on assistant messages.
    pub include_reasoning_content: bool,
    /// OpenRouter routing preferences for gateway turns.
    pub open_router_routing: Option<GatewayRoutingPreferences>,
    /// Conversation id sent as gateway `threadId`.
    pub thread_id: Option<String>,
}

/// Which gateway branch serves a turn, derived once from credential
/// presence: no credential id selects Provided (server-side key); a
/// credential id selects BYOK (vault key).
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum GatewayBranch {
    Provided,
    Byok,
}

impl GatewayBranch {
    pub fn include_provided_only_codes(&self) -> bool {
        matches!(self, GatewayBranch::Provided)
    }

    pub fn fallback_code(&self) -> &'static str {
        match self {
            GatewayBranch::Provided => "provided_upstream_error",
            GatewayBranch::Byok => "byok_upstream_error",
        }
    }
}

#[derive(Debug, Clone, PartialEq, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct EnclaveTurnRequestWire {
    pub model: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub credential_id: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub system_prompt: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub volatile_context: Option<String>,
    pub messages: Vec<EnclaveMessageWire>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub tools: Option<Vec<EnclaveToolDefinitionWire>>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub tool_choice: Option<EnclaveToolChoiceWire>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub temperature: Option<f64>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub top_p: Option<f64>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub top_k: Option<u32>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub max_tokens: Option<u32>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub reasoning_effort: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub reasoning_budget: Option<u32>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub include_reasoning_content: Option<bool>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub open_router_routing: Option<GatewayRoutingPreferences>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub thread_id: Option<String>,
    pub stream: bool,
}

#[derive(Debug, Clone, PartialEq, Serialize)]
#[serde(tag = "type", rename_all = "lowercase")]
pub enum EnclaveContentPartWire {
    Text {
        text: String,
    },
    Image {
        #[serde(skip_serializing_if = "Option::is_none")]
        url: Option<String>,
        #[serde(skip_serializing_if = "Option::is_none")]
        data: Option<String>,
        #[serde(rename = "mimeType", skip_serializing_if = "Option::is_none")]
        mime_type: Option<String>,
    },
}

#[derive(Debug, Clone, PartialEq, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct EnclaveToolCallWire {
    pub id: String,
    pub name: String,
    pub arguments: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub thought_signature: Option<String>,
}

#[derive(Debug, Clone, Default, PartialEq, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct EnclaveMessageWire {
    pub role: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub content: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub parts: Option<Vec<EnclaveContentPartWire>>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub tool_calls: Option<Vec<EnclaveToolCallWire>>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub tool_call_id: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub reasoning_content: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Serialize)]
pub struct EnclaveToolDefinitionWire {
    pub name: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub description: Option<String>,
    pub parameters: Value,
}

#[derive(Debug, Clone, PartialEq, Serialize)]
#[serde(untagged)]
pub enum EnclaveToolChoiceWire {
    Simple(SimpleToolChoiceWire),
    Function(FunctionToolChoiceWire),
}

#[derive(Debug, Clone, Copy, PartialEq, Serialize)]
#[serde(rename_all = "lowercase")]
pub enum SimpleToolChoiceWire {
    Auto,
    None,
    Required,
}

#[derive(Debug, Clone, PartialEq, Serialize)]
pub struct FunctionToolChoiceWire {
    #[serde(rename = "type")]
    pub choice_type: FunctionChoiceMarker,
    pub name: String,
}

#[derive(Debug, Clone, Copy, PartialEq, Serialize)]
pub enum FunctionChoiceMarker {
    #[serde(rename = "function")]
    Function,
}

#[derive(Debug, Clone, PartialEq, Deserialize)]
#[serde(tag = "type", rename_all = "snake_case")]
pub enum EnclaveTurnStreamEventWire {
    TextDelta {
        text: String,
    },
    ThinkingDelta {
        text: String,
    },
    ToolCallDelta {
        #[serde(default)]
        index: Option<i64>,
        #[serde(default)]
        id: Option<String>,
        #[serde(default)]
        name: Option<String>,
        #[serde(default, rename = "argumentsDelta")]
        arguments_delta: Option<String>,
        #[serde(default, rename = "thoughtSignature")]
        thought_signature: Option<String>,
    },
    ToolCall {
        id: String,
        name: String,
        arguments: String,
        #[serde(default, rename = "thoughtSignature")]
        thought_signature: Option<String>,
    },
    Usage {
        usage: InferenceUsage,
    },
    Done {
        #[serde(rename = "finishReason")]
        finish_reason: String,
        #[serde(default, rename = "resolvedModelId")]
        resolved_model_id: Option<String>,
    },
    Error {
        code: String,
        message: String,
    },
}

pub fn build_gateway_request(
    model_id: &str,
    credential_id: Option<&str>,
    request: &InferenceRequest,
) -> Result<EnclaveTurnRequestWire, InferenceError> {
    let send_tools = request.allow_tool_call && !request.tools.is_empty();
    let mut sorted_tools = request.tools.clone();
    sorted_tools.sort_by(|a, b| a.name.cmp(&b.name));
    let empty_options = GatewayTurnOptions::default();
    let gw = request.gateway.as_ref().unwrap_or(&empty_options);

    Ok(EnclaveTurnRequestWire {
        model: model_id.to_string(),
        credential_id: credential_id.and_then(non_blank),
        system_prompt: non_blank(&request.system_prompt),
        volatile_context: gw.volatile_context.as_deref().and_then(non_blank),
        messages: mapped_messages(request, gw)?,
        tools: if send_tools {
            Some(sorted_tools.iter().map(tool_definition_wire).collect())
        } else {
            None
        },
        tool_choice: if send_tools {
            Some(EnclaveToolChoiceWire::Simple(SimpleToolChoiceWire::Auto))
        } else {
            None
        },
        temperature: Some(f64::from(request.temperature)),
        top_p: Some(f64::from(request.top_p)),
        top_k: (request.top_k > 0).then_some(request.top_k),
        max_tokens: (request.max_tokens > 0).then_some(request.max_tokens),
        reasoning_effort: gw
            .reasoning_effort
            .map(|effort| effort.wire_value().to_string()),
        reasoning_budget: (request.reasoning_budget > 0).then_some(request.reasoning_budget),
        include_reasoning_content: gw.include_reasoning_content.then_some(true),
        open_router_routing: gw.open_router_routing.clone(),
        thread_id: gw.thread_id.as_deref().and_then(non_blank),
        stream: true,
    })
}

fn mapped_messages(
    request: &InferenceRequest,
    gw: &GatewayTurnOptions,
) -> Result<Vec<EnclaveMessageWire>, InferenceError> {
    let last_user_index = request
        .messages
        .iter()
        .rposition(|m| m.role == "user" && m.tool_call_id.is_none());
    let mut emitted_tool_call_ids: BTreeSet<String> = BTreeSet::new();
    let mut out = Vec::new();

    for (index, message) in request.messages.iter().enumerate() {
        if let Some(tool_call_id) = &message.tool_call_id {
            if !emitted_tool_call_ids.contains(tool_call_id) {
                continue;
            }
            out.push(EnclaveMessageWire {
                role: "tool".to_string(),
                content: Some(if message.content.trim().is_empty() {
                    "{}".to_string()
                } else {
                    message.content.clone()
                }),
                tool_call_id: Some(tool_call_id.clone()),
                ..Default::default()
            });
            continue;
        }

        match message.role.as_str() {
            "assistant" => {
                let kept_calls: Vec<EnclaveToolCallWire> = message
                    .tool_calls
                    .iter()
                    .filter(|call| call.id.as_deref().is_some_and(|id| !id.trim().is_empty()))
                    .map(|call| EnclaveToolCallWire {
                        id: call.id.clone().unwrap_or_default(),
                        name: call.name.clone(),
                        arguments: call.arguments_json.clone(),
                        thought_signature: call.thought_signature.as_deref().and_then(non_blank),
                    })
                    .collect();
                if message.content.trim().is_empty() && kept_calls.is_empty() {
                    continue;
                }
                for call in &kept_calls {
                    emitted_tool_call_ids.insert(call.id.clone());
                }
                out.push(EnclaveMessageWire {
                    role: "assistant".to_string(),
                    content: non_blank(&message.content),
                    tool_calls: if kept_calls.is_empty() {
                        None
                    } else {
                        Some(kept_calls)
                    },
                    reasoning_content: if gw.include_reasoning_content {
                        message.provider_reasoning_content.clone()
                    } else {
                        None
                    },
                    ..Default::default()
                });
            }
            "system" => {
                if let Some(content) = non_blank(&message.content) {
                    out.push(EnclaveMessageWire {
                        role: "system".to_string(),
                        content: Some(content),
                        ..Default::default()
                    });
                }
            }
            "user" => {
                let parts = if Some(index) == last_user_index {
                    resolve_image_parts(&gw.image_uris)?
                } else {
                    Vec::new()
                };
                let content = non_blank(&message.content);
                if content.is_none() && parts.is_empty() {
                    continue;
                }
                out.push(EnclaveMessageWire {
                    role: "user".to_string(),
                    content,
                    parts: if parts.is_empty() { None } else { Some(parts) },
                    ..Default::default()
                });
            }
            _ => continue,
        }
    }
    Ok(out)
}

fn resolve_image_parts(uris: &[String]) -> Result<Vec<EnclaveContentPartWire>, InferenceError> {
    uris.iter()
        .map(|uri| {
            image_part_for_uri(uri).ok_or_else(|| InferenceError::Upstream {
                status: 0,
                code: "gateway_image_unresolved".to_string(),
                retry_after_ms: None,
            })
        })
        .collect()
}

/// Image part carrying exactly one of url or data (server-enforced).
pub fn image_part_for_uri(uri: &str) -> Option<EnclaveContentPartWire> {
    let trimmed = uri.trim();
    if let Some(rest) = trimmed.strip_prefix("data:image/") {
        let header_end = rest.find(";base64,")?;
        let mime_type = format!("image/{rest}", rest = &rest[..header_end]);
        let data = &rest[header_end + ";base64,".len()..];
        if mime_type.trim().is_empty() || data.trim().is_empty() {
            return None;
        }
        return Some(EnclaveContentPartWire::Image {
            url: None,
            data: Some(data.to_string()),
            mime_type: Some(mime_type),
        });
    }
    if trimmed.starts_with("https://") || trimmed.starts_with("http://") {
        return Some(EnclaveContentPartWire::Image {
            url: Some(trimmed.to_string()),
            data: None,
            mime_type: None,
        });
    }
    None
}

fn tool_definition_wire(tool: &InferenceToolDefinition) -> EnclaveToolDefinitionWire {
    let parameters = if tool.parameters.is_object() {
        tool.parameters.clone()
    } else {
        Value::Object(serde_json::Map::new())
    };
    EnclaveToolDefinitionWire {
        name: tool.name.clone(),
        description: tool.description.as_deref().and_then(non_blank),
        parameters,
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::engine::{GatewayRoutingPreferences, InferenceMessageInput, InferenceToolCall};
    use serde_json::json;

    fn full_request() -> InferenceRequest {
        InferenceRequest {
            system_prompt: "You are Enclave.".to_string(),
            gateway: Some(GatewayTurnOptions {
                volatile_context: Some("today is Tuesday".to_string()),
                image_uris: vec![
                    "https://example.com/cat.png".to_string(),
                    "data:image/png;base64,iVBORw0KGgo=".to_string(),
                ],
                reasoning_effort: Some(ReasoningEffort::High),
                include_reasoning_content: true,
                open_router_routing: Some(GatewayRoutingPreferences {
                    order: Some(vec!["openai".to_string()]),
                    only: Some(vec!["openai".to_string()]),
                    allow_fallbacks: Some(false),
                    require_parameters: Some(true),
                    zdr: Some(true),
                    data_collection: Some(DataCollectionPolicy::Deny),
                    sort: Some(RoutingSort::Price),
                }),
                thread_id: Some("chat-1".to_string()),
            }),
            tools: vec![
                InferenceToolDefinition {
                    name: "web_search".to_string(),
                    description: Some("Search the web".to_string()),
                    parameters: json!({"type": "object", "properties": {"q": {"type": "string"}}}),
                },
                InferenceToolDefinition {
                    name: "calculator".to_string(),
                    description: None,
                    parameters: json!({"type": "object"}),
                },
            ],
            allow_tool_call: true,
            temperature: 0.5,
            top_p: 0.75,
            top_k: 40,
            max_tokens: 2048,
            reasoning_budget: 1024,
            messages: vec![
                InferenceMessageInput::new("user", "first question"),
                InferenceMessageInput {
                    role: "assistant".to_string(),
                    content: "let me check".to_string(),
                    tool_calls: vec![InferenceToolCall {
                        id: Some("call_1".to_string()),
                        name: "web_search".to_string(),
                        arguments_json: r#"{"q":"enclave"}"#.to_string(),
                        thought_signature: Some("sig-abc".to_string()),
                    }],
                    tool_call_id: None,
                    provider_reasoning_content: Some("thinking aloud".to_string()),
                },
                InferenceMessageInput {
                    role: "tool".to_string(),
                    content: r#"{"hits":1}"#.to_string(),
                    tool_calls: vec![],
                    tool_call_id: Some("call_1".to_string()),
                    provider_reasoning_content: None,
                },
                InferenceMessageInput::new("user", "second question"),
            ],
            ..Default::default()
        }
    }

    #[test]
    fn full_turn_serializes_exact_wire_keys() {
        let wire = build_gateway_request("provider/model", Some("cred_123"), &full_request())
            .expect("build");
        let value = serde_json::to_value(&wire).expect("json");
        assert_eq!(
            value,
            json!({
                "model": "provider/model",
                "credentialId": "cred_123",
                "systemPrompt": "You are Enclave.",
                "volatileContext": "today is Tuesday",
                "messages": [
                    {"role": "user", "content": "first question"},
                    {
                        "role": "assistant",
                        "content": "let me check",
                        "toolCalls": [{
                            "id": "call_1",
                            "name": "web_search",
                            "arguments": "{\"q\":\"enclave\"}",
                            "thoughtSignature": "sig-abc"
                        }],
                        "reasoningContent": "thinking aloud"
                    },
                    {"role": "tool", "content": "{\"hits\":1}", "toolCallId": "call_1"},
                    {
                        "role": "user",
                        "content": "second question",
                        "parts": [
                            {"type": "image", "url": "https://example.com/cat.png"},
                            {"type": "image", "data": "iVBORw0KGgo=", "mimeType": "image/png"}
                        ]
                    }
                ],
                "tools": [
                    {
                        "name": "calculator",
                        "parameters": {"type": "object"}
                    },
                    {
                        "name": "web_search",
                        "description": "Search the web",
                        "parameters": {"type": "object", "properties": {"q": {"type": "string"}}}
                    }
                ],
                "toolChoice": "auto",
                "temperature": 0.5,
                "topP": 0.75,
                "topK": 40,
                "maxTokens": 2048,
                "reasoningEffort": "high",
                "reasoningBudget": 1024,
                "includeReasoningContent": true,
                "openRouterRouting": {
                    "order": ["openai"],
                    "only": ["openai"],
                    "allowFallbacks": false,
                    "requireParameters": true,
                    "zdr": true,
                    "dataCollection": "deny",
                    "sort": "price"
                },
                "threadId": "chat-1",
                "stream": true
            })
        );
    }

    #[test]
    fn provided_turn_omits_credential_and_optionals() {
        let mut request = full_request();
        let gw = request.gateway.as_mut().expect("gateway options");
        gw.volatile_context = None;
        gw.thread_id = None;
        gw.open_router_routing = None;
        request.tools.clear();
        let wire = build_gateway_request("provider/model", None, &request).expect("build");
        let value = serde_json::to_value(&wire).expect("json");
        let obj = value.as_object().expect("object");
        assert!(!obj.contains_key("credentialId"));
        assert!(!obj.contains_key("volatileContext"));
        assert!(!obj.contains_key("tools"));
        assert!(!obj.contains_key("toolChoice"));
        assert!(!obj.contains_key("openRouterRouting"));
        assert!(!obj.contains_key("threadId"));
    }

    #[test]
    fn tool_result_without_emitted_call_is_dropped() {
        let mut request = full_request();
        request.messages[2].tool_call_id = Some("call_missing".to_string());
        let wire = build_gateway_request("m", None, &request).expect("build");
        assert!(
            wire.messages.iter().all(|m| m.role != "tool"),
            "orphan tool result must be dropped"
        );
    }

    #[test]
    fn unresolved_image_uri_errors() {
        let mut request = full_request();
        request
            .gateway
            .as_mut()
            .expect("gateway options")
            .image_uris = vec!["content://media/1".to_string()];
        let err = build_gateway_request("m", None, &request).expect_err("build");
        assert!(matches!(
            err,
            InferenceError::Upstream { status: 0, code, .. } if code == "gateway_image_unresolved"
        ));
    }

    #[test]
    fn unknown_role_messages_are_skipped() {
        let mut request = full_request();
        request.messages = vec![
            InferenceMessageInput::new("weird", "nonsense"),
            InferenceMessageInput::new("user", "kept"),
        ];
        let wire = build_gateway_request("m", None, &request).expect("build");
        assert_eq!(wire.messages.len(), 1);
        assert_eq!(wire.messages[0].role, "user");
    }

    #[test]
    fn tool_choice_function_serializes_typed_object() {
        let choice = EnclaveToolChoiceWire::Function(FunctionToolChoiceWire {
            choice_type: FunctionChoiceMarker::Function,
            name: "web_search".to_string(),
        });
        assert_eq!(
            serde_json::to_value(&choice).expect("json"),
            json!({"type": "function", "name": "web_search"})
        );
    }
}
