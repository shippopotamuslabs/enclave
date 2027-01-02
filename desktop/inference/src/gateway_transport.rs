//! Gateway inference engine — posts normalized turns to the deployed
//! `inferenceGateway` function and consumes its SSE stream. The Firebase ID
//! token comes from an injected [`GatewayTokenProvider`].

use enclave_desktop_domain::download::ModelFormat;
use std::sync::Arc;

use crate::engine::{InferenceEngine, InferenceRequest, InferenceResponse};
use crate::gateway_boundary::{build_gateway_request, GatewayBranch};
use crate::gateway_sse::GatewaySseState;
use crate::{map_gateway_error_code, non_blank, parse_retry_after_ms, InferenceError};
use std::time::Duration;

pub const INFERENCE_GATEWAY_FUNCTION: &str = "inferenceGateway";

/// Source of the Firebase ID token sent as `Authorization: Bearer …`.
pub trait GatewayTokenProvider: Send + Sync {
    fn id_token(&self) -> Result<String, InferenceError>;
}

pub struct GatewayInferenceEngine {
    client: reqwest::Client,
    functions_base_url: String,
    token_provider: Arc<dyn GatewayTokenProvider>,
    model_id: String,
    credential_id: Option<String>,
    context_window: u32,
}

impl GatewayInferenceEngine {
    /// `functions_base_url` is the base URL without the function name, e.g.
    /// `https://us-central1-<project>.cloudfunctions.net`. A trailing
    /// `/inferenceGateway` is stripped defensively.
    pub fn new(
        functions_base_url: impl Into<String>,
        token_provider: Arc<dyn GatewayTokenProvider>,
        model_id: impl Into<String>,
        credential_id: Option<String>,
    ) -> Self {
        let client = reqwest::Client::builder()
            .connect_timeout(Duration::from_secs(30))
            .read_timeout(Duration::from_secs(300))
            .build()
            .unwrap_or_else(|_| reqwest::Client::new());
        Self {
            client,
            functions_base_url: functions_base_url.into(),
            token_provider,
            model_id: model_id.into(),
            credential_id: credential_id.as_deref().and_then(non_blank),
            context_window: 32768,
        }
    }

    pub fn with_context_window(mut self, window: u32) -> Self {
        self.context_window = window;
        self
    }

    fn endpoint(&self) -> String {
        let base = self.functions_base_url.trim_end_matches('/');
        let base = base
            .strip_suffix(&format!("/{INFERENCE_GATEWAY_FUNCTION}"))
            .unwrap_or(base);
        format!("{base}/{INFERENCE_GATEWAY_FUNCTION}")
    }

    fn branch(&self) -> GatewayBranch {
        if self.credential_id.is_none() {
            GatewayBranch::Provided
        } else {
            GatewayBranch::Byok
        }
    }

    async fn execute_streaming(
        &self,
        request: &InferenceRequest,
        on_token: &(dyn Fn(&str) + Send + Sync),
    ) -> Result<InferenceResponse, InferenceError> {
        let token = self.token_provider.id_token()?;
        if token.trim().is_empty() {
            return Err(InferenceError::Unauthenticated);
        }
        let wire = build_gateway_request(&self.model_id, self.credential_id.as_deref(), request)?;

        let branch = self.branch();
        let mut response = self
            .client
            .post(self.endpoint())
            .bearer_auth(&token)
            .header("Accept", "text/event-stream")
            .json(&wire)
            .send()
            .await
            .map_err(|e| InferenceError::RequestFailed(e.to_string()))?;

        if !response.status().is_success() {
            let status = response.status().as_u16();
            let retry_after_ms = parse_retry_after_ms(
                response
                    .headers()
                    .get(reqwest::header::RETRY_AFTER)
                    .and_then(|value| value.to_str().ok()),
            );
            let body = response.text().await.unwrap_or_default();
            let (code, _message) = parse_gateway_error_body(&body);
            return Err(map_gateway_error_code(
                status,
                &code,
                branch.fallback_code(),
                branch.include_provided_only_codes(),
                retry_after_ms,
            ));
        }

        let mut state = GatewaySseState::default();
        let mut buffer: Vec<u8> = Vec::new();
        let mut terminal = false;
        while !terminal {
            let Some(chunk) = response
                .chunk()
                .await
                .map_err(|e| InferenceError::StreamReadFailed(e.to_string()))?
            else {
                break;
            };
            buffer.extend_from_slice(&chunk);
            for line in drain_sse_lines(&mut buffer) {
                terminal = state.process_line(&line, on_token);
                if terminal {
                    break;
                }
            }
        }
        if !terminal && !buffer.is_empty() {
            let leftover = String::from_utf8_lossy(&buffer).into_owned();
            let _ = state.process_line(&leftover, on_token);
        }
        state.finish(branch)
    }

