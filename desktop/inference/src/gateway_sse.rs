//! Normalized gateway SSE consumption. Mirrors Android `GatewaySseParser`:
//! delta tool calls are tracked per index, final `tool_call` events replace
//! matched deltas, and delta-only calls survive the merge.

use serde_json::Value;
use std::collections::{BTreeMap, BTreeSet};

use crate::engine::{FinishReason, InferenceResponse, InferenceToolCall, InferenceUsage};
use crate::gateway_boundary::{EnclaveTurnStreamEventWire, EnclaveTurnUsageWire};
use crate::{map_gateway_error_code, InferenceError};

#[derive(Default)]
struct TrackedToolCall {
    id: Option<String>,
    name: Option<String>,
    arguments: String,
    thought_signature: Option<String>,
}

#[derive(Default)]
pub struct GatewaySseState {
    text: String,
    reasoning: String,
    delta_tool_calls: BTreeMap<i64, TrackedToolCall>,
    last_tool_call_index: Option<i64>,
    final_tool_calls: Vec<InferenceToolCall>,
    finish_reason: Option<String>,
    resolved_model_id: Option<String>,
    usage: Option<InferenceUsage>,
    saw_done: bool,
    error_code: Option<String>,
}

impl GatewaySseState {
    /// Process one raw SSE line. Returns true on a terminal event
    /// (`done` or `error`).
    pub fn process_line(
        &mut self,
        line: &str,
        on_text: &(dyn Fn(&str) + Send + Sync),
        on_thinking: &(dyn Fn(&str) + Send + Sync),
    ) -> bool {
        let Some(payload) = data_payload(line) else {
            return false;
        };
        let Ok(value) = serde_json::from_str::<Value>(payload) else {
            return false;
        };
        if value.get("type").and_then(Value::as_str).is_none() {
            return false;
        }
        let Ok(event) = serde_json::from_value::<EnclaveTurnStreamEventWire>(value) else {
            return false;
        };

        match event {
            EnclaveTurnStreamEventWire::TextDelta { text } => {
                if !text.is_empty() {
                    self.text.push_str(&text);
                    on_text(&text);
                }
                false
            }
            EnclaveTurnStreamEventWire::ThinkingDelta { text } => {
                if !text.is_empty() {
                    self.reasoning.push_str(&text);
                    on_thinking(&text);
                }
                false
            }
            EnclaveTurnStreamEventWire::ToolCallDelta {
                index,
                id,
                name,
                arguments_delta,
                thought_signature,
            } => {
                self.apply_tool_call_delta(index, id, name, arguments_delta, thought_signature);
                false
            }
            EnclaveTurnStreamEventWire::ToolCall {
                id,
                name,
                arguments,
                thought_signature,
            } => {
                self.apply_final_tool_call(id, name, arguments, thought_signature);
                false
            }
            EnclaveTurnStreamEventWire::Usage { usage } => {
                self.usage = Some(usage_from_wire(&usage));
                false
            }
            EnclaveTurnStreamEventWire::Done {
                finish_reason,
                resolved_model_id,
            } => {
                self.finish_reason = Some(finish_reason);
                if let Some(id) = resolved_model_id.filter(|s| !s.trim().is_empty()) {
                    self.resolved_model_id = Some(id);
                }
                self.saw_done = true;
                true
            }
            EnclaveTurnStreamEventWire::Error { code, .. } => {
                self.error_code = Some(code);
                true
            }
        }
    }

    pub fn finish(
        self,
        include_provided_only_codes: bool,
    ) -> Result<InferenceResponse, InferenceError> {
        if let Some(code) = &self.error_code {
            let fallback = if include_provided_only_codes {
                "provided_upstream_error"
            } else {
                "byok_upstream_error"
            };
            return Err(map_gateway_error_code(
                0,
                code,
                fallback,
                include_provided_only_codes,
                None,
            ));
        }
        if !self.saw_done {
            return Err(InferenceError::StreamEndedUnexpectedly);
        }
        let tool_calls = self.merged_tool_calls();
        Ok(InferenceResponse {
            text: self.text,
            reasoning: non_blank_string(self.reasoning),
            finish_reason: finish_reason_from_gateway(
                self.finish_reason.as_deref(),
                !tool_calls.is_empty(),
            ),
            tool_calls,
            usage: self.usage,
            resolved_model_id: self.resolved_model_id,
        })
    }

    fn apply_tool_call_delta(
        &mut self,
        index: Option<i64>,
        id: Option<String>,
        name: Option<String>,
        arguments_delta: Option<String>,
        thought_signature: Option<String>,
    ) {
        let index = index
            .or(self.last_tool_call_index)
            .or_else(|| self.delta_tool_calls.keys().max().map(|max| max + 1))
            .unwrap_or(0);
        let tracked = self.delta_tool_calls.entry(index).or_default();
        if let Some(id) = id.filter(|s| !s.trim().is_empty()) {
            tracked.id = Some(id);
        }
        if let Some(name) = name.filter(|s| !s.trim().is_empty()) {
            tracked.name = Some(name);
        }
        if let Some(delta) = arguments_delta {
            tracked.arguments.push_str(&delta);
        }
        if let Some(sig) = thought_signature.filter(|s| !s.trim().is_empty()) {
            tracked.thought_signature = Some(sig);
        }
        self.last_tool_call_index = Some(index);
    }

    fn apply_final_tool_call(
        &mut self,
        id: String,
        name: String,
        arguments: String,
        thought_signature: Option<String>,
    ) {
        if name.trim().is_empty() {
            return;
        }
        self.final_tool_calls.push(InferenceToolCall {
            id: if id.trim().is_empty() { None } else { Some(id) },
            name,
            arguments_json: arguments,
            thought_signature: thought_signature.filter(|s| !s.trim().is_empty()),
        });
    }

    fn assembled_delta_calls(&self) -> Vec<InferenceToolCall> {
        self.delta_tool_calls
            .values()
            .filter_map(|tracked| {
                tracked.name.as_ref().map(|name| InferenceToolCall {
                    id: tracked.id.clone(),
                    name: name.clone(),
                    arguments_json: tracked.arguments.clone(),
                    thought_signature: tracked.thought_signature.clone(),
                })
            })
            .collect()
    }

    fn merged_tool_calls(&self) -> Vec<InferenceToolCall> {
        if self.final_tool_calls.is_empty() {
            return self.assembled_delta_calls();
        }
        let mut merged = self.assembled_delta_calls();
        let mut consumed: BTreeSet<usize> = BTreeSet::new();
        for final_call in &self.final_tool_calls {
            let match_index = (0..merged.len()).find(|i| {
                !consumed.contains(i) && final_call.id.is_some() && merged[*i].id == final_call.id
            });
            let match_index = match_index.or_else(|| {
                (0..merged.len())
                    .find(|i| !consumed.contains(i) && merged[*i].name == final_call.name)
            });
            let match_index =
                match_index.or_else(|| (0..merged.len()).find(|i| !consumed.contains(i)));
            match match_index {
                None => merged.push(final_call.clone()),
                Some(i) => {
                    consumed.insert(i);
                    if final_call.thought_signature.is_none() {
                        merged[i] = InferenceToolCall {
                            thought_signature: merged[i].thought_signature.clone(),
                            ..final_call.clone()
                        };
                    } else {
                        merged[i] = final_call.clone();
                    }
                }
            }
        }
        merged
    }
}

fn data_payload(line: &str) -> Option<&str> {
    let trimmed = line.trim();
    let payload = trimmed.strip_prefix("data:")?.trim();
    if payload.is_empty() || payload == "[DONE]" {
        None
    } else {
        Some(payload)
    }
}

fn non_blank_string(value: String) -> Option<String> {
    if value.trim().is_empty() {
        None
    } else {
        Some(value)
    }
}

fn usage_from_wire(usage: &EnclaveTurnUsageWire) -> InferenceUsage {
    InferenceUsage {
        input_tokens: usage.input_tokens,
        output_tokens: usage.output_tokens,
        cached_tokens: usage.cached_tokens,
        reasoning_tokens: usage.reasoning_tokens,
        cost_usd: usage.cost_usd,
    }
}