    fn run_streaming(
        &self,
        request: &InferenceRequest,
        on_token: &(dyn Fn(&str) + Send + Sync),
    ) -> Result<InferenceResponse, InferenceError> {
        let handle = tokio::runtime::Handle::current();
        handle.block_on(self.execute_streaming(request, on_token))
    }
}

fn drain_sse_lines(buffer: &mut Vec<u8>) -> Vec<String> {
    let mut lines = Vec::new();
    while let Some(pos) = buffer.iter().position(|&b| b == b'\n') {
        let drained: Vec<u8> = buffer.drain(..=pos).collect();
        lines.push(String::from_utf8_lossy(&drained).into_owned());
    }
    lines
}

fn parse_gateway_error_body(body: &str) -> (String, String) {
    let Ok(value) = serde_json::from_str::<serde_json::Value>(body) else {
        return (String::new(), String::new());
    };
    let error = value.get("error");
    let code = error
        .and_then(|e| e.get("code"))
        .and_then(serde_json::Value::as_str)
        .unwrap_or_default()
        .to_string();
    let message = error
        .and_then(|e| e.get("message"))
        .and_then(serde_json::Value::as_str)
        .unwrap_or_default()
        .to_string();
    (code, message)
}

impl InferenceEngine for GatewayInferenceEngine {
    fn load_model(
        &self,
        _model_path: &str,
        _mmproj_path: Option<&str>,
        _context_window: u32,
    ) -> Result<(), InferenceError> {
        Ok(())
    }

    fn complete_turn(
        &self,
        request: &InferenceRequest,
    ) -> Result<InferenceResponse, InferenceError> {
        self.run_streaming(request, &|_| {})
    }

    fn complete_turn_streaming(
        &self,
        request: &InferenceRequest,
        on_token: &(dyn Fn(&str) + Send + Sync),
    ) -> Result<InferenceResponse, InferenceError> {
        self.run_streaming(request, on_token)
    }

    fn clear_cache(&self) -> Result<(), InferenceError> {
        Ok(())
    }

    fn context_usage(&self) -> Result<(u32, u32), InferenceError> {
        Ok((0, self.context_window))
    }