fn finish_reason_from_gateway(reason: Option<&str>, has_tool_calls: bool) -> FinishReason {
    match reason {
        _ if has_tool_calls => FinishReason::ToolUse,
        Some("tool_use") => FinishReason::ToolUse,
        Some("max_tokens") => FinishReason::MaxTokens,
        // Server "other" has no desktop equivalent.
        _ => FinishReason::Stop,
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::sync::{Arc, Mutex};

    fn run(
        lines: &[&str],
        provided: bool,
    ) -> (
        Result<InferenceResponse, InferenceError>,
        Vec<String>,
        Vec<String>,
    ) {
        let texts: Arc<Mutex<Vec<String>>> = Arc::new(Mutex::new(Vec::new()));
        let thinks: Arc<Mutex<Vec<String>>> = Arc::new(Mutex::new(Vec::new()));
        let mut state = GatewaySseState::default();
        for line in lines {
            let texts_cb = texts.clone();
            let thinks_cb = thinks.clone();
            if state.process_line(
                line,
                &move |t: &str| texts_cb.lock().expect("lock").push(t.to_string()),
                &move |t: &str| thinks_cb.lock().expect("lock").push(t.to_string()),
            ) {
                break;
            }
        }
        let result = state.finish(provided);
        let text_snap = texts.lock().expect("lock").clone();
        let think_snap = thinks.lock().expect("lock").clone();
        (result, text_snap, think_snap)
    }

    #[test]
    fn merges_delta_and_final_tool_calls_retaining_delta_only() {
        let (result, texts, thinks) = run(
            &[
                r#"event: text_delta"#,
                r#"data: {"type":"text_delta","text":"Hello "}"#,
                r#"data: {"type":"thinking_delta","text":"pondering"}"#,
                r#"data: {"type":"tool_call_delta","index":0,"id":"c1","name":"web_search","argumentsDelta":"{\"q\":"}"#,
                r#"data: {"type":"tool_call_delta","index":0,"argumentsDelta":"\"x\"}","thoughtSignature":"sig-1"}"#,
                r#"data: {"type":"tool_call_delta","index":1,"id":"c2","name":"calculator","argumentsDelta":"{}"}"#,
                r#"data: {"type":"text_delta","text":"world"}"#,
                r#"data: {"type":"tool_call","id":"c1","name":"web_search","arguments":"{\"q\":\"x\"}"}"#,
                r#"data: {"type":"usage","usage":{"inputTokens":10,"outputTokens":5,"cachedTokens":2,"reasoningTokens":3,"costUsd":0.5}}"#,
                r#"data: {"type":"done","finishReason":"tool_use","resolvedModelId":"provider/model-v2"}"#,
            ],
            true,
        );
        let response = result.expect("turn");
        assert_eq!(texts, vec!["Hello ".to_string(), "world".to_string()]);
        assert_eq!(thinks, vec!["pondering".to_string()]);
        assert_eq!(response.text, "Hello world");
        assert_eq!(response.reasoning.as_deref(), Some("pondering"));
        assert_eq!(response.tool_calls.len(), 2);
        assert_eq!(response.tool_calls[0].id.as_deref(), Some("c1"));
        assert_eq!(response.tool_calls[0].name, "web_search");
        assert_eq!(
            response.tool_calls[0].thought_signature.as_deref(),
            Some("sig-1")
        );
        assert_eq!(response.tool_calls[1].name, "calculator");
        let usage = response.usage.expect("usage");
        assert_eq!(usage.input_tokens, 10);
        assert_eq!(usage.output_tokens, 5);
        assert_eq!(usage.cached_tokens, Some(2));
        assert_eq!(usage.reasoning_tokens, Some(3));
        assert_eq!(usage.cost_usd, Some(0.5));
        assert_eq!(
            response.resolved_model_id.as_deref(),
            Some("provider/model-v2")
        );
        assert_eq!(response.finish_reason, FinishReason::ToolUse);
    }

    #[test]
    fn done_stop_maps_finish_reason_and_text_only() {
        let (result, _, _) = run(
            &[
                r#"data: {"type":"text_delta","text":"answer"}"#,
                r#"data: {"type":"done","finishReason":"stop"}"#,
            ],
            true,
        );
        let response = result.expect("turn");
        assert_eq!(response.text, "answer");
        assert_eq!(response.finish_reason, FinishReason::Stop);
        assert!(response.tool_calls.is_empty());
        assert!(response.usage.is_none());
    }

    #[test]
    fn error_event_is_terminal_typed_error() {
        let (result, _, _) = run(
            &[
                r#"data: {"type":"text_delta","text":"partial"}"#,
                r#"data: {"type":"error","code":"byok_upstream_error","message":"boom"}"#,
                r#"data: {"type":"done","finishReason":"stop"}"#,
            ],
            false,
        );
        assert!(matches!(
            result,
            Err(InferenceError::Upstream { status: 0, code, .. }) if code == "byok_upstream_error"
        ));

        let (provided_result, _, _) = run(
            &[r#"data: {"type":"error","code":"allowance_exceeded","message":"spent"}"#],
            true,
        );
        assert!(matches!(
            provided_result,
            Err(InferenceError::AllowanceExhausted)
        ));
    }

    #[test]
    fn truncated_stream_without_done_errors() {
        let (result, _, _) = run(&[r#"data: {"type":"text_delta","text":"partial"}"#], true);
        assert!(matches!(
            result,
            Err(InferenceError::StreamEndedUnexpectedly)
        ));
    }

    #[test]
    fn malformed_and_unknown_lines_are_ignored() {
        let (result, _, _) = run(
            &[
                "not an sse line",
                ": ping",
                r#"data: [DONE]"#,
                r#"data: {not json}"#,
                r#"data: {"type":"mystery_event","text":"?"}"#,
                r#"data: {"noType":true}"#,
                r#"data: {"type":"text_delta","text":"kept"}"#,
                r#"data: {"type":"done","finishReason":"max_tokens"}"#,
            ],
            true,
        );
        let response = result.expect("turn");
        assert_eq!(response.text, "kept");
        assert_eq!(response.finish_reason, FinishReason::MaxTokens);
    }

    #[test]
    fn delta_without_index_reuses_last_index() {
        let (result, _, _) = run(
            &[
                r#"data: {"type":"tool_call_delta","index":3,"name":"lookup","argumentsDelta":"{"}"#,
                r#"data: {"type":"tool_call_delta","argumentsDelta":"}"}"#,
                r#"data: {"type":"done","finishReason":"tool_use"}"#,
            ],
            true,
        );
        let response = result.expect("turn");
        assert_eq!(response.tool_calls.len(), 1);
        assert_eq!(response.tool_calls[0].arguments_json, "{}");
    }
}