    fn format(&self) -> ModelFormat {
        ModelFormat::GGUF
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::engine::{FinishReason, InferenceMessageInput};
    use std::io::{Read, Write};
    use std::net::TcpListener;
    use std::sync::atomic::{AtomicBool, Ordering};
    use std::sync::Mutex;
    use std::time::Duration;

    struct StaticToken(String);

    impl GatewayTokenProvider for StaticToken {
        fn id_token(&self) -> Result<String, InferenceError> {
            Ok(self.0.clone())
        }
    }

    struct FakeGatewayServer {
        base_url: String,
        requests: Arc<Mutex<Vec<String>>>,
        stop: Arc<AtomicBool>,
        handle: Option<std::thread::JoinHandle<()>>,
    }

    impl FakeGatewayServer {
        fn spawn(status_line: &str, body: &str, extra_headers: &str) -> Self {
            let listener = TcpListener::bind("127.0.0.1:0").expect("bind");
            listener.set_nonblocking(true).expect("nonblocking");
            let addr = listener.local_addr().expect("addr");
            let requests: Arc<Mutex<Vec<String>>> = Arc::new(Mutex::new(Vec::new()));
            let stop = Arc::new(AtomicBool::new(false));
            let thread_requests = requests.clone();
            let thread_stop = stop.clone();
            let status_line = status_line.to_string();
            let body = body.to_string();
            let extra_headers = extra_headers.to_string();
            let handle = std::thread::spawn(move || {
                while !thread_stop.load(Ordering::SeqCst) {
                    let Ok((mut stream, _)) = listener.accept() else {
                        std::thread::sleep(Duration::from_millis(10));
                        continue;
                    };
                    let _ = stream.set_read_timeout(Some(Duration::from_secs(5)));
                    let mut raw: Vec<u8> = Vec::new();
                    let mut buf = [0u8; 4096];
                    loop {
                        match stream.read(&mut buf) {
                            Ok(0) => break,
                            Ok(n) => {
                                raw.extend_from_slice(&buf[..n]);
                                if let Some(header_end) = find_subsequence(&raw, b"\r\n\r\n") {
                                    let headers = String::from_utf8_lossy(&raw[..header_end]);
                                    let content_length = headers
                                        .lines()
                                        .find_map(|line| {
                                            line.to_lowercase()
                                                .strip_prefix("content-length:")
                                                .and_then(|v| v.trim().parse::<usize>().ok())
                                        })
                                        .unwrap_or(0);
                                    if raw.len() >= header_end + 4 + content_length {
                                        break;
                                    }
                                }
                            }
                            Err(_) => break,
                        }
                    }
                    thread_requests
                        .lock()
                        .expect("lock")
                        .push(String::from_utf8_lossy(&raw).into_owned());
                    let mut head = format!(
                        "HTTP/1.1 {status_line}\r\nContent-Type: text/event-stream\r\nContent-Length: {}\r\nConnection: close\r\n",
                        body.len()
                    );
                    if !extra_headers.is_empty() {
                        head.push_str(&extra_headers);
                    }
                    head.push_str("\r\n");
                    let response = format!("{head}{body}");
                    let _ = stream.write_all(response.as_bytes());
                }
            });
            Self {
                base_url: format!("http://{addr}"),
                requests,
                stop,
                handle: Some(handle),
            }
        }

        fn captured(&self) -> Vec<String> {
            self.requests.lock().expect("lock").clone()
        }
    }

    impl Drop for FakeGatewayServer {
        fn drop(&mut self) {
            self.stop.store(true, Ordering::SeqCst);
            if let Some(handle) = self.handle.take() {
                let _ = handle.join();
            }
        }
    }

    fn find_subsequence(haystack: &[u8], needle: &[u8]) -> Option<usize> {
        haystack.windows(needle.len()).position(|w| w == needle)
    }

    fn make_engine(base_url: &str, credential_id: Option<&str>) -> GatewayInferenceEngine {
        GatewayInferenceEngine::new(
            base_url.to_string(),
            Arc::new(StaticToken("test-id-token".to_string())),
            "provider/model",
            credential_id.map(str::to_string),
        )
    }

    fn hello_request() -> InferenceRequest {
        InferenceRequest {
            messages: vec![InferenceMessageInput::new("user", "hi")],
            ..Default::default()
        }
    }

    const SSE_OK: &str = "data: {\"type\":\"text_delta\",\"text\":\"Hel\"}\n\ndata: {\"type\":\"text_delta\",\"text\":\"lo\"}\n\ndata: {\"type\":\"thinking_delta\",\"text\":\"hmm\"}\n\ndata: {\"type\":\"tool_call\",\"id\":\"c9\",\"name\":\"lookup\",\"arguments\":\"{}\",\"thoughtSignature\":\"sig-9\"}\n\ndata: {\"type\":\"usage\",\"usage\":{\"inputTokens\":7,\"outputTokens\":3}}\n\ndata: {\"type\":\"done\",\"finishReason\":\"tool_use\"}\n\n";

    #[tokio::test]
    async fn streams_sse_and_sends_gateway_request() {
        let server = FakeGatewayServer::spawn("200 OK", SSE_OK, "");
        let engine = make_engine(&server.base_url, Some("cred_123"));
        let tokens: Arc<Mutex<Vec<String>>> = Arc::new(Mutex::new(Vec::new()));
        let tokens_cb = tokens.clone();
        let response = tokio::task::spawn_blocking(move || {
            engine.complete_turn_streaming(&hello_request(), &move |piece: &str| {
                tokens_cb.lock().expect("lock").push(piece.to_string())
            })
        })
        .await
        .expect("join")
        .expect("turn");

        assert_eq!(response.text, "Hello");
        assert_eq!(response.reasoning.as_deref(), Some("hmm"));
        assert_eq!(response.finish_reason, FinishReason::ToolUse);
        assert_eq!(response.tool_calls.len(), 1);
        assert_eq!(
            response.tool_calls[0].thought_signature.as_deref(),
            Some("sig-9")
        );
        assert_eq!(response.usage.expect("usage").input_tokens, 7);
        assert_eq!(
            tokens.lock().expect("lock").clone(),
            vec!["Hel".to_string(), "lo".to_string()]
        );

        let captured = server.captured();
        assert_eq!(captured.len(), 1);
        let raw = &captured[0];
        assert!(
            raw.starts_with("POST /inferenceGateway"),
            "request line:{}",
            &raw[..raw.find("\r\n").expect("eol")]
        );
        assert!(
            raw.to_lowercase()
                .contains("authorization: bearer test-id-token"),
            "auth header missing: {raw}"
        );
        let body_start = raw.find("\r\n\r\n").expect("body separator") + 4;
        let body: serde_json::Value =
            serde_json::from_str(&raw[body_start..]).expect("request json");
        assert_eq!(body["model"], "provider/model");
        assert_eq!(body["credentialId"], "cred_123");
        assert_eq!(body["stream"], true);
    }

    #[tokio::test]
    async fn provided_turn_omits_credential_id() {
        let server = FakeGatewayServer::spawn("200 OK", SSE_OK, "");
        let engine = make_engine(&server.base_url, None);
        let _ = tokio::task::spawn_blocking(move || engine.complete_turn(&hello_request()))
            .await
            .expect("join")
            .expect("turn");
        let captured = server.captured();
        let raw = &captured[0];
        let body_start = raw.find("\r\n\r\n").expect("body separator") + 4;
        let body: serde_json::Value =
            serde_json::from_str(&raw[body_start..]).expect("request json");
        assert!(body.get("credentialId").is_none(), "body: {body}");
    }

    #[tokio::test]
    async fn http_allowance_error_differs_by_branch() {
        let body = r#"{"error":{"code":"allowance_exceeded","message":"Monthly inference allowance exhausted."}}"#;
        let server = FakeGatewayServer::spawn("402 Payment Required", body, "");

        let provided = make_engine(&server.base_url, None);
        let err = tokio::task::spawn_blocking(move || provided.complete_turn(&hello_request()))
            .await
            .expect("join")
            .expect_err("turn");
        assert!(
            matches!(err, InferenceError::AllowanceExhausted),
            "got: {err:?}"
        );

        let byok = make_engine(&server.base_url, Some("cred_123"));
        let err = tokio::task::spawn_blocking(move || byok.complete_turn(&hello_request()))
            .await
            .expect("join")
            .expect_err("turn");
        assert!(
            matches!(
                err,
                InferenceError::Upstream { status: 402, ref code, .. } if code == "allowance_exceeded"
            ),
            "got: {err:?}"
        );
    }

    #[tokio::test]
    async fn http_unauthenticated_and_rate_limited_map() {
        let server = FakeGatewayServer::spawn(
            "401 Unauthorized",
            r#"{"error":{"code":"unauthenticated","message":"nope"}}"#,
            "",
        );
        let engine = make_engine(&server.base_url, None);
        let err = tokio::task::spawn_blocking(move || engine.complete_turn(&hello_request()))
            .await
            .expect("join")
            .expect_err("turn");
        assert!(
            matches!(err, InferenceError::Unauthenticated),
            "got: {err:?}"
        );

        let server = FakeGatewayServer::spawn(
            "429 Too Many Requests",
            r#"{"error":{"code":"rate_limited","message":"slow down"}}"#,
            "Retry-After: 2\r\n",
        );
        let engine = make_engine(&server.base_url, None);
        let err = tokio::task::spawn_blocking(move || engine.complete_turn(&hello_request()))
            .await
            .expect("join")
            .expect_err("turn");
        assert!(
            matches!(
                err,
                InferenceError::RateLimited {
                    retry_after_ms: Some(2000)
                }
            ),
            "got: {err:?}"
        );
    }

    #[tokio::test]
    async fn blank_token_errors_before_any_request() {
        let server = FakeGatewayServer::spawn("200 OK", SSE_OK, "");
        let engine = GatewayInferenceEngine::new(
            server.base_url.clone(),
            Arc::new(StaticToken("  ".to_string())),
            "provider/model",
            None,
        );
        let err = tokio::task::spawn_blocking(move || engine.complete_turn(&hello_request()))
            .await
            .expect("join")
            .expect_err("turn");
        assert!(
            matches!(err, InferenceError::Unauthenticated),
            "got: {err:?}"
        );
        assert!(server.captured().is_empty());
    }

    #[tokio::test]
    async fn sse_error_event_is_terminal_error() {
        let body =
            "data: {\"type\":\"error\",\"code\":\"byok_upstream_error\",\"message\":\"up\"}\n\n";
        let server = FakeGatewayServer::spawn("200 OK", body, "");
        let engine = make_engine(&server.base_url, Some("cred_123"));
        let err = tokio::task::spawn_blocking(move || engine.complete_turn(&hello_request()))
            .await
            .expect("join")
            .expect_err("turn");
        assert!(
            matches!(
                err,
                InferenceError::Upstream { status: 0, ref code, .. } if code == "byok_upstream_error"
            ),
            "got: {err:?}"
        );
    }

    #[tokio::test]
    async fn truncated_stream_without_done_errors() {
        let body = "data: {\"type\":\"text_delta\",\"text\":\"partial\"}\n\n";
        let server = FakeGatewayServer::spawn("200 OK", body, "");
        let engine = make_engine(&server.base_url, None);
        let err = tokio::task::spawn_blocking(move || engine.complete_turn(&hello_request()))
            .await
            .expect("join")
            .expect_err("turn");
        assert!(
            matches!(err, InferenceError::StreamEndedUnexpectedly),
            "got: {err:?}"
        );
    }

    #[test]
    fn drain_sse_lines_handles_multibyte_characters_split_across_chunks() {
        let mut buffer: Vec<u8> = Vec::new();
        let full = "data: caf\u{00e9} \u{20ac}\n".as_bytes().to_vec();
        let split = full.len() - 2;
        buffer.extend_from_slice(&full[..split]);
        assert!(drain_sse_lines(&mut buffer).is_empty());
        buffer.extend_from_slice(&full[split..]);
        let lines = drain_sse_lines(&mut buffer);
        assert_eq!(lines, vec!["data: caf\u{00e9} \u{20ac}\n".to_string()]);
        assert!(!lines[0].contains('\u{fffd}'));
        assert!(buffer.is_empty());
    }

    #[tokio::test]
    async fn closed_port_preserves_request_failure_with_source_text() {
        let listener = TcpListener::bind("127.0.0.1:0").expect("bind");
        let addr = listener.local_addr().expect("addr");
        drop(listener);
        let engine = GatewayInferenceEngine::new(
            format!("http://{addr}"),
            Arc::new(StaticToken("test-id-token".to_string())),
            "provider/model",
            None,
        );
        let err = tokio::task::spawn_blocking(move || engine.complete_turn(&hello_request()))
            .await
            .expect("join")
            .expect_err("turn");
        match &err {
            InferenceError::RequestFailed(text) => {
                assert!(!text.is_empty(), "source text preserved: {err}");
            }
            other => panic!("expected RequestFailed, got: {other:?}"),
        }
    }

    #[tokio::test]
    async fn credential_id_is_trimmed_and_blank_selects_provided() {
        let server = FakeGatewayServer::spawn("200 OK", SSE_OK, "");
        let engine = make_engine(&server.base_url, Some("  cred_123  "));
        let _ = tokio::task::spawn_blocking(move || engine.complete_turn(&hello_request()))
            .await
            .expect("join")
            .expect("turn");
        let raw = &server.captured()[0];
        let body_start = raw.find("\r\n\r\n").expect("body separator") + 4;
        let body: serde_json::Value =
            serde_json::from_str(&raw[body_start..]).expect("request json");
        assert_eq!(body["credentialId"], "cred_123");

        let blank = make_engine(&server.base_url, Some("   "));
        assert_eq!(blank.branch(), GatewayBranch::Provided);
    }

    #[test]
    fn endpoint_appends_gateway_function_name() {
        let engine = make_engine("http://127.0.0.1:5001/", None);
        assert_eq!(engine.endpoint(), "http://127.0.0.1:5001/inferenceGateway");
        assert_eq!(INFERENCE_GATEWAY_FUNCTION, "inferenceGateway");
        let suffixed = make_engine("http://127.0.0.1:5001/inferenceGateway/", None);
        assert_eq!(
            suffixed.endpoint(),
            "http://127.0.0.1:5001/inferenceGateway"
        );
    }
}
